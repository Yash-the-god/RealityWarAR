package com.realitywar.ar.net

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pure-Kotlin RFC-3.1.1 MQTT-over-WSS client built on OkHttp3.
 * Enables instant ₹0 4G/5G/Wi-Fi online multiplayer anywhere — NO HOTSPOT, NO IP, NO SERVER SETUP!
 */
class CloudMqttRelayClient(
    private val clientId: String,
    private val onConnected: (brokerCode: Char) -> Unit,
    private val onMessage: (topic: String, payload: String) -> Unit,
    private val onStatusChanged: (status: String, connected: Boolean) -> Unit
) {
    companion object {
        // Primary & backup always-on public WSS MQTT brokers
        val BROKERS = listOf(
            'E' to "wss://broker.emqx.io:8084/mqtt",
            'H' to "wss://broker.hivemq.com:8884/mqtt",
            'M' to "wss://test.mosquitto.org:8081/mqtt"
        )

        fun brokerUrlForCode(code: Char): String {
            return BROKERS.firstOrNull { it.first == code.uppercaseChar() }?.second
                ?: BROKERS[0].second
        }
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(7, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private var pingFuture: ScheduledFuture<*>? = null
    private var reconnectFuture: ScheduledFuture<*>? = null

    @Volatile private var webSocket: WebSocket? = null
    @Volatile private var activeBrokerIndex = 0
    @Volatile private var pinnedBrokerCode: Char? = null
    @Volatile private var allowReconnect = false

    private val connectedFlag = AtomicBoolean(false)
    private val packetIdGen = AtomicInteger(1)
    private val pendingTopics = LinkedHashSet<String>()
    private val rxLock = Any()
    private val rxBuffer = ByteArrayOutputStream()

    fun isConnected(): Boolean = connectedFlag.get()
    fun currentBrokerCode(): Char = pinnedBrokerCode ?: BROKERS[activeBrokerIndex % BROKERS.size].first

    /**
     * Connect to cloud relay.
     * Pass forceBrokerCode = null for Host (auto-failover across brokers),
     * or pass the Host's broker code for Joiners so everyone lands on the exact same relay!
     */
    fun connect(forceBrokerCode: Char? = null) {
        allowReconnect = true
        pinnedBrokerCode = forceBrokerCode?.uppercaseChar()
        activeBrokerIndex = if (pinnedBrokerCode != null) {
            BROKERS.indexOfFirst { it.first == pinnedBrokerCode }.coerceAtLeast(0)
        } else {
            0
        }
        openSocket()
    }

    fun subscribe(topic: String) {
        synchronized(pendingTopics) { pendingTopics.add(topic) }
        if (connectedFlag.get()) {
            sendSubscribePacket(topic)
        }
    }

    fun publish(topic: String, payload: String): Boolean {
        if (!connectedFlag.get()) return false
        val ws = webSocket ?: return false
        val packet = buildPublishPacket(topic, payload)
        return ws.send(packet.toByteString())
    }

    fun disconnect() {
        allowReconnect = false
        connectedFlag.set(false)
        pingFuture?.cancel(true)
        reconnectFuture?.cancel(true)
        try {
            webSocket?.send(byteArrayOf(0xE0.toByte(), 0x00).toByteString())
            webSocket?.close(1000, "bye")
        } catch (_: Exception) {}
        webSocket = null
        onStatusChanged("OFFLINE", false)
    }

    private fun openSocket() {
        if (!allowReconnect) return
        pingFuture?.cancel(true)
        try { webSocket?.cancel() } catch (_: Exception) {}
        synchronized(rxLock) { rxBuffer.reset() }

        val (bCode, bUrl) = if (pinnedBrokerCode != null) {
            pinnedBrokerCode!! to brokerUrlForCode(pinnedBrokerCode!!)
        } else {
            BROKERS[activeBrokerIndex % BROKERS.size]
        }

        onStatusChanged("CONNECTING 4G/5G CLOUD ($bCode)...", false)

        val request = Request.Builder()
            .url(bUrl)
            .header("Sec-WebSocket-Protocol", "mqtt")
            .build()

        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                val connectPkt = buildConnectPacket(clientId, keepAliveSec = 25)
                ws.send(connectPkt.toByteString())
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                processIncomingBytes(bytes.toByteArray(), bCode)
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                connectedFlag.set(false)
                scheduleReconnect("CLOSING")
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                connectedFlag.set(false)
                if (pinnedBrokerCode == null) {
                    activeBrokerIndex = (activeBrokerIndex + 1) % BROKERS.size
                }
                scheduleReconnect(t.message ?: "NET ERR")
            }
        })
    }

    private fun scheduleReconnect(reason: String) {
        if (!allowReconnect) return
        pingFuture?.cancel(true)
        onStatusChanged("RECONNECTING ($reason)...", false)
        reconnectFuture?.cancel(false)
        reconnectFuture = scheduler.schedule({
            if (allowReconnect && !connectedFlag.get()) {
                openSocket()
            }
        }, 1800, TimeUnit.MILLISECONDS)
    }

    private fun startMqttPingLoop() {
        pingFuture?.cancel(true)
        pingFuture = scheduler.scheduleAtFixedRate({
            if (connectedFlag.get()) {
                try {
                    webSocket?.send(byteArrayOf(0xC0.toByte(), 0x00).toByteString())
                } catch (_: Exception) {}
            }
        }, 12, 12, TimeUnit.SECONDS)
    }

    private fun sendSubscribePacket(topic: String) {
        val ws = webSocket ?: return
        val pktId = packetIdGen.getAndIncrement() and 0x7FFF
        val topicBytes = topic.toByteArray(StandardCharsets.UTF_8)
        val body = ByteArrayOutputStream()
        body.write((pktId shr 8) and 0xFF)
        body.write(pktId and 0xFF)
        body.write((topicBytes.size shr 8) and 0xFF)
        body.write(topicBytes.size and 0xFF)
        body.write(topicBytes)
        body.write(0x00) // QoS 0
        val out = ByteArrayOutputStream()
        out.write(0x82)
        writeRemainingLength(out, body.size())
        out.write(body.toByteArray())
        ws.send(out.toByteArray().toByteString())
    }

    private fun buildConnectPacket(cid: String, keepAliveSec: Int): ByteArray {
        val cidBytes = cid.take(23).toByteArray(StandardCharsets.UTF_8)
        val body = ByteArrayOutputStream()
        // Protocol Name "MQTT"
        body.write(0x00); body.write(0x04)
        body.write('M'.code); body.write('Q'.code); body.write('T'.code); body.write('T'.code)
        // Protocol Level 4 (MQTT 3.1.1)
        body.write(0x04)
        // Clean Session flag
        body.write(0x02)
        // Keep Alive
        body.write((keepAliveSec shr 8) and 0xFF)
        body.write(keepAliveSec and 0xFF)
        // Client ID
        body.write((cidBytes.size shr 8) and 0xFF)
        body.write(cidBytes.size and 0xFF)
        body.write(cidBytes)

        val out = ByteArrayOutputStream()
        out.write(0x10)
        writeRemainingLength(out, body.size())
        out.write(body.toByteArray())
        return out.toByteArray()
    }

    private fun buildPublishPacket(topic: String, payload: String): ByteArray {
        val topicBytes = topic.toByteArray(StandardCharsets.UTF_8)
        val payloadBytes = payload.toByteArray(StandardCharsets.UTF_8)
        val body = ByteArrayOutputStream(2 + topicBytes.size + payloadBytes.size)
        body.write((topicBytes.size shr 8) and 0xFF)
        body.write(topicBytes.size and 0xFF)
        body.write(topicBytes)
        body.write(payloadBytes)

        val out = ByteArrayOutputStream(5 + body.size())
        out.write(0x30) // PUBLISH QoS 0
        writeRemainingLength(out, body.size())
        out.write(body.toByteArray())
        return out.toByteArray()
    }

    private fun writeRemainingLength(out: ByteArrayOutputStream, length: Int) {
        var x = length
        do {
            var encoded = x % 128
            x /= 128
            if (x > 0) encoded = encoded or 128
            out.write(encoded)
        } while (x > 0)
    }

    private fun processIncomingBytes(chunk: ByteArray, brokerCode: Char) {
        val frames = ArrayList<Pair<Int, ByteArray>>()
        synchronized(rxLock) {
            rxBuffer.write(chunk)
            val data = rxBuffer.toByteArray()
            var offset = 0
            while (offset + 2 <= data.size) {
                val header = data[offset].toInt() and 0xFF
                var mult = 1
                var remLen = 0
                var lenBytes = 0
                var completeLen = false
                while (offset + 1 + lenBytes < data.size && lenBytes < 4) {
                    val b = data[offset + 1 + lenBytes].toInt() and 0xFF
                    remLen += (b and 0x7F) * mult
                    lenBytes++
                    if ((b and 0x80) == 0) {
                        completeLen = true
                        break
                    }
                    mult *= 128
                }
                if (!completeLen) break
                val totalPacketLen = 1 + lenBytes + remLen
                if (offset + totalPacketLen > data.size) break

                val bodyStart = offset + 1 + lenBytes
                val body = data.copyOfRange(bodyStart, offset + totalPacketLen)
                frames.add(header to body)
                offset += totalPacketLen
            }
            rxBuffer.reset()
            if (offset < data.size) {
                rxBuffer.write(data, offset, data.size - offset)
            }
        }

        for ((header, body) in frames) {
            val packetType = header shr 4
            when (packetType) {
                2 -> { // CONNACK
                    if (body.size >= 2 && body[1].toInt() == 0) {
                        connectedFlag.set(true)
                        startMqttPingLoop()
                        val topicsCopy = synchronized(pendingTopics) { pendingTopics.toList() }
                        for (t in topicsCopy) sendSubscribePacket(t)
                        onStatusChanged("4G/5G CLOUD LIVE ($brokerCode)", true)
                        onConnected(brokerCode)
                    } else {
                        scheduleReconnect("CONNACK_ERR")
                    }
                }
                3 -> { // PUBLISH
                    if (body.size < 2) continue
                    val qos = (header shr 1) and 0x03
                    val topicLen = ((body[0].toInt() and 0xFF) shl 8) or (body[1].toInt() and 0xFF)
                    var pos = 2 + topicLen
                    if (pos > body.size) continue
                    val topic = String(body, 2, topicLen, StandardCharsets.UTF_8)
                    if (qos > 0) pos += 2 // skip packet ID
                    if (pos > body.size) continue
                    val payload = String(body, pos, body.size - pos, StandardCharsets.UTF_8)
                    onMessage(topic, payload)
                }
                // 9 = SUBACK, 13 = PINGRESP -> ignored cleanly
            }
        }
    }
}
