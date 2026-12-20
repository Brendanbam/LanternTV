package tv.lantern

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight local LAN HTTP/1.1 relay for DLNA TVs (such as Samsung Tizen).
 * Answers Samsung's HTTP HEAD probes immediately with DLNA streaming headers
 * (since IPTV servers often reject HEAD with 404/405 -> UPnP 716) and relays
 * GET streams (following 3xx redirects and rewriting relative HLS playlists).
 */
class LanStreamProxy {
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private val running = AtomicBoolean(false)
    private val activeSockets = CopyOnWriteArrayList<Socket>()

    @Volatile private var targetUrl: String = ""
    @Volatile private var targetMime: String = "video/mp2t"
    @Volatile private var targetLive: Boolean = true

    fun start(
        upstreamUrl: String,
        mime: String,
        live: Boolean,
        receiverHost: String,
    ): String? {
        stop()
        val lanIp = findLanIpv4(receiverHost) ?: return null
        targetUrl = upstreamUrl
        targetMime = mime.ifBlank { if (live) "video/mp2t" else "video/mp4" }
        targetLive = live
        val server = runCatching { ServerSocket(0) }.getOrNull() ?: return null
        serverSocket = server
        running.set(true)
        acceptThread =
            Thread {
                while (running.get() && !server.isClosed) {
                    val client =
                        try {
                            server.accept()
                        } catch (_: Exception) {
                            break
                        }
                    activeSockets.add(client)
                    Thread { handleClient(client) }.apply {
                        isDaemon = true
                        start()
                    }
                }
            }.apply {
                isDaemon = true
                start()
            }
        val ext =
            when {
                targetMime.contains("mpegurl", true) -> "m3u8"
                targetMime.contains("mp2t", true) -> "ts"
                else -> "mp4"
            }
        return "http://$lanIp:${server.localPort}/stream.$ext"
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        activeSockets.forEach { runCatching { it.close() } }
        activeSockets.clear()
        acceptThread = null
    }

    private fun handleClient(client: Socket) {
        try {
            client.soTimeout = 15_000
            val input = BufferedInputStream(client.getInputStream())
            val out = BufferedOutputStream(client.getOutputStream())
            val reqLines = readHeaderLines(input)
            if (reqLines.isEmpty()) return
            val parts = reqLines.first().split(' ')
            val method = parts.getOrNull(0)?.uppercase() ?: "GET"
            val rangeHeader =
                reqLines
                    .drop(1)
                    .firstOrNull { it.startsWith("Range:", ignoreCase = true) }
                    ?.substringAfter(':')
                    ?.trim()

            val dlnaFlags =
                "DLNA.ORG_OP=${if (targetLive) "00" else "01"};DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

            if (method == "HEAD") {
                val headers =
                    buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: $targetMime\r\n")
                        append("transferMode.dlna.org: Streaming\r\n")
                        append("contentFeatures.dlna.org: $dlnaFlags\r\n")
                        append("Accept-Ranges: ${if (targetLive) "none" else "bytes"}\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                out.write(headers.toByteArray(StandardCharsets.US_ASCII))
                out.flush()
                return
            }

            if (method != "GET") {
                out.write("HTTP/1.1 405 Method Not Allowed\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
                out.flush()
                return
            }

            val (conn, finalUrl) = openUpstreamGet(targetUrl, rangeHeader) ?: run {
                out.write("HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
                out.flush()
                return
            }
            try {
                val code = conn.responseCode
                val statusText = if (code == 206) "206 Partial Content" else "200 OK"
                val contentType = conn.contentType?.takeIf { it.isNotBlank() } ?: targetMime
                val isHls =
                    contentType.contains("mpegurl", ignoreCase = true) ||
                        finalUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
                if (isHls) {
                    val rawPlaylist = conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                    val rewritten = rewriteHlsPlaylist(rawPlaylist, finalUrl)
                    val bytes = rewritten.toByteArray(StandardCharsets.UTF_8)
                    val headers =
                        buildString {
                            append("HTTP/1.1 200 OK\r\n")
                            append("Content-Type: application/vnd.apple.mpegurl\r\n")
                            append("Content-Length: ${bytes.size}\r\n")
                            append("transferMode.dlna.org: Streaming\r\n")
                            append("contentFeatures.dlna.org: $dlnaFlags\r\n")
                            append("Connection: close\r\n\r\n")
                        }
                    out.write(headers.toByteArray(StandardCharsets.US_ASCII))
                    out.write(bytes)
                    out.flush()
                    return
                }

                val upstreamLen = conn.getHeaderField("Content-Length")?.trim().orEmpty()
                val upstreamRange = conn.getHeaderField("Content-Range")?.trim().orEmpty()
                val headers =
                    buildString {
                        append("HTTP/1.1 $statusText\r\n")
                        append("Content-Type: $contentType\r\n")
                        if (upstreamLen.isNotEmpty() && !targetLive) {
                            append("Content-Length: $upstreamLen\r\n")
                        }
                        if (upstreamRange.isNotEmpty()) {
                            append("Content-Range: $upstreamRange\r\n")
                        }
                        append("transferMode.dlna.org: Streaming\r\n")
                        append("contentFeatures.dlna.org: $dlnaFlags\r\n")
                        append("Accept-Ranges: ${if (targetLive) "none" else "bytes"}\r\n")
                        append("Connection: close\r\n\r\n")
                    }
                out.write(headers.toByteArray(StandardCharsets.US_ASCII))
                out.flush()

                val buf = ByteArray(32 * 1024)
                val upstreamIn = if (code in 200..299) conn.inputStream else conn.errorStream
                if (upstreamIn != null) {
                    while (running.get()) {
                        val n = upstreamIn.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            // Client disconnected or upstream closed
        } finally {
            activeSockets.remove(client)
            runCatching { client.close() }
        }
    }

    private fun readHeaderLines(input: BufferedInputStream): List<String> {
        val lines = mutableListOf<String>()
        val sb = StringBuilder()
        while (lines.size < 40) {
            val b = input.read()
            if (b < 0) break
            if (b == '\n'.code) {
                val line = sb.toString().trimEnd('\r')
                sb.setLength(0)
                if (line.isEmpty()) break
                lines += line
            } else {
                sb.append(b.toChar())
                if (sb.length > 4096) break
            }
        }
        return lines
    }

    private fun openUpstreamGet(rawUrl: String, rangeHeader: String?): Pair<HttpURLConnection, String>? {
        var current = rawUrl
        repeat(6) {
            val conn = runCatching { URL(current).openConnection() as HttpURLConnection }.getOrNull() ?: return null
            conn.requestMethod = "GET"
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 8_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("User-Agent", "VLC/3.0.20 LibVLC/3.0.20")
            if (!rangeHeader.isNullOrBlank() && !targetLive) {
                conn.setRequestProperty("Range", rangeHeader)
            }
            val code =
                try {
                    conn.responseCode
                } catch (_: Exception) {
                    conn.disconnect()
                    return null
                }
            if (code in listOf(301, 302, 303, 307, 308)) {
                val next = conn.getHeaderField("Location")?.trim().orEmpty()
                conn.disconnect()
                if (next.isBlank()) return null
                current = URL(URL(current), next).toString()
            } else {
                return conn to current
            }
        }
        return null
    }

    private fun rewriteHlsPlaylist(body: String, baseUrl: String): String {
        val base = runCatching { URL(baseUrl) }.getOrNull() ?: return body
        return body.lineSequence().joinToString("\n") { line ->
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) line
            else runCatching { URL(base, trimmed).toString() }.getOrDefault(line)
        }
    }

    companion object {
        internal fun findLanIpv4(receiverHost: String): String? {
            if (receiverHost == "127.0.0.1" || receiverHost.equals("localhost", true)) {
                return "127.0.0.1"
            }
            val addrs =
                runCatching {
                    NetworkInterface.getNetworkInterfaces()
                        ?.toList()
                        .orEmpty()
                        .filter { it.isUp && !it.isLoopback }
                        .flatMap { it.inetAddresses.toList() }
                        .filterIsInstance<Inet4Address>()
                        .filter { !it.isLoopbackAddress && it.isSiteLocalAddress }
                        .mapNotNull { it.hostAddress }
                }.getOrDefault(emptyList())
            if (addrs.isEmpty()) return null
            val prefix24 = receiverHost.substringBeforeLast('.', "")
            if (prefix24.isNotEmpty()) {
                addrs.firstOrNull { it.startsWith("$prefix24.") }?.let { return it }
            }
            val prefix16 = receiverHost.split('.').take(2).joinToString(".")
            if (prefix16.isNotEmpty()) {
                addrs.firstOrNull { it.startsWith("$prefix16.") }?.let { return it }
            }
            return addrs.first()
        }
    }
}
