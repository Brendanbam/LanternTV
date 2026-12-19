package tv.lantern

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SeriesInfoTest {
    @Test fun episodesAndDetailsUseOneRequestEvenWhenMetadataIsMissing() {
        for (plot in listOf("A fast show", "")) {
            var calls = 0
            val api = Xtream(Account("https://example.org", "demo", "demo")) {
                calls++
                """{"info":{"plot":"$plot"},"episodes":{"1":[{"id":"101","episode_num":1,"container_extension":"mp4"}]}}"""
            }
            val show = Item("Show", "", 0, show = "Show", seriesId = "12", englishVod = true)
            val episode = api.episodes(show).single()
            assertEquals(plot, api.seriesDetails(episode)?.plot.orEmpty())
            assertEquals(1, calls)
        }
    }
}
