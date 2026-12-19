package com.freefall.mobile.core

sealed interface AgentCommand {
 val raw:String
 data class Say(override val raw:String,val text:String):AgentCommand
 data class Done(override val raw:String,val summary:String):AgentCommand
 data class Press(override val raw:String,val id:Int):AgentCommand
 data class Focus(override val raw:String,val id:Int):AgentCommand
 data class Type(override val raw:String,val id:Int?,val text:String):AgentCommand
 data class Click(override val raw:String,val x:Int,val y:Int,val kind:String):AgentCommand
 data class Swipe(override val raw:String,val x1:Int,val y1:Int,val x2:Int,val y2:Int):AgentCommand
 data class Scroll(override val raw:String,val direction:String,val amount:Int):AgentCommand
 data class Key(override val raw:String,val name:String):AgentCommand
 data class Open(override val raw:String,val target:String):AgentCommand
 data class Wait(override val raw:String,val millis:Long):AgentCommand
 data class Inspect(override val raw:String):AgentCommand
 data class Draw(override val raw:String,val verb:String,val values:List<Int>):AgentCommand
}
object CommandParser {
 private val quoted=Regex("^([a-z_]+)(?:\\s+#?(\\d+))?\\s+\"((?:\\\\.|[^\"])*)\"$",RegexOption.IGNORE_CASE)
 private val ref=Regex("^(press|focus)\\s+#(\\d+)$",RegexOption.IGNORE_CASE)
 private val coords=Regex("^(click|double|right)\\s+(\\d{1,3})\\s+(\\d{1,3})$",RegexOption.IGNORE_CASE)
 private val swipe=Regex("^(swipe|drag)\\s+(\\d{1,3})\\s+(\\d{1,3})\\s+(\\d{1,3})\\s+(\\d{1,3})$",RegexOption.IGNORE_CASE)
 private val scroll=Regex("^scroll\\s+(up|down)(?:\\s+(\\d{1,2}))?$",RegexOption.IGNORE_CASE)
 private val key=Regex("^key\\s+([a-z0-9_+.-]+)$",RegexOption.IGNORE_CASE)
 private val open=Regex("^open\\s+\"((?:\\\\.|[^\"])*)\"$",RegexOption.IGNORE_CASE)
 private val wait=Regex("^wait\\s+(\\d{1,5})$",RegexOption.IGNORE_CASE)
 fun parse(line:String):AgentCommand? {
  val raw=line.trim(); if(raw.isEmpty()||raw.length>1200)return null
  quoted.matchEntire(raw)?.let { m ->
   val verb=m.groupValues[1].lowercase(); val id=m.groupValues[2].toIntOrNull(); val text=unquote(m.groupValues[3])
   return when(verb) { "say"->AgentCommand.Say(raw,text);"done"->AgentCommand.Done(raw,text);"type"->AgentCommand.Type(raw,id,text);else->null }
  }
  ref.matchEntire(raw)?.let { val id=it.groupValues[2].toIntOrNull()?:return null; return if(it.groupValues[1].equals("press",true))AgentCommand.Press(raw,id) else AgentCommand.Focus(raw,id) }
  coords.matchEntire(raw)?.let { val x=it.groupValues[2].toInt();val y=it.groupValues[3].toInt();if(x !in 0..1000||y !in 0..1000)return null;return AgentCommand.Click(raw,x,y,it.groupValues[1].lowercase()) }
  swipe.matchEntire(raw)?.let { val p=(2..5).map{n->it.groupValues[n].toIntOrNull()?:return null};if(p.any{n->n !in 0..1000})return null;return AgentCommand.Swipe(raw,p[0],p[1],p[2],p[3]) }
  scroll.matchEntire(raw)?.let { return AgentCommand.Scroll(raw,it.groupValues[1].lowercase(),(it.groupValues[2].toIntOrNull()?:3).coerceIn(1,10)) }
  key.matchEntire(raw)?.let { return AgentCommand.Key(raw,it.groupValues[1].lowercase()) }
  open.matchEntire(raw)?.let { return AgentCommand.Open(raw,unquote(it.groupValues[1])) }
  wait.matchEntire(raw)?.let { return AgentCommand.Wait(raw,(it.groupValues[1].toLongOrNull()?:250L).coerceIn(50L,10000L)) }
  if(raw.equals("inspect",true))return AgentCommand.Inspect(raw)
  if(raw=="clear")return AgentCommand.Draw(raw,"clear",emptyList())
  Regex("^(circle|point|box|ellipse|line|arrow|highlight)\\s+(.*)$",RegexOption.IGNORE_CASE).matchEntire(raw)?.let { m -> val n=Regex("\\d{1,3}").findAll(m.groupValues[2]).map{it.value.toInt()}.toList();if(n.any{it !in 0..1000})return null;return AgentCommand.Draw(raw,m.groupValues[1].lowercase(),n) }
  return null
 }
 private fun unquote(text:String)=text.replace("\\\\\"","\"").replace("\\\\\\\\","\\")
}
