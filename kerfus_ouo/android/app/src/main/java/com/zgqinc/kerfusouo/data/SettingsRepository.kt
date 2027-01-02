package com.zgqinc.kerfusouo.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.zgqinc.kerfusouo.ui.UserSettings
import com.zgqinc.kerfusouo.ui.theme.KerfusThemeConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.kerfusDataStore: DataStore<Preferences> by preferencesDataStore(name = "kerfus_ouo_settings")

/**
 * Persists user preferences asynchronously via Jetpack DataStore Preferences.
 * Excluded from Android cloud backup via backup_rules.xml / data_extraction_rules.xml.
 */
class SettingsRepository(private val appContext: Context) {

    val settingsFlow: Flow<UserSettings> = appContext.kerfusDataStore.data.map { prefs ->
        val rawTheme = prefs[Keys.THEME_ID] ?: KerfusThemeConfig.CLASSIC_ID
        val resolvedTheme = if (rawTheme == KerfusThemeConfig.DYNAMIC_ID && !KerfusThemeConfig.isDynamicSupported) {
            KerfusThemeConfig.CLASSIC_ID
        } else {
            rawTheme
        }
        val rawDynamicIcon = prefs[Keys.USE_DYNAMIC_ICON] ?: false
        UserSettings(
            lockEmotions = prefs[Keys.LOCK_EMOTIONS] ?: false,
            staticMood = prefs[Keys.STATIC_MOOD] ?: false,
            disableMouthStretch = prefs[Keys.DISABLE_MOUTH_STRETCH] ?: false,
            disableTiltWink = prefs[Keys.DISABLE_TILT_WINK] ?: false,
            disableShake = prefs[Keys.DISABLE_SHAKE] ?: false,
            allowSleep = prefs[Keys.ALLOW_SLEEP] ?: true,
            keepScreenOn = prefs[Keys.KEEP_SCREEN_ON] ?: true,
            batteryLinkEnabled = prefs[Keys.BATTERY_LINK_ENABLED] ?: false,
            hideCornerBtn = prefs[Keys.HIDE_CORNER_BTN] ?: false,
            showToast = prefs[Keys.SHOW_TOAST] ?: false,
            mood = (prefs[Keys.MOOD] ?: 0).coerceIn(0, 20),
            themeId = resolvedTheme,
            lastFixedThemeId = prefs[Keys.LAST_FIXED_THEME_ID] ?: KerfusThemeConfig.CLASSIC_ID,
            useDynamicIcon = rawDynamicIcon && KerfusThemeConfig.isDynamicSupported,
            oledDynamicBg = prefs[Keys.OLED_DYNAMIC_BG] ?: false,
            enableHomeLauncher = prefs[Keys.ENABLE_HOME_LAUNCHER] ?: false,
            backgroundKeepAlive = prefs[Keys.BACKGROUND_KEEP_ALIVE] ?: false,
            mqttEnabled = prefs[Keys.MQTT_ENABLED] ?: false,
            mqttHost = prefs[Keys.MQTT_HOST] ?: "",
            mqttPort = (prefs[Keys.MQTT_PORT] ?: 1883).coerceIn(1, 65535),
            mqttUseTls = prefs[Keys.MQTT_USE_TLS] ?: false,
            mqttUsername = prefs[Keys.MQTT_USERNAME] ?: "",
            mqttPassword = prefs[Keys.MQTT_PASSWORD] ?: "",
            mqttBaseTopic = prefs[Keys.MQTT_BASE_TOPIC]?.ifBlank { "kerfus_ouo" } ?: "kerfus_ouo",
            mqttDiscoveryPrefix = prefs[Keys.MQTT_DISCOVERY_PREFIX]?.ifBlank { "homeassistant" } ?: "homeassistant",
            haUrl = prefs[Keys.HA_URL] ?: "",
            haToken = prefs[Keys.HA_TOKEN] ?: "",
            bubbleEnabled = prefs[Keys.BUBBLE_ENABLED] ?: true,
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: false,
            voiceWakeEnabled = prefs[Keys.VOICE_WAKE_ENABLED] ?: false,
            wakeWords = prefs[Keys.WAKE_WORDS]?.ifBlank { VoiceWakeController.DEFAULT_WAKE_WORDS }
                ?: VoiceWakeController.DEFAULT_WAKE_WORDS,
        )
    }

    suspend fun save(settings: UserSettings) {
        appContext.kerfusDataStore.edit { prefs ->
            prefs[Keys.LOCK_EMOTIONS] = settings.lockEmotions
            prefs[Keys.STATIC_MOOD] = settings.staticMood
            prefs[Keys.DISABLE_MOUTH_STRETCH] = settings.disableMouthStretch
            prefs[Keys.DISABLE_TILT_WINK] = settings.disableTiltWink
            prefs[Keys.DISABLE_SHAKE] = settings.disableShake
            prefs[Keys.ALLOW_SLEEP] = settings.allowSleep
            prefs[Keys.KEEP_SCREEN_ON] = settings.keepScreenOn
            prefs[Keys.BATTERY_LINK_ENABLED] = settings.batteryLinkEnabled
            prefs[Keys.HIDE_CORNER_BTN] = settings.hideCornerBtn
            prefs[Keys.SHOW_TOAST] = settings.showToast
            prefs[Keys.MOOD] = settings.mood.coerceIn(0, 20)
            prefs[Keys.THEME_ID] = settings.themeId
            prefs[Keys.LAST_FIXED_THEME_ID] = settings.lastFixedThemeId
            prefs[Keys.USE_DYNAMIC_ICON] = settings.useDynamicIcon
            prefs[Keys.OLED_DYNAMIC_BG] = settings.oledDynamicBg
            prefs[Keys.ENABLE_HOME_LAUNCHER] = settings.enableHomeLauncher
            prefs[Keys.BACKGROUND_KEEP_ALIVE] = settings.backgroundKeepAlive
            prefs[Keys.MQTT_ENABLED] = settings.mqttEnabled
            prefs[Keys.MQTT_HOST] = settings.mqttHost.trim()
            prefs[Keys.MQTT_PORT] = settings.mqttPort.coerceIn(1, 65535)
            prefs[Keys.MQTT_USE_TLS] = settings.mqttUseTls
            prefs[Keys.MQTT_USERNAME] = settings.mqttUsername.trim()
            prefs[Keys.MQTT_PASSWORD] = settings.mqttPassword
            prefs[Keys.MQTT_BASE_TOPIC] = settings.mqttBaseTopic.trim().ifEmpty { "kerfus_ouo" }
            prefs[Keys.MQTT_DISCOVERY_PREFIX] = settings.mqttDiscoveryPrefix.trim().ifEmpty { "homeassistant" }
            prefs[Keys.HA_URL] = settings.haUrl.trim()
            prefs[Keys.HA_TOKEN] = settings.haToken.trim()
            prefs[Keys.BUBBLE_ENABLED] = settings.bubbleEnabled
            prefs[Keys.TTS_ENABLED] = settings.ttsEnabled
            prefs[Keys.VOICE_WAKE_ENABLED] = settings.voiceWakeEnabled
            prefs[Keys.WAKE_WORDS] = settings.wakeWords.trim().ifEmpty { VoiceWakeController.DEFAULT_WAKE_WORDS }
        }
    }

    private object Keys {
        val LOCK_EMOTIONS = booleanPreferencesKey("lock_emotions")
        val STATIC_MOOD = booleanPreferencesKey("static_mood")
        val DISABLE_MOUTH_STRETCH = booleanPreferencesKey("disable_mouth_stretch")
        val DISABLE_TILT_WINK = booleanPreferencesKey("disable_tilt_wink")
        val DISABLE_SHAKE = booleanPreferencesKey("disable_shake")
        val ALLOW_SLEEP = booleanPreferencesKey("allow_sleep")
        val KEEP_SCREEN_ON = booleanPreferencesKey("keep_screen_on")
        val BATTERY_LINK_ENABLED = booleanPreferencesKey("battery_link_enabled")
        val HIDE_CORNER_BTN = booleanPreferencesKey("hide_corner_btn")
        val SHOW_TOAST = booleanPreferencesKey("show_toast")
        val MOOD = intPreferencesKey("mood")
        val THEME_ID = stringPreferencesKey("theme_id")
        val LAST_FIXED_THEME_ID = stringPreferencesKey("last_fixed_theme_id")
        val USE_DYNAMIC_ICON = booleanPreferencesKey("use_dynamic_icon")
        val OLED_DYNAMIC_BG = booleanPreferencesKey("oled_dynamic_bg")
        val ENABLE_HOME_LAUNCHER = booleanPreferencesKey("enable_home_launcher")
        val BACKGROUND_KEEP_ALIVE = booleanPreferencesKey("background_keep_alive")
        val MQTT_ENABLED = booleanPreferencesKey("mqtt_enabled")
        val MQTT_HOST = stringPreferencesKey("mqtt_host")
        val MQTT_PORT = intPreferencesKey("mqtt_port")
        val MQTT_USE_TLS = booleanPreferencesKey("mqtt_use_tls")
        val MQTT_USERNAME = stringPreferencesKey("mqtt_username")
        val MQTT_PASSWORD = stringPreferencesKey("mqtt_password")
        val MQTT_BASE_TOPIC = stringPreferencesKey("mqtt_base_topic")
        val MQTT_DISCOVERY_PREFIX = stringPreferencesKey("mqtt_discovery_prefix")
        val HA_URL = stringPreferencesKey("ha_url")
        val HA_TOKEN = stringPreferencesKey("ha_token")
        val BUBBLE_ENABLED = booleanPreferencesKey("bubble_enabled")
        val TTS_ENABLED = booleanPreferencesKey("tts_enabled")
        val VOICE_WAKE_ENABLED = booleanPreferencesKey("voice_wake_enabled")
        val WAKE_WORDS = stringPreferencesKey("wake_words")
    }
}
