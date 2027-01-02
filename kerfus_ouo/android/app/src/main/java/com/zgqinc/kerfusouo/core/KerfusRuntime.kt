package com.zgqinc.kerfusouo.core

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import com.zgqinc.kerfusouo.R
import com.zgqinc.kerfusouo.data.HaMqttBridge
import com.zgqinc.kerfusouo.data.KerfusPoseBundle
import com.zgqinc.kerfusouo.data.KerfusPoseRepository
import com.zgqinc.kerfusouo.data.MqttStatus
import com.zgqinc.kerfusouo.data.SettingsRepository
import com.zgqinc.kerfusouo.data.TtsSpeaker
import com.zgqinc.kerfusouo.service.KerfusKeepAliveService
import com.zgqinc.kerfusouo.ui.BubbleMessage
import com.zgqinc.kerfusouo.ui.Expression
import com.zgqinc.kerfusouo.ui.RemoteAction
import com.zgqinc.kerfusouo.ui.UserSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Shared Application-scoped runtime so MainActivity, DreamService, and KerfusKeepAliveService
 * reuse ONE MQTT connection, DataStore instance, TTS engine, and pose bundle.
 */
class KerfusRuntime(private val app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settingsRepo = SettingsRepository(app)
    val poseRepo = KerfusPoseRepository(app)
    val ttsSpeaker = TtsSpeaker(app)

    private val _settings = MutableStateFlow(UserSettings())
    val settings: StateFlow<UserSettings> = _settings.asStateFlow()

    private val _poses = MutableStateFlow<KerfusPoseBundle?>(null)
    val poses: StateFlow<KerfusPoseBundle?> = _poses.asStateFlow()

    private val _currentExpr = MutableStateFlow(Expression.IDLE)
    val currentExpr: StateFlow<Expression> = _currentExpr.asStateFlow()

    private val _bubble = MutableStateFlow<BubbleMessage?>(null)
    val bubble: StateFlow<BubbleMessage?> = _bubble.asStateFlow()

    private val _battery = MutableStateFlow(-1 to false)
    val battery: StateFlow<Pair<Int, Boolean>> = _battery.asStateFlow()

    private val _remoteActions = MutableSharedFlow<RemoteAction>(extraBufferCapacity = 16)
    val remoteActions: SharedFlow<RemoteAction> = _remoteActions.asSharedFlow()

    private val _loadErrors = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val loadErrors: SharedFlow<String> = _loadErrors.asSharedFlow()

    @Volatile private var lastInteraction: String = "idle"
    @Volatile private var lastVoiceCommand: String = ""
    @Volatile private var lastChargingState: Boolean? = null
    @Volatile private var lastLowBatteryAlerted = false
    @Volatile private var lastFullBatteryAlerted = false
    private val bubbleIdGen = AtomicLong(1L)
    private var bubbleDismissJob: Job? = null
    private var statePublishJob: Job? = null
    private var initialized = false

    private val nodeId: String by lazy {
        val raw = Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID).orEmpty()
        raw.takeLast(8).ifEmpty { "device" }
    }

    val mqttBridge = HaMqttBridge(
        scope = scope,
        nodeId = nodeId,
        onRemoteExpression = { expr ->
            _remoteActions.tryEmit(RemoteAction.SetExpr(expr))
        },
        onRemoteMood = { mood ->
            updateSettings { it.copy(mood = mood) }
        },
        onRemoteSwitch = { key, value ->
            updateSettings { cur ->
                when (key) {
                    "lock_emotions" -> cur.copy(lockEmotions = value)
                    "keep_screen_on" -> cur.copy(keepScreenOn = value)
                    "oled_dynamic_bg" -> cur.copy(oledDynamicBg = value)
                    "disable_shake" -> cur.copy(disableShake = value)
                    "tts_enabled" -> cur.copy(ttsEnabled = value)
                    "bubble_enabled" -> cur.copy(bubbleEnabled = value)
                    else -> cur
                }
            }
        },
        onRemoteButton = { action ->
            when (action) {
                "blink" -> _remoteActions.tryEmit(RemoteAction.Blink)
                "dizzy" -> _remoteActions.tryEmit(RemoteAction.Dizzy)
            }
        },
        onRemoteBubble = { text, _, speakTts, durMs ->
            showBubble(text, durMs, speak = speakTts ?: _settings.value.ttsEnabled)
        },
        onRemoteTts = { text ->
            ttsSpeaker.speak(text)
        },
        currentStateProvider = ::snapshot,
    )

    val mqttStatus: StateFlow<MqttStatus> = mqttBridge.status
    val mqttError: StateFlow<String> = mqttBridge.lastError

    fun ensureInitialized() {
        if (initialized) return
        initialized = true
        scope.launch {
            val loaded = settingsRepo.settingsFlow.first()
            _settings.value = loaded
            syncHomeAlias(loaded.enableHomeLauncher)
            mqttBridge.syncConfig(loaded)
            if (loaded.backgroundKeepAlive) {
                startKeepAliveService()
            }
        }
        scope.launch {
            runCatching { poseRepo.loadPoses() }
                .onSuccess { bundle -> _poses.value = bundle }
                .onFailure { err -> _loadErrors.tryEmit(err.message.orEmpty()) }
        }
    }

    fun updateSettings(transform: (UserSettings) -> UserSettings) =
        applySettingsUpdate(transform, forceMqttReconnect = false)

    fun updateSettingsAndReconnect(transform: (UserSettings) -> UserSettings) =
        applySettingsUpdate(transform, forceMqttReconnect = true)

    private fun applySettingsUpdate(transform: (UserSettings) -> UserSettings, forceMqttReconnect: Boolean) {
        val prev = _settings.value
        val next = transform(prev)
        if (next == prev && !forceMqttReconnect) return
        _settings.value = next
        if (next.enableHomeLauncher != prev.enableHomeLauncher) {
            syncHomeAlias(next.enableHomeLauncher)
        }
        if (next.backgroundKeepAlive != prev.backgroundKeepAlive) {
            if (next.backgroundKeepAlive) startKeepAliveService() else stopKeepAliveService()
        }
        mqttBridge.syncConfig(next, forceReconnect = forceMqttReconnect)
        scheduleStatePublish()
        scope.launch {
            settingsRepo.save(next)
        }
    }

    suspend fun saveSettingsNow(next: UserSettings) {
        _settings.value = next
        settingsRepo.save(next)
    }

    fun reconnectMqtt() {
        mqttBridge.syncConfig(_settings.value, forceReconnect = true)
    }

    fun reportExpression(expr: Expression) {
        if (_currentExpr.value == expr) return
        _currentExpr.value = expr
        scheduleStatePublish()
    }

    fun reportInteraction(tag: String) {
        lastInteraction = tag
        scheduleStatePublish()
    }

    fun reportBattery(pct: Int, charging: Boolean) {
        val prev = _battery.value
        _battery.value = pct to charging
        if (prev.first != pct || prev.second != charging) {
            scheduleStatePublish()
        }
        val curSettings = _settings.value
        if (!curSettings.batteryLinkEnabled || pct < 0) {
            lastChargingState = charging
            return
        }
        val prevCharging = lastChargingState
        lastChargingState = charging
        if (prevCharging == false && charging) {
            lastLowBatteryAlerted = false
            _remoteActions.tryEmit(RemoteAction.SetExpr(Expression.HAPPY_4, holdSec = 3.2f))
        } else if (charging && pct >= 95 && !lastFullBatteryAlerted) {
            lastFullBatteryAlerted = true
            _remoteActions.tryEmit(RemoteAction.SetExpr(Expression.HAPPY_3, holdSec = 3.6f))
        } else if (!charging && pct <= 15 && !lastLowBatteryAlerted) {
            lastLowBatteryAlerted = true
            lastFullBatteryAlerted = false
            _remoteActions.tryEmit(RemoteAction.SetExpr(Expression.ANGRY_1, holdSec = 3.8f))
        } else if (pct in 20..90) {
            lastLowBatteryAlerted = false
            lastFullBatteryAlerted = false
        }
    }

    fun showBubble(text: String, durationMs: Long = 6000L, speak: Boolean = false, forceShow: Boolean = false) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (forceShow || _settings.value.bubbleEnabled) {
            val id = bubbleIdGen.getAndIncrement()
            _bubble.value = BubbleMessage(id = id, text = clean, durationMs = durationMs)
            bubbleDismissJob?.cancel()
            bubbleDismissJob = scope.launch {
                delay(durationMs)
                if (_bubble.value?.id == id) _bubble.value = null
            }
        }
        if (speak) {
            ttsSpeaker.speak(clean)
        }
    }

    fun dismissBubble() {
        bubbleDismissJob?.cancel()
        _bubble.value = null
    }

    fun handleVoiceCommand(command: String) {
        val clean = command.trim()
        if (clean.isEmpty()) return
        lastVoiceCommand = clean
        scheduleStatePublish()
        val cur = _settings.value
        if (cur.haUrl.isBlank() || cur.haToken.isBlank()) {
            showBubble(app.getString(R.string.msg_ha_unconfigured), durationMs = 5500L, speak = cur.ttsEnabled, forceShow = true)
            return
        }
        showBubble(app.getString(R.string.msg_thinking), durationMs = 10_000L, speak = false, forceShow = true)
        _remoteActions.tryEmit(RemoteAction.SetExpr(Expression.HAPPY_2, holdSec = 2.8f))
        scope.launch(Dispatchers.IO) {
            val lang = if (Locale.getDefault().language.startsWith("zh")) "zh" else "en"
            val result = HaMqttBridge.sendConversationToHa(cur.haUrl, cur.haToken, clean, lang)
            result.onSuccess { reply ->
                mqttBridge.publishVoiceEvent(clean, reply)
                showBubble(reply, durationMs = 7000L, speak = _settings.value.ttsEnabled)
                _remoteActions.tryEmit(RemoteAction.SetExpr(Expression.HAPPY_1, holdSec = 3.0f))
            }.onFailure { err ->
                val msg = app.getString(R.string.msg_ha_error, err.message ?: "unknown")
                mqttBridge.publishVoiceEvent(clean, msg)
                showBubble(msg, durationMs = 6500L, speak = false, forceShow = true)
                _remoteActions.tryEmit(RemoteAction.SetExpr(Expression.ANGRY_1, holdSec = 2.8f))
            }
        }
    }

    fun syncHomeAlias(enabled: Boolean) {
        val pm = app.packageManager
        val comp = ComponentName(app, HOME_ALIAS)
        val cur = pm.getComponentEnabledSetting(comp)
        val matches = if (enabled) {
            cur == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            cur == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                cur == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }
        if (!matches) {
            val target = if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            pm.setComponentEnabledSetting(comp, target, PackageManager.DONT_KILL_APP)
        }
    }

    fun startKeepAliveService() {
        val intent = Intent(app, KerfusKeepAliveService::class.java)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                app.startForegroundService(intent)
            } else {
                app.startService(intent)
            }
        }
    }

    fun stopKeepAliveService() {
        runCatching {
            app.stopService(Intent(app, KerfusKeepAliveService::class.java))
        }
    }

    private fun scheduleStatePublish() {
        statePublishJob?.cancel()
        statePublishJob = scope.launch {
            delay(160L)
            mqttBridge.publishState(snapshot())
        }
    }

    private fun snapshot(): HaMqttBridge.StateSnapshot {
        val (pct, chg) = _battery.value
        return HaMqttBridge.StateSnapshot(
            expr = _currentExpr.value,
            settings = _settings.value,
            batteryPct = pct,
            isCharging = chg,
            lastInteraction = lastInteraction,
            lastVoiceCommand = lastVoiceCommand,
        )
    }

    companion object {
        const val HOME_ALIAS = "com.zgqinc.kerfusouo.LauncherHome"
    }
}
