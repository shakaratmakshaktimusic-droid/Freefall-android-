package com.freefall.mobile.core

object SafetyGate {
 private val risks=listOf(
  Regex("\\b(send|submit|publish|post)\\b",RegexOption.IGNORE_CASE),
  Regex("\\b(delete|remove|erase|discard)\\b",RegexOption.IGNORE_CASE),
  Regex("\\b(pay|purchase|buy|transfer|checkout)\\b",RegexOption.IGNORE_CASE),
  Regex("\\b(password|passcode|one.time.code|2fa|security code|cvv)\\b",RegexOption.IGNORE_CASE)
 )
 fun reason(command:AgentCommand,elements:List<ScreenElement>):String? {
  val target=when(command){is AgentCommand.Type->elements.firstOrNull{it.id==command.id};is AgentCommand.Press->elements.firstOrNull{it.id==command.id};else->null}
  if(target?.secure==true||target?.role=="password")return "This field may contain a password or other credential."
  val context=command.raw+" "+(target?.label.orEmpty())
  if(risks.any{it.containsMatchIn(context)})return "This action may send, publish, delete, pay, or enter sensitive information. Confirm before it continues."
  return null
 }
}
