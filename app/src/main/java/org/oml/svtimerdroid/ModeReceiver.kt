package org.oml.svtimerdroid

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.PowerManager
import android.util.Log

class ModeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "svTimerDroid:ModeReceiverLock")
        
        // Adquirimos el lock por 5 segundos máximo para asegurar la ejecución
        wakeLock.acquire(5000)

        try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            Log.d("ModeReceiver", "Restableciendo modo normal desde Doze mode")

            // Restablecer modo normal
            audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL

            // Restablecer filtro de notificaciones
            if (notificationManager.isNotificationPolicyAccessGranted) {
                notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            }

            // Restablecer volumen original
            restoreOriginalVolume(context)

            // Limpiar preferencias de tiempo finalizado para que la UI sepa que terminó
            val prefs = context.getSharedPreferences("QuietModePrefs", Context.MODE_PRIVATE)
            prefs.edit().remove("end_time_millis").remove("active_mode_res_id").apply()

        } catch (e: Exception) {
            Log.e("ModeReceiver", "Error restableciendo volumen: ${e.message}")
        } finally {
            if (wakeLock.isHeld) {
                wakeLock.release()
            }
        }
    }
}
