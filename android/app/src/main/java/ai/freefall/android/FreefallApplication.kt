package ai.freefall.android

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build

class FreefallApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java) ?: return
            val companionChannel = NotificationChannel(
                CHANNEL_COMPANION,
                "Freefall Companion",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Floating Canopy Drop overlay and microphone session indicator"
            }
            val captureChannel = NotificationChannel(
                CHANNEL_CAPTURE,
                "Freefall Screen Share",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "MediaProjection privacy-guarded screen frames"
            }
            manager.createNotificationChannel(companionChannel)
            manager.createNotificationChannel(captureChannel)
        }
    }

    companion object {
        const val CHANNEL_COMPANION = "freefall_companion"
        const val CHANNEL_CAPTURE = "freefall_capture"
    }
}
