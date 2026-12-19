package com.freefall.mobile.agent

import android.content.Context
import com.freefall.mobile.access.FreefallAccessibilityService
import com.freefall.mobile.capture.ScreenCaptureService
import com.freefall.mobile.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect

private class PlannerHandoff : CancellationException("Action dispatched; re-observe before continuing.")

class AgentEngine(private val context:Context,private val planner:PlannerClient) {
 suspend fun run(
  prompt:String,
  mode:AgentMode,
  onStep:(TaskStep)->Unit,
  onState:(CompanionState)->Unit,
  onSay:(String)->Unit,
  confirm:suspend(String,String)->Boolean,
  isStopped:()->Boolean={false}
 ):AgentOutcome {
  val steps=mutableListOf<TaskStep>()
  var summary="The request was not completed."
  var complete=false
  var failed=false
  var noProgress=0
  var verificationRequired=false
  var feedback="No actions have been taken yet."
  suspend fun add(title:String,state:String,detail:String?=null){
   val s=TaskStep(title=title,state=state,detail=detail);steps.add(s);onStep(s)
  }

  suspend fun executeLine(line:String,observation:List<ScreenElement>,onHandoff:()->Unit):Unit {
   if(isStopped())throw CancellationException("Stopped by user.")
   val command=CommandParser.parse(line)?:run {
    failed=true
    summary="The planner returned an unsupported command. No further actions were run."
    add("Unsupported planner command","failed",line.take(160))
    return
   }
   when(command){
    is AgentCommand.Say->{onSay(command.text);add(command.text.take(90),"done");return}
    is AgentCommand.Done->{complete=true;summary=command.summary.ifBlank{"Done."};return}
    else->Unit
   }
   val risk=SafetyGate.reason(command,observation)
   if(risk!=null&&mode!=AgentMode.DRY_RUN&&mode!=AgentMode.GUIDE){
    add(command.raw,"waiting",risk)
    if(!confirm(command.raw,risk)){
     failed=true
     summary="Cancelled. The action was not performed."
     add(command.raw,"failed","Approval declined or expired.")
     return
    }
   }
   if(isStopped())throw CancellationException("Stopped by user.")
   val service=FreefallAccessibilityService.instance
   val current=service?.refresh().orEmpty()
   val result=CommandExecutor(context).execute(command,mode,current)
   add(command.raw,if(result.ok)"done" else "failed",result.detail)
   if(!result.ok){
    failed=true
    summary=result.detail
    return
   }
   summary=if(mode==AgentMode.DRY_RUN)"Preview complete. Nothing was changed." else result.detail
   if(result.mutated&&mode!=AgentMode.DRY_RUN){
    verificationRequired=true
    onState(CompanionState.WORKING)
    delay(320)
    if(isStopped())throw CancellationException("Stopped by user.")
    val after=service?.refresh().orEmpty()
    val beforeSignature=signature(current,ScreenCaptureService.latestJpeg)
    val afterSignature=signature(after,ScreenCaptureService.latestJpeg)
    noProgress=if(beforeSignature==afterSignature)noProgress+1 else 0
    feedback="Action: "+command.raw+". Executor result: "+result.detail+
     ". Fresh screen controls: "+after.take(70).joinToString("; "){it.readable()}
    onHandoff()
    throw PlannerHandoff()
   }
  }

  // Fast path: common commands do not make a planner request.
  val instant=instantCommand(prompt)
  if(instant!=null){
   onState(CompanionState.WORKING)
   val before=FreefallAccessibilityService.instance?.refresh().orEmpty()
   executeLine(instant,before){}
   if(!failed){
    complete=true
    summary=if(mode==AgentMode.DRY_RUN)"Preview ready. No device action was sent." else "Done: "+prompt.trim()
   }
   onState(if(failed)CompanionState.ERROR else if(complete)CompanionState.DONE else CompanionState.IDLE)
   return AgentOutcome(complete&&!failed,summary,steps)
  }

  for(turn in 1..6){
   if(isStopped())throw CancellationException("Stopped by user.")
   onState(CompanionState.THINKING)
   val before=FreefallAccessibilityService.instance?.refresh().orEmpty()
   val checkThisTurn=verificationRequired
   verificationRequired=false
   val observation=buildString{
    appendLine("Foreground app: "+FreefallAccessibilityService.activePackage.ifBlank{"unknown"})
    appendLine("Mode: "+mode.title)
    appendLine("Visible accessibility elements:")
    if(before.isEmpty())appendLine("(No accessibility tree. Do not invent element IDs.)")
    before.take(120).forEach{appendLine(it.readable())}
    appendLine("Recent execution feedback: "+feedback)
    if(checkThisTurn)appendLine("FRESH VERIFICATION: the current observation was captured after your previous action. Confirm the requested outcome or choose the next action.")
   }
   var buffer=""
   var gotAny=false
   var handedOff=false
   try{
    planner.plan(prompt,observation,mode.title,ScreenCaptureService.latestJpeg).collect{delta->
     if(isStopped())throw CancellationException("Stopped by user.")
     gotAny=true
     buffer+=delta
     while(true){
      val newline=buffer.indexOf('\n')
      if(newline<0)break
      val line=buffer.substring(0,newline).trim()
      buffer=buffer.substring(newline+1)
      if(line.isBlank())continue
      executeLine(line,before){handedOff=true}
      if(failed||complete||handedOff)throw PlannerHandoff()
     }
    }
    if(buffer.isNotBlank()&&!failed&&!complete&&!handedOff){
     executeLine(buffer.trim(),before){handedOff=true}
    }
   }catch(handoff:PlannerHandoff){
    // A complete command was executed while the planner was still streaming.
    // Cancel remaining stale lines and get a fresh screen observation.
   }catch(cancel:CancellationException){
    throw cancel
   }catch(error:ProviderFailure){
    failed=true
    summary=error.message?:"Provider failed."
    add("Planner error","failed",summary)
    onSay(summary)
   }catch(error:Exception){
    failed=true
    summary="Planner failed: "+(error.message?:"unknown error")
    add("Planner error","failed",summary)
   }

   if(failed||complete)break
   if(handedOff){
    if(noProgress>=2){
     failed=true
     summary="Stopped safely because repeated actions did not visibly change the screen."
     add("No visible progress","failed",summary)
     break
    }
    continue
   }
   if(!gotAny){
    failed=true
    summary="The selected planner returned an empty response."
    add("No plan received","failed",summary)
    break
   }
   if(turn==6){
    failed=true
    summary="Stopped after six planning turns without verified completion."
    add("Turn limit reached","failed",summary)
   }else{
    failed=true
    summary="The planner ended without a supported done command or a new action. The task is not marked complete."
    add("Incomplete plan","failed",summary)
   }
  }
  onState(if(complete&&!failed)CompanionState.DONE else if(failed)CompanionState.ERROR else CompanionState.IDLE)
  return AgentOutcome(complete&&!failed,summary,steps)
 }

 private fun signature(elements:List<ScreenElement>,frame:String?):Int=31*elements.hashCode()+(frame?.hashCode()?:0)

 private fun instantCommand(prompt:String):String?{
  val text=prompt.trim().lowercase()
  return when{
   Regex("^(please\\s+)?scroll\\s+down(\\s+(a bit|slightly|a little))?$").matches(text)->"scroll down 2"
   Regex("^(please\\s+)?scroll\\s+up(\\s+(a bit|slightly|a little))?$").matches(text)->"scroll up 2"
   text in setOf("go back","back","press back")->"key android_back"
   text in setOf("go home","home screen","press home")->"key android_home"
   else->null
  }
 }
}

data class ExecutionResult(val ok:Boolean,val detail:String,val mutated:Boolean=false)

class CommandExecutor(private val context:Context) {
 suspend fun execute(command:AgentCommand,mode:AgentMode,elements:List<ScreenElement>):ExecutionResult {
  if(command is AgentCommand.Say)return ExecutionResult(true,command.text)
  if(command is AgentCommand.Inspect)return ExecutionResult(true,elements.take(20).joinToString("; "){it.readable()})
  if(command is AgentCommand.Done)return ExecutionResult(true,command.summary)
  if(command is AgentCommand.Wait){delay(command.millis);return ExecutionResult(true,"Waited "+command.millis+" ms.")}
  if(command is AgentCommand.Draw)return if(mode==AgentMode.GUIDE||mode==AgentMode.DRY_RUN)ExecutionResult(true,"Guide annotation: "+command.verb)else ExecutionResult(false,"Drawing is available only in Guide mode.")
  if(mode==AgentMode.GUIDE)return ExecutionResult(false,"Guide mode is read-only. No device action was performed.")
  if(mode==AgentMode.DRY_RUN)return ExecutionResult(true,"Preview only: "+command.raw)
  val service=FreefallAccessibilityService.instance?:return ExecutionResult(false,"Enable Freefall in Android Accessibility settings before operating another app.")
  val ok=when(command){
   is AgentCommand.Press->service.press(command.id)
   is AgentCommand.Focus->service.focus(command.id)
   is AgentCommand.Type->service.type(command.id,command.text)
   is AgentCommand.Click->service.tap(command.x,command.y,longPress=command.kind=="right",doubleTap=command.kind=="double")
   is AgentCommand.Swipe->service.swipe(command.x1,command.y1,command.x2,command.y2)
   is AgentCommand.Scroll->{val start=if(command.direction=="down")730 else 270;val end=if(command.direction=="down")270 else 730;service.swipe(500,start,500,end,260L*command.amount.coerceAtMost(3))}
   is AgentCommand.Key->service.global(command.name)
   is AgentCommand.Open->service.launchApp(command.target)
   else->false
  }
  return if(ok)ExecutionResult(true,"Action dispatched. Re-observing the screen.",true)else ExecutionResult(false,"Android rejected the action. The target may have moved, changed, or be protected.")
 }
}
