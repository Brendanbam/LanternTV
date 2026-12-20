package tv.lantern

import org.junit.Assert.*
import org.junit.Test

class SamsungTest {
    @Test fun alreadyPlayingDoesNotReceiveAnotherPlay() {
        val actions = mutableListOf<String>()
        val result = samsungPlayback("Film", "https://example.org/movie.mp4", "video/mp4", {}) { action, _ ->
            actions += action
            TvReply(200, "PLAYING")
        }
        assertNull(result)
        assertEquals(listOf("SetAVTransportURI", "GetTransportInfo"), actions)
    }

    @Test fun retriesRejectedMetadataAndWaitsForTv() {
        var sets = 0
        var plays = 0
        val result = samsungPlayback("Film", "https://example.org/movie?a=1&b=2", "video/mp4", {}) { action, body ->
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
        val result = samsungPlayback("Film", "https://example.org/movie", "video/mp4", { elapsed += it }) { action, _ ->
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
        val result = samsungPlayback("Film", "https://example.org/movie", "video/mp4", {}) { _, _ ->
            TvReply(200, "STOPPED")
        }
        assertNotNull(result)
    }

    @Test fun deniedTvIsNotRetried() {
        var count = 0
        val result = samsungPlayback("Film", "https://example.org/movie", "video/mp4", {}) { _, _ ->
            count++
            TvReply(403)
        }
        assertEquals(1, count)
        assertTrue(result.orEmpty().contains("403"))
    }
}
