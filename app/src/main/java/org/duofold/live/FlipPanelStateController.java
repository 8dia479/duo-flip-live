package org.duofold.live;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Requests Samsung's concurrent-inner posture while the Flip is moving (user switchable).
 * Runs in the Shizuku shell user service. The override lives in system_server and outlives
 * this process, so a marker file records ownership and lets the next start release it.
 */
public final class FlipPanelStateController {
    private static final Pattern STATE = Pattern.compile("identifier=(\\d+),\\s*name='([^']+)'");
    private static final Pattern ACTIVE_OVERRIDE =
            Pattern.compile("(?im)^\\s*Override state:\\s*(?:DeviceState\\{identifier=)?(\\d+)");
    private static final Pattern BASE_STATE =
            Pattern.compile("(?im)^\\s*Base state:\\s*(?:DeviceState\\{identifier=)?(\\d+)");
    private static final Pattern CLOSED_NAME = Pattern.compile("(?<![A-Z_])CLOSED(?![A-Z_])");
    private static final File MARKER = new File("/data/local/tmp/duo_flip_panel_override");
    private static final long COMMAND_TIMEOUT_MS = 1_200L;
    private static final long IDLE_RELEASE_MS = 8_000L;
    private static final long SETTLE_MS = 400L;
    private static final long WATCH_MS = 250L;
    private static final long CURTAIN_LEAD_MS = 110L;

    private final Object lock = new Object();
    private Handler handler;
    private boolean enabled;
    private int desiredMode = FlipPanelTransitionPolicy.AUTO;
    private boolean idle;
    /** The lid just left the closed position; near-zero angles must not cancel the request. */
    private boolean opening;
    private boolean closing;
    /** The current DUAL request began by folding an open phone, whose cover is still unlit. */
    private volatile boolean folding;
    private long movedAtMs;
    private long dualSinceMs;
    private long lidShutAtMs;
    private float movedAngle = Float.NaN;
    // Handler thread only.
    private boolean initialized;
    private boolean externalOverride;
    private boolean ownsOverride;
    private int dualStateId = -1;
    private int closedStateId = -1;
    private int appliedId = -1;
    private volatile int coverPhase = FlipCoverCurtain.NORMAL;
    private int settleChecks;
    private volatile boolean wakePending;
    private volatile String status = "Flip dual-panel control off; One UI manages both screens";

    private final Runnable applyLatest = this::applyDesiredMode;
    private final Runnable settleClosed = this::settleClosed;
    private final Runnable idleRelease = this::idleRelease;
    private final Runnable watchClosed = this::watchClosed;

    /** Release an override left by a killed Duo process, whether or not control is enabled. */
    public void recover() {
        synchronized (lock) { ensureHandler().post(this::releaseOrphan); }
    }

    public void setEnabled(boolean value) {
        synchronized (lock) {
            if (enabled == value) return;
            enabled = value;
            desiredMode = FlipPanelTransitionPolicy.AUTO;
            Handler current = ensureHandler();
            current.removeCallbacks(applyLatest);
            if (value) current.post(this::initialize);
            else current.post(applyLatest);
        }
    }

    /** Called for each accepted angle sample. Work is coalesced off the sensor thread. */
    public void update(float angle, boolean lidClosed) {
        synchronized (lock) {
            if (!enabled || handler == null) return;
            long now = SystemClock.elapsedRealtime();
            if (lidClosed || angle > 6f) opening = false;
            if (opening) return;
            if (lidClosed) lidShutAtMs = now;
            // Slower sensors still deliver mid-fold angles just after the lid has shut.
            else if (FlipPanelTransitionPolicy.lateAfterShut(lidShutAtMs, now)) return;
            if (!Float.isFinite(movedAngle) || Math.abs(angle - movedAngle) >= 3f) {
                closing = Float.isFinite(movedAngle) && angle < movedAngle;
                movedAngle = angle;
                movedAtMs = now;
                idle = false;
                handler.removeCallbacks(idleRelease);
                handler.postDelayed(idleRelease, IDLE_RELEASE_MS);
            }
            if (idle) return;
            int next = FlipPanelTransitionPolicy.next(desiredMode, angle);
            if (next == desiredMode) return;
            desiredMode = next;
            if (next == FlipPanelTransitionPolicy.DUAL) {
                startWatch(now);
                folding = closing;
                // Flip 6 does not always log the lid-opening event, so unfolding is also known by angle.
                if (!closing && angle < 90f) wakePending = true;
            }
            handler.removeCallbacks(applyLatest);
            handler.post(applyLatest);
        }
    }

    /** Earliest sign of unfolding: light the inner panel now instead of at the first angle sample. */
    public void opening() {
        synchronized (lock) {
            if (!enabled || handler == null) return;
            opening = true;
            closing = false;
            folding = false;
            movedAngle = Float.NaN;
            idle = false;
            wakePending = true;
            lidShutAtMs = 0L;
            desiredMode = FlipPanelTransitionPolicy.DUAL;
            startWatch(SystemClock.elapsedRealtime());
            handler.removeCallbacks(idleRelease);
            handler.postDelayed(idleRelease, IDLE_RELEASE_MS);
            handler.removeCallbacks(applyLatest);
            handler.post(applyLatest);
        }
    }

    private void startWatch(long now) {
        dualSinceMs = now;
        handler.removeCallbacks(watchClosed);
        handler.postDelayed(watchClosed, WATCH_MS);
    }

    public int coverPhase() { return coverPhase; }

    private boolean dualApplied() { return appliedId >= 0 && appliedId == dualStateId; }

    /** Give the app, which polls every 20 ms, time to draw the curtain before the cover flips. */
    private void beginSwitch(long leadMs) {
        coverPhase = FlipCoverCurtain.SWITCHING;
        if (leadMs > 0L) SystemClock.sleep(leadMs);
    }

    private void endSwitch() { coverPhase = dualApplied() ? FlipCoverCurtain.DUAL : FlipCoverCurtain.NORMAL; }

    public String status() { return status; }

    private Handler ensureHandler() {
        if (handler == null) {
            HandlerThread thread = new HandlerThread("duo-flip-panel-state");
            thread.start();
            handler = new Handler(thread.getLooper());
        }
        return handler;
    }

    private void releaseOrphan() {
        if (ownsOverride || !MARKER.exists()) return;
        CommandResult policy = run("cmd", "device_state", "state");
        if (!policy.ok()) return;
        int active = activeOverride(policy.output);
        int recorded;
        try {
            recorded = Integer.parseInt(new String(Files.readAllBytes(MARKER.toPath()), StandardCharsets.UTF_8).trim());
        } catch (IOException | NumberFormatException unreadable) {
            recorded = -1;
        }
        if (active >= 0 && active == recorded) {
            CommandResult reset = run("cmd", "device_state", "state", "reset");
            if (!reset.ok()) {
                status = "Previous Duo override could not be released: " + reset.summary();
                return;
            }
            status = "Released a dual-panel override left by an earlier Duo session";
        }
        MARKER.delete();
    }

    private void initialize() {
        if (!initialized) {
            CommandResult states = run("cmd", "device_state", "print-states");
            if (!states.ok()) {
                status = "Flip panel state unavailable: " + states.summary();
                return;
            }
            dualStateId = findDualState(states.output);
            closedStateId = findState(states.output, "CLOSED");
            initialized = true;
        }
        if (dualStateId < 0) {
            status = "Flip dual-panel state missing; One UI default handoff remains active";
            return;
        }
        CommandResult policy = run("cmd", "device_state", "state");
        externalOverride = !policy.ok() || (!ownsOverride && activeOverride(policy.output) >= 0);
        status = externalOverride
                ? "Another device-state override is active; Duo left it untouched"
                : "Flip panel controller ready: concurrent-inner=" + dualStateId + "; closed=" + closedStateId;
        applyDesiredMode();
    }

    private void applyDesiredMode() {
        final int target;
        synchronized (lock) { target = enabled ? desiredMode : FlipPanelTransitionPolicy.AUTO; }
        handler.removeCallbacks(settleClosed);
        int id = target == FlipPanelTransitionPolicy.DUAL ? dualStateId
                : target == FlipPanelTransitionPolicy.CLOSED && ownsOverride ? closedStateId : -1;
        if (id < 0) {
            if (ownsOverride) releaseOwned();
            return;
        }
        if (!initialized || externalOverride || (ownsOverride && appliedId == id)) return;
        try {
            // Record ownership first, so a kill right after the request is still recoverable.
            Files.write(MARKER.toPath(), Integer.toString(id).getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) {
            status = "Panel request skipped; recovery marker unavailable: " + error.getMessage();
            if (ownsOverride) releaseOwned();
            return;
        }
        // Only an unlit cover needs a curtain first; unfolding and closing must not wait.
        if (target == FlipPanelTransitionPolicy.DUAL) beginSwitch(folding ? CURTAIN_LEAD_MS : 0L);
        else if (dualApplied()) beginSwitch(0L);
        CommandResult request = run("cmd", "device_state", "state", Integer.toString(id));
        // A timed-out command may still have taken effect; treat it as owned so it is reset.
        if (request.ok() || request.exitCode == CommandResult.TIMEOUT) {
            ownsOverride = true;
            appliedId = id;
            endSwitch();
            status = (target == FlipPanelTransitionPolicy.DUAL ? "Both Flip panels" : "Cover panel")
                    + " requested ON (state " + id + ")";
            // One UI wakes the phone when its own posture opens; an override can pre-empt that.
            if (target == FlipPanelTransitionPolicy.DUAL && wakePending) run("cmd", "input", "keyevent", "224");
            wakePending = false;
            if (target == FlipPanelTransitionPolicy.CLOSED) {
                settleChecks = 0;
                handler.postDelayed(settleClosed, SETTLE_MS);
            }
        } else {
            status = "Flip panel state request failed: " + request.summary();
            if (ownsOverride) releaseOwned(); else MARKER.delete();
            endSwitch();
        }
    }

    /** Once the real hinge posture is also CLOSED, dropping the override changes nothing visible. */
    private void settleClosed() {
        CommandResult policy = run("cmd", "device_state", "state");
        boolean settled = policy.ok() && isBaseClosed(policy.output, closedStateId);
        if (!settled && ++settleChecks < 10) {
            handler.postDelayed(settleClosed, SETTLE_MS);
            return;
        }
        synchronized (lock) {
            if (desiredMode != FlipPanelTransitionPolicy.CLOSED) return;
            desiredMode = FlipPanelTransitionPolicy.AUTO;
        }
        applyDesiredMode();
    }

    /**
     * While both panels are forced on, a closed phone shows Duo's turned picture of the cover and
     * touches land elsewhere. Angle samples can stop short, arrive late or bounce, so for as long
     * as DUAL is wanted keep asking the system for its own posture instead of trusting them.
     */
    private void watchClosed() {
        synchronized (lock) { if (desiredMode != FlipPanelTransitionPolicy.DUAL) return; }
        CommandResult policy = run("cmd", "device_state", "state");
        boolean closed = policy.ok() && isBaseClosed(policy.output, closedStateId);
        String posture = policy.ok() ? baseLine(policy.output) : policy.summary();
        synchronized (lock) {
            if (desiredMode != FlipPanelTransitionPolicy.DUAL) return;
            long now = SystemClock.elapsedRealtime();
            if (!FlipPanelTransitionPolicy.handToCover(closed, closing && !opening, now - dualSinceMs, now - movedAtMs)) {
                if (ownsOverride) status = "Both Flip panels ON (state " + appliedId + "); system " + posture;
                handler.postDelayed(watchClosed, WATCH_MS);
                return;
            }
            opening = false;
            lidShutAtMs = now;
            desiredMode = FlipPanelTransitionPolicy.CLOSED;
        }
        applyDesiredMode();
    }

    /** A phone parked half-open should not keep two screens lit. */
    private void idleRelease() {
        synchronized (lock) {
            if (desiredMode != FlipPanelTransitionPolicy.DUAL) return;
            desiredMode = FlipPanelTransitionPolicy.AUTO;
            idle = true;
            opening = false;
        }
        applyDesiredMode();
    }

    private void releaseOwned() {
        if (dualApplied()) beginSwitch(0L);
        CommandResult reset = run("cmd", "device_state", "state", "reset");
        if (reset.ok()) {
            ownsOverride = false;
            appliedId = -1;
            endSwitch();
            MARKER.delete();
            status = "Flip panel override released; One UI manages both screens";
        } else {
            status = "Flip panel reset failed: " + reset.summary();
            endSwitch();
            synchronized (lock) {
                handler.removeCallbacks(applyLatest);
                handler.postDelayed(applyLatest, 350L);
            }
        }
    }

    /** Restore automatic posture before the Shizuku service is destroyed. */
    public void resetAndWait() {
        final Handler current;
        synchronized (lock) {
            current = handler;
            enabled = false;
            desiredMode = FlipPanelTransitionPolicy.AUTO;
        }
        if (current == null) return;
        CountDownLatch done = new CountDownLatch(1);
        current.postAtFrontOfQueue(() -> {
            try {
                if (ownsOverride) releaseOwned();
            } finally {
                done.countDown();
            }
        });
        try {
            if (!done.await(2_600L, TimeUnit.MILLISECONDS)) {
                status = "Flip panel restore timed out; the next start will release it";
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    static int activeOverride(String text) {
        Matcher matcher = ACTIVE_OVERRIDE.matcher(text);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : -1;
    }

    /** Accepts both "Base state: 0" and "Base state: DeviceState{identifier=0, name='CLOSED', ...}". */
    static boolean isBaseClosed(String text, int closedId) {
        String line = baseLine(text);
        return (closedId >= 0 && baseState(line) == closedId) || CLOSED_NAME.matcher(line).find();
    }

    static String baseLine(String text) {
        for (String line : text.split("\n")) {
            String value = line.trim();
            if (value.regionMatches(true, 0, "Base state", 0, 10)) return value.substring(0, Math.min(90, value.length()));
        }
        return "posture unknown";
    }

    static int baseState(String text) {
        Matcher matcher = BASE_STATE.matcher(text);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : -1;
    }

    static int findState(String text, String exactName) {
        Matcher matcher = STATE.matcher(text);
        while (matcher.find()) if (exactName.equals(matcher.group(2))) return Integer.parseInt(matcher.group(1));
        return -1;
    }

    static int findDualState(String text) {
        Matcher matcher = STATE.matcher(text);
        while (matcher.find()) {
            String name = matcher.group(2);
            if (name.startsWith("CONCURRENT") && name.contains("INNER")) return Integer.parseInt(matcher.group(1));
        }
        return -1;
    }

    private static CommandResult run(String... command) {
        Process process = null;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            if (!process.waitFor(COMMAND_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return new CommandResult(CommandResult.TIMEOUT, "timeout");
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            return new CommandResult(process.exitValue(), output);
        } catch (Exception error) {
            if (process != null) process.destroyForcibly();
            return new CommandResult(-1, error.getClass().getSimpleName() + ": " + error.getMessage());
        }
    }

    private static final class CommandResult {
        static final int TIMEOUT = -2;
        final int exitCode;
        final String output;
        CommandResult(int exitCode, String output) { this.exitCode = exitCode; this.output = output; }
        boolean ok() { return exitCode == 0; }
        String summary() { return output.isEmpty() ? "exit " + exitCode : output; }
    }
}
