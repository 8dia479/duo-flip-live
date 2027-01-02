package org.duofold.live
import org.junit.Assert.*
import org.junit.Test
class GlassFramePolicyTest {
 @Test fun freshMatchingPanelAccepted(){assertTrue(GlassFramePolicy.usable(1000,1350,1248,1972,1248,1972))}
 @Test fun staleFrameCannotPersist(){assertFalse(GlassFramePolicy.usable(1000,1351,1248,1972,1248,1972))}
 @Test fun coverFrameRejectedAfterInnerMapping(){assertFalse(GlassFramePolicy.usable(1000,1100,1248,1972,2448,1848))}
 @Test fun scaledLogicalBoundsAreAcceptedWhenPanelAspectIsUnchanged(){
  assertTrue(GlassFramePolicy.usable(1000,1200,720,748,900,935))
  assertFalse(GlassFramePolicy.usable(1000,1200,720,748,720,2640))
 }
 @Test fun flipCacheSurvivesCaptureGapButRemainsBounded(){
  assertTrue(GlassFramePolicy.usableFlipCache(1000,3000,1248,1972,1248,1972))
  assertFalse(GlassFramePolicy.usableFlipCache(1000,3421,1248,1972,1248,1972))
 }
 @Test fun flipCacheStillRejectsWrongPanelGeometry(){
  assertFalse(GlassFramePolicy.usableFlipCache(1000,1100,1248,1972,2448,1848))
 }
 @Test fun rotationAndFutureTimestampsRejected(){assertFalse(GlassFramePolicy.usable(1000,1100,1248,1972,1972,1248));assertFalse(GlassFramePolicy.usable(1100,1000,1248,1972,1248,1972))}
}
