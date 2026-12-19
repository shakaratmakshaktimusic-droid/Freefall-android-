package com.freefall.mobile.core

enum class AgentMode(val title:String,val description:String) {
 DRY_RUN("Dry-run","Plans and previews steps. Nothing is tapped or typed."),
 BACKGROUND("Background","Uses accessibility in the visible target app. Android cannot operate hidden app windows like macOS."),
 DRIVE("Drive","Controls the visible app. Touch the screen or press Stop to take over."),
 GUIDE("Guide","Explains, points and draws. It never clicks or types.")
}
enum class ProviderKind(val title:String) { DEMO("Demo (offline)"), GEMINI("Google Gemini"), ANTHROPIC("Anthropic"), OPENAI_COMPATIBLE("OpenAI-compatible / local") }
enum class CompanionState { IDLE, LISTENING, THINKING, WORKING, WAITING, PAUSED, ERROR, DONE }
data class ScreenElement(val id:Int,val role:String,val label:String,val value:String?,val bounds:List<Int>,val enabled:Boolean,val secure:Boolean) {
 val centerX:Int get()=bounds.getOrNull(0)?.plus((bounds.getOrNull(2)?:0)/2)?:500
 val centerY:Int get()=bounds.getOrNull(1)?.plus((bounds.getOrNull(3)?:0)/2)?:500
 fun readable()=buildString { append("#").append(id).append(" ").append(role).append(" \"").append(label.take(60)).append("\""); if(!secure&&!value.isNullOrBlank()&&value!=label)append(" value=\"").append(value.take(60)).append("\""); if(!enabled)append(" (disabled)"); append(" @").append(centerX).append(",").append(centerY) }
}
data class TaskStep(val id:Long=System.nanoTime(),val title:String,val state:String="todo",val detail:String?=null)
data class HistoryItem(val title:String,val result:String,val mode:String,val timestamp:Long,val successful:Boolean)
data class PendingApproval(val command:String,val reason:String)
data class AgentOutcome(val successful:Boolean,val summary:String,val steps:List<TaskStep>)
