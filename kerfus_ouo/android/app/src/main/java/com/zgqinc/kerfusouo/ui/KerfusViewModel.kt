package com.zgqinc.kerfusouo.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zgqinc.kerfusouo.KerfusApp
import com.zgqinc.kerfusouo.R
import com.zgqinc.kerfusouo.domain.FacePhysicsEngine
import com.zgqinc.kerfusouo.ui.theme.KerfusThemeConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Unidirectional Data Flow (MVVM) ViewModel bridging the shared Application-scoped [KerfusRuntime]
 * with the MainActivity Compose UI and headless FacePhysicsEngine.
 */
class KerfusViewModel(application: Application) : AndroidViewModel(application) {
    val runtime = (application as KerfusApp).runtime
    val engine = FacePhysicsEngine()

    private val _uiState = MutableStateFlow(KerfusUiState())
    val uiState: StateFlow<KerfusUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<KerfusEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<KerfusEvent> = _events.asSharedFlow()

    val engineCallbacks = object : FacePhysicsEngine.Callbacks {
        override fun onExpressionChanged(expr: Expression, notify: Boolean) {
            _uiState.update { it.copy(currentExpr = expr) }
            runtime.reportExpression(expr)
            if (notify && _uiState.value.settings.showToast) {
                _events.tryEmit(KerfusEvent.ToastRes(expr.labelRes))
            }
        }

        override fun onMoodChanged(newMood: Int) {
            updateSettings { it.copy(mood = newMood.coerceIn(0, 20)) }
        }

        override fun onHaptic(durationMs: Int) {
            _events.tryEmit(KerfusEvent.Haptic(durationMs))
        }

        override fun onEyePoked() {
            runtime.reportInteraction("poke_eye")
            _events.tryEmit(KerfusEvent.ToastRes(R.string.toast_poked_eye))
        }
    }

    init {
        runtime.ensureInitialized()
        viewModelScope.launch {
            runtime.settings.collect { settings ->
                _uiState.update { it.copy(settings = settings) }
            }
        }
        viewModelScope.launch {
            runtime.poses.collect { poses ->
                _uiState.update { it.copy(poses = poses) }
            }
        }
        viewModelScope.launch {
            runtime.mqttStatus.collect { status ->
                _uiState.update { it.copy(mqttStatus = status) }
            }
        }
        viewModelScope.launch {
            runtime.mqttError.collect { err ->
                _uiState.update { it.copy(mqttError = err) }
            }
        }
        viewModelScope.launch {
            runtime.bubble.collect { bubble ->
                _uiState.update { it.copy(bubble = bubble) }
            }
        }
        viewModelScope.launch {
            runtime.battery.collect { (pct, chg) ->
                _uiState.update { it.copy(batteryPct = pct, isCharging = chg) }
            }
        }
        viewModelScope.launch {
            runtime.loadErrors.collect { msg ->
                _events.tryEmit(KerfusEvent.ToastRes(R.string.toast_load_failed, arg = msg))
            }
        }
        viewModelScope.launch {
            runtime.remoteActions.collect { action ->
                val state = _uiState.value
                when (action) {
                    is RemoteAction.SetExpr -> engine.setExpression(
                        action.expr,
                        state.poses,
                        state.settings,
                        engineCallbacks,
                        action.holdSec,
                        notify = false,
                        paused = state.isPaused,
                        style = FacePhysicsEngine.TransitionStyle.SNAPPY,
                    )
                    RemoteAction.Blink -> engine.onTapBackground()
                    RemoteAction.Dizzy -> engine.setExpression(
                        Expression.DIZZY,
                        state.poses,
                        state.settings,
                        engineCallbacks,
                        holdSec = 4.2f,
                        notify = false,
                        paused = state.isPaused,
                        style = FacePhysicsEngine.TransitionStyle.SNAPPY,
                    )
                }
            }
        }
        viewModelScope.launch {
            delay(150L)
            // Startup icon sync is idempotent and must never close the app.
            _events.tryEmit(KerfusEvent.SyncIcon(runtime.settings.value.useDynamicIcon, applyWithClose = false))
        }
    }

    fun updateSettings(transform: (UserSettings) -> UserSettings) {
        runtime.updateSettings(transform)
    }

    fun toggleWallpaperPalette() {
        if (!KerfusThemeConfig.isDynamicSupported) return
        updateSettings { cur ->
            if (cur.themeId == KerfusThemeConfig.DYNAMIC_ID) {
                cur.copy(themeId = cur.lastFixedThemeId.ifEmpty { KerfusThemeConfig.CLASSIC_ID })
            } else {
                cur.copy(themeId = KerfusThemeConfig.DYNAMIC_ID, lastFixedThemeId = cur.themeId)
            }
        }
    }

    fun setDynamicIconEnabled(enabled: Boolean) {
        if (!KerfusThemeConfig.isDynamicSupported) return
        val state = _uiState.value
        if (state.isApplyingIcon || state.settings.useDynamicIcon == enabled) return
        val next = state.settings.copy(useDynamicIcon = enabled)
        _uiState.update { it.copy(settings = next, isApplyingIcon = true) }
        viewModelScope.launch {
            runtime.saveSettingsNow(next)
            // Always show this warning regardless of the interaction showToast toggle.
            _events.emit(KerfusEvent.ToastRes(R.string.toast_icon_applying_close, longDuration = true))
            delay(ICON_APPLY_DELAY_MS)
            _events.emit(KerfusEvent.SyncIcon(useDynamic = enabled, applyWithClose = true))
        }
    }

    fun setHomeLauncherEnabled(enabled: Boolean) {
        updateSettings { it.copy(enableHomeLauncher = enabled) }
        if (enabled) {
            _events.tryEmit(KerfusEvent.RequestHomeChooser)
        }
    }

    fun openDreamSettings() {
        _events.tryEmit(KerfusEvent.OpenDreamSettings)
    }

    fun setKeepAliveEnabled(enabled: Boolean) {
        updateSettings { it.copy(backgroundKeepAlive = enabled) }
        if (enabled) {
            _events.tryEmit(KerfusEvent.RequestNotificationPermission)
        }
    }

    fun setVoiceWakeEnabled(enabled: Boolean) {
        if (enabled) {
            _events.tryEmit(KerfusEvent.RequestMicPermission)
        } else {
            updateSettings { it.copy(voiceWakeEnabled = false) }
        }
    }

    fun onMicPermissionGranted() {
        updateSettings { it.copy(voiceWakeEnabled = true) }
    }

    fun onMicPermissionDenied() {
        updateSettings { it.copy(voiceWakeEnabled = false) }
        runtime.showBubble(
            getApplication<Application>().getString(R.string.msg_mic_denied),
            durationMs = 4500L,
            speak = false,
            forceShow = true,
        )
    }

    fun saveHaMqttAndReconnect(transform: (UserSettings) -> UserSettings) {
        _events.tryEmit(KerfusEvent.RequestLocalNetworkPermission)
        runtime.updateSettingsAndReconnect(transform)
    }

    fun onLocalNetworkGranted() {
        runtime.reconnectMqtt()
    }

    fun testBubble() {
        val text = getApplication<Application>().getString(R.string.msg_test_bubble)
        runtime.showBubble(text, durationMs = 5000L, speak = _uiState.value.settings.ttsEnabled, forceShow = true)
    }

    fun dismissBubble() = runtime.dismissBubble()

    fun selectFixedTheme(themeId: String) {
        updateSettings { it.copy(themeId = themeId, lastFixedThemeId = themeId) }
    }

    fun setOledDynamicBg(enabled: Boolean) {
        updateSettings { it.copy(oledDynamicBg = enabled) }
    }

    fun selectExpression(expr: Expression, holdSec: Float = 0f, notify: Boolean = true) {
        val state = _uiState.value
        engine.setExpression(
            expr,
            state.poses,
            state.settings,
            engineCallbacks,
            holdSec,
            notify,
            state.isPaused,
            FacePhysicsEngine.TransitionStyle.SNAPPY,
        )
    }

    fun setSettingsOpen(open: Boolean) {
        _uiState.update { it.copy(isSettingsOpen = open) }
    }

    fun setPaused(paused: Boolean) {
        _uiState.update { it.copy(isPaused = paused) }
    }

    fun onAccelerometer(axG: Float, ayG: Float, azG: Float, timestampNs: Long) {
        val state = _uiState.value
        engine.onAccelerometer(axG, ayG, azG, timestampNs, state.poses, state.settings, engineCallbacks)
    }

    fun resetSensors() {
        engine.resetSensors()
    }

    fun reportBattery(pct: Int, charging: Boolean) {
        runtime.reportBattery(pct, charging)
    }

    private companion object {
        const val ICON_APPLY_DELAY_MS = 950L
    }
}
