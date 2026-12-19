package com.freefall.mobile.agent

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class LiveToolCall(val id:String,val name:String,val arguments:JSONObject)

interface GeminiLiveListener {
 fun onText(text:String)
 fun onInputTranscript(text:String)
 fun onOutputAudio(pcm:ByteArray)
 fun onToolCall(call:LiveToolCall)
 fun onInterrupted()
 fun onConnected()
 fun onFailure(message:String)
}

class GeminiLiveSession(
 private val apiKey:String,
 private val model:String,
 private val systemInstruction:String,
 private val listener:GeminiLiveListener
) {
 private val http=OkHttpClient.Builder()
  .connectTimeout(20,TimeUnit.SECONDS)
  .readTimeout(0,TimeUnit.MILLISECONDS)
  .pingInterval(20,TimeUnit.SECONDS)
  .build()
 private var socket:WebSocket?=null
 private val ready=CompletableDeferred<Unit>()
 @Volatile private var isReady=false

 suspend fun connect(){
  if(apiKey.isBlank())throw IllegalStateException("Gemini API key is missing. Add it in Settings → Models.")
  val url="wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key="+apiKey
  val request=Request.Builder().url(url).build()
  socket=http.newWebSocket(request,object:WebSocketListener(){
   override fun onOpen(webSocket:WebSocket,response:Response){
    webSocket.send(setup().toString())
   }
   override fun onMessage(webSocket:WebSocket,text:String){handleMessage(text)}
   override fun onMessage(webSocket:WebSocket,bytes:ByteString){ }
   override fun onClosing(webSocket:WebSocket,code:Int,reason:String){webSocket.close(code,reason)}
   override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){
    if(!ready.isCompleted)ready.completeExceptionally(t)
    listener.onFailure(response?.let{"Gemini Live connection failed (HTTP "+it.code+")."}?:("Gemini Live connection failed: "+(t.message?:"network error")))
   }
  })
  withTimeout(25000L){ready.await()}
 }

 private fun setup():JSONObject {
  val tools=JSONObject().put("functionDeclarations",JSONArray().apply {
   put(function("observe_screen","Inspect current visible controls and screen labels.",emptyArray()))
   put(function("tap","Tap a screen position in normalized coordinates 0..1000.",arrayOf("x" to "INTEGER","y" to "INTEGER")))
   put(function("swipe","Swipe from one normalized screen position to another.",arrayOf("x1" to "INTEGER","y1" to "INTEGER","x2" to "INTEGER","y2" to "INTEGER")))
   put(function("type_text","Type text into the currently focused, non-password field.",arrayOf("text" to "STRING")))
   put(function("press_element","Activate a visible accessibility element using its current numeric id.",arrayOf("id" to "INTEGER")))
   put(function("focus_element","Focus a visible editable element using its current numeric id.",arrayOf("id" to "INTEGER")))
   put(function("scroll_screen","Scroll the visible screen.",arrayOf("direction" to "STRING","amount" to "INTEGER")))
   put(function("open_app","Open an installed Android app by its visible app name.",arrayOf("name" to "STRING")))
   put(function("draw_annotation","Draw a visual annotation in Guide mode.",arrayOf("kind" to "STRING","x" to "INTEGER","y" to "INTEGER","label" to "STRING")))
   put(function("clear_annotations","Clear all Freefall annotations.",emptyArray()))
   put(function("finish_task","Finish the current task with a short summary only after checking the result.",arrayOf("summary" to "STRING")))
  })
  return JSONObject().put("setup",JSONObject()
   .put("model",if(model.startsWith("models/"))model else "models/"+model)
   .put("generationConfig",JSONObject().put("responseModalities",JSONArray().put("AUDIO")))
   .put("systemInstruction",JSONObject().put("parts",JSONArray().put(JSONObject().put("text",systemInstruction))))
   .put("tools",JSONArray().put(tools))
   .put("inputAudioTranscription",JSONObject())
   .put("outputAudioTranscription",JSONObject())
  )
 }

 private fun function(name:String,description:String,fields:Array<Pair<String,String>>):JSONObject {
  val properties=JSONObject()
  fields.forEach{(field,type)->
   properties.put(field,JSONObject().put("type",type).put("description",fieldDescription(field)))
  }
  val parameters=JSONObject().put("type","OBJECT").put("properties",properties)
  if(fields.isNotEmpty())parameters.put("required",JSONArray(fields.map{it.first}))
  return JSONObject().put("name",name).put("description",description).put("parameters",parameters)
 }

 private fun fieldDescription(name:String)=when(name){
  "x","y","x1","y1","x2","y2"->"Normalized screen coordinate from 0 to 1000."
  "id"->"Numeric id from the latest observe_screen result."
  "direction"->"Either up or down."
  "amount"->"Number of scroll gestures from 1 to 3."
  "text"->"Exact text to type; never include passwords or credentials."
  "name"->"App's visible launcher name."
  "kind"->"circle, point, box or label."
  "summary"->"Concise description of the confirmed result."
  "label"->"Short annotation label."
  else->name
 }

 private fun handleMessage(raw:String){
  runCatching{
   val root=JSONObject(raw)
   if(root.has("setupComplete")){
    isReady=true
    ready.complete(Unit)
    listener.onConnected()
    return
   }
   if(root.has("serverContent")){
    val body=root.getJSONObject("serverContent")
    if(body.optBoolean("interrupted"))listener.onInterrupted()
    body.optJSONObject("inputTranscription")?.optString("text")?.takeIf{it.isNotBlank()}?.let(listener::onInputTranscript)
    body.optJSONObject("outputTranscription")?.optString("text")?.takeIf{it.isNotBlank()}?.let(listener::onText)
    body.optJSONObject("modelTurn")?.optJSONArray("parts")?.let{parts->
     for(i in 0 until parts.length()){
      val part=parts.optJSONObject(i)?:continue
      part.optString("text").takeIf{it.isNotBlank()}?.let(listener::onText)
      part.optJSONObject("inlineData")?.optString("data")?.takeIf{it.isNotBlank()}?.let{data->
       val bytes=android.util.Base64.decode(data,android.util.Base64.DEFAULT)
       listener.onOutputAudio(bytes)
      }
     }
    }
   }
   if(root.has("toolCall")){
    val calls=root.getJSONObject("toolCall").optJSONArray("functionCalls")?:return
    for(i in 0 until calls.length()){
     val call=calls.optJSONObject(i)?:continue
     listener.onToolCall(LiveToolCall(call.optString("id"),call.optString("name"),call.optJSONObject("args")?:JSONObject()))
    }
   }
  }.onFailure{listener.onFailure("Could not read Gemini Live response: "+(it.message?:"invalid server message"))}
 }

 fun sendText(text:String):Boolean=send(JSONObject().put("realtimeInput",JSONObject().put("text",text)))
 fun sendAudio(pcm16k:ByteArray):Boolean=send(JSONObject().put("realtimeInput",JSONObject().put("audio",JSONObject().put("mimeType","audio/pcm;rate=16000").put("data",android.util.Base64.encodeToString(pcm16k,android.util.Base64.NO_WRAP)))))
 fun sendVideo(jpeg:ByteArray):Boolean=send(JSONObject().put("realtimeInput",JSONObject().put("video",JSONObject().put("mimeType","image/jpeg").put("data",android.util.Base64.encodeToString(jpeg,android.util.Base64.NO_WRAP)))))
 fun sendToolResponse(id:String,name:String,response:JSONObject):Boolean {
  val function=JSONObject().put("id",id).put("name",name).put("response",response)
  return send(JSONObject().put("toolResponse",JSONObject().put("functionResponses",JSONArray().put(function))))
 }
 private fun send(json:JSONObject):Boolean=if(isReady)socket?.send(json.toString())==true else false
 fun close(){
  isReady=false
  socket?.close(1000,"User ended the Freefall session")
  socket=null
  http.dispatcher.executorService.shutdown()
 }
}
