package com.freefall.mobile.agent

import android.content.Context
import com.freefall.mobile.access.FreefallAccessibilityService
import com.freefall.mobile.capture.ScreenCaptureService
import com.freefall.mobile.core.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect

class AgentEngine(private val context:Context,private val planner:PlannerClient) {
 suspend fun run(prompt:String,mode:AgentMode,onStep:(TaskStep)->Unit,onState:(CompanionState)->Unit,onSay:(String)->Unit,confirm:suspend(String,String)->Boolean):AgentOutcome {
  val steps=mutableListOf<TaskStep>();var summary="The request was not completed.";var complete=false;var failed=false;var noProgress=0;var verificationRequired=false;var feedback="No actions have been taken yet."
  suspend fun add(title:String,state:String,detail:String?=null){val s=TaskStep(title=title,state=state,detail=detail);steps.add(s);onStep(s)}
  for(turn in 1..5){
   onState(CompanionState.THINKING)
   val before=FreefallAccessibilityService.instance?.refresh().orEmpty()
   val needsCheck=verificationRequired;verificationRequired=false
   val obs=buildString{
    appendLine("Foreground app: "+FreefallAccessibilityService.activePackage.ifBlank{"unknown"})
    appendLine("Mode: "+mode.title);appendLine("Accessibility elements:")
    if(before.isEmpty())appendLine("(No accessibility tree. Use no ungrounded element IDs.)")
    before.take(100).forEach{appendLine(it.readable())}
    appendLine("Execution feedback: "+feedback)
    if(needsCheck)appendLine("FRESH VERIFICATION OBSERVATION: the screen above is captured after the previous action. Verify the expected result before saying done.")
   }
   val response=StringBuilder()
   try{planner.plan(prompt,obs,mode.title,ScreenCaptureService.latestJpeg).collect{response.append(it)}}
   catch(e:ProviderFailure){failed=true;summary=e.message?:"Provider failed.";add("Planner error","failed",summary);onSay(summary);break}
   catch(e:Exception){failed=true;summary="Planner failed: "+(e.message?:"unknown error");add("Planner error","failed",summary);break}
   val lines=response.toString().lines().map{it.trim()}.filter{it.isNotBlank()}
   if(lines.isEmpty()){failed=true;summary="The planner returned an empty response.";add("No plan received","failed",summary);break}
   var reobserve=false;var actionsThisTurn=0
   for(line in lines){
    val command=CommandParser.parse(line)
    if(command==null){failed=true;summary="The planner returned an unsupported command. No further actions were run.";add("Unsupported planner command","failed",line.take(140));break}
    when(command){
     is AgentCommand.Say->{onSay(command.text);add(command.text.take(90),"done")}
     is AgentCommand.Done->{complete=true;summary=command.summary.ifBlank{"Done."}}
     else->{
      val risk=SafetyGate.reason(command,before)
      if(risk!=null&&mode!=AgentMode.DRY_RUN&&mode!=AgentMode.GUIDE){add(command.raw,"waiting",risk);if(!confirm(command.raw,risk)){failed=true;summary="Cancelled. The action was not performed.";add(command.raw,"failed","Approval declined or expired.");break}}
      val service=FreefallAccessibilityService.instance
      val current=service?.refresh().orEmpty()
      val result=CommandExecutor(context).execute(command,mode,current)
      add(command.raw,if(result.ok)"done" else "failed",result.detail)
      if(!result.ok){failed=true;summary=result.detail;break}
      if(result.mutated&&mode!=AgentMode.DRY_RUN){actionsThisTurn++;verificationRequired=true;delay(450)
       val after=service?.refresh().orEmpty();noProgress=if(after.hashCode()==current.hashCode())noProgress+1 else 0
       feedback="Last action: "+command.raw+". Result: "+result.detail+". Fresh visible elements: "+after.take(70).joinToString("; "){it.readable()}
       reobserve=true;break
      }
      summary=if(mode==AgentMode.DRY_RUN)"Preview complete. Nothing was changed." else result.detail
     }
    }
    if(complete||failed||reobserve)break
   }
   if(complete||failed)break
   if(noProgress>=2){failed=true;summary="Stopped safely because repeated actions did not change the screen.";add("No visible progress","failed",summary);break}
   if(reobserve)continue
   if(turn==5){failed=true;summary="Stopped after five planning turns without verified completion."}
  }
  onState(if(complete&&!failed)CompanionState.DONE else if(failed)CompanionState.ERROR else CompanionState.IDLE)
  return AgentOutcome(complete&&!failed,summary,steps)
 }
}

data class ExecutionResult(val ok:Boolean,val detail:String,val mutated:Boolean=false)

class CommandExecutor(private val context:Context) {
 suspend fun execute(command:AgentCommand,mode:AgentMode,elements:List<ScreenElement>):ExecutionResult {
  if(command is AgentCommand.Say)return ExecutionResult(true,command.text)
  if(command is AgentCommand.Inspect)return ExecutionResult(true,elements.take(12).joinToString("; "){it.readable()})
  if(command is AgentCommand.Done)return ExecutionResult(true,command.summary)
  if(command is AgentCommand.Wait){delay(command.millis);return ExecutionResult(true,"Waited "+command.millis+" ms.")}
  if(command is AgentCommand.Draw)return if(mode==AgentMode.GUIDE||mode==AgentMode.DRY_RUN)ExecutionResult(true,"Guide drawing preview: "+command.verb)else ExecutionResult(false,"Drawing is available in Guide mode.")
  if(mode==AgentMode.GUIDE)return ExecutionResult(false,"Guide mode is read-only. No action was performed.")
  if(mode==AgentMode.DRY_RUN)return ExecutionResult(true,"Preview only: "+command.raw)
  val svc=FreefallAccessibilityService.instance?:return ExecutionResult(false,"Enable Freefall in Android Accessibility settings before operating another app.")
  val ok=when(command){
   is AgentCommand.Press->svc.press(command.id)
   is AgentCommand.Focus->svc.focus(command.id)
   is AgentCommand.Type->svc.type(command.id,command.text)
   is AgentCommand.Click->svc.tap(command.x,command.y,longPress=command.kind=="right",doubleTap=command.kind=="double")
   is AgentCommand.Swipe->svc.swipe(command.x1,command.y1,command.x2,command.y2)
   is AgentCommand.Scroll->{val a=if(command.direction=="down")730 else 270;val b=if(command.direction=="down")270 else 730;svc.swipe(500,a,500,b,260L*command.amount.coerceAtMost(3))}
   is AgentCommand.Key->svc.global(command.name)
   is AgentCommand.Open->svc.launchApp(command.target)
   else->false
  }
  return if(ok)ExecutionResult(true,"Android accepted the action. Re-observing the screen.",true)else ExecutionResult(false,"Android could not perform that action. The target may have moved or be protected.")
 }
}
