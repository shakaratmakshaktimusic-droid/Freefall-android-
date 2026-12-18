-keepattributes Signature,InnerClasses,EnclosingMethod
-keep class ai.freefall.android.core.** { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-dontwarn okhttp3.**
