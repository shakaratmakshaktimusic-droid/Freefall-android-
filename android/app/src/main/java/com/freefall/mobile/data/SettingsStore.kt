package com.freefall.mobile.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.freefall.mobile.core.ProviderKind

class SettingsStore(context:Context) {
 private val prefs=context.getSharedPreferences("freefall_mobile_settings",Context.MODE_PRIVATE)
 private val secret=runCatching {
  val master=MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
  EncryptedSharedPreferences.create(context,"freefall_mobile_secrets",master,EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
 }.getOrNull()
 var provider:ProviderKind
  get()=runCatching{ProviderKind.valueOf(prefs.getString("provider",ProviderKind.DEMO.name)!!)}.getOrDefault(ProviderKind.DEMO)
  set(v){prefs.edit().putString("provider",v.name).apply()}
 var model:String
  get()=prefs.getString("model","gemini-2.5-flash")?:"gemini-2.5-flash"
  set(v){prefs.edit().putString("model",v.trim()).apply()}
 var endpoint:String
  get()=prefs.getString("endpoint","https://api.openai.com/v1/chat/completions")?:"https://api.openai.com/v1/chat/completions"
  set(v){prefs.edit().putString("endpoint",v.trim()).apply()}
 var apiKey:String
  get()=secret?.getString("api_key","").orEmpty()
  set(v){secret?.edit()?.putString("api_key",v.trim())?.apply()}
 val secureStorageAvailable:Boolean get()=secret!=null
 var speakReplies:Boolean
  get()=prefs.getBoolean("speak_replies",false)
  set(v){prefs.edit().putBoolean("speak_replies",v).apply()}
 var confirmRisky:Boolean
  get()=prefs.getBoolean("confirm_risky",true)
  set(v){prefs.edit().putBoolean("confirm_risky",v).apply()}
}
