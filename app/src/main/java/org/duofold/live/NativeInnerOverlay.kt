package org.duofold.live

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Color
import android.view.*
import android.view.animation.DecelerateInterpolator
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.*
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/** Native animation uses an accessibility window, not a presentation-only display. */
internal class NativeInnerOverlay(service:StandaloneService,display:Display,intensity:Float,private val innerPanel:Boolean=true,private val flipMode:Boolean=false){
 private val context=service.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,null)
 private val wm=context.getSystemService(WindowManager::class.java)
 private val owner=OverlayOwner()
 private val view=ComposeView(context).apply {
  // Keep the cover panel in a low-visual-activity black standby state while
  // its renderer and hinge listener remain attached for immediate transitions.
  setBackgroundColor(if(innerPanel) Color.TRANSPARENT else Color.BLACK)
 }
 private var targetVisible=false
 var draws=0;private set
 var strength=0f;private set
 var attached=false;private set
 init{
  owner.registry.currentState=Lifecycle.State.CREATED
  view.setViewTreeLifecycleOwner(owner);view.setViewTreeSavedStateRegistryOwner(owner)
  view.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
  view.viewTreeObserver.addOnDrawListener{draws++}
  view.setContent{
   CompositionLocalProvider(LocalConfiguration provides context.resources.configuration,LocalHinge provides null){
    DuoLiveShade(object:StandaloneFoldHost{
     override fun onMovement(){}
     override fun onFrame(active:Boolean,strength:Float){this@NativeInnerOverlay.strength=strength}
    },intensity,innerPanel=innerPanel,flipMode=flipMode)
   }
  }
 }
 /** Cross-fade only when panel visibility changes; refresh polling must not restart it. */
 fun setVisible(visible:Boolean){
  if(targetVisible==visible)return
  targetVisible=visible
  view.animate().cancel()
  view.animate()
   .alpha(if(visible)1f else 0f)
   .setDuration(180L)
   .setInterpolator(DecelerateInterpolator())
   .start()
 }
 fun show(){
  targetVisible=false
  view.animate().cancel()
  view.alpha=0f
  val params=WindowManager.LayoutParams(-1,-1,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
   WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
   WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
   WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,PixelFormat.TRANSLUCENT)
  params.setFitInsetsTypes(0);params.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
  params.title="Duo native inner animation overlay"
  try{wm.addView(view,params);attached=true;owner.registry.currentState=Lifecycle.State.RESUMED}
  catch(e:Exception){dismiss();throw e}
 }
 fun dismiss(){
  view.animate().cancel()
  targetVisible=false
  if(attached)runCatching{wm.removeViewImmediate(view)}
  attached=false;owner.registry.currentState=Lifecycle.State.DESTROYED;view.disposeComposition()
 }
}
