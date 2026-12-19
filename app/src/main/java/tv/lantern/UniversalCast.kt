package tv.lantern

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.provider.Settings
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

enum class CastProtocol {
    DLNA,
    ROKU,
}

data class NetworkReceiver(
    val id: String,
    val name: String,
    val protocol: CastProtocol,
    val controlUrl: String,
    val host: String,
    val manufacturer: String = "",
)

fun formatDlnaTime(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return "%02d:%02d:%02d".format(java.util.Locale.US, h, m, s)
}

fun xmlEscape(value: String): String =
    value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

fun buildDidlLite(title: String, url: String, mime: String): String {
    val safeTitle = xmlEscape(title.ifBlank { "Lantern TV" })
    val safeUrl = xmlEscape(url)
    val safeMime = xmlEscape(mime.ifBlank { "video/mp4" })
    return """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/"><item id="0" parentID="-1" restricted="1"><dc:title>$safeTitle</dc:title><upnp:class>object.item.videoItem</upnp:class><res protocolInfo="http-get:*:$safeMime:*">$safeUrl</res></item></DIDL-Lite>"""
}

private fun parseXmlRoot(xml: String): Element? =
    runCatching {
            val f = DocumentBuilderFactory.newInstance()
            f.isNamespaceAware = false
            runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            f.newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement
        }
        .getOrNull()

private fun Element.firstText(tag: String): String {
    val list = getElementsByTagName(tag)
    for (i in 0 until list.length) {
        val text = list.item(i)?.textContent?.trim().orEmpty()
        if (text.isNotEmpty()) return text
    }
    return ""
}

fun parseDlnaDescription(locationUrl: String, xml: String): NetworkReceiver? {
    val root = parseXmlRoot(xml) ?: return null
    val base = runCatching { URL(locationUrl) }.getOrNull() ?: return null
    val friendly = root.firstText("friendlyName").ifBlank { base.host }
    val manufacturer = root.firstText("manufacturer")
    val services = root.getElementsByTagName("service")
    var controlPath = ""
    for (i in 0 until services.length) {
        val el = services.item(i) as? Element ?: continue
        val serviceType = el.firstText("serviceType")
        if (serviceType.contains("AVTransport", ignoreCase = true)) {
            controlPath = el.firstText("controlURL")
            if (controlPath.isNotEmpty()) break
        }
    }
    if (controlPath.isEmpty()) return null
    val controlUrl = runCatching { URL(base, controlPath).toString() }.getOrNull() ?: return null
    val udn = root.firstText("UDN").ifBlank { controlUrl }
    return NetworkReceiver(
        id = "dlna:$udn",
        name = friendly,
        protocol = CastProtocol.DLNA,
        controlUrl = controlUrl,
        host = base.host,
        manufacturer = manufacturer,
    )
}

fun parseRokuDescription(locationUrl: String, xml: String): NetworkReceiver? {
    val root = parseXmlRoot(xml) ?: return null
    val base = runCatching { URL(locationUrl) }.getOrNull() ?: return null
    val name =
        root.firstText("user-device-name")
            .ifBlank { root.firstText("friendly-device-name") }
            .ifBlank { root.firstText("model-name") }
            .ifBlank { "Roku (${base.host})" }
    val baseUrl = "${base.protocol}://${base.host}:${if (base.port > 0) base.port else 8060}/"
    val udn = root.firstText("udn").ifBlank { base.host }
    return NetworkReceiver(
        id = "roku:$udn",
        name = name,
        protocol = CastProtocol.ROKU,
        controlUrl = baseUrl,
        host = base.host,
        manufacturer = "Roku",
    )
}

object UniversalCast {
    private val ssdpTargets =
        listOf(
            "urn:schemas-upnp-org:service:AVTransport:1",
            "roku:ecp",
        )

    fun discoverReceivers(ctx: Context, timeoutMs: Int = 2400): List<NetworkReceiver> {
        val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = wifi?.createMulticastLock("lantern-ssdp")?.apply { setReferenceCounted(false) }
        val locations = linkedMapOf<String, String>()
        try {
            runCatching { lock?.acquire() }
            DatagramSocket().use { socket ->
                socket.soTimeout = 450
                val group = InetAddress.getByName("239.255.255.250")
                for (st in ssdpTargets) {
                    val msg =
                        "M-SEARCH * HTTP/1.1\r\n" +
                            "HOST: 239.255.255.250:1900\r\n" +
                            "MAN: \"ssdp:discover\"\r\n" +
                            "MX: 2\r\n" +
                            "ST: $st\r\n\r\n"
                    val bytes = msg.toByteArray(StandardCharsets.UTF_8)
                    runCatching { socket.send(DatagramPacket(bytes, bytes.size, group, 1900)) }
                }
                val deadline = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(pkt)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val resp = String(pkt.data, 0, pkt.length, StandardCharsets.UTF_8)
                    val lines = resp.lines()
                    val loc =
                        lines.firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
                            ?.substringAfter(':')
                            ?.trim()
                    val stHeader =
                        lines.firstOrNull { it.startsWith("ST:", ignoreCase = true) }
                            ?.substringAfter(':')
                            ?.trim()
                            .orEmpty()
                    if (!loc.isNullOrBlank() && loc.startsWith("http://", ignoreCase = true)) {
                        locations.putIfAbsent(loc, stHeader)
                    }
                }
            }
        } catch (_: Exception) {
            return emptyList()
        } finally {
            runCatching { if (lock?.isHeld == true) lock.release() }
        }

        val receivers = mutableListOf<NetworkReceiver>()
        val seenIds = mutableSetOf<String>()
        for ((loc, st) in locations) {
            val xml = fetchText(loc) ?: continue
            val receiver =
                if (st.contains("roku", ignoreCase = true) || xml.contains("<roku-device", ignoreCase = true)) {
                    parseRokuDescription(loc, xml)
                } else {
                    parseDlnaDescription(loc, xml)
                }
            if (receiver != null && seenIds.add(receiver.id)) {
                receivers += receiver
            }
        }
        return receivers
    }

    private fun fetchText(url: String): String? {
        val conn = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return null
        return try {
            conn.connectTimeout = 2000
            conn.readTimeout = 2500
            conn.useCaches = false
            if (conn.responseCode != 200) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }

    fun openWirelessDisplaySettings(ctx: Context) {
        val castSettings =
            Intent("android.settings.CAST_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val fallback =
            Intent(Settings.ACTION_DISPLAY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(castSettings) }
            .onFailure { runCatching { ctx.startActivity(fallback) } }
    }

    fun openInExternalCastApp(ctx: Context, url: String, title: String, mime: String): Boolean {
        val viewIntent =
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(Uri.parse(url), mime.ifBlank { "video/*" })
                .putExtra("title", title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val chooser =
            Intent.createChooser(viewIntent, "Cast or play with…")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
                ctx.startActivity(chooser)
                true
            }
            .getOrDefault(false)
    }
}

object DlnaController {
    private fun soapAction(controlUrl: String, action: String, bodyXml: String): Boolean {
        val envelope =
            """<?xml version="1.0" encoding="utf-8"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>$bodyXml</s:Body></s:Envelope>"""
        val conn = runCatching { URL(controlUrl).openConnection() as HttpURLConnection }.getOrNull() ?: return false
        return try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 5000
            conn.readTimeout = 8000
            conn.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            conn.setRequestProperty(
                "SOAPAction",
                "\"urn:schemas-upnp-org:service:AVTransport:1#$action\"",
            )
            conn.outputStream.use { it.write(envelope.toByteArray(StandardCharsets.UTF_8)) }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            conn.disconnect()
        }
    }

    fun castStream(receiver: NetworkReceiver, url: String, title: String, mime: String): Boolean {
        val meta = xmlEscape(buildDidlLite(title, url, mime))
        val setUriBody =
            """<u:SetAVTransportURI xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"><InstanceID>0</InstanceID><CurrentURI>${xmlEscape(url)}</CurrentURI><CurrentURIMetaData>$meta</CurrentURIMetaData></u:SetAVTransportURI>"""
        if (!soapAction(receiver.controlUrl, "SetAVTransportURI", setUriBody)) return false
        return play(receiver)
    }

    fun play(receiver: NetworkReceiver): Boolean =
        soapAction(
            receiver.controlUrl,
            "Play",
            """<u:Play xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"><InstanceID>0</InstanceID><Speed>1</Speed></u:Play>""",
        )

    fun pause(receiver: NetworkReceiver): Boolean =
        soapAction(
            receiver.controlUrl,
            "Pause",
            """<u:Pause xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"><InstanceID>0</InstanceID></u:Pause>""",
        )

    fun seek(receiver: NetworkReceiver, ms: Long): Boolean =
        soapAction(
            receiver.controlUrl,
            "Seek",
            """<u:Seek xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"><InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>${formatDlnaTime(ms)}</Target></u:Seek>""",
        )

    fun stop(receiver: NetworkReceiver): Boolean =
        soapAction(
            receiver.controlUrl,
            "Stop",
            """<u:Stop xmlns:u="urn:schemas-upnp-org:service:AVTransport:1"><InstanceID>0</InstanceID></u:Stop>""",
        )
}

object RokuController {
    private fun post(url: String): Boolean {
        val conn = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return false
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 5000
            conn.readTimeout = 8000
            conn.setFixedLengthStreamingMode(0)
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        } finally {
            conn.disconnect()
        }
    }

    fun castStream(receiver: NetworkReceiver, url: String, title: String, mime: String): Boolean {
        val encUrl = URLEncoder.encode(url, "UTF-8")
        val encTitle = URLEncoder.encode(title.ifBlank { "Lantern TV" }, "UTF-8")
        val fmt =
            if ("mpegurl" in mime.lowercase() || url.contains(".m3u8", ignoreCase = true)) "hls"
            else "mp4"
        return post("${receiver.controlUrl}input/15985?t=v&u=$encUrl&videoName=$encTitle&videoFormat=$fmt")
    }

    fun toggle(receiver: NetworkReceiver): Boolean = post("${receiver.controlUrl}keypress/Play")

    fun stop(receiver: NetworkReceiver): Boolean = post("${receiver.controlUrl}keypress/Home")
}
