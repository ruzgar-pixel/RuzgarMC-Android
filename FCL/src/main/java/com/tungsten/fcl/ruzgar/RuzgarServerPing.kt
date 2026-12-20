package com.tungsten.fcl.ruzgar

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Sunucu adresi ve Minecraft Server List Ping (1.7+) istemcisi.
 * Java Edition sunucularinin durumunu (MOTD, surum, oyuncu, ping, ikon)
 * dogrudan TCP uzerinden okur; ek kutuphane gerektirmez.
 */
data class ServerAddress(val host: String, val port: Int) {
    val display: String get() = if (port == 25565) host else "$host:$port"

    companion object {
        private val HOST_REGEX = Regex("^[a-z0-9]([a-z0-9\\-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9\\-]*[a-z0-9])?)*$")

        /** "sunucu.com", "sunucu.com:25566" veya "ip:port" biçimini ayrıştırır. Geçersizse null. */
        fun parse(raw: String): ServerAddress? {
            val s = raw.trim()
            if (s.isEmpty() || s.length > 260 || s.any { it.isWhitespace() }) return null
            val firstColon = s.indexOf(':')
            val lastColon = s.lastIndexOf(':')
            if (firstColon != lastColon) return null // IPv6 bu ekranda desteklenmiyor
            if (firstColon < 0) {
                return validHost(s)?.let { ServerAddress(it, 25565) }
            }
            val host = s.substring(0, firstColon)
            val portText = s.substring(firstColon + 1)
            if (portText.isEmpty() || portText.length > 5 || portText.any { !it.isDigit() }) return null
            val port = portText.toIntOrNull() ?: return null
            if (port !in 1..65535) return null
            return validHost(host)?.let { ServerAddress(it, port) }
        }

        private fun validHost(host: String): String? {
            val h = host.trim().trim('.').lowercase()
            if (h.isEmpty() || h.length > 253) return null
            if (!HOST_REGEX.matches(h)) return null
            return h
        }
    }
}

data class ServerPingResult(
    val online: Boolean,
    val motd: String = "",
    val versionName: String = "",
    val protocol: Int = -1,
    val playersOnline: Int = -1,
    val playersMax: Int = -1,
    val pingMs: Int = -1,
    val faviconPng: ByteArray? = null,
    val error: String = ""
)

object RuzgarServerPing {
    private const val HANDSHAKE_PROTOCOL = 760 // 1.20.1; durum sorgusu surumden bagimsizdir
    private const val DEFAULT_TIMEOUT_MS = 4000

    fun ping(host: String, port: Int, timeoutMs: Int = DEFAULT_TIMEOUT_MS): ServerPingResult {
        var socket: Socket? = null
        try {
            val startedAt = System.nanoTime()
            val sock = Socket()
            socket = sock
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(host, port), timeoutMs)
            sock.soTimeout = timeoutMs
            val out = sock.getOutputStream()
            val input = sock.getInputStream()

            // El sikisma paketi (state = 1: status)
            val hostBytes = host.toByteArray(Charsets.UTF_8)
            val payload = ByteArrayOutputStream()
            writeVarInt(payload, 0x00)
            writeVarInt(payload, HANDSHAKE_PROTOCOL)
            writeVarInt(payload, hostBytes.size)
            payload.write(hostBytes)
            payload.write((port shr 8) and 0xFF)
            payload.write(port and 0xFF)
            writeVarInt(payload, 1)
            val handshake = payload.toByteArray()
            writeVarInt(out, handshake.size)
            out.write(handshake)
            // Durum istegi paketi
            out.write(byteArrayOf(0x01, 0x00))
            out.flush()

            val packetLength = readVarInt(input)
            if (packetLength <= 0 || packetLength > 2_000_000) throw IllegalStateException("Gecersiz yanit boyutu")
            val packetId = readVarInt(input)
            if (packetId != 0) throw IllegalStateException("Beklenmeyen paket")
            val jsonLength = readVarInt(input)
            if (jsonLength <= 0 || jsonLength > 1_000_000) throw IllegalStateException("Gecersiz json boyutu")
            val buffer = ByteArray(jsonLength)
            var offset = 0
            while (offset < jsonLength) {
                val read = input.read(buffer, offset, jsonLength - offset)
                if (read < 0) throw EOFException("Baglanti kesildi")
                offset += read
            }
            val elapsedMs = ((System.nanoTime() - startedAt) / 1_000_000L).toInt()

            val json = JSONObject(String(buffer, Charsets.UTF_8))
            val version = json.optJSONObject("version")
            val players = json.optJSONObject("players")
            val rawMotd = cleanMotd(flattenDescription(json.opt("description")))
            var faviconBytes: ByteArray? = null
            val favicon = json.opt("favicon")
            if (favicon is String && favicon.startsWith("data:image/png;base64,")) {
                faviconBytes = runCatching {
                    Base64.decode(favicon.substringAfter(','), Base64.DEFAULT)
                }.getOrNull()
            }
            return ServerPingResult(
                online = true,
                motd = rawMotd.ifBlank { "MOTD yok" },
                versionName = version?.optString("name", "") ?: "",
                protocol = version?.optInt("protocol", -1) ?: -1,
                playersOnline = players?.optInt("online", -1) ?: -1,
                playersMax = players?.optInt("max", -1) ?: -1,
                pingMs = elapsedMs,
                faviconPng = faviconBytes
            )
        } catch (e: Exception) {
            val reason = when (e) {
                is SocketTimeoutException -> "Zaman aşımı"
                is UnknownHostException -> "Adres bulunamadı"
                is ConnectException -> "Bağlantı reddedildi"
                is EOFException -> "Bağlantı kesildi"
                else -> "Bağlantı kurulamadı"
            }
            return ServerPingResult(online = false, error = reason)
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun writeVarInt(out: OutputStream, value0: Int) {
        var value = value0
        while (true) {
            if ((value and -128) == 0) {
                out.write(value)
                return
            }
            out.write((value and 0x7F) or 0x80)
            value = value ushr 7
        }
    }

    private fun readVarInt(input: InputStream): Int {
        var result = 0
        var shift = 0
        while (true) {
            val b = input.read()
            if (b < 0) throw EOFException("Baglanti kesildi")
            result = result or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) return result
            shift += 7
            if (shift >= 35) throw IllegalStateException("Gecersiz varint")
        }
    }

    private fun flattenDescription(value: Any?): String = when (value) {
        null -> ""
        is String -> value
        is JSONObject -> {
            val sb = StringBuilder()
            val text = value.optString("text", "")
            if (text.isNotEmpty()) sb.append(text)
            val extra = value.optJSONArray("extra")
            if (extra != null) {
                for (i in 0 until extra.length()) sb.append(flattenDescription(extra.opt(i)))
            }
            sb.toString()
        }
        is JSONArray -> {
            val sb = StringBuilder()
            for (i in 0 until value.length()) sb.append(flattenDescription(value.opt(i)))
            sb.toString()
        }
        else -> value.toString()
    }

    private fun cleanMotd(raw: String): String =
        raw.replace(Regex("\u00a7."), "")
            .replace(Regex("[\\r\\n]+"), " ")
            .replace(Regex("[ \\t]{2,}"), " ")
            .trim()
}
