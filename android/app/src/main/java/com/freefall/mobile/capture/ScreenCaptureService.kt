package com.freefall.mobile.capture

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Base64
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicReference

class ScreenCaptureService:Service() {
 companion object {
  const val EXTRA_CODE="projection_code"
  const val EXTRA_DATA="projection_data"
  private const val CHANNEL="freefall_screen_share"
  private const val NOTIFICATION=4207
  private val _active=MutableStateFlow(false)
  val active=_active.asStateFlow()
  private val latest=AtomicReference<ByteArray?>(null)
  private val _latestFrame=MutableStateFlow<ByteArray?>(null)
  val latestFrame=_latestFrame.asStateFlow()
  val latestJpeg:String? get()=latest.get()?.let{Base64.encodeToString(it,Base64.NO_WRAP)}
  fun start(context:Context,code:Int,data:Intent){
   context.startForegroundService(Intent(context,ScreenCaptureService::class.java).putExtra(EXTRA_CODE,code).putExtra(EXTRA_DATA,data))
  }
 }

 private var projection:MediaProjection?=null
 private var reader:ImageReader?=null
 private var display:VirtualDisplay?=null
 private var worker:HandlerThread?=null
 private var workerHandler:Handler?=null
 private val projectionCallback=object:MediaProjection.Callback(){
  override fun onStop(){stopCapture();stopSelf()}
 }

 override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int {
  if(_active.value){stopSelf(startId);return START_NOT_STICKY}
  val code=intent?.getIntExtra(EXTRA_CODE,0)?:0
  val data=if(Build.VERSION.SDK_INT>=33)intent?.getParcelableExtra(EXTRA_DATA,Intent::class.java)
   else @Suppress("DEPRECATION") (intent?.getParcelableExtra(EXTRA_DATA) as? Intent)
  if(code==0||data==null){stopSelf();return START_NOT_STICKY}
  makeChannel()
  val notification=NotificationCompat.Builder(this,CHANNEL)
   .setSmallIcon(android.R.drawable.ic_menu_camera)
   .setContentTitle("Freefall screen sharing")
   .setContentText("Your screen is being shared with the selected Live provider.")
   .setOngoing(true).build()
  if(Build.VERSION.SDK_INT>=29)startForeground(NOTIFICATION,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
  else startForeground(NOTIFICATION,notification)

  runCatching {
   val manager=getSystemService(MediaProjectionManager::class.java)
   val activeProjection=manager.getMediaProjection(code,data)
   projection=activeProjection
   activeProjection.registerCallback(projectionCallback,Handler(mainLooper))
   worker=HandlerThread("FreefallScreenCapture").also{it.start()}
   workerHandler=Handler(worker!!.looper)
   val metrics=resources.displayMetrics
   reader=ImageReader.newInstance(metrics.widthPixels,metrics.heightPixels,PixelFormat.RGBA_8888,3)
   reader?.setOnImageAvailableListener({source->
    val image=source.acquireLatestImage()?:return@setOnImageAvailableListener
    try{
     val plane=image.planes[0]
     val pixelStride=plane.pixelStride
     val rowPadding=plane.rowStride-pixelStride*image.width
     val raw=Bitmap.createBitmap(image.width+rowPadding/pixelStride,image.height,Bitmap.Config.ARGB_8888)
     raw.copyPixelsFromBuffer(plane.buffer)
     val crop=Bitmap.createBitmap(raw,0,0,image.width,image.height)
     raw.recycle()
     val scaled=if(crop.width>1280){
      val targetHeight=(crop.height*1280f/crop.width).toInt().coerceAtLeast(1)
      Bitmap.createScaledBitmap(crop,1280,targetHeight,true).also{crop.recycle()}
     }else crop
     val output=ByteArrayOutputStream()
     scaled.compress(Bitmap.CompressFormat.JPEG,70,output)
     scaled.recycle()
     val bytes=output.toByteArray()
     latest.set(bytes)
     _latestFrame.value=bytes
    }finally{image.close()}
   },workerHandler)
   display=activeProjection.createVirtualDisplay(
    "FreefallScreen",metrics.widthPixels,metrics.heightPixels,metrics.densityDpi,
    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,reader?.surface,null,workerHandler
   )
   check(display!=null){"Android did not create the screen capture display."}
   _active.value=true
  }.onFailure{
   stopCapture()
   stopSelf()
  }
  return START_NOT_STICKY
 }

 private fun makeChannel(){
  if(Build.VERSION.SDK_INT>=26){
   getSystemService(NotificationManager::class.java).createNotificationChannel(
    NotificationChannel(CHANNEL,"Freefall screen sharing",NotificationManager.IMPORTANCE_LOW)
   )
  }
 }

 private fun stopCapture(){
  _active.value=false
  display?.release();display=null
  reader?.setOnImageAvailableListener(null,null);reader?.close();reader=null
  projection?.unregisterCallback(projectionCallback)
  projection?.stop();projection=null
  latest.set(null);_latestFrame.value=null
  worker?.quitSafely();worker=null;workerHandler=null
 }

 override fun onDestroy(){
  stopCapture()
  stopForeground(STOP_FOREGROUND_REMOVE)
  super.onDestroy()
 }
 override fun onBind(intent:Intent?):IBinder?=null
}
