package tv.lantern

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight local LAN HTTP/1.1 relay for DLNA TVs (such as Samsung Tizen).
 * Answers Samsung's HTTP HEAD probes immediately with DLNA streaming headers
 * and VOD Content-Length, and relays GET/Range streams cleanly.
 */
class LanStreamProxy {
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var clientExecutor: ExecutorService? = null
    private val running = AtomicBoolean(false)
    private val activeSockets = ConcurrentHashMap.newKeySet<Socket>()
    private val clientThreadCounter = AtomicInteger(1)

    @Volatile private var targetUrl: String = ""
    @Volatile private var targetMime: String = "video/mp2t"
    @Volatile private var targetLive: Boolean = true
    @Volatile var resolvedTargetUrl: String = ""
    @Volatile var cachedContentLength: Long = -1L
    @Volatile var effectiveMime: String = "video/mp2t"

    fun start(
        upstreamUrl: String,
        mime: String,
        live: Boolean,
        receiverHost: String,
    ): String? {
        stop()
        val lanIp = findLanIpv4(receiverHost) ?: return null
        targetUrl = upstreamUrl
        targetLive = live
        targetMime = mime.ifBlank { if (live) "video/mp2t" else "video/mp4" }
        effectiveMime = targetMime
        resolvedTargetUrl = upstreamUrl
        cachedContentLength = -1L

        if (!live) {
            probeVodMetadata(upstreamUrl)
        }

        val server = runCatching { ServerSocket(0) }.getOrNull() ?: return null
        val executor =
            ThreadPoolExecutor(
                2,
                MAX_CLIENT_THREADS,
                30L,
                TimeUnit.SECONDS,
                SynchronousQueue(),
                ThreadFactory { r ->
                    Thread(r, "lan-proxy-${clientThreadCounter.getAndIncrement()}").apply {
                        isDaemon = true
                    }
                },
            ).apply {
                allowCoreThreadTimeOut(true)
            }
        serverSocket = server
        clientExecutor = executor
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
                    if (!running.get()) {
                        runCatching { client.close() }
                        break
                    }
                    activeSockets.add(client)
                    if (!running.get()) {
                        activeSockets.remove(client)
                        runCatching { client.close() }
                        break
                    }
                    val submitted =
                        runCatching { executor.execute { handleClient(client) } }.isSuccess
                    if (!submitted) {
                        activeSockets.remove(client)
                        runCatching { client.close() }
                    }
                }
            }.apply {
                name = "lan-proxy-accept"
                isDaemon = true
                start()
            }
        val ext = extensionForMime(effectiveMime, resolvedTargetUrl)
        return "http://$lanIp:${server.localPort}/stream.$ext"
    }

    fun stop() {
        running.set(false)
        runCatching { serverSocket?.close() }
        serverSocket = null
        clientExecutor?.shutdownNow()
        clientExecutor = null
        activeSockets.forEach { runCatching { it.close() } }
        activeSockets.clear()
        acceptThread = null
    }

    private fun probeVodMetadata(rawUrl: String) {
        val opened = openUpstreamGet(rawUrl, "bytes=0-0", forceRange = true) ?: return
        val (conn, finalUrl) = opened
        try {
            resolvedTargetUrl = finalUrl
            val contentRange = conn.getHeaderField("Content-Range")?.trim().orEmpty()
            val totalFromRange =
                contentRange.substringAfterLast('/', "").toLongOrNull()?.takeIf { it > 0 }
            val lenHeader = conn.getHeaderField("Content-Length")?.trim()?.toLongOrNull()?.takeIf { it > 0 }
            cachedContentLength = totalFromRange ?: if (conn.responseCode == 200) lenHeader ?: -1L else -1L

            val ct = conn.contentType?.substringBefore(';')?.trim().orEmpty()
            effectiveMime =
                when {
                    finalUrl.substringBefore('?').endsWith(".mkv", true) || ct.contains("matroska", true) ->
                        "video/x-matroska"
                    finalUrl.substringBefore('?').endsWith(".avi", true) || ct.contains("msvideo", true) ->
                        "video/x-msvideo"
                    finalUrl.substringBefore('?').endsWith(".mov", true) || ct.contains("quicktime", true) ->
                        "video/quicktime"
                    finalUrl.substringBefore('?').endsWith(".webm", true) || ct.contains("webm", true) ->
                        "video/webm"
                    finalUrl.substringBefore('?').endsWith(".m3u8", true) || ct.contains("mpegurl", true) ->
                        "application/vnd.apple.mpegurl"
                    ct.startsWith("video/", true) && !ct.contains("octet-stream", true) -> ct
                    else -> targetMime
                }
        } catch (_: Exception) {
            // Keep defaults if probe fails
        } finally {
            conn.disconnect()
        }
    }

    private fun extensionForMime(mime: String, url: String): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            mime.contains("mpegurl", true) || path.endsWith(".m3u8") -> "m3u8"
            mime.contains("matroska", true) || path.endsWith(".mkv") -> "mkv"
            mime.contains("msvideo", true) || path.endsWith(".avi") -> "avi"
            mime.contains("quicktime", true) || path.endsWith(".mov") -> "mov"
            mime.contains("webm", true) || path.endsWith(".webm") -> "webm"
            mime.contains("mp2t", true) || path.endsWith(".ts") -> "ts"
            else -> "mp4"
        }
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
                "DLNA.ORG_OP=${if (targetLive) "00" else "01"};DLNA.ORG_FLAGS=01700000000000000000000000000000"

            if (method == "HEAD") {
                val headers =
                    buildString {
                        append("HTTP/1.1 200 OK\r\n")
                        append("Content-Type: $effectiveMime\r\n")
                        if (!targetLive && cachedContentLength > 0L) {
                            append("Content-Length: $cachedContentLength\r\n")
                        }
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

            val (conn, finalUrl) = openUpstreamGet(resolvedTargetUrl.ifBlank { targetUrl }, rangeHeader) ?: run {
                out.write("HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
                out.flush()
                return
            }
            try {
                val code = conn.responseCode
                val statusText = if (code == 206) "206 Partial Content" else "200 OK"
                val rawCt = conn.contentType?.substringBefore(';')?.trim().orEmpty()
                val contentType =
                    if (rawCt.isNotBlank() && !rawCt.equals("application/octet-stream", true)) rawCt
                    else effectiveMime
                val isHls =
                    contentType.contains("mpegurl", ignoreCase = true) ||
                        finalUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
                if (isHls) {
                    val rawPlaylist = readLimitedText(conn.inputStream, MAX_HLS_PLAYLIST_BYTES) ?: return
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
                upstreamIn?.use { stream ->
                    while (running.get()) {
                        val n = stream.read(buf)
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

    private fun openUpstreamGet(
        rawUrl: String,
        rangeHeader: String?,
        forceRange: Boolean = false,
    ): Pair<HttpURLConnection, String>? {
        var current = rawUrl
        repeat(6) {
            val conn = runCatching { URL(current).openConnection() as HttpURLConnection }.getOrNull() ?: return null
            conn.requestMethod = "GET"
            conn.instanceFollowRedirects = false
            conn.connectTimeout = if (forceRange) 4_000 else 8_000
            conn.readTimeout = if (forceRange) 4_000 else 20_000
            conn.setRequestProperty("User-Agent", "VLC/3.0.20 LibVLC/3.0.20")
            if (!rangeHeader.isNullOrBlank() && (forceRange || !targetLive)) {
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
                current = runCatching { URL(URL(current), next).toString() }.getOrNull() ?: return null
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

    private fun readLimitedText(input: InputStream, maxBytes: Int): String? {
        input.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (running.get()) {
                val n = stream.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) return null
                out.write(buf, 0, n)
            }
            return String(out.toByteArray(), StandardCharsets.UTF_8)
        }
    }

    companion object {
        private const val MAX_CLIENT_THREADS = 16
        private const val MAX_HLS_PLAYLIST_BYTES = 2 * 1024 * 1024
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
