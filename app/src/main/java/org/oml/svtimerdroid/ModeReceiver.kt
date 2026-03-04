package org.oml.svtimerdroid

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log

class ModeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "svTimerDroid:ModeReceiverLock")
        
        // Adquirimos el lock para asegurar que el sistema no se duerma mientras restauramos
        wakeLock.acquire(5000)

        try {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            Log.d("ModeReceiver", "Restaurando estado completo al finalizar el tiempo")

            // Restablecer filtro de notificaciones (No molestar)
            if (notificationManager.isNotificationPolicyAccessGranted) {
                notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            }

            // Restaurar volumen y modo de sonido originales
            restoreFullState(context)

            // Limpiar el contador en la interfaz
            val prefs = context.getSharedPreferences("QuietModePrefs", Context.MODE_PRIVATE)
            prefs.edit().remove("end_time_millis").remove("active_mode_res_id").apply()

        } catch (e: Exception) {
            Log.e("ModeReceiver", "Error al restaurar estado: ${e.message}")
        } finally {
            if (wakeLock.isHeld) {
                wakeLock.release()
            }
        }
    }
}
