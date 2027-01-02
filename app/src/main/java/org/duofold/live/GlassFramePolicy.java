package org.duofold.live;
final class GlassFramePolicy {
 static boolean usable(long stamp,long now,int width,int height,int currentWidth,int currentHeight){
  return usableWithin(stamp,now,width,height,currentWidth,currentHeight,350L);
 }
 /** Keep a validated same-panel Flip texture through brief compositor/capture gaps. */
 static boolean usableFlipCache(long stamp,long now,int width,int height,int currentWidth,int currentHeight){
  return usableWithin(stamp,now,width,height,currentWidth,currentHeight,LiveEffectFadePolicy.HOLD_MS+LiveEffectFadePolicy.FADE_MS);
 }
 private static boolean usableWithin(long stamp,long now,int width,int height,int currentWidth,int currentHeight,long maxAge){
  long age=now-stamp;
  if(age<0 || age>maxAge || width<=0 || height<=0 || currentWidth<=0 || currentHeight<=0)return false;
  if(width==currentWidth && height==currentHeight)return true;
  // Samsung may report logical bounds and SurfaceView output at slightly different
  // scales after a physical-panel handoff. Keep the same panel aspect, not stale size.
  double source=width/(double)height,target=currentWidth/(double)currentHeight;
  return Math.abs(source-target)<=Math.max(source,target)*0.02;
 }
}
