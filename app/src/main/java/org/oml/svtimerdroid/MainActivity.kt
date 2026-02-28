package org.oml.svtimerdroid

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.oml.svtimerdroid.ui.theme.PlaneSilentQuietDroidTheme
import java.util.Locale

enum class QuietMode { SILENT, VIBRATE }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PlaneSilentQuietDroidTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    QuietModeSelector(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }
}

@Composable
fun ModeButton(text: String, isSelected: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
        ),
        shape = MaterialTheme.shapes.medium
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun QuietModeSelector(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("QuietModePrefs", Context.MODE_PRIVATE) }
    
    var selectedMode by remember { mutableStateOf(QuietMode.SILENT) }
    var durationMinutes by remember { mutableStateOf("15") }
    
    // Recuperar estado guardado para que el contador no se resetee al cerrar la app
    var endTimeMillis by remember { mutableLongStateOf(prefs.getLong("end_time_millis", 0L)) }
    var remainingSeconds by remember { mutableLongStateOf(0L) }
    var activeModeResId by remember { mutableIntStateOf(prefs.getInt("active_mode_res_id", 0)) }
    
    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    fun updateMinutes(delta: Int) {
        val current = durationMinutes.toIntOrNull() ?: 0
        val newValue = current + delta
        durationMinutes = if (newValue <= 0) "1" else newValue.toString()
    }

    // Bucle de actualización mejorado para sincronizarse al despertar el móvil
    LaunchedEffect(endTimeMillis) {
        if (endTimeMillis > 0) {
            while (true) {
                val currentTime = System.currentTimeMillis()
                if (currentTime >= endTimeMillis) break
                
                remainingSeconds = (endTimeMillis - currentTime) / 1000
                delay(1000)
            }
            // Al terminar el tiempo, limpiar estado
            endTimeMillis = 0L
            remainingSeconds = 0L
            prefs.edit().remove("end_time_millis").remove("active_mode_res_id").apply()
        } else {
            remainingSeconds = 0L
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        if (remainingSeconds > 0) {
            Text(
                text = stringResource(activeModeResId),
                style = MaterialTheme.typography.displaySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = String.format(Locale.getDefault(), "%02d:%02d", remainingSeconds / 60, remainingSeconds % 60),
                style = MaterialTheme.typography.displayLarge
            )
            Spacer(modifier = Modifier.height(32.dp))
            Button(
                onClick = {
                    cancelQuietMode(context)
                    endTimeMillis = 0
                    remainingSeconds = 0
                    prefs.edit().remove("end_time_millis").remove("active_mode_res_id").apply()
                },
                modifier = Modifier.fillMaxWidth().height(56.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
            ) {
                Text(stringResource(R.string.cancel_normalize), style = MaterialTheme.typography.titleMedium)
            }
        } else {
            Text(stringResource(R.string.select_mode), style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(24.dp))
            
            ModeButton(
                text = stringResource(R.string.silent_total),
                isSelected = selectedMode == QuietMode.SILENT,
                onClick = { selectedMode = QuietMode.SILENT }
            )
            Spacer(modifier = Modifier.height(16.dp))
            
            ModeButton(
                text = stringResource(R.string.vibrate_total),
                isSelected = selectedMode == QuietMode.VIBRATE,
                onClick = { selectedMode = QuietMode.VIBRATE }
            )

            Spacer(modifier = Modifier.height(32.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                OutlinedButton(onClick = { updateMinutes(10) }) { Text("+10") }
                OutlinedButton(onClick = { updateMinutes(30) }) { Text("+30") }
                OutlinedButton(onClick = { updateMinutes(60) }) { Text("+60") }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = durationMinutes,
                onValueChange = { input ->
                    val cleanInput = input.filter { it.isDigit() }
                    if (cleanInput.isEmpty()) {
                        durationMinutes = ""
                    } else {
                        val value = cleanInput.toIntOrNull() ?: 0
                        durationMinutes = if (value > 0) value.toString() else "1"
                    }
                },
                label = { Text(stringResource(R.string.time_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (durationMinutes.isEmpty()) {
                            durationMinutes = "1"
                        }
                        defaultKeyboardAction(ImeAction.Done)
                    }
                ),
                leadingIcon = {
                    IconButton(onClick = { updateMinutes(-1) }) {
                        Icon(Icons.Default.Remove, contentDescription = "Minus 1")
                    }
                },
                trailingIcon = {
                    IconButton(onClick = { updateMinutes(1) }) {
                        Icon(Icons.Default.Add, contentDescription = "Plus 1")
                    }
                }
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                OutlinedButton(onClick = { updateMinutes(-10) }) { Text("-10") }
                OutlinedButton(onClick = { updateMinutes(-40) }) { Text("-30") }
                OutlinedButton(onClick = { updateMinutes(-60) }) { Text("-60") }
            }

            Spacer(modifier = Modifier.height(32.dp))

            Button(
                onClick = {
                    if (durationMinutes.isEmpty()) {
                        durationMinutes = "1"
                    }
                    if (!notificationManager.isNotificationPolicyAccessGranted) {
                        val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                        context.startActivity(intent)
                    } else {
                        val minutes = durationMinutes.toIntOrNull() ?: 1
                        if (minutes > 0) {
                            val modeResId = if (selectedMode == QuietMode.SILENT) {
                                R.string.silent_total
                            } else {
                                R.string.vibrate_total
                            }
                            activeModeResId = modeResId
                            val end = System.currentTimeMillis() + (minutes * 60 * 1000)
                            endTimeMillis = end
                            
                            // Guardar en preferencias
                            prefs.edit()
                                .putLong("end_time_millis", end)
                                .putInt("active_mode_res_id", modeResId)
                                .apply()

                            startQuietMode(context, selectedMode, minutes)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(56.dp)
            ) {
                Text(stringResource(R.string.activate), style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

fun startQuietMode(context: Context, mode: QuietMode, minutes: Int) {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val prefs = context.getSharedPreferences("QuietModePrefs", Context.MODE_PRIVATE)

    val currentAlarmVolume = audioManager.getStreamVolume(AudioManager.STREAM_ALARM)
    prefs.edit().putInt("original_alarm_volume", currentAlarmVolume).apply()
    
    if (notificationManager.isNotificationPolicyAccessGranted) {
        val filter = if (mode == QuietMode.SILENT) {
            NotificationManager.INTERRUPTION_FILTER_NONE
        } else {
            NotificationManager.INTERRUPTION_FILTER_ALL
        }
        notificationManager.setInterruptionFilter(filter)
    }

    when (mode) {
        QuietMode.SILENT -> {
            audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, 0, 0)
        }
        QuietMode.VIBRATE -> {
            audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE
        }
    }

    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val intent = Intent(context, ModeReceiver::class.java)
    val pendingIntent = PendingIntent.getBroadcast(
        context, 
        0, 
        intent, 
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    val triggerAtMillis = System.currentTimeMillis() + (minutes * 60 * 1000)
    
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (alarmManager.canScheduleExactAlarms()) {
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
        }
    } else {
        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis, pendingIntent)
    }
}

fun restoreOriginalVolume(context: Context) {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val prefs = context.getSharedPreferences("QuietModePrefs", Context.MODE_PRIVATE)
    val originalVolume = prefs.getInt("original_alarm_volume", -1)
    
    if (originalVolume != -1) {
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM, originalVolume, 0)
    }
}

fun cancelQuietMode(context: Context) {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    
    if (notificationManager.isNotificationPolicyAccessGranted) {
        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
    }

    audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
    restoreOriginalVolume(context)
    
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val intent = Intent(context, ModeReceiver::class.java)
    val pendingIntent = PendingIntent.getBroadcast(
        context, 
        0, 
        intent, 
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
    alarmManager.cancel(pendingIntent)
}
