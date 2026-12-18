package ai.freefall.android.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

enum class OemProfile(val label: String) {
    VIVO_FUNTOUCH("Vivo / iQOO (Funtouch OS)"),
    XIAOMI_HYPER("Xiaomi / Redmi / POCO"),
    SAMSUNG_ONEUI("Samsung One UI"),
    ONEPLUS_OXYGEN("OnePlus / OPPO / Realme"),
    PIXEL_STOCK("Pixel / Stock Android"),
}

data class CompatibilityStep(
    val title: String,
    val detail: String,
)

object DeviceCompatibility {
    fun detectOem(): OemProfile {
        val m = Build.MANUFACTURER.lowercase()
        return when {
            "vivo" in m || "iqoo" in m -> OemProfile.VIVO_FUNTOUCH
            "xiaomi" in m || "redmi" in m || "poco" in m -> OemProfile.XIAOMI_HYPER
            "samsung" in m -> OemProfile.SAMSUNG_ONEUI
            "oneplus" in m || "oppo" in m || "realme" in m -> OemProfile.ONEPLUS_OXYGEN
            else -> OemProfile.PIXEL_STOCK
        }
    }

    fun stepsFor(profile: OemProfile): List<CompatibilityStep> = when (profile) {
        OemProfile.VIVO_FUNTOUCH -> listOf(
            CompatibilityStep(
                "Allow Restricted Settings (Android 13–15)",
                "Open App Info -> ⋮ top-right menu -> Allow restricted settings before toggling Accessibility."
            ),
            CompatibilityStep(
                "Enable High Background Power Usage",
                "Settings -> Battery -> Background power consumption management -> Freefall -> High background power usage."
            ),
            CompatibilityStep(
                "Enable iManager Autostart",
                "iManager -> App manager -> Autostart -> toggle Freefall On so overlay survives screen lock."
            ),
        )
        OemProfile.XIAOMI_HYPER -> listOf(
            CompatibilityStep("Allow Restricted Settings", "App Info -> ⋮ -> Allow restricted settings."),
            CompatibilityStep("Autostart & No Restrictions", "Security app -> Permissions -> Autostart, and Battery saver -> No restrictions."),
        )
        OemProfile.SAMSUNG_ONEUI -> listOf(
            CompatibilityStep("Never Sleeping Apps", "Settings -> Battery -> Background usage limits -> Never auto sleeping apps -> add Freefall."),
            CompatibilityStep("Allow Restricted Settings", "App Info -> ⋮ -> Allow restricted settings if Accessibility toggle is greyed out."),
        )
        OemProfile.ONEPLUS_OXYGEN -> listOf(
            CompatibilityStep("Allow Auto-launch & Background", "App Info -> Battery usage -> Allow background activity & Allow auto-launch."),
            CompatibilityStep("Allow Restricted Settings", "App Info -> ⋮ -> Allow restricted settings for sideloaded APKs."),
        )
        OemProfile.PIXEL_STOCK -> listOf(
            CompatibilityStep("Allow Restricted Settings", "If Accessibility toggle is greyed out, open App Info -> ⋮ -> Allow restricted settings."),
            CompatibilityStep("Unrestricted Battery", "App Info -> App battery usage -> Unrestricted."),
        )
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun openAppInfoIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun openAccessibilitySettingsIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun openOverlayPermissionIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    @android.annotation.SuppressLint("BatteryLife")
    fun requestIgnoreBatteryOptimizationIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
