package com.zgqinc.kerfusouo.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/**
 * Compact pure-Kotlin MQTT 3.1.1 client over TCP/TLS with LWT, QoS 0/1 publish,
 * subscribe, and keepalive PINGREQ. Avoids abandoned Android Paho service crashes.
 */
class MqttClient(
    private val host: String,
    private val port: Int,
    private val useTls: Boolean,
    private val clientId: String,
    private val username: String = "",
    private val password: String = "",
    private val keepAliveSec: Int = 30,
    private val willTopic: String = "",
    private val willPayload: String = "",
    private val willRetain: Boolean = true,
    private val onMessage: (topic: String, payload: String) -> Unit,
    private val onDisconnected: (Throwable?) -> Unit,
) {
    private val writeLock = Any()
    private val packetIdGen = AtomicInteger(1)
    private val closed = AtomicBoolean(false)
    @Volatile private var socket: Socket? = null
    @Volatile private var outStream: BufferedOutputStream? = null
    private var readerThread: Thread? = null
    private var pingThread: Thread? = null

    val isConnected: Boolean
        get() = !closed.get() && socket?.isConnected == true && socket?.isClosed == false

    @Throws(IOException::class)
    fun connect(connectTimeoutMs: Int = 8000) {
        val raw = if (useTls) {
            SSLSocketFactory.getDefault().createSocket()
        } else {
            Socket()
        }
        raw.connect(InetSocketAddress(host, port), connectTimeoutMs)
        raw.soTimeout = keepAliveSec * 2000
        raw.tcpNoDelay = true
        val input = DataInputStream(BufferedInputStream(raw.getInputStream()))
        val output = BufferedOutputStream(raw.getOutputStream())
        socket = raw
        outStream = output

        sendConnect(output)
        val connAckType = input.readUnsignedByte()
        val remLen = readRemainingLength(input)
        if ((connAckType and 0xF0) != 0x20 || remLen != 2) {
            raw.close()
            throw IOException("Invalid MQTT CONNACK header: 0x${connAckType.toString(16)} len=$remLen")
        }
        input.readUnsignedByte() // session present flags
        val returnCode = input.readUnsignedByte()
        if (returnCode != 0) {
            raw.close()
            throw IOException("MQTT broker rejected CONNECT (code=$returnCode)")
        }

        readerThread = thread(isDaemon = true, name = "kerfus-mqtt-rx") {
            readLoop(input)
        }
        pingThread = thread(isDaemon = true, name = "kerfus-mqtt-ping") {
            pingLoop()
        }
    }

    fun subscribe(topics: List<String>, qos: Int = 0) {
        if (topics.isEmpty() || closed.get()) return
        val pktId = nextPacketId()
        val body = ByteArrayOutputStream()
        body.write((pktId shr 8) and 0xFF)
        body.write(pktId and 0xFF)
        for (topic in topics) {
            writeUtf8(body, topic)
            body.write(qos and 0x03)
        }
        writePacket(0x82, body.toByteArray())
    }

    fun publish(topic: String, payload: String, qos: Int = 0, retain: Boolean = false) {
        if (closed.get()) return
        val flags = ((qos and 0x03) shl 1) or (if (retain) 0x01 else 0x00)
        val body = ByteArrayOutputStream()
        writeUtf8(body, topic)
        if (qos > 0) {
            val pktId = nextPacketId()
            body.write((pktId shr 8) and 0xFF)
            body.write(pktId and 0xFF)
        }
        body.write(payload.toByteArray(StandardCharsets.UTF_8))
        writePacket(0x30 or flags, body.toByteArray())
    }

    fun disconnectGracefully() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { writePacket(0xE0, ByteArray(0)) }
        runCatching { socket?.close() }
        socket = null
        outStream = null
    }

    private fun sendConnect(output: BufferedOutputStream) {
        val body = ByteArrayOutputStream()
        // Protocol Name "MQTT" + Level 4 (3.1.1)
        writeUtf8(body, "MQTT")
        body.write(0x04)

        var connectFlags = 0x02 // clean session
        val hasWill = willTopic.isNotBlank()
        val hasUser = username.isNotBlank()
        val hasPass = hasUser && password.isNotEmpty()
        if (hasWill) {
            connectFlags = connectFlags or 0x04
            if (willRetain) connectFlags = connectFlags or 0x20
        }
        if (hasUser) connectFlags = connectFlags or 0x80
        if (hasPass) connectFlags = connectFlags or 0x40
        body.write(connectFlags)

        body.write((keepAliveSec shr 8) and 0xFF)
        body.write(keepAliveSec and 0xFF)

        writeUtf8(body, clientId)
        if (hasWill) {
            writeUtf8(body, willTopic)
            writeUtf8(body, willPayload)
        }
        if (hasUser) writeUtf8(body, username)
        if (hasPass) writeUtf8(body, password)

        val payload = body.toByteArray()
        synchronized(writeLock) {
            output.write(0x10)
            writeRemainingLength(output, payload.size)
            output.write(payload)
            output.flush()
        }
    }

    private fun writePacket(header: Int, body: ByteArray) {
        val output = outStream ?: return
        synchronized(writeLock) {
            output.write(header)
            writeRemainingLength(output, body.size)
            if (body.isNotEmpty()) output.write(body)
            output.flush()
        }
    }

    private fun readLoop(input: DataInputStream) {
        var error: Throwable? = null
        try {
            while (!closed.get()) {
                val first = input.readUnsignedByte()
                val packetType = first and 0xF0
                val qos = (first shr 1) and 0x03
                val remLen = readRemainingLength(input)
                val data = ByteArray(remLen)
                if (remLen > 0) input.readFully(data)

                if (packetType == 0x30) { // PUBLISH
                    var idx = 0
                    if (data.size < 2) continue
                    val tLen = ((data[idx].toInt() and 0xFF) shl 8) or (data[idx + 1].toInt() and 0xFF)
                    idx += 2
                    if (idx + tLen > data.size) continue
                    val topic = String(data, idx, tLen, StandardCharsets.UTF_8)
                    idx += tLen
                    if (qos > 0) {
                        if (idx + 2 > data.size) continue
                        val pktIdHi = data[idx].toInt() and 0xFF
                        val pktIdLo = data[idx + 1].toInt() and 0xFF
                        idx += 2
                        if (qos == 1) {
                            runCatching { writePacket(0x40, byteArrayOf(pktIdHi.toByte(), pktIdLo.toByte())) }
                        }
                    }
                    val payload = String(data, idx, data.size - idx, StandardCharsets.UTF_8)
                    runCatching { onMessage(topic, payload) }
                }
            }
        } catch (e: Throwable) {
            if (!closed.get() && e !is EOFException) {
                error = e
            } else if (!closed.get()) {
                error = e
            }
        } finally {
            val wasOpen = closed.compareAndSet(false, true)
            runCatching { socket?.close() }
            socket = null
            outStream = null
            if (wasOpen) onDisconnected(error)
        }
    }

    private fun pingLoop() {
        val intervalMs = (keepAliveSec * 1000L * 2L / 3L).coerceAtLeast(5000L)
        while (!closed.get()) {
            try {
                Thread.sleep(intervalMs)
            } catch (_: InterruptedException) {
                return
            }
            if (closed.get()) return
            try {
                writePacket(0xC0, ByteArray(0))
            } catch (_: IOException) {
                runCatching { socket?.close() }
                return
            }
        }
    }

    private fun nextPacketId(): Int {
        val next = packetIdGen.getAndIncrement() and 0xFFFF
        return if (next == 0) 1 else next
    }

    companion object {
        internal fun encodeRemainingLength(value: Int): ByteArray {
            var x = value
            val out = ByteArrayOutputStream(4)
            do {
                var digit = x % 128
                x /= 128
                if (x > 0) digit = digit or 0x80
                out.write(digit)
            } while (x > 0)
            return out.toByteArray()
        }

        private fun writeRemainingLength(out: BufferedOutputStream, value: Int) {
            out.write(encodeRemainingLength(value))
        }

        private fun readRemainingLength(input: DataInputStream): Int {
            var multiplier = 1
            var value = 0
            var count = 0
            do {
                val encoded = input.readUnsignedByte()
                value += (encoded and 127) * multiplier
                multiplier *= 128
                count++
                if (count > 4) throw IOException("Malformed MQTT remaining length")
            } while ((encoded and 128) != 0)
            return value
        }

        private fun writeUtf8(out: ByteArrayOutputStream, text: String) {
            val bytes = text.toByteArray(StandardCharsets.UTF_8)
            out.write((bytes.size shr 8) and 0xFF)
            out.write(bytes.size and 0xFF)
            out.write(bytes)
        }
    }
}
