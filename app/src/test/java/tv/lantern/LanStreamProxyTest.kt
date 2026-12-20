package tv.lantern

import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.nio.charset.StandardCharsets
import org.junit.Assert.*
import org.junit.Test

class LanStreamProxyTest {
    @Test
    fun answersHeadWith200DlnaHeadersEvenWhenUpstreamRejectsHeadAndRelaysGet() {
        val payload = "MPEGTS-TEST-PAYLOAD-1234567890"
        val upstream = ServerSocket(0)
        val upstreamThread =
            Thread {
                while (!upstream.isClosed) {
                    val s = runCatching { upstream.accept() }.getOrNull() ?: break
                    Thread {
                        s.use { sock ->
                            val reader = sock.getInputStream().bufferedReader()
                            val firstLine = reader.readLine().orEmpty()
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                            }
                            val out = sock.getOutputStream()
                            if (firstLine.startsWith("HEAD ")) {
                                out.write("HTTP/1.1 405 Method Not Allowed\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
                            } else {
                                val bytes = payload.toByteArray(StandardCharsets.UTF_8)
                                out.write("HTTP/1.1 200 OK\r\nContent-Type: video/mp2t\r\nConnection: close\r\n\r\n".toByteArray(StandardCharsets.US_ASCII))
                                out.write(bytes)
                            }
                            out.flush()
                        }
                    }.start()
                }
            }.apply {
                isDaemon = true
                start()
            }

        val proxy = LanStreamProxy()
        try {
            val proxyUrl = proxy.start("http://127.0.0.1:${upstream.localPort}/live/123", "video/mp2t", true, "127.0.0.1")
            assertNotNull(proxyUrl)

            val headConn = (URL(proxyUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 3000
                readTimeout = 3000
            }
            assertEquals(200, headConn.responseCode)
            assertEquals("Streaming", headConn.getHeaderField("transferMode.dlna.org"))
            assertTrue(headConn.getHeaderField("contentFeatures.dlna.org").orEmpty().contains("DLNA.ORG_OP=00"))
            headConn.disconnect()

            val getConn = (URL(proxyUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 3000
                readTimeout = 3000
            }
            assertEquals(200, getConn.responseCode)
            val received = getConn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            assertEquals(payload, received)
            getConn.disconnect()
        } finally {
            proxy.stop()
            runCatching { upstream.close() }
            upstreamThread.interrupt()
        }
    }

    @Test
    fun probesVodContentLengthAndRelaysMkvRangeRequests() {
        val vodBytes = "0123456789ABCDEF".toByteArray(StandardCharsets.US_ASCII)
        val upstream = ServerSocket(0)
        val upstreamThread =
            Thread {
                while (!upstream.isClosed) {
                    val s = runCatching { upstream.accept() }.getOrNull() ?: break
                    Thread {
                        s.use { sock ->
                            val reader = sock.getInputStream().bufferedReader()
                            reader.readLine()
                            var rangeHdr = ""
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                                if (line.startsWith("Range:", ignoreCase = true)) {
                                    rangeHdr = line.substringAfter(':').trim()
                                }
                            }
                            val out = sock.getOutputStream()
                            val spec = rangeHdr.removePrefix("bytes=").split('-')
                            val start = spec.getOrNull(0)?.toIntOrNull() ?: 0
                            val end = (spec.getOrNull(1)?.toIntOrNull() ?: (vodBytes.size - 1)).coerceAtMost(vodBytes.size - 1)
                            val slice = vodBytes.copyOfRange(start, end + 1)
                            out.write(
                                (
                                    "HTTP/1.1 206 Partial Content\r\n" +
                                        "Content-Type: video/x-matroska\r\n" +
                                        "Content-Length: ${slice.size}\r\n" +
                                        "Content-Range: bytes $start-$end/${vodBytes.size}\r\n" +
                                        "Connection: close\r\n\r\n"
                                    ).toByteArray(StandardCharsets.US_ASCII)
                            )
                            out.write(slice)
                            out.flush()
                        }
                    }.start()
                }
            }.apply {
                isDaemon = true
                start()
            }

        val proxy = LanStreamProxy()
        try {
            val proxyUrl = proxy.start("http://127.0.0.1:${upstream.localPort}/movie/film.mkv", "video/x-matroska", false, "127.0.0.1")
            assertNotNull(proxyUrl)
            assertTrue(proxyUrl!!.endsWith(".mkv"))
            assertEquals(vodBytes.size.toLong(), proxy.cachedContentLength)

            val headConn = (URL(proxyUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                connectTimeout = 3000
                readTimeout = 3000
            }
            assertEquals(200, headConn.responseCode)
            assertEquals(vodBytes.size.toString(), headConn.getHeaderField("Content-Length"))
            assertEquals("bytes", headConn.getHeaderField("Accept-Ranges"))
            headConn.disconnect()

            val rangeConn = (URL(proxyUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("Range", "bytes=5-9")
                connectTimeout = 3000
                readTimeout = 3000
            }
            assertEquals(206, rangeConn.responseCode)
            val part = rangeConn.inputStream.bufferedReader(StandardCharsets.US_ASCII).use { it.readText() }
            assertEquals("56789", part)
            rangeConn.disconnect()
        } finally {
            proxy.stop()
            runCatching { upstream.close() }
            upstreamThread.interrupt()
        }
    }
}
