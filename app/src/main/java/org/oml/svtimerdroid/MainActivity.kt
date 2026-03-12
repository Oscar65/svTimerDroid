package org.oml.svtimerdroid

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import org.oml.svtimerdroid.ui.theme.PlaneSilentQuietDroidTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

enum class QuietMode { SILENT, VIBRATE, DND }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        createNotificationChannel(this)
        enableEdgeToEdge()
        setContent {
            PlaneSilentQuietDroidTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    QuietModeSelector(modifier = Modifier.padding(innerPadding))
                }
            }
        }
    }

    companion object {
        var original_DND_policy: NotificationManager.Policy? = null
    }
}

fun createNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val name = "svTimerDroid Status"
        val descriptionText = "Muestra el tiempo restante del modo silencio"
        val importance = NotificationManager.IMPORTANCE_DEFAULT
        val channel = NotificationChannel("TIMER_CHANNEL", name, importance).apply {
            description = descriptionText
            setShowBadge(false)
            setSound(null, null)
            enableLights(false)
            enableVibration(false)
        }
        val notificationManager: NotificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.createNotificationChannel(channel)
    }
}

fun updateStatusNotification(context: Context, remainingMinutes: Int) {
    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager

    if (remainingMinutes <= 0) {
        notificationManager.cancel(1001)
        return
    }

    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
    }
    val pendingIntent = PendingIntent.getActivity(
        context,
        0,
        intent,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    val notification = NotificationCompat.Builder(context, "TIMER_CHANNEL")
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(context.getString(R.string.app_name))
        .setContentText("Tiempo pendiente: $remainingMinutes min")
        .setPriority(NotificationCompat.PRIORITY_DEFAULT)
        .setOngoing(true)
        .setContentIntent(pendingIntent)
        .setAutoCancel(false)
        .build()

    notificationManager.notify(1001, notification)
}

@Composable
fun ModeButton(text: String, isSelected: Boolean, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primary
                             else MaterialTheme.colorScheme.surfaceVariant,
            contentColor = if (isSelected) MaterialTheme.colorScheme.onPrimary
                           else MaterialTheme.colorScheme.onSurfaceVariant
        ),
        shape = MaterialTheme.shapes.medium
    ) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
fun QuietModeSelector(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("QuietModePrefs",
        Context.MODE_PRIVATE) }

    var selectedMode by remember { mutableStateOf(QuietMode.SILENT) }
    var durationMinutes by remember { mutableStateOf("60") }

    var endTimeMillis by remember {
        mutableLongStateOf(prefs.getLong("end_time_millis",0L))
    }
    var remainingSeconds by remember { mutableLongStateOf(0L) }

    var activeModeResId by remember {
        mutableIntStateOf(prefs.getInt("active_mode_res_id", 0))
    }

    val scrollState = rememberScrollState()

    var showPermissionDialog by remember { mutableStateOf(false) }
    var showNotificationPermissionDialog by remember { mutableStateOf(false) }
    var showAlarmWarningDialog by remember { mutableStateOf(false) }
    var showCurrentModeWarningDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var alarmMinutesLeft by remember { mutableIntStateOf(0) }
    var alarmTimeString by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }

    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as
            NotificationManager
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
    val versionName = packageInfo.versionName ?: "1.0"
    val buildDate = BuildConfig.BUILD_DATE
    val htmlContent = stringResource(R.string.version_label,
        versionName, buildDate)

    fun saveCurrentAlarmVolume() {
        if (!prefs.contains("original_alarm_volume")) {
            val currentAlarmVol = audioManager.getStreamVolume(
                AudioManager.STREAM_ALARM)
            Log.d("svTimerDroid", "Guardando estado original: Vol $currentAlarmVol")
            prefs.edit { putInt("original_alarm_volume", currentAlarmVol) }
        }
    }

    fun startQuietModeFlow(minutes: Int) {
        if (selectedMode == QuietMode.DND)
            MainActivity.original_DND_policy = notificationManager.notificationPolicy

        val modeResId = when (selectedMode) {
            QuietMode.DND -> R.string.dnd_mode
            QuietMode.SILENT -> R.string.silent_mode
            QuietMode.VIBRATE -> R.string.vibrate_mode
        }

        prefs.edit { putInt("selected_mode", selectedMode.ordinal) }

        activeModeResId = modeResId
        val end = System.currentTimeMillis() + (minutes * 60 * 1000)
        endTimeMillis = end

        prefs.edit {
            putLong("end_time_millis", end)
                .putInt("active_mode_res_id", modeResId)
        }

        updateStatusNotification(context, minutes)
        startQuietMode(context, selectedMode, minutes)
    }

    val soundSettingsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val minutes = durationMinutes.toIntOrNull() ?: 1
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            showNotificationPermissionDialog = true
        } else {
            startQuietModeFlow(minutes)
        }
    }

    val requestPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            val minutes = durationMinutes.toIntOrNull() ?: 1
            startQuietModeFlow(minutes)
        }
    }

    fun updateMinutes(delta: Int) {
        val current = durationMinutes.toIntOrNull() ?: 0
        val newValue = current + delta
        durationMinutes = if (newValue <= 0) "1" else newValue.toString()
    }

    fun checkAlarmAndProceed() {
        val minutes = durationMinutes.toIntOrNull() ?: 1
        val nextAlarm = alarmManager.nextAlarmClock

        if (nextAlarm != null) {
            val timeToAlarmMillis = nextAlarm.triggerTime - System.currentTimeMillis()
            val minutesToAlarm = (timeToAlarmMillis / (1000 * 60)).toInt()

            if (minutesToAlarm in 0..minutes) {
                alarmMinutesLeft = minutesToAlarm
                alarmTimeString = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nextAlarm.triggerTime))
                showAlarmWarningDialog = true
                return
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) {
            showNotificationPermissionDialog = true
        } else {
            startQuietModeFlow(minutes)
        }
    }

    if (showPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showPermissionDialog = false },
            title = { Text(stringResource(R.string.permission_dialog_title)) },
            text = {
                Text(stringResource(R.string.permission_dialog_message))
                   },
            confirmButton = {
                TextButton(onClick = {
                    showPermissionDialog = false
                    val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                    context.startActivity(intent)
                }) {
                    Text(stringResource(R.string.permission_button_grant))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionDialog = false }) {
                    Text(stringResource(R.string.permission_button_deny))
                }
            }
        )
    }

    if (showNotificationPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showNotificationPermissionDialog = false },
            title = { Text(stringResource(R.string.notification_permission_title)) },
            text = {
                Text(stringResource(R.string.notification_permission_message))
                   },
            confirmButton = {
                TextButton(onClick = {
                    showNotificationPermissionDialog = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }) {
                    Text(stringResource(R.string.permission_button_grant))
                }
            },
            dismissButton = {
                TextButton(onClick = { showNotificationPermissionDialog = false }) {
                    Text(stringResource(R.string.permission_button_deny))
                }
            }
        )
    }

    if (showAlarmWarningDialog) {
        if (selectedMode == QuietMode.DND) {
            AlertDialog(
                onDismissRequest = { showAlarmWarningDialog = false },
                title = { Text(stringResource(R.string.alarm_warning_title)) },
                text = {
                    Column {
                        Text(
                            pluralStringResource(
                                R.plurals.alarm_warning_message,
                                alarmMinutesLeft,
                                alarmTimeString,
                                alarmMinutesLeft
                            )
                        )
                        Text(
                            stringResource(R.string.alarm_warning_wont_sound)
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showAlarmWarningDialog = false
                        val minutes = durationMinutes.toIntOrNull() ?: 1
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            showNotificationPermissionDialog = true
                        } else {
                            startQuietModeFlow(minutes)
                        }
                    }) {
                        Text(stringResource(R.string.activate))
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { showAlarmWarningDialog = false }) {
                            Text(stringResource(R.string.cancel_button))
                        }
                    }
                }
            )
        } else {
            AlertDialog(
                onDismissRequest = { showAlarmWarningDialog = false },
                title = { Text(stringResource(R.string.alarm_warning_title)) },
                text = {
                    Column {
                        Text(
                            pluralStringResource(
                                R.plurals.alarm_warning_message,
                                alarmMinutesLeft,
                                alarmTimeString,
                                alarmMinutesLeft
                            )
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.alarm_silent_vibrate_info),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        showAlarmWarningDialog = false
                        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            Intent(Settings.Panel.ACTION_VOLUME)
                        } else {
                            Intent(Settings.ACTION_SOUND_SETTINGS)
                        }
                        saveCurrentAlarmVolume()
                        soundSettingsLauncher.launch(intent)
                    }) {
                        Text(stringResource(R.string.adjust_volume_button))
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { showAlarmWarningDialog = false }) {
                            Text(stringResource(R.string.cancel_button))
                        }
                        TextButton(onClick = {
                            showAlarmWarningDialog = false
                            val minutes = durationMinutes.toIntOrNull() ?: 1
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.POST_NOTIFICATIONS
                                ) != PackageManager.PERMISSION_GRANTED
                            ) {
                                showNotificationPermissionDialog = true
                            } else {
                                startQuietModeFlow(minutes)
                            }
                        }) {
                            Text(stringResource(R.string.activate_without_change))
                        }
                    }
                }
            )
        }
    }

    if (showCurrentModeWarningDialog) {
        val currentRingerMode = audioManager.ringerMode
        val currentInterruptionFilter = notificationManager.currentInterruptionFilter
        val currentModeName = when {
            currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL ->
                stringResource(R.string.dnd_mode)

            currentRingerMode == AudioManager.RINGER_MODE_SILENT ->
                stringResource(R.string.silent_mode)

            currentRingerMode == AudioManager.RINGER_MODE_VIBRATE ->
                stringResource(R.string.vibrate_mode)

            else -> ""
        }

        AlertDialog(
            onDismissRequest = { showCurrentModeWarningDialog = false },
            title = { Text(stringResource(R.string.current_mode_warning_title)) },
            text = {
                Text(stringResource(R.string.current_mode_warning_message,
                    currentModeName))
            },
            confirmButton = {
                TextButton(onClick = {
                    showCurrentModeWarningDialog = false
                    checkAlarmAndProceed()
                }) {
                    Text(stringResource(R.string.continue_button))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCurrentModeWarningDialog = false }) {
                    Text(stringResource(R.string.cancel_button))
                }
            }
        )
    }

    if (showAboutDialog) {
        Dialog(
            onDismissRequest = { showAboutDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(modifier = Modifier.fillMaxSize()) {
                AndroidView(factory = { context ->
                    WebView(context).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        webViewClient = object : WebViewClient() {
                            @Deprecated("Deprecated in Java")
                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                url: String?
                            ): Boolean {
                                val intent = url?.let {
                                    Intent(Intent.ACTION_VIEW,
                                        it.toUri()
                                    )
                                }
                                context.startActivity(intent)
                                return true
                            }
                        }
                        loadDataWithBaseURL(null, htmlContent, "text/html",
                            "UTF-8", null)
                    }
                })
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        LaunchedEffect(endTimeMillis) {
            if (endTimeMillis > 0) {
                var lastUpdatedMinute = -1
                while (true) {
                    val currentTime = System.currentTimeMillis()
                    if (currentTime >= endTimeMillis) break

                    remainingSeconds = (endTimeMillis - currentTime) / 1000
                    val currentMinute = ((remainingSeconds + 59) / 60).toInt()

                    if (currentMinute != lastUpdatedMinute) {
                        updateStatusNotification(context, currentMinute)
                        lastUpdatedMinute = currentMinute
                    }

                    delay(1000)
                }
                endTimeMillis = 0L
                remainingSeconds = 0L
                restoreAlarmVolumeAndDNDPolicy(context)
                notificationManager.cancel(1001)
                prefs.edit {
                    remove("end_time_millis")
                        .remove("active_mode_res_id")
                }

            } else {
                remainingSeconds = 0L
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp)
                .verticalScroll(scrollState),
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
                    text = String.format(Locale.getDefault(), "%02d:%02d",
                        remainingSeconds / 60, remainingSeconds % 60),
                    style = MaterialTheme.typography.displayLarge
                )
                Spacer(modifier = Modifier.height(32.dp))
                Button(
                    onClick = {
                        cancelQuietMode(context)
                        endTimeMillis = 0
                        remainingSeconds = 0
                        notificationManager.cancel(1001)
                        prefs.edit {
                            remove("end_time_millis")
                                .remove("active_mode_res_id")
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor =
                        MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.cancel_normalize), style =
                        MaterialTheme.typography.titleMedium)
                }
            } else {
                Text(stringResource(R.string.select_mode), style =
                    MaterialTheme.typography.headlineSmall)
                Spacer(modifier = Modifier.height(24.dp))

                ModeButton(
                    text = stringResource(R.string.silent_mode),
                    isSelected = selectedMode == QuietMode.SILENT,
                    onClick = { selectedMode = QuietMode.SILENT }
                )

                Spacer(modifier = Modifier.height(16.dp))

                ModeButton(
                    text = stringResource(R.string.vibrate_mode),
                    isSelected = selectedMode == QuietMode.VIBRATE,
                    onClick = { selectedMode = QuietMode.VIBRATE }
                )

                Spacer(modifier = Modifier.height(16.dp))

                ModeButton(
                    text = stringResource(R.string.dnd_mode),
                    isSelected = selectedMode == QuietMode.DND,
                    onClick = { selectedMode = QuietMode.DND }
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
                    OutlinedButton(onClick = { updateMinutes(-30) }) { Text("-30") }
                    OutlinedButton(onClick = { updateMinutes(-60) }) { Text("-60") }
                }

                Spacer(modifier = Modifier.height(32.dp))

                Button(
                    onClick = {
                        if (durationMinutes.isEmpty()) {
                            durationMinutes = "60"
                        }
                        if (!notificationManager.isNotificationPolicyAccessGranted) {
                            showPermissionDialog = true
                        } else {
                            val currentRinger = audioManager.ringerMode

                            if (currentRinger != AudioManager.RINGER_MODE_NORMAL) {
                                showCurrentModeWarningDialog = true
                                return@Button
                            }

                            val minutes = durationMinutes.toIntOrNull() ?: 1
                            val nextAlarm = alarmManager.nextAlarmClock
                            if (nextAlarm != null) {
                                val timeToAlarmMillis = nextAlarm.triggerTime -
                                        System.currentTimeMillis()
                                val minutesToAlarm = (timeToAlarmMillis / (1000 * 60)).toInt()

                                if (minutesToAlarm in 0..minutes) {
                                    alarmMinutesLeft = minutesToAlarm
                                    alarmTimeString = SimpleDateFormat("HH:mm",
                                        Locale.getDefault()).format(Date(nextAlarm.triggerTime))
                                    showAlarmWarningDialog = true
                                    return@Button
                                }
                            }

                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                ContextCompat.checkSelfPermission(context,
                                    Manifest.permission.POST_NOTIFICATIONS) !=
                                PackageManager.PERMISSION_GRANTED) {
                                showNotificationPermissionDialog = true
                            } else {
                                startQuietModeFlow(minutes)
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                ) {
                    Text(stringResource(R.string.activate), style = MaterialTheme.typography.titleLarge)
                }
            }
        }

        if (remainingSeconds <= 0) {
            Box(modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)) {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Menu")
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.about_menu)) },
                        onClick = {
                            menuExpanded = false
                            showAboutDialog = true
                        }
                    )
                }
            }
        }
    }
}

fun startQuietMode(context: Context, mode: QuietMode, minutes: Int) {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as
            NotificationManager

    if (mode == QuietMode.DND) {
        if (notificationManager.isNotificationPolicyAccessGranted) {
            notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        }
    } else {
        if (notificationManager.isNotificationPolicyAccessGranted) {
            notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        }
        audioManager.ringerMode = when {
            (mode == QuietMode.SILENT) -> AudioManager.RINGER_MODE_SILENT
            (mode == QuietMode.VIBRATE) -> AudioManager.RINGER_MODE_VIBRATE
            else -> AudioManager.RINGER_MODE_VIBRATE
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
            alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis,
                pendingIntent)
        } else {
            alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis,
                pendingIntent)
        }
    } else {
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMillis,
            pendingIntent)
    }
}

fun restoreAlarmVolumeAndDNDPolicy(context: Context) {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val prefs = context.getSharedPreferences("QuietModePrefs", Context.MODE_PRIVATE)
    val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as
            NotificationManager
    val originalAlarmVolume = prefs.getInt("original_alarm_volume", -1)
    val selectedMode = prefs.getInt("selected_mode", -1)

    Log.d("svTimerDroid", "Restaurando estado: Vol $originalAlarmVolume")

    audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL

    if (originalAlarmVolume != -1) {
        audioManager.setStreamVolume(AudioManager.STREAM_ALARM,
            originalAlarmVolume, 0)
    }

    if (selectedMode == QuietMode.DND.ordinal &&
        notificationManager.isNotificationPolicyAccessGranted) {
            notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            notificationManager.notificationPolicy = MainActivity.original_DND_policy
    }

    prefs.edit {
        remove("original_alarm_volume")
            .remove("selected_mode")
    }
}

fun cancelQuietMode(context: Context) {
    restoreAlarmVolumeAndDNDPolicy(context)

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
