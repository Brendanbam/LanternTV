package tv.lantern

import org.junit.Assert.*
import org.junit.Test

class SamsungTest {
    @Test fun fireTvUsesTheSamePlaybackChecksWithoutSamsungMessages() {
        val stick = NetworkReceiver("stick", "Fire TV Stick", CastProtocol.DLNA, "http://example.org/control", "example.org")
        val result = receiverPlayback(stick.castLabel(), "Film", "https://example.org/movie", "video/mp4", {}) { _, _ ->
            TvReply(403)
        }
        assertTrue(result.orEmpty().contains("Fire TV"))
        assertFalse(result.orEmpty().contains("Samsung"))
    }

    @Test fun receiverWithoutStatusSupportCanAcceptPlayback() {
        val calls = mutableListOf<String>()
        val result = receiverPlayback("DLNA receiver", "Film", "https://example.org/movie", "video/mp4", {}) { action, _ ->
            calls += action
            if (action == "GetTransportInfo") TvReply(500, fault = "401") else TvReply(200)
        }
        assertNull(result)
        assertEquals(1, calls.count { it == "Play" })
    }

    @Test fun alreadyPlayingDoesNotReceiveAnotherPlay() {
        val actions = mutableListOf<String>()
        val result = receiverPlayback("Samsung TV", "Film", "https://example.org/movie.mp4", "video/mp4", {}) { action, _ ->
            actions += action
            TvReply(200, "PLAYING")
        }
        assertNull(result)
        assertEquals(listOf("SetAVTransportURI", "GetTransportInfo"), actions)
    }

    @Test fun retriesRejectedMetadataAndWaitsForTv() {
        var sets = 0
        var plays = 0
        val result = receiverPlayback("Samsung TV", "Film", "https://example.org/movie?a=1&b=2", "video/mp4", {}) { action, body ->
            when (action) {
                "SetAVTransportURI" -> {
                    assertTrue(body.contains("movie?a=1&amp;b=2"))
                    if (++sets == 1) TvReply(500, fault = "402") else {
                        assertFalse(body.contains("DIDL-Lite"))
                        TvReply(200)
                    }
                }
                "Play" -> if (++plays == 1) TvReply(500, fault = "701") else TvReply(200)
                else -> TvReply(200, if (plays == 2) "PLAYING" else "STOPPED")
            }
        }
        assertNull(result)
        assertEquals(2, sets)
        assertEquals(2, plays)
    }

    @Test fun waitsForSlowTvWithoutRepeatingPlay() {
        var elapsed = 0L
        var plays = 0
        val result = receiverPlayback("Samsung TV", "Film", "https://example.org/movie", "video/mp4", { elapsed += it }) { action, _ ->
            if (action == "Play") plays++
            TvReply(200, when {
                elapsed > 8000 -> "PLAYING"
                plays > 0 -> "TRANSITIONING"
                else -> "STOPPED"
            })
        }
        assertNull(result)
        assertEquals(1, plays)
    }

    @Test fun stoppedTvIsNotReportedAsPlaying() {
        val result = receiverPlayback("Samsung TV", "Film", "https://example.org/movie", "video/mp4", {}) { _, _ ->
            TvReply(200, "STOPPED")
        }
        assertNotNull(result)
    }

    @Test fun deniedTvIsNotRetried() {
        var count = 0
        val result = receiverPlayback("Samsung TV", "Film", "https://example.org/movie", "video/mp4", {}) { _, _ ->
            count++
            TvReply(403)
        }
        assertEquals(1, count)
        assertTrue(result.orEmpty().contains("403"))
    }

    @Test fun toleratesTransientGetTransportInfoTimeoutsWhileBuffering() {
        var polls = 0
        val result = receiverPlayback("Samsung TV", "NFL Live", "https://example.org/live", "video/mp2t", {}, live = true) { action, _ ->
            when (action) {
                "SetAVTransportURI" -> TvReply(200)
                "Play" -> TvReply(200)
                else -> {
                    polls++
                    when {
                        polls <= 2 -> TvReply(0, detail = "timeout")
                        polls == 3 -> TvReply(200, "TRANSITIONING")
                        else -> TvReply(200, "PLAYING")
                    }
                }
            }
        }
        assertNull(result)
    }

    @Test fun retriesMime714WithMpegTsAndReportsPopupTimeoutHint() {
        val mimes = mutableListOf<String>()
        val ok = receiverPlayback("Samsung TV", "NFL Live", "https://example.org/live", "video/mp4", {}, live = true) { action, body ->
            when (action) {
                "SetAVTransportURI" -> {
                    mimes += body
                    if (mimes.size == 1) TvReply(500, fault = "714") else TvReply(200)
                }
                "Play" -> TvReply(200)
                else -> TvReply(200, "PLAYING")
            }
        }
        assertNull(ok)
        assertEquals(2, mimes.size)
        assertTrue(mimes[1].contains("video/mp2t"))

        val timeoutErr = receiverPlayback("Samsung TV", "NFL Live", "https://example.org/live", "video/mp2t", {}, live = true) { _, _ ->
            TvReply(0, detail = "timeout")
        }
        assertTrue(timeoutErr.orEmpty().contains("Allow"))
    }

    @Test fun liveDidlUsesVideoBroadcastClassAndLiveOpFlags() {
        val didl = buildDidlLite("NFL Live", "http://192.168.1.10:8080/stream.ts", "video/mp2t", live = true)
        assertTrue(didl.contains("object.item.videoItem.videoBroadcast"))
        assertTrue(didl.contains("DLNA.ORG_OP=00"))
    }
}
