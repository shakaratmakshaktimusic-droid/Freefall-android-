-keepattributes Signature,InnerClasses,EnclosingMethod
-keep class com.freefall.mobile.core.** { *; }
-keep class com.freefall.mobile.agent.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-dontwarn okhttp3.**
