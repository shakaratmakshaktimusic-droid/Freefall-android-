package com.freefall.mobile.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.freefall.mobile.access.FreefallAccessibilityService
import com.freefall.mobile.agent.AgentEngine
import com.freefall.mobile.agent.PlannerClient
import com.freefall.mobile.agent.ProviderFailure
import com.freefall.mobile.capture.ScreenCaptureService
import com.freefall.mobile.core.*
import com.freefall.mobile.data.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

data class FreefallUiState(
 val mode:AgentMode=AgentMode.DRY_RUN,val companion:CompanionState=CompanionState.IDLE,val prompt:String="",
 val answer:String?=null,val answerIsError:Boolean=false,val taskTitle:String?=null,val steps:List<TaskStep> = emptyList(),
 val history:List<HistoryItem> = emptyList(),val pendingApproval:PendingApproval?=null,val running:Boolean=false,
 val provider:ProviderKind=ProviderKind.DEMO,val model:String="gemini-2.5-flash",
 val endpoint:String="https://api.openai.com/v1/chat/completions",val apiKey:String="",
 val accessibilityEnabled:Boolean=false,val screenSharing:Boolean=false,val speakReplies:Boolean=false,
 val confirmRisky:Boolean=true
)

class FreefallViewModel(app:Application):AndroidViewModel(app) {
 val settings=SettingsStore(app)
 private val _state=MutableStateFlow(FreefallUiState(
  provider=settings.provider,model=settings.model,endpoint=settings.endpoint,apiKey=settings.apiKey,
  speakReplies=settings.speakReplies,confirmRisky=settings.confirmRisky,history=loadHistory()
 ))
 val state=_state.asStateFlow()
 private var task:Job?=null
 private var approval:CompletableDeferred<Boolean>?=null
 private val engine=AgentEngine(app,PlannerClient(settings))

 fun refreshPermissions(micGranted:Boolean){
  _state.value=_state.value.copy(accessibilityEnabled=FreefallAccessibilityService.connected.value,screenSharing=ScreenCaptureService.active.value)
 }
 fun setListening(active:Boolean){_state.value=_state.value.copy(companion=if(active)CompanionState.LISTENING else if(_state.value.companion==CompanionState.LISTENING)CompanionState.IDLE else _state.value.companion)}
 fun setPrompt(value:String){_state.value=_state.value.copy(prompt=value)}
 fun setMode(value:AgentMode){_state.value=_state.value.copy(mode=value)}
 fun setProvider(value:ProviderKind){settings.provider=value;_state.value=_state.value.copy(provider=value)}
 fun setModel(value:String){settings.model=value;_state.value=_state.value.copy(model=value)}
 fun setEndpoint(value:String){settings.endpoint=value;_state.value=_state.value.copy(endpoint=value)}
 fun setApiKey(value:String){settings.apiKey=value;_state.value=_state.value.copy(apiKey=value)}
 fun setSpeakReplies(value:Boolean){settings.speakReplies=value;_state.value=_state.value.copy(speakReplies=value)}
 fun setConfirmRisky(value:Boolean){settings.confirmRisky=value;_state.value=_state.value.copy(confirmRisky=value)}
 fun dismissAnswer(){_state.value=_state.value.copy(answer=null,answerIsError=false)}
 fun showError(message:String){_state.value=_state.value.copy(answer=message,answerIsError=true,companion=CompanionState.ERROR,running=false)}

 fun submit(text:String=_state.value.prompt){
  val clean=text.trim();if(clean.isBlank()||_state.value.running)return
  if(_state.value.mode!=AgentMode.DRY_RUN&&_state.value.mode!=AgentMode.GUIDE&&FreefallAccessibilityService.instance==null){
   showError("Freefall needs Android Accessibility to operate another app. Open Settings → Permissions and enable it. You can still use Freefall without this permission.");return
  }
  if(_state.value.provider!=ProviderKind.DEMO&&_state.value.apiKey.isBlank()&&_state.value.provider!=ProviderKind.OPENAI_COMPATIBLE){
   showError("The selected provider has no API key. Add it in Settings → Models, or choose Demo for an offline preview.");return
  }
  task?.cancel()
  _state.value=_state.value.copy(prompt="",answer=null,answerIsError=false,taskTitle=clean,steps=emptyList(),running=true,companion=CompanionState.THINKING)
  task=viewModelScope.launch {
   val outcome=engine.run(clean,_state.value.mode,
    onStep={step->_state.value=_state.value.copy(steps=_state.value.steps+step)},
    onState={s->_state.value=_state.value.copy(companion=s)},
    onSay={text->_state.value=_state.value.copy(answer=text,answerIsError=false)},
    confirm={command,reason->
     val d=CompletableDeferred<Boolean>();approval=d
     _state.value=_state.value.copy(pendingApproval=PendingApproval(command,reason),companion=CompanionState.WAITING)
     withTimeoutOrNull(30000L){d.await()}?:false
    }
   )
   val success=outcome.successful
   val item=HistoryItem(clean,outcome.summary,_state.value.mode.title,System.currentTimeMillis(),success)
   _state.value=_state.value.copy(running=false,pendingApproval=null,companion=if(success)CompanionState.DONE else if(outcome.summary.contains("failed",true)||outcome.summary.contains("unavailable",true)||outcome.summary.contains("error",true))CompanionState.ERROR else CompanionState.IDLE,answer=outcome.summary,answerIsError=!success,history=listOf(item)+_state.value.history)
   saveHistory(_state.value.history)
  }
 }
 fun approve(allow:Boolean){approval?.complete(allow);approval=null;_state.value=_state.value.copy(pendingApproval=null,companion=if(allow)CompanionState.WORKING else CompanionState.IDLE)}
 fun stop(){task?.cancel();task=null;approval?.complete(false);approval=null;_state.value=_state.value.copy(running=false,pendingApproval=null,companion=CompanionState.IDLE,answer="Stopped. Freefall released control.",answerIsError=false)}
 private fun loadHistory():List<HistoryItem> = runCatching {
  val a=JSONArray(getApplication<Application>().getSharedPreferences("freefall_history_v1",0).getString("items","[]"))
  (0 until a.length()).map{n->val o=a.getJSONObject(n);HistoryItem(o.optString("title"),o.optString("result"),o.optString("mode"),o.optLong("timestamp"),o.optBoolean("successful"))}
 }.getOrDefault(emptyList())
 private fun saveHistory(items:List<HistoryItem>){
  val a=JSONArray();items.take(40).forEach{a.put(JSONObject().put("title",it.title).put("result",it.result).put("mode",it.mode).put("timestamp",it.timestamp).put("successful",it.successful))}
  getApplication<Application>().getSharedPreferences("freefall_history_v1",0).edit().putString("items",a.toString()).apply()
 }
}
