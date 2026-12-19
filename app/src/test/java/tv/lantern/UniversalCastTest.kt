package tv.lantern

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UniversalCastTest {
    @Test
    fun parsesDlnaAvTransportDescriptionAndResolvesControlUrl() {
        val xml =
            """
            <?xml version="1.0"?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <friendlyName>Living Room Firestick (AirScreen)</friendlyName>
                <manufacturer>Amazon</manufacturer>
                <UDN>uuid:1234-5678</UDN>
                <serviceList>
                  <service>
                    <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                    <controlURL>/upnp/control/AVTransport1</controlURL>
                  </service>
                </serviceList>
              </device>
            </root>
            """
                .trimIndent()
        val receiver = parseDlnaDescription("http://192.168.1.42:49152/description.xml", xml)
        assertNotNull(receiver)
        assertEquals("Living Room Firestick (AirScreen)", receiver!!.name)
        assertEquals(CastProtocol.DLNA, receiver.protocol)
        assertEquals("http://192.168.1.42:49152/upnp/control/AVTransport1", receiver.controlUrl)
        assertEquals("192.168.1.42", receiver.host)
    }

    @Test
    fun parsesRokuEcpDeviceDescription() {
        val xml =
            """
            <?xml version="1.0" encoding="UTF-8" ?>
            <root xmlns="urn:schemas-upnp-org:device-1-0">
              <device>
                <udn>roku-999</udn>
                <friendly-device-name>Bedroom Roku TV</friendly-device-name>
                <model-name>Roku TV</model-name>
              </device>
            </root>
            """
                .trimIndent()
        val receiver = parseRokuDescription("http://192.168.1.88:8060/", xml)
        assertNotNull(receiver)
        assertEquals("Bedroom Roku TV", receiver!!.name)
        assertEquals(CastProtocol.ROKU, receiver.protocol)
        assertEquals("http://192.168.1.88:8060/", receiver.controlUrl)
    }

    @Test
    fun formatsDlnaTimeAndEscapesDidlXml() {
        assertEquals("01:02:03", formatDlnaTime(3_723_000L))
        val didl = buildDidlLite("Tom & Jerry <HD>", "https://example.invalid/a?x=1&y=2", "video/mp4")
        assertTrue(didl.contains("Tom &amp; Jerry &lt;HD&gt;"))
        assertTrue(didl.contains("x=1&amp;y=2"))
    }
}
