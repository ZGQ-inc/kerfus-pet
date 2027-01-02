package com.zgqinc.kerfusouo

import android.Manifest
import android.app.role.RoleManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.Surface
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zgqinc.kerfusouo.data.VoiceWakeController
import com.zgqinc.kerfusouo.ui.Expression
import com.zgqinc.kerfusouo.ui.KerfusEvent
import com.zgqinc.kerfusouo.ui.KerfusViewModel
import com.zgqinc.kerfusouo.ui.components.KerfusFaceCanvas
import com.zgqinc.kerfusouo.ui.components.MessageBubbleOverlay
import com.zgqinc.kerfusouo.ui.components.SettingsSheet
import com.zgqinc.kerfusouo.ui.theme.KerfusTheme
import com.zgqinc.kerfusouo.ui.theme.LauncherIconSwitcher
import com.zgqinc.kerfusouo.ui.theme.LocalKerfusFacePalette

/**
 * Single-activity Jetpack Compose + Material 3 host for Kerfuś OuO.
 */
class MainActivity : ComponentActivity(), SensorEventListener {
    private val viewModel: KerfusViewModel by viewModels()
    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null
    private var voiceController: VoiceWakeController? = null
    private var pendingManualTalk = false

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (pendingManualTalk) {
                pendingManualTalk = false
                voiceController?.triggerManualListen()
            } else {
                viewModel.onMicPermissionGranted()
            }
        } else {
            pendingManualTalk = false
            viewModel.onMicPermissionDenied()
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* Foreground service stays functional even if notification permission is declined */ }

    private val localNetPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.onLocalNetworkGranted()
    }

    private val roleLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { /* System applies user's chosen default home app automatically */ }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val pct = if (level >= 0) (level * 100) / scale else -1
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            viewModel.reportBattery(pct, charging)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        voiceController = VoiceWakeController(
            context = applicationContext,
            onWakeDetected = {
                triggerHaptic(22)
                viewModel.runtime.showBubble(
                    getString(R.string.msg_listening),
                    durationMs = 4500L,
                    speak = false,
                    forceShow = true,
                )
            },
            onCommandRecognized = { command ->
                viewModel.runtime.handleVoiceCommand(command)
            },
            onUnavailable = {
                viewModel.runtime.showBubble(
                    getString(R.string.msg_voice_unavailable),
                    durationMs = 4500L,
                    speak = false,
                    forceShow = true,
                )
                viewModel.updateSettings { it.copy(voiceWakeEnabled = false) }
            },
        )
        applyImmersive()

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val hostView = LocalView.current
            val isHomeIntent = intent?.hasCategory(Intent.CATEGORY_HOME) == true

            // Avoid backing out to a blank screen when running as the default Home launcher.
            BackHandler(enabled = isHomeIntent && !uiState.isSettingsOpen) { }

            LaunchedEffect(Unit) {
                viewModel.events.collect { event ->
                    when (event) {
                        is KerfusEvent.ToastRes -> {
                            val msg = if (event.arg != null) getString(event.resId, event.arg) else getString(event.resId)
                            val duration = if (event.longDuration) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                            Toast.makeText(this@MainActivity, msg, duration).show()
                        }
                        is KerfusEvent.Haptic -> triggerHaptic(event.durationMs)
                        is KerfusEvent.SyncIcon -> {
                            LauncherIconSwitcher.sync(this@MainActivity, event.useDynamic, event.applyWithClose)
                            if (event.applyWithClose) {
                                finishAndRemoveTask()
                            }
                        }
                        KerfusEvent.RequestHomeChooser -> openHomeChooser()
                        KerfusEvent.OpenDreamSettings -> openDreamSettings()
                        KerfusEvent.RequestMicPermission -> requestMicOrEnable(manual = false)
                        KerfusEvent.RequestNotificationPermission -> requestNotificationIfNeeded()
                        KerfusEvent.RequestLocalNetworkPermission -> requestLocalNetworkIfNeeded()
                    }
                }
            }

            LaunchedEffect(uiState.settings.keepScreenOn) {
                if (uiState.settings.keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            LaunchedEffect(uiState.settings.mqttEnabled) {
                if (uiState.settings.mqttEnabled) {
                    requestLocalNetworkIfNeeded()
                }
            }

            LaunchedEffect(uiState.settings.voiceWakeEnabled, uiState.settings.wakeWords) {
                val hasMic = ContextCompat.checkSelfPermission(
                    this@MainActivity,
                    Manifest.permission.RECORD_AUDIO,
                ) == PackageManager.PERMISSION_GRANTED
                voiceController?.updateConfig(
                    isEnabled = uiState.settings.voiceWakeEnabled && hasMic,
                    rawWakeWords = uiState.settings.wakeWords,
                )
            }

            KerfusTheme(
                themeId = uiState.settings.themeId,
                oledDynamicBg = uiState.settings.oledDynamicBg,
            ) {
                val palette = LocalKerfusFacePalette.current
                LaunchedEffect(palette.isLight) {
                    val insetsCtrl = WindowCompat.getInsetsController(window, hostView)
                    insetsCtrl.isAppearanceLightStatusBars = palette.isLight
                    insetsCtrl.isAppearanceLightNavigationBars = palette.isLight
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    KerfusFaceCanvas(
                        engine = viewModel.engine,
                        poses = uiState.poses,
                        settings = uiState.settings,
                        paused = uiState.isPaused,
                        callbacks = viewModel.engineCallbacks,
                        onOpenSettings = { viewModel.setSettingsOpen(true) },
                    )
                    MessageBubbleOverlay(
                        bubble = uiState.bubble,
                        onDismiss = viewModel::dismissBubble,
                    )
                    if (uiState.isSettingsOpen) {
                        SettingsSheet(
                            state = uiState,
                            onDismiss = { viewModel.setSettingsOpen(false) },
                            onSelectExpr = { expr ->
                                val hold = if (expr == Expression.IDLE || expr == Expression.SLEEP) 0f else 4.2f
                                viewModel.selectExpression(expr, holdSec = hold, notify = true)
                            },
                            onUpdateSettings = viewModel::updateSettings,
                            onSaveHaMqttAndReconnect = viewModel::saveHaMqttAndReconnect,
                            onToggleDynamicIcon = viewModel::setDynamicIconEnabled,
                            onToggleWallpaperPalette = viewModel::toggleWallpaperPalette,
                            onToggleOledDynamicBg = viewModel::setOledDynamicBg,
                            onSelectFixedTheme = viewModel::selectFixedTheme,
                            onToggleHomeMode = viewModel::setHomeLauncherEnabled,
                            onOpenDreamSettings = viewModel::openDreamSettings,
                            onToggleKeepAlive = viewModel::setKeepAliveEnabled,
                            onToggleVoiceWake = viewModel::setVoiceWakeEnabled,
                            onTriggerVoiceTalk = { requestMicOrEnable(manual = true) },
                            onTestBubble = viewModel::testBubble,
                        )
                    }
                }
            }
        }

        handleShortcutIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShortcutIntent(intent)
    }

    private fun handleShortcutIntent(intent: Intent?) {
        val exprId = intent?.getStringExtra("expr") ?: return
        if (exprId.isNotEmpty()) {
            val expr = Expression.fromId(exprId)
            val hold = if (expr == Expression.IDLE || expr == Expression.SLEEP) 0f else 4.2f
            viewModel.selectExpression(expr, holdSec = hold, notify = true)
        }
    }

    private fun requestMicOrEnable(manual: Boolean) {
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            if (manual) voiceController?.triggerManualListen() else viewModel.onMicPermissionGranted()
        } else {
            pendingManualTalk = manual
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun requestNotificationIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun requestLocalNetworkIfNeeded() {
        // Android 17 (API 37) gates LAN IP sockets behind runtime ACCESS_LOCAL_NETWORK.
        if (Build.VERSION.SDK_INT >= 37) {
            val perm = "android.permission.ACCESS_LOCAL_NETWORK"
            val granted = ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                localNetPermissionLauncher.launch(perm)
            }
        }
    }

    private fun openHomeChooser() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                    roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_HOME))
                    return
                }
            }
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
        }
    }

    private fun openDreamSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_DREAM_SETTINGS))
        }.onFailure {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
        }
    }

    private fun applyImmersive() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onResume() {
        super.onResume()
        applyImmersive()
        accelSensor?.let { sensor ->
            sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        val sticky = registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        sticky?.let { batteryReceiver.onReceive(this, it) }
        viewModel.setPaused(false)
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
        runCatching { unregisterReceiver(batteryReceiver) }
        viewModel.resetSensors()
        viewModel.setPaused(true)
    }

    override fun onDestroy() {
        voiceController?.release()
        voiceController = null
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val rawX = event.values[0] / 9.81f
        val rawY = event.values[1] / 9.81f
        val rawZ = event.values[2] / 9.81f
        @Suppress("DEPRECATION")
        val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.rotation ?: Surface.ROTATION_90
        } else {
            windowManager.defaultDisplay.rotation
        }
        val (axG, ayG) = when (rotation) {
            Surface.ROTATION_90 -> -rawY to rawX
            Surface.ROTATION_180 -> rawX to -rawY
            Surface.ROTATION_270 -> rawY to -rawX
            else -> -rawX to rawY
        }
        viewModel.onAccelerometer(
            axG = axG,
            ayG = ayG,
            azG = rawZ,
            timestampNs = event.timestamp,
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun triggerHaptic(durationMs: Int) {
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        if (!vib.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(durationMs.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(durationMs.toLong())
            }
        } catch (_: SecurityException) {
            // Ignore if vibration blocked by device policy
        }
    }
}
