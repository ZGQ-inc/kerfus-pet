package com.zgqinc.kerfusouo.data

import com.zgqinc.kerfusouo.ui.Expression
import com.zgqinc.kerfusouo.ui.UserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale

enum class MqttStatus {
    OFF,
    CONNECTING,
    CONNECTED,
    ERROR,
}

/**
 * Bridges Kerfuś OuO with Home Assistant via MQTT Auto Discovery and the REST conversation API.
 */
class HaMqttBridge(
    private val scope: CoroutineScope,
    private val nodeId: String,
    private val onRemoteExpression: (Expression) -> Unit,
    private val onRemoteMood: (Int) -> Unit,
    private val onRemoteSwitch: (key: String, value: Boolean) -> Unit,
    private val onRemoteButton: (action: String) -> Unit,
    private val onRemoteBubble: (text: String, expr: Expression?, speakTts: Boolean?, durationMs: Long) -> Unit,
    private val onRemoteTts: (text: String) -> Unit,
    private val currentStateProvider: () -> StateSnapshot,
) {
    data class StateSnapshot(
        val expr: Expression,
        val settings: UserSettings,
        val batteryPct: Int,
        val isCharging: Boolean,
        val lastInteraction: String,
        val lastVoiceCommand: String,
    )

    private val _status = MutableStateFlow(MqttStatus.OFF)
    val status: StateFlow<MqttStatus> = _status.asStateFlow()

    private val _lastError = MutableStateFlow("")
    val lastError: StateFlow<String> = _lastError.asStateFlow()

    @Volatile private var client: MqttClient? = null
    @Volatile private var activeBaseTopic: String = "kerfus_ouo"
    @Volatile private var activeSignature: String = ""
    private var loopJob: Job? = null

    fun syncConfig(settings: UserSettings, forceReconnect: Boolean = false) {
        val cleanHost = settings.mqttHost.trim()
        val sig = listOf(
            settings.mqttEnabled, cleanHost, settings.mqttPort, settings.mqttUseTls,
            settings.mqttUsername, settings.mqttPassword, settings.mqttBaseTopic, settings.mqttDiscoveryPrefix,
        ).joinToString("|")

        if (!settings.mqttEnabled || cleanHost.isEmpty()) {
            activeSignature = ""
            stopInternal(publishOffline = true)
            _lastError.value = ""
            _status.value = MqttStatus.OFF
            return
        }
        if (!forceReconnect && sig == activeSignature && loopJob?.isActive == true) {
            return
        }
        activeSignature = sig
        // Skip publishing "offline" on reconnect so the old socket never races against the new "online".
        stopInternal(publishOffline = false)

        val base = settings.mqttBaseTopic.trim().trimEnd('/').ifEmpty { "kerfus_ouo" }
        val discovery = settings.mqttDiscoveryPrefix.trim().trimEnd('/').ifEmpty { "homeassistant" }
        activeBaseTopic = base

        loopJob = scope.launch(Dispatchers.IO) {
            var backoffMs = 2000L
            while (isActive) {
                _status.value = MqttStatus.CONNECTING
                val disconnectedSignal = kotlinx.coroutines.CompletableDeferred<Unit>()
                val mqtt = MqttClient(
                    host = cleanHost,
                    port = settings.mqttPort.coerceIn(1, 65535),
                    useTls = settings.mqttUseTls,
                    clientId = "kerfus_ouo_${nodeId}",
                    username = settings.mqttUsername.trim(),
                    password = settings.mqttPassword,
                    willTopic = "$base/status",
                    willPayload = "offline",
                    willRetain = true,
                    onMessage = { topic, payload -> handleIncoming(base, topic, payload) },
                    onDisconnected = { err ->
                        if (err != null) _lastError.value = "${err.javaClass.simpleName}: ${err.message.orEmpty()}"
                        disconnectedSignal.complete(Unit)
                    },
                )
                try {
                    mqtt.connect()
                    client = mqtt
                    backoffMs = 2000L
                    _lastError.value = ""
                    _status.value = MqttStatus.CONNECTED

                    mqtt.subscribe(
                        listOf(
                            "$base/expr/set",
                            "$base/mood/set",
                            "$base/notify/set",
                            "$base/tts/set",
                            "$base/switch/+/set",
                            "$base/button/+/set",
                        ),
                        qos = 1,
                    )
                    mqtt.publish("$base/status", "online", qos = 1, retain = true)
                    publishDiscovery(mqtt, base, discovery)
                    publishState(currentStateProvider())

                    disconnectedSignal.await()
                } catch (e: CancellationException) {
                    mqtt.disconnectGracefully()
                    throw e
                } catch (e: Throwable) {
                    _lastError.value = "${e.javaClass.simpleName}: ${e.message.orEmpty()}"
                    _status.value = MqttStatus.ERROR
                    mqtt.disconnectGracefully()
                } finally {
                    if (client === mqtt) client = null
                }

                if (!isActive) break
                _status.value = MqttStatus.ERROR
                delay(backoffMs)
                backoffMs = (backoffMs * 2L).coerceAtMost(30_000L)
            }
        }
    }

    fun publishState(snapshot: StateSnapshot) {
        val mqtt = client ?: return
        val base = activeBaseTopic
        scope.launch(Dispatchers.IO) {
            runCatching {
                val json = JSONObject().apply {
                    put("expr", snapshot.expr.id)
                    put("mood", snapshot.settings.mood)
                    put("battery", snapshot.batteryPct)
                    put("charging", if (snapshot.isCharging) "ON" else "OFF")
                    put("interaction", snapshot.lastInteraction)
                    put("voice_command", snapshot.lastVoiceCommand)
                    put("lock_emotions", if (snapshot.settings.lockEmotions) "ON" else "OFF")
                    put("keep_screen_on", if (snapshot.settings.keepScreenOn) "ON" else "OFF")
                    put("oled_dynamic_bg", if (snapshot.settings.oledDynamicBg) "ON" else "OFF")
                    put("disable_shake", if (snapshot.settings.disableShake) "ON" else "OFF")
                    put("tts_enabled", if (snapshot.settings.ttsEnabled) "ON" else "OFF")
                    put("bubble_enabled", if (snapshot.settings.bubbleEnabled) "ON" else "OFF")
                }
                mqtt.publish("$base/state", json.toString(), qos = 0, retain = true)
            }
        }
    }

    fun publishVoiceEvent(command: String, reply: String) {
        val mqtt = client ?: return
        val base = activeBaseTopic
        scope.launch(Dispatchers.IO) {
            runCatching {
                mqtt.publish("$base/voice/command", command, qos = 0, retain = false)
                if (reply.isNotBlank()) mqtt.publish("$base/voice/reply", reply, qos = 0, retain = false)
            }
        }
    }

    fun stop() {
        activeSignature = ""
        stopInternal(publishOffline = true)
        _lastError.value = ""
        _status.value = MqttStatus.OFF
    }

    private fun stopInternal(publishOffline: Boolean) {
        loopJob?.cancel()
        loopJob = null
        val c = client
        client = null
        if (c != null) {
            val base = activeBaseTopic
            scope.launch(Dispatchers.IO) {
                if (publishOffline) {
                    runCatching { c.publish("$base/status", "offline", qos = 0, retain = true) }
                }
                c.disconnectGracefully()
            }
        }
    }

    private fun handleIncoming(base: String, topic: String, payload: String) {
        val trimmed = payload.trim()
        when {
            topic == "$base/expr/set" -> {
                val expr = parseExpression(trimmed) ?: return
                onRemoteExpression(expr)
            }
            topic == "$base/mood/set" -> {
                val v = trimmed.toFloatOrNull()?.toInt()?.coerceIn(0, 20) ?: return
                onRemoteMood(v)
            }
            topic == "$base/tts/set" -> {
                if (trimmed.isNotEmpty()) onRemoteTts(trimmed)
            }
            topic == "$base/notify/set" -> {
                if (trimmed.startsWith("{")) {
                    val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return
                    val text = obj.optString("text", obj.optString("message", "")).trim()
                    val expr = obj.optString("expr", "").takeIf { it.isNotBlank() }?.let(::parseExpression)
                    val speak = if (obj.has("tts")) obj.optBoolean("tts") else null
                    val durMs = (obj.optDouble("duration", 6.0) * 1000.0).toLong().coerceIn(2000L, 20000L)
                    if (expr != null) onRemoteExpression(expr)
                    if (text.isNotEmpty()) onRemoteBubble(text, expr, speak, durMs)
                } else if (trimmed.isNotEmpty()) {
                    onRemoteBubble(trimmed, null, null, 6000L)
                }
            }
            topic.startsWith("$base/switch/") && topic.endsWith("/set") -> {
                val key = topic.removePrefix("$base/switch/").removeSuffix("/set")
                val on = trimmed.equals("ON", ignoreCase = true) || trimmed == "1" || trimmed.equals("true", ignoreCase = true)
                onRemoteSwitch(key, on)
            }
            topic.startsWith("$base/button/") && topic.endsWith("/set") -> {
                val action = topic.removePrefix("$base/button/").removeSuffix("/set")
                onRemoteButton(action)
            }
        }
    }

    private fun publishDiscovery(mqtt: MqttClient, base: String, prefix: String) {
        val dev = JSONObject().apply {
            put("identifiers", JSONArray().put("kerfus_ouo_$nodeId"))
            put("name", "Kerfuś OuO")
            put("manufacturer", "ZGQ Inc.")
            put("model", "Kerfuś OuO Android")
        }
        val avail = "$base/status"

        fun pub(component: String, objId: String, extra: JSONObject.() -> Unit) {
            val cfg = JSONObject().apply {
                put("unique_id", "kerfus_ouo_${nodeId}_$objId")
                put("availability_topic", avail)
                put("device", dev)
                extra()
            }
            mqtt.publish("$prefix/$component/kerfus_ouo_$nodeId/$objId/config", cfg.toString(), qos = 1, retain = true)
        }

        pub("select", "expression") {
            put("name", "Expression")
            put("command_topic", "$base/expr/set")
            put("state_topic", "$base/state")
            put("value_template", "{{ value_json.expr }}")
            put("options", JSONArray(Expression.entries.map { it.id }))
        }
        pub("number", "mood") {
            put("name", "Mood")
            put("command_topic", "$base/mood/set")
            put("state_topic", "$base/state")
            put("value_template", "{{ value_json.mood }}")
            put("min", 0); put("max", 20); put("step", 1)
        }
        val switches = listOf(
            "lock_emotions" to "Lock Expression",
            "keep_screen_on" to "Keep Screen On",
            "oled_dynamic_bg" to "OLED Background",
            "disable_shake" to "Disable Shake",
            "tts_enabled" to "TTS Enabled",
            "bubble_enabled" to "Message Bubbles",
        )
        for ((key, label) in switches) {
            pub("switch", key) {
                put("name", label)
                put("command_topic", "$base/switch/$key/set")
                put("state_topic", "$base/state")
                put("value_template", "{{ value_json.$key }}")
            }
        }
        pub("button", "blink") {
            put("name", "Blink")
            put("command_topic", "$base/button/blink/set")
        }
        pub("button", "dizzy") {
            put("name", "Trigger Dizzy")
            put("command_topic", "$base/button/dizzy/set")
        }
        pub("sensor", "current_expression") {
            put("name", "Current Expression")
            put("state_topic", "$base/state")
            put("value_template", "{{ value_json.expr }}")
        }
        pub("sensor", "battery") {
            put("name", "Battery")
            put("state_topic", "$base/state")
            put("value_template", "{{ value_json.battery }}")
            put("device_class", "battery")
            put("unit_of_measurement", "%")
        }
        pub("binary_sensor", "charging") {
            put("name", "Charging")
            put("state_topic", "$base/state")
            put("value_template", "{{ value_json.charging }}")
            put("device_class", "battery_charging")
        }
        pub("sensor", "last_interaction") {
            put("name", "Last Interaction")
            put("state_topic", "$base/state")
            put("value_template", "{{ value_json.interaction }}")
        }
        pub("sensor", "last_voice_command") {
            put("name", "Last Voice Command")
            put("state_topic", "$base/state")
            put("value_template", "{{ value_json.voice_command }}")
        }
    }

    companion object {
        fun parseExpression(raw: String): Expression? {
            val norm = raw.trim().lowercase(Locale.ROOT)
            return Expression.entries.firstOrNull { it.id == norm || it.name.lowercase(Locale.ROOT) == norm }
        }

        /**
         * Sends transcribed voice text to Home Assistant's built-in Conversation API
         * using the user's Long-Lived Access Token (LLAT).
         */
        fun sendConversationToHa(haUrl: String, token: String, text: String, language: String): Result<String> = runCatching {
            val base = haUrl.trim().trimEnd('/')
            require(base.isNotEmpty() && token.isNotBlank()) { "HA URL or token missing" }
            val url = URL("$base/api/conversation/process")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8000
                readTimeout = 15000
                doOutput = true
                setRequestProperty("Authorization", "Bearer ${token.trim()}")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            try {
                val payload = JSONObject().apply {
                    put("text", text)
                    put("language", language)
                }.toString().toByteArray(StandardCharsets.UTF_8)
                conn.outputStream.use { it.write(payload) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    throw IOException("HTTP $code ${body.take(120)}")
                }
                val root = JSONObject(body)
                val speech = root.optJSONObject("response")
                    ?.optJSONObject("speech")
                    ?.optJSONObject("plain")
                    ?.optString("speech")
                    .orEmpty()
                    .trim()
                speech.ifEmpty { "OK" }
            } finally {
                conn.disconnect()
            }
        }
    }
}
