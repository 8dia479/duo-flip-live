package org.duofold.live;

/** Isolated preview only: no display power, wallpaper, capture, or handoff control. */
public final class FlipPreviewPolicy {
 private FlipPreviewPolicy() {}
 public static boolean validAngle(float angle) {
  return Float.isFinite(angle) && angle >= 0f && angle <= 180f;
 }
 /** Map an assumed natural horizontal hinge into the existing book-hinge shader coordinates.
  * This is a preview convention, not a claim about a device's physical hinge direction. */
 public static int shaderRotation(int displayRotation) {
  if (displayRotation < 0 || displayRotation > 3) throw new IllegalArgumentException("Invalid rotation");
  return (displayRotation + 1) % 4;
 }
 /** Capture metadata remains in native display coordinates; only the shader uses the rotated hinge axis. */
 public static int captureRotation(int displayRotation) {
  if (displayRotation < 0 || displayRotation > 3) throw new IllegalArgumentException("Invalid rotation");
  return displayRotation;
 }
 /** Live renderer uses the same top-down orientation as the Flip home preview. */
 public static int liveShaderRotation(int displayRotation) {
  return (shaderRotation(displayRotation) + 2) % 4;
 }
 /** A tall image previewed on the inner renderer is one pane. The live Flip panel folds mid-screen and never uses this. */
 public static boolean singlePanelFallback(boolean inner, int width, int height) {
  return inner && width > 0 && height > 0 && width / (float) height < 0.7f;
 }
 /** The closed cover reads upright with its hinge along the top, so the far edge is the bottom.
  * The offset is a manual correction in quarter turns. */
 public static int coverShaderRotation(int quarterTurns) { return Math.floorMod(3 + quarterTurns, 4); }
 /** Rotation in which the cover reads upright as the second display, or -1 while unknown.
  * Flip 6 mounts it half a turn away from the rotation it uses as the primary display. */
 public static int coverTargetRotation(int upright, int userTurns) {
  return upright < 0 || upright > 3 ? -1 : Math.floorMod(upright + 2 + userTurns, 4);
 }
 /** Clockwise quarter turns still missing between the cover's current rotation and its target. */
 public static int contentTurns(int upright, int current, int userTurns) {
  int target = coverTargetRotation(upright, userTurns);
  return Math.floorMod(target < 0 ? 2 + userTurns : target - current, 4);
 }
 /** Window orientation request that yields {@code rotation}; ActivityInfo.SCREEN_ORIENTATION_*. */
 public static int orientationFor(int naturalWidth, int naturalHeight, int rotation) {
  if (rotation < 0 || rotation > 3) return -1;
  return (naturalWidth > naturalHeight ? new int[]{0, 9, 8, 1} : new int[]{1, 0, 9, 8})[rotation];
 }
 /** An image taken while unlocked must never appear over the lock screen. */
 public static boolean frameAllowed(boolean capturedLocked, boolean nowLocked) {
  return capturedLocked || !nowLocked;
 }
 /** Sensor events use elapsed-realtime nanoseconds. Never accept out-of-order samples. */
 public static final class Samples {
  private long timestamp;
  private float angle = Float.NaN;
  public boolean accept(float value, long whenNanos, long nowNanos) {
   if (!validAngle(value) || whenNanos <= 0 || whenNanos <= timestamp || whenNanos > nowNanos) return false;
   angle = value;
   timestamp = whenNanos;
   return true;
  }
  public float value() { return angle; }
  public long timestamp() { return timestamp; }
  public void reset() { timestamp = 0; angle = Float.NaN; }
 }
}
