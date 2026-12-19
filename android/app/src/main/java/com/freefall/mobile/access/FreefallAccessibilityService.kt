package com.freefall.mobile.access

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.freefall.mobile.core.ScreenElement
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

class FreefallAccessibilityService:AccessibilityService() {
 companion object {
  @Volatile var instance:FreefallAccessibilityService?=null
   private set
  private val _connected=MutableStateFlow(false)
  val connected=_connected.asStateFlow()
  @Volatile var activePackage:String=""
 }
 @Volatile private var lastElements:List<ScreenElement> = emptyList()
 override fun onServiceConnected(){super.onServiceConnected();instance=this;_connected.value=true;refresh()}
 override fun onAccessibilityEvent(event:AccessibilityEvent?){activePackage=event?.packageName?.toString().orEmpty().ifBlank{activePackage};refresh()}
 override fun onInterrupt(){}
 override fun onDestroy(){if(instance===this)instance=null;_connected.value=false;super.onDestroy()}
 fun refresh():List<ScreenElement>{
  val root=rootInActiveWindow?:run{lastElements=emptyList();return emptyList()}
  val out=mutableListOf<ScreenElement>();var next=1
  fun walk(node:AccessibilityNodeInfo,depth:Int){
   if(depth>32||out.size>=160)return
   val rect=Rect();node.getBoundsInScreen(rect);val secure=node.isPassword
   val label=if(secure)"Password field" else listOfNotNull(node.contentDescription?.toString(),node.text?.toString(),node.hintText?.toString()).firstOrNull{it.isNotBlank()}?.take(100).orEmpty()
   if(!rect.isEmpty&&(node.isClickable||node.isEditable||node.isCheckable||node.isScrollable||label.isNotBlank())){
    val dm=resources.displayMetrics
    val x=(rect.left*1000/dm.widthPixels.coerceAtLeast(1)).coerceIn(0,1000)
    val y=(rect.top*1000/dm.heightPixels.coerceAtLeast(1)).coerceIn(0,1000)
    val w=(rect.width()*1000/dm.widthPixels.coerceAtLeast(1)).coerceIn(1,1000)
    val h=(rect.height()*1000/dm.heightPixels.coerceAtLeast(1)).coerceIn(1,1000)
    out.add(ScreenElement(next++,when{secure->"password";node.isEditable->"input";node.isCheckable->"toggle";node.isClickable->"button";node.isScrollable->"scroll";else->"text"},label.ifBlank{node.className?.toString()?.substringAfterLast('.')?:"control"},if(secure)null else node.text?.toString()?.take(100),listOf(x,y,w,h),node.isEnabled,secure))
   }
   for(i in 0 until node.childCount){val child=node.getChild(i)?:continue;walk(child,depth+1);child.recycle()}
  }
  walk(root,0);root.recycle();lastElements=out;return out
 }
 private fun resolve(id:Int):AccessibilityNodeInfo? {
  val expected=lastElements.firstOrNull{it.id==id}?:return null
  val root=rootInActiveWindow?:return null
  var found:AccessibilityNodeInfo?=null
  fun walk(node:AccessibilityNodeInfo,depth:Int){
   if(found!=null||depth>32)return
   val r=Rect();node.getBoundsInScreen(r);val dm=resources.displayMetrics
   val b=listOf(r.left*1000/dm.widthPixels.coerceAtLeast(1),r.top*1000/dm.heightPixels.coerceAtLeast(1),r.width()*1000/dm.widthPixels.coerceAtLeast(1),r.height()*1000/dm.heightPixels.coerceAtLeast(1))
   val close=expected.bounds.size==4&&abs(b[0]-expected.bounds[0])<40&&abs(b[1]-expected.bounds[1])<40&&abs(b[2]-expected.bounds[2])<50&&abs(b[3]-expected.bounds[3])<50
   val label=if(node.isPassword)"Password field" else listOfNotNull(node.contentDescription?.toString(),node.text?.toString(),node.hintText?.toString()).firstOrNull{it.isNotBlank()}?.take(100).orEmpty()
   if(close&&label==expected.label&&node.isEnabled){found=AccessibilityNodeInfo.obtain(node);return}
   for(i in 0 until node.childCount){val child=node.getChild(i)?:continue;walk(child,depth+1);child.recycle()}
  }
  walk(root,0);root.recycle();return found
 }
 fun press(id:Int):Boolean{val n=resolve(id)?:return false;val ok=n.performAction(AccessibilityNodeInfo.ACTION_CLICK);n.recycle();return ok}
 fun focus(id:Int):Boolean{val n=resolve(id)?:return false;val ok=n.performAction(AccessibilityNodeInfo.ACTION_FOCUS);n.recycle();return ok}
 fun type(id:Int?,text:String):Boolean{
  val n=if(id!=null)resolve(id) else rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
  n?:return false
  if(n.isPassword){n.recycle();return false}
  val args=Bundle().apply{putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text)}
  val ok=n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args);n.recycle();return ok
 }
 fun tap(x:Int,y:Int,longPress:Boolean=false,doubleTap:Boolean=false):Boolean{
  val dm=resources.displayMetrics;val px=x.coerceIn(0,1000)*dm.widthPixels/1000f;val py=y.coerceIn(0,1000)*dm.heightPixels/1000f
  val path=Path().apply{moveTo(px,py)};val builder=GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path,0,if(longPress)650 else 65))
  if(doubleTap)builder.addStroke(GestureDescription.StrokeDescription(path,130,65))
  return dispatchGesture(builder.build(),null,null)
 }
 fun swipe(x1:Int,y1:Int,x2:Int,y2:Int,duration:Long=280):Boolean{
  val dm=resources.displayMetrics;val p=Path().apply{moveTo(x1.coerceIn(0,1000)*dm.widthPixels/1000f,y1.coerceIn(0,1000)*dm.heightPixels/1000f);lineTo(x2.coerceIn(0,1000)*dm.widthPixels/1000f,y2.coerceIn(0,1000)*dm.heightPixels/1000f)}
  return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p,0,duration.coerceIn(60,1800))).build(),null,null)
 }
 fun global(name:String)=when(name.removePrefix("android_")){"back"->performGlobalAction(GLOBAL_ACTION_BACK);"home"->performGlobalAction(GLOBAL_ACTION_HOME);"recents"->performGlobalAction(GLOBAL_ACTION_RECENTS);"notifications"->performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);else->false}
 fun launchApp(query:String):Boolean{
  val pm=packageManager
  val intent=pm.getLaunchIntentForPackage(query.trim())?:pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER),0).firstOrNull{it.loadLabel(pm).toString().equals(query.trim(),true)}?.let{pm.getLaunchIntentForPackage(it.activityInfo.packageName)}?:return false
  intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(intent);return true
 }
}
