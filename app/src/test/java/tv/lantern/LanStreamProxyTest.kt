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
}
