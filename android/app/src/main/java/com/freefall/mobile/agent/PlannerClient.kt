package com.freefall.mobile.agent

import com.freefall.mobile.core.ProviderKind
import com.freefall.mobile.data.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

class ProviderFailure(message:String,val retryable:Boolean=false):Exception(message)
class PlannerClient(private val settings:SettingsStore) {
 private val client=OkHttpClient.Builder().connectTimeout(20,TimeUnit.SECONDS).readTimeout(90,TimeUnit.SECONDS).callTimeout(110,TimeUnit.SECONDS).build()
 fun plan(prompt:String,observation:String,mode:String,image:String?=null):Flow<String> = flow {
  val emitText:suspend(String)->Unit={emit(it)}
  when(settings.provider){
   ProviderKind.DEMO->emit(demo(prompt))
   ProviderKind.GEMINI->streamGemini(prompt,observation,mode,image,emitText)
   ProviderKind.ANTHROPIC->streamAnthropic(prompt,observation,mode,image,emitText)
   ProviderKind.OPENAI_COMPATIBLE->streamOpenAi(prompt,observation,mode,image,emitText)
  }
 }.flowOn(Dispatchers.IO)
 private fun demo(prompt:String):String {
  val p=prompt.lowercase()
  return when {
   "scroll down" in p->"scroll down 3\nsay \"Demo plan: scroll down three steps.\"\ndone \"Demo preview ready.\""
   "scroll up" in p->"scroll up 3\nsay \"Demo plan: scroll up three steps.\"\ndone \"Demo preview ready.\""
   "go back" in p||p=="back"->"key android_back\nsay \"Demo plan: go back.\"\ndone \"Demo preview ready.\""
   else->"say \"Demo is an offline scripted preview. Connect Gemini, Anthropic or an OpenAI-compatible model for open-ended tasks.\"\ndone \"Demo response.\""
  }
 }
 private fun system(mode:String)="""You are Freefall, a careful Android screen agent. Output only one command per line, no markdown.
Mode: $mode.
Commands: press #N; focus #N; type #N \"text\"; click X Y; double X Y; right X Y; swipe X1 Y1 X2 Y2; scroll up|down [1-10]; key android_back|android_home|android_recents; open \"app\"; wait MS; inspect; say \"reply\"; done \"verified result\".
Guide is read-only: only say, inspect and drawing commands. IDs refer to the current accessibility list; coordinates are normalized 0..1000.
Emit no more than five action lines. After any device action, stop and wait for a fresh observation before continuing. Only emit done when the requested result is visible on that fresh observation.
Never send, publish, delete, pay or enter credentials without a user confirmation from Freefall.
""".trimIndent()
 private fun context(prompt:String,obs:String)="Current screen observation:\n$obs\n\nUser request:\n$prompt"
 private suspend fun streamGemini(prompt:String,obs:String,mode:String,image:String?,emitText:suspend(String)->Unit){
  val key=settings.apiKey;if(key.isBlank())throw ProviderFailure("Gemini API key is missing. Add it in Settings → Models.")
  val model=settings.model.ifBlank{"gemini-2.5-flash"}
  val parts=JSONArray().put(JSONObject().put("text",context(prompt,obs)))
  if(!image.isNullOrBlank())parts.put(JSONObject().put("inlineData",JSONObject().put("mimeType","image/jpeg").put("data",image)))
  val body=JSONObject().put("systemInstruction",JSONObject().put("parts",JSONArray().put(JSONObject().put("text",system(mode)))))
   .put("contents",JSONArray().put(JSONObject().put("role","user").put("parts",parts)))
   .put("generationConfig",JSONObject().put("temperature",0.2).put("maxOutputTokens",1200))
  val req=Request.Builder().url("https://generativelanguage.googleapis.com/v1beta/models/"+model+":streamGenerateContent?alt=sse&key="+key)
   .post(body.toString().toRequestBody("application/json".toMediaType())).build()
  streamSse(req,::geminiText,emitText,"Gemini")
 }
 private suspend fun streamAnthropic(prompt:String,obs:String,mode:String,image:String?,emitText:suspend(String)->Unit){
  val key=settings.apiKey;if(key.isBlank())throw ProviderFailure("Anthropic API key is missing. Add it in Settings → Models.")
  val content=JSONArray().put(JSONObject().put("type","text").put("text",context(prompt,obs)))
  if(!image.isNullOrBlank())content.put(JSONObject().put("type","image").put("source",JSONObject().put("type","base64").put("media_type","image/jpeg").put("data",image)))
  val body=JSONObject().put("model",settings.model.ifBlank{"claude-3-5-haiku-latest"}).put("max_tokens",1200).put("stream",true).put("system",system(mode))
   .put("messages",JSONArray().put(JSONObject().put("role","user").put("content",content)))
  val req=Request.Builder().url("https://api.anthropic.com/v1/messages").addHeader("x-api-key",key).addHeader("anthropic-version","2023-06-01").addHeader("content-type","application/json")
   .post(body.toString().toRequestBody("application/json".toMediaType())).build()
  streamSse(req,::anthropicText,emitText,"Anthropic")
 }
 private suspend fun streamOpenAi(prompt:String,obs:String,mode:String,image:String?,emitText:suspend(String)->Unit){
  val endpoint=settings.endpoint.trim()
  if(!endpoint.startsWith("https://")&&!endpoint.startsWith("http://localhost")&&!endpoint.startsWith("http://127.0.0.1")&&!endpoint.startsWith("http://10.0.2.2"))throw ProviderFailure("Use HTTPS for hosted endpoints or localhost for a local model.")
  val messages=JSONArray().put(JSONObject().put("role","system").put("content",system(mode)))
  val content:Any=if(image.isNullOrBlank())context(prompt,obs) else JSONArray()
   .put(JSONObject().put("type","text").put("text",context(prompt,obs)))
   .put(JSONObject().put("type","image_url").put("image_url",JSONObject().put("url","data:image/jpeg;base64,"+image)))
  messages.put(JSONObject().put("role","user").put("content",content))
  val body=JSONObject().put("model",settings.model.ifBlank{"gpt-4o-mini"}).put("messages",messages).put("temperature",0.2).put("max_tokens",1200).put("stream",true)
  val builder=Request.Builder().url(endpoint).post(body.toString().toRequestBody("application/json".toMediaType()))
  if(settings.apiKey.isNotBlank())builder.addHeader("Authorization","Bearer "+settings.apiKey)
  streamSse(builder.build(),::openAiText,emitText,"OpenAI-compatible provider")
 }
 private suspend fun streamSse(req:Request,extract:(JSONObject)->String?,emitText:suspend(String)->Unit,name:String){
  try{
   client.newCall(req).execute().use{response->
    if(!response.isSuccessful){
     val raw=response.body?.string().orEmpty().take(500)
     val detail=runCatching{JSONObject(raw).optJSONObject("error")?.optString("message")?:JSONObject(raw).optString("message")}.getOrNull()
     val message=when(response.code){
      401,403->name+" rejected the API key or access permission. Check Settings → Models."
      429->name+" rate limit or quota reached. Wait, check quota/billing, or change provider."
      in 500..599->name+" is temporarily unavailable (HTTP "+response.code+"). Retry later or switch provider."
      else->name+" request failed (HTTP "+response.code+"). "+(detail?:raw)
     }
     throw ProviderFailure(message,response.code==429||response.code>=500)
    }
    val reader=response.body?.byteStream()?.bufferedReader()?:throw ProviderFailure(name+" returned an empty response.")
    try{while(true){val line=reader.readLine()?:break;if(!line.startsWith("data:"))continue;val payload=line.removePrefix("data:").trim();if(payload.isEmpty()||payload=="[DONE]")continue
     val text=runCatching{extract(JSONObject(payload))}.getOrNull();if(!text.isNullOrEmpty())emitText(text)
    }}finally{reader.close()}
   }
  }catch(e:ProviderFailure){throw e}catch(e:SocketTimeoutException){throw ProviderFailure(name+" timed out. Check connection and retry.",true)}catch(e:Exception){throw ProviderFailure(name+" connection failed: "+(e.message?:"network error"),true)}
 }
 private fun geminiText(j:JSONObject):String?=j.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.let{a->(0 until a.length()).mapNotNull{a.optJSONObject(it)?.optString("text")?.takeIf{t->t.isNotBlank()}}.joinToString("")}
 private fun anthropicText(j:JSONObject):String?=if(j.optString("type")=="content_block_delta")j.optJSONObject("delta")?.optString("text")else null
 private fun openAiText(j:JSONObject):String?=j.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")?.optString("content")
}
