package org.duofold.live;

import android.os.Handler;
import android.os.HandlerThread;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Opt-in request for Samsung's concurrent-inner posture while the Flip is moving.
 * Runs in the Shizuku shell user service. The override lives in system_server and outlives
 * this process, so a marker file records ownership and lets the next start release it.
 */
public final class FlipPanelStateController {
    private static final Pattern STATE = Pattern.compile("identifier=(\\d+),\\s*name='([^']+)'");
    private static final Pattern ACTIVE_OVERRIDE =
            Pattern.compile("(?im)^\\s*Override state:\\s*(?:DeviceState\\{identifier=)?(\\d+)");
    private static final File MARKER = new File("/data/local/tmp/duo_flip_panel_override");
    private static final long COMMAND_TIMEOUT_MS = 1_200L;

    private final Object lock = new Object();
    private Handler handler;
    private boolean enabled;
    private int desiredMode = FlipPanelTransitionPolicy.AUTO;
    // Handler thread only.
    private boolean initialized;
    private boolean externalOverride;
    private boolean ownsOverride;
    private int dualStateId = -1;
    private volatile String status = "Flip dual-panel control off; One UI manages both screens";

    private final Runnable applyLatest = this::applyDesiredMode;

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
    public void update(float angle) {
        synchronized (lock) {
            if (!enabled || handler == null) return;
            int next = FlipPanelTransitionPolicy.next(desiredMode, angle);
            if (next == desiredMode) return;
            desiredMode = next;
            handler.removeCallbacks(applyLatest);
            handler.post(applyLatest);
        }
    }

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
                : "Flip panel controller ready: concurrent-inner=" + dualStateId;
        applyDesiredMode();
    }

    private void applyDesiredMode() {
        final boolean dual;
        synchronized (lock) { dual = enabled && desiredMode == FlipPanelTransitionPolicy.DUAL; }
        if (dual == ownsOverride) return;
        if (!dual) {
            releaseOwned();
            return;
        }
        if (!initialized || dualStateId < 0 || externalOverride) return;
        try {
            // Record ownership first, so a kill right after the request is still recoverable.
            Files.write(MARKER.toPath(), Integer.toString(dualStateId).getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) {
            status = "Dual-panel request skipped; recovery marker unavailable: " + error.getMessage();
            return;
        }
        CommandResult request = run("cmd", "device_state", "state", Integer.toString(dualStateId));
        // A timed-out command may still have taken effect; treat it as owned so it is reset.
        ownsOverride = request.ok() || request.exitCode == CommandResult.TIMEOUT;
        if (ownsOverride) {
            status = "Both Flip panels requested ON (state " + dualStateId + ")";
        } else {
            MARKER.delete();
            status = "Flip panel state request failed: " + request.summary();
        }
    }

    private void releaseOwned() {
        CommandResult reset = run("cmd", "device_state", "state", "reset");
        if (reset.ok()) {
            ownsOverride = false;
            MARKER.delete();
            status = "Flip panel override released; One UI manages both screens";
        } else {
            status = "Flip panel reset failed: " + reset.summary();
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
