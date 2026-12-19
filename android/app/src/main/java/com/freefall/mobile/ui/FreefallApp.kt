package com.freefall.mobile.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.freefall.mobile.core.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Night=Color(0xFF131419)
private val Panel=Color(0xFF1C1F27)
private val Panel2=Color(0xFF252832)
private val Ink=Color(0xFFF4F3F2)
private val Muted=Color(0xFF9DA2AD)
private val Orange=Color(0xFFFF7048)
private val Green=Color(0xFF54C69A)
private val Amber=Color(0xFFF1BD54)
private val Red=Color(0xFFE35B72)
private enum class Page { HOME,HISTORY,SETTINGS }

@Composable
fun FreefallApp(
 vm:FreefallViewModel,
 onRequestTalk:()->Unit,
 onStopTalk:()->Unit,
 onRequestScreenShare:()->Unit,
 onOpenAccessibility:()->Unit,
 onMicGranted:()->Unit,
 onMicRevoked:()->Unit
){
 val state by vm.state.collectAsState()
 var page by remember{mutableStateOf(Page.HOME)}
 val context=LocalContext.current
 Surface(color=Night,modifier=Modifier.fillMaxSize()){
  Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)){
   when(page){
    Page.HOME->{
     Header({page=Page.SETTINGS},statusLabel(state))
     Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal=18.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
      Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
       DropCompanion(state.companion,size=82)
       Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
        Text(companionTitle(state.companion),color=Ink,fontSize=19.sp,fontWeight=FontWeight.SemiBold)
        Text(companionDetail(state.companion),color=Muted,fontSize=13.sp,lineHeight=18.sp)
       }
      }
      Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
       Text("What can I help with?",color=Ink,fontSize=25.sp,fontWeight=FontWeight.SemiBold)
       Text("Describe a task in your own words.",color=Muted,fontSize=14.sp)
       Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).padding(7.dp),verticalAlignment=Alignment.CenterVertically){
        IconButton(onClick=onRequestTalk){Icon(Icons.Filled.Mic,contentDescription="Talk",tint=Orange)}
        OutlinedTextField(value=state.prompt,onValueChange=vm::setPrompt,placeholder={Text("Ask Freefall to do something…",color=Muted)},modifier=Modifier.weight(1f),minLines=1,maxLines=4,
         colors=OutlinedTextFieldDefaults.colors(focusedTextColor=Ink,unfocusedTextColor=Ink,focusedBorderColor=Color.Transparent,unfocusedBorderColor=Color.Transparent,cursorColor=Orange,focusedContainerColor=Color.Transparent,unfocusedContainerColor=Color.Transparent))
        FilledIconButton(onClick={vm.submit()},enabled=state.prompt.isNotBlank()&&!state.running,colors=IconButtonDefaults.filledIconButtonColors(containerColor=Orange,contentColor=Color.White)){Icon(Icons.Filled.Send,contentDescription="Send request")}
       }
       Text(if(state.provider==ProviderKind.DEMO)"Demo works offline. Connect a planner in Settings for open-ended tasks." else "Tap the microphone to speak. Permission is requested only when you use it.",color=Muted,fontSize=11.sp)
      }
      Column(verticalArrangement=Arrangement.spacedBy(9.dp)){
       Row(verticalAlignment=Alignment.CenterVertically){Text("Mode",color=Ink,fontSize=17.sp,fontWeight=FontWeight.SemiBold);Spacer(Modifier.weight(1f));Text(state.mode.title,color=Muted,fontSize=12.sp)}
       ModeSelector(state.mode,vm::setMode)
       Text(state.mode.description,color=Muted,fontSize=12.sp,lineHeight=17.sp)
      }
      if(state.mode!=AgentMode.DRY_RUN&&state.mode!=AgentMode.GUIDE&&!state.accessibilityEnabled){
       NoticeCard("Accessibility is not enabled","Freefall can still plan and explain tasks. To operate another app, enable Freefall in Android Accessibility settings.","Open settings",onOpenAccessibility,Amber)
      }
      if(state.answer!=null){
       ContentCard{
        Row(verticalAlignment=Alignment.CenterVertically){Text(if(state.answerIsError)"What happened" else "Answer",color=Ink,fontWeight=FontWeight.SemiBold);Spacer(Modifier.weight(1f));TextButton(onClick=vm::dismissAnswer){Text("Dismiss",color=Muted)}}
        Text(state.answer.orEmpty(),color=Ink,fontSize=14.sp,lineHeight=20.sp)
        if(state.answerIsError)TextButton(onClick={copyText(context,state.answer.orEmpty())}){Text("Copy",color=Orange)}
       }
      }
      if(state.running||state.steps.isNotEmpty()){
       ContentCard{
        Row(verticalAlignment=Alignment.CenterVertically){Text("Now",color=Ink,fontSize=17.sp,fontWeight=FontWeight.SemiBold);Spacer(Modifier.weight(1f));if(state.running)TextButton(onClick=vm::stop){Icon(Icons.Filled.Stop,null,tint=Red);Text("Stop",color=Red)}else Text("Finished",color=Muted,fontSize=12.sp)}
        state.steps.forEach{StepRow(it)}
        state.pendingApproval?.let{pending->
         Divider(color=Panel2);Text("Freefall wants approval",color=Amber,fontWeight=FontWeight.SemiBold);Text(pending.reason,color=Muted,fontSize=13.sp);Text(pending.command,color=Ink,fontSize=12.sp)
         Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){OutlinedButton(onClick={vm.approve(false)}){Text("Cancel")};Button(onClick={vm.approve(true)},colors=ButtonDefaults.buttonColors(containerColor=Orange)){Text("Allow now")}}
        }
       }
      }
      Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
       Row(verticalAlignment=Alignment.CenterVertically){Text("Recent",color=Ink,fontSize=17.sp,fontWeight=FontWeight.SemiBold);Spacer(Modifier.weight(1f));TextButton(onClick={page=Page.HISTORY}){Text("See all",color=Orange)}}
       if(state.history.isEmpty())Text("Nothing yet. Ask for something above.",color=Muted,fontSize=13.sp)
       else state.history.take(3).forEach{HistoryRow(it)}
      }
     }
    }
    Page.HISTORY->{
     SubHeader("History"){page=Page.HOME}
     if(state.history.isEmpty())Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center){Text("No tasks yet",color=Muted)}
     else Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){state.history.forEach{item->ContentCard{Text(item.title,color=Ink,fontWeight=FontWeight.SemiBold);Text(item.result,color=Muted,fontSize=13.sp);Text(item.mode+" · "+formatTime(item.timestamp),color=Muted,fontSize=11.sp)}}}
    }
    Page.SETTINGS->{
     SubHeader("Settings"){page=Page.HOME}
     SettingsPage(vm,state,onRequestScreenShare,onOpenAccessibility)
    }
   }
   NavigationBar(containerColor=Panel,contentColor=Ink,tonalElevation=0.dp){
    NavigationBarItem(selected=page==Page.HOME,onClick={page=Page.HOME},icon={DropCompanion(CompanionState.IDLE,size=24)},label={Text("Freefall")},colors=navColors())
    NavigationBarItem(selected=page==Page.HISTORY,onClick={page=Page.HISTORY},icon={Icon(Icons.Filled.History,null)},label={Text("History")},colors=navColors())
    NavigationBarItem(selected=page==Page.SETTINGS,onClick={page=Page.SETTINGS},icon={Icon(Icons.Filled.Settings,null)},label={Text("Settings")},colors=navColors())
   }
  }
 }
}

@Composable private fun Header(onSettings:()->Unit,status:String){
 Row(Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically){
  DropCompanion(CompanionState.IDLE,size=29);Spacer(Modifier.width(8.dp));Text("Freefall",color=Ink,fontSize=18.sp,fontWeight=FontWeight.Bold);Spacer(Modifier.weight(1f))
  Box(Modifier.clip(CircleShape).background(Panel2).padding(horizontal=12.dp,vertical=7.dp)){Text(status,color=Muted,fontSize=11.sp)}
  IconButton(onClick=onSettings){Icon(Icons.Filled.Settings,contentDescription="Settings",tint=Muted)}
 }
}
@Composable private fun SubHeader(title:String,onBack:()->Unit){
 Row(Modifier.fillMaxWidth().padding(horizontal=10.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){IconButton(onClick=onBack){Icon(Icons.Filled.ArrowBack,contentDescription="Back",tint=Ink)};Text(title,color=Ink,fontSize=20.sp,fontWeight=FontWeight.SemiBold)}
}
@Composable private fun ModeSelector(mode:AgentMode,onSelect:(AgentMode)->Unit){
 Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Panel2).padding(3.dp)){
  AgentMode.entries.forEach{item->val selected=item==mode
   Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(if(selected)Panel else Color.Transparent).clickable{onSelect(item)}.padding(vertical=11.dp),contentAlignment=Alignment.Center){
    Text(item.title,color=if(selected)Ink else Muted,fontSize=11.sp,fontWeight=if(selected)FontWeight.SemiBold else FontWeight.Normal)
   }
  }
 }
}
@Composable private fun ColumnScope.SettingsPage(vm:FreefallViewModel,state:FreefallUiState,onShare:()->Unit,onA11y:()->Unit){
 Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(18.dp),verticalArrangement=Arrangement.spacedBy(16.dp)){
  ContentCard{
   Text("Models",color=Ink,fontWeight=FontWeight.SemiBold,fontSize=17.sp);Text("Demo is local and needs no key. Choose a connected planner for open-ended tasks.",color=Muted,fontSize=12.sp)
   ProviderKind.entries.forEach{k->Row(Modifier.fillMaxWidth().clickable{vm.setProvider(k)}.padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically){RadioButton(state.provider==k,{vm.setProvider(k)},colors=RadioButtonDefaults.colors(selectedColor=Orange));Text(k.title,color=Ink,fontSize=13.sp)}}
   OutlinedTextField(state.model,vm::setModel,label={Text("Model ID")},modifier=Modifier.fillMaxWidth(),colors=darkFieldColors())
   if(state.provider==ProviderKind.OPENAI_COMPATIBLE)OutlinedTextField(state.endpoint,vm::setEndpoint,label={Text("Chat Completions endpoint")},modifier=Modifier.fillMaxWidth(),colors=darkFieldColors())
   OutlinedTextField(state.apiKey,vm::setApiKey,label={Text("API key")},modifier=Modifier.fillMaxWidth(),singleLine=true,colors=darkFieldColors())
   Text(if(vm.settings.secureStorageAvailable)"API keys are stored in encrypted Android preferences." else "Encrypted key storage is unavailable. Keys will not be saved.",color=Muted,fontSize=11.sp)
  }
  ContentCard{
   Text("Android permissions",color=Ink,fontWeight=FontWeight.SemiBold,fontSize=17.sp)
   PermissionRow("Accessibility",if(state.accessibilityEnabled)"Enabled" else "Optional · needed to operate apps",onA11y)
   Divider(color=Panel2)
   PermissionRow("Screen sharing",if(state.screenSharing)"Active for this session" else "Off · optional and only requested when tapped",onShare)
   Text("Freefall opens first. You can decline screen sharing and continue using the app.",color=Muted,fontSize=11.sp)
  }
  ContentCard{
   Text("Behaviour",color=Ink,fontWeight=FontWeight.SemiBold,fontSize=17.sp)
   Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Confirm risky actions",color=Ink);Text("Send, delete, pay or enter credentials",color=Muted,fontSize=11.sp)};Switch(state.confirmRisky,vm::setConfirmRisky)}
   Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Speak replies",color=Ink);Text("Read answers aloud",color=Muted,fontSize=11.sp)};Switch(state.speakReplies,vm::setSpeakReplies)}
  }
  ContentCard{Text("Android support",color=Ink,fontWeight=FontWeight.SemiBold);Text("Android uses Accessibility for visible-app interaction and MediaProjection after explicit consent. Android cannot provide unrestricted hidden-window control equivalent to macOS Background mode.",color=Muted,fontSize=12.sp,lineHeight=18.sp)}
 }
}
@Composable private fun PermissionRow(title:String,status:String,onClick:()->Unit){Row(Modifier.fillMaxWidth().clickable{onClick()}.padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(title,color=Ink,fontWeight=FontWeight.Medium);Text(status,color=Muted,fontSize=11.sp)};Text("Open",color=Orange,fontSize=12.sp)}}
@Composable private fun StepRow(step:TaskStep){
 val color=when(step.state){"done"->Green;"failed"->Red;"waiting"->Amber;"active"->Orange;else->Muted}
 Row(Modifier.fillMaxWidth().padding(vertical=5.dp),verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(9.dp).clip(CircleShape).background(color));Spacer(Modifier.width(10.dp));Column(Modifier.weight(1f)){Text(step.title,color=if(step.state=="todo")Muted else Ink,fontSize=13.sp,maxLines=2,overflow=TextOverflow.Ellipsis);step.detail?.let{Text(it,color=Muted,fontSize=11.sp,maxLines=3)}};Text(step.state,color=color,fontSize=10.sp)}
}
@Composable private fun HistoryRow(item:HistoryItem){ContentCard{Row(verticalAlignment=Alignment.CenterVertically){Box(Modifier.size(7.dp).clip(CircleShape).background(if(item.successful)Green else Red));Spacer(Modifier.width(8.dp));Text(item.title,color=Ink,fontSize=13.sp,fontWeight=FontWeight.Medium,modifier=Modifier.weight(1f),maxLines=1,overflow=TextOverflow.Ellipsis);Text(formatTime(item.timestamp),color=Muted,fontSize=10.sp)};Text(item.result,color=Muted,fontSize=11.sp,maxLines=2,overflow=TextOverflow.Ellipsis)}}
@Composable private fun ContentCard(content:@Composable ColumnScope.()->Unit){Surface(Modifier.fillMaxWidth().animateContentSize(),shape=RoundedCornerShape(16.dp),color=Panel,border=BorderStroke(1.dp,Panel2)){Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)}}
@Composable private fun NoticeCard(title:String,detail:String,action:String,onAction:()->Unit,accent:Color){ContentCard{Row(verticalAlignment=Alignment.CenterVertically){Text(title,color=accent,fontWeight=FontWeight.SemiBold);Spacer(Modifier.weight(1f));TextButton(onClick=onAction){Text(action,color=Orange)}};Text(detail,color=Muted,fontSize=12.sp,lineHeight=18.sp)}}
@Composable private fun darkFieldColors()=OutlinedTextFieldDefaults.colors(focusedTextColor=Ink,unfocusedTextColor=Ink,focusedBorderColor=Orange,unfocusedBorderColor=Panel2,focusedLabelColor=Orange,unfocusedLabelColor=Muted,cursorColor=Orange)
@Composable private fun navColors()=NavigationBarItemDefaults.colors(selectedIconColor=Orange,selectedTextColor=Orange,indicatorColor=Panel2,unselectedIconColor=Muted,unselectedTextColor=Muted)
private fun statusLabel(s:FreefallUiState)=when{ s.running->"Working";s.companion==CompanionState.ERROR->"Needs attention";s.provider==ProviderKind.DEMO->"Demo · Offline";else->"Ready · "+s.provider.title }
private fun companionTitle(s:CompanionState)=when(s){CompanionState.LISTENING->"I'm listening";CompanionState.THINKING->"Thinking it through";CompanionState.WORKING->"Working on it";CompanionState.WAITING->"Need your approval";CompanionState.PAUSED->"Paused";CompanionState.ERROR->"Something needs attention";CompanionState.DONE->"Task complete";CompanionState.IDLE->"Ready when you are"}
private fun companionDetail(s:CompanionState)=when(s){CompanionState.LISTENING->"Speak naturally. Freefall is listening now.";CompanionState.THINKING->"Preparing a safe next step.";CompanionState.WORKING->"Re-checking the screen after each action.";CompanionState.WAITING->"Review the action before it continues.";CompanionState.PAUSED->"Your interaction has taken control.";CompanionState.ERROR->"Read the explanation in the result card below.";CompanionState.DONE->"Your latest task has finished.";CompanionState.IDLE->"The app is ready. Permissions are requested only when you need them."}
private fun formatTime(t:Long)=SimpleDateFormat("MMM d · h:mm a",Locale.getDefault()).format(Date(t))
private fun copyText(context:Context,text:String){context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Freefall",text))}
