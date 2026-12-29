package tv.lantern

import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CatalogProviderScaleTest {
    @Test fun largeXtreamResponsesOverLoopback() {
        val counts = mapOf("vod" to 16, "series" to 4)
        val perGroup = 5000
        val replies = mutableMapOf<String, ByteArray>()
        counts.forEach { (kind, count) ->
            val action = if (kind == "vod") "get_vod_streams" else "get_series"
            val idField = if (kind == "vod") "stream_id" else "series_id"
            replies["get_${kind}_categories"] = (1..count).joinToString(",", "[", "]") {
                """{"category_id":$it,"category_name":"|EN| Group $it"}"""
            }.toByteArray()
            for (group in 1..count) {
                replies["$action&category_id=$group"] = (1..perGroup).joinToString(",", "[", "]") { n ->
                    val id = (group - 1) * perGroup + n
                    """{"$idField":$id,"name":"$kind Z${id}Q (2024)","category_id":$group,"genre":"Drama","rating":"7.5","cast":"First Actor, Second Actor","country":"US","stream_icon":"https://example.invalid/$id.jpg"}"""
                }.toByteArray()
            }
        }
        ServerSocket(0, 32, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 30000
            val pool = Executors.newFixedThreadPool(5)
            try {
                val serving = pool.submit {
                    val tasks = List(replies.size) {
                        val socket = server.accept()
                        pool.submit {
                            socket.use {
                                val input = it.getInputStream().bufferedReader()
                                val key = input.readLine().substringAfter("action=").substringBefore(' ')
                                while (!input.readLine().isNullOrBlank()) Unit
                                val bytes = replies.getValue(key)
                                val header = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                                it.getOutputStream().apply {
                                    write(header.toByteArray())
                                    write(bytes)
                                    flush()
                                }
                            }
                        }
                    }
                    tasks.forEach { it.get(30, TimeUnit.SECONDS) }
                }
                val api = Xtream(Account.parse("http://127.0.0.1", server.localPort.toString(), "demo", "demo"))
                counts.forEach { (kind, count) ->
                    val start = System.nanoTime()
                    val result = api.loadCatalog(kind)
                    println("PROVIDER $kind ${result.items.size} ${(System.nanoTime() - start) / 1000000.0}")
                    assertFalse(result.partial)
                    assertEquals(count * perGroup, result.items.size)
                    assertEquals(count * perGroup, result.items.map { it.id }.toSet().size)
                    assertTrue(result.items.any { it.title == "$kind Z${count * perGroup}Q (2024)" })
                }
                serving.get(30, TimeUnit.SECONDS)
            } finally {
                pool.shutdownNow()
            }
        }
    }
}
