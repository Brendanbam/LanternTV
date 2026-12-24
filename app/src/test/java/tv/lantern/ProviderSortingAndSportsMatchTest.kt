package tv.lantern

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProviderSortingAndSportsMatchTest {

    private fun ch(
        id: String,
        title: String,
        genre: String = "AM | USA SPORTS ",
        now: String = "",
    ) =
        Item(
            title = title,
            url = "http://example.invalid/$id.ts",
            genre = genre,
            art = R.drawable.field,
            channel = id,
            live = true,
            now = now,
        )

    @Test
    fun decorativeSeparatorsRemovedAndEventOnlyDemotedAnd4kBeforeBackup() {
        val sweeper = ChannelHealthSweeper(RuntimeEnvironment.getApplication())
        val channels =
            listOf(
                ch("sep1", "✦●✦USA| SPORTS✦●✦ "),
                ch("sep2", "Account Information", genre = "Accout Information"),
                ch("idle", "US| NHL LIVE 01 [EVENT ONLY]", genre = "AM | USA NHL"),
                ch("bk1", "US| ESPN 1 HD [BK1]", genre = "AM | USA ESPN"),
                ch("bk", "US| ESPN 1 HD [BK]", genre = "AM | USA ESPN"),
                ch("hd", "US| ESPN 1 HD", genre = "AM | USA ESPN"),
                ch("4k", "US| ESPN 1 4K", genre = "AM | USA ESPN"),
            )

        val ordered = sweeper.filterAndOrderChannels(channels)
        val titles = ordered.map { it.title }
        assertFalse(titles.any { it.contains("✦") || it == "Account Information" })
        assertEquals("US| ESPN 1 4K", titles[0])
        assertEquals("US| ESPN 1 HD", titles[1])
        assertEquals("US| ESPN 1 HD [BK]", titles[2])
        assertEquals("US| ESPN 1 HD [BK1]", titles[3])
        assertEquals("US| NHL LIVE 01 [EVENT ONLY]", titles.last())
    }

    @Test
    fun liveCategorySortRankPrioritizesSportsNewsAndBroadcastOverOverflow() {
        val categories =
            listOf(
                "AM | USA FLO",
                "AM | USA CINEMANIA",
                "AM | USA CBS",
                "AM | USA NEWS",
                "AM | USA SPORTS ",
                "AM | USA ESPN",
            )
        val sorted = categories.sortedWith(compareBy<String> { liveCategorySortRank(it) }.thenBy { it })
        assertEquals(listOf("AM | USA ESPN", "AM | USA SPORTS "), sorted.take(2))
        assertEquals("AM | USA NEWS", sorted[2])
        assertEquals("AM | USA CBS", sorted[3])
        assertTrue(sorted.indexOf("AM | USA FLO") > sorted.indexOf("AM | USA CBS"))
    }

    @Test
    fun nflLiveEventChannelWinsOverNetworkAndExcludesSpinOffs() {
        val channels =
            listOf(
                ch("fox_news", "US| FOX NEWS HD", genre = "AM | USA NEWS"),
                ch("fox_hi", "US| FOX 02 (KHON) HONOLULU", genre = "AM | USA FOX"),
                ch("fox_det", "US| FOX 02 (WJBK) DETROIT", genre = "AM | USA FOX"),
                ch("fox_4k", "US| FOX 4K INTERNAL", genre = "AM | USA FOX"),
                ch("nfl_01", "US| NFL LIVE 01 [TNF 8:15pm Texans at Eagles]", genre = "AM | USA NFL"),
                ch("espn_001", "US| ESPN+ 001 [Darts]", genre = "AM | USA ESPN PLUS"),
            )
        val game =
            Match(
                league = "NFL",
                name = "Houston Texans at Philadelphia Eagles",
                sides = listOf(Side("Houston Texans", "HOU"), Side("Philadelphia Eagles", "PHI")),
                state = "in",
                detail = "Q2 · 4:12",
                start = 1000L,
                networks = listOf("FOX"),
            )

        val binding = SportsChannelIndex(channels).bind(game)
        assertNotNull(binding.primaryChannel)
        assertEquals("nfl_01", binding.primaryChannel?.channel)
        assertFalse(binding.channels.any { it.channel == "fox_news" || it.channel == "espn_001" })
    }

    @Test
    fun detroitLionsOnFoxAndCbsPreferDetroitAffiliateAndNationalOverHonoluluOrNews() {
        val channels =
            listOf(
                ch("cbsn", "US| CBSN/CBS NEWS HD", genre = "AM | USA CBS"),
                ch("cbs_hi", "US| CBS 02 (KGMB) HONOLULU", genre = "AM | USA CBS"),
                ch("cbs_det", "US| CBS 62 (WWJ) DETROIT", genre = "AM | USA CBS"),
                ch("fox_hi", "US| FOX 02 (KHON) HONOLULU", genre = "AM | USA FOX"),
                ch("fox_det", "US| FOX 02 (WJBK) DETROIT", genre = "AM | USA FOX"),
            )
        val lionsOnCbs =
            Match(
                league = "NFL",
                name = "Detroit Lions at Chicago Bears",
                sides = listOf(Side("Detroit Lions", "DET"), Side("Chicago Bears", "CHI")),
                state = "in",
                detail = "Q1 · 9:00",
                start = 1000L,
                networks = listOf("CBS"),
            )
        val cbsBinding = SportsChannelIndex(channels).bind(lionsOnCbs)
        assertEquals("cbs_det", cbsBinding.primaryChannel?.channel)
        assertFalse(cbsBinding.channels.any { it.channel == "cbsn" })

        val lionsOnFox = lionsOnCbs.copy(networks = listOf("FOX"))
        val foxBinding = SportsChannelIndex(channels).bind(lionsOnFox)
        assertEquals("fox_det", foxBinding.primaryChannel?.channel)
    }

    @Test
    fun nhlDedicatedTeamChannelsAndDetroitSportsnetMatchAndParseCleanly() {
        val channels =
            listOf(
                ch("cbj", "US| NHL COLUMB BLUE JACKETS HD", genre = "AM | USA NHL"),
                ch("mtl", "US| NHL MONTRÉAL CANADIENS HD", genre = "AM | USA NHL"),
                ch("det_nhl", "US| NHL DETROIT RED WINGS HD", genre = "AM | USA NHL"),
                ch("det_rsn", "US| DETROIT SPORTSNET FHD", genre = "AM | USA SPORTS "),
            )
        val wingsVsHabs =
            Match(
                league = "NHL",
                name = "Detroit Red Wings at Montreal Canadiens",
                sides = listOf(Side("Detroit Red Wings", "DET"), Side("Montreal Canadiens", "MTL")),
                state = "in",
                detail = "2nd · 11:20",
                start = 1000L,
                networks = listOf("FDSN"),
            )
        val binding = SportsChannelIndex(channels).bind(wingsVsHabs)
        assertNotNull(binding.primaryChannel)
        assertTrue(binding.channels.any { it.channel == "det_nhl" })
        assertTrue(binding.channels.any { it.channel == "mtl" })
        assertTrue(binding.channels.any { it.channel == "det_rsn" })
    }

    @Test
    fun nonEnglishLiveCategoriesHiddenAndLabelsFormattedCleanly() {
        assertTrue(isNonEnglishLiveCategory("AM | USA LATINO"))
        assertTrue(isNonEnglishLiveCategory("AM | USA UNIVISION"))
        assertTrue(isNonEnglishLiveCategory("AM | USA TELEMUNDO"))
        assertTrue(isNonEnglishLiveCategory("AM | CANADA FRANÇAIS"))
        assertTrue(isNonEnglishLiveCategory("AM | USA VIX"))
        assertTrue(isNonEnglishLiveCategory("Accout Information"))

        assertFalse(isNonEnglishLiveCategory("AM | USA SPORTS "))
        assertFalse(isNonEnglishLiveCategory("AM | USA NEWS"))
        assertFalse(isNonEnglishLiveCategory("AM | USA ABC"))

        assertEquals("USA · Kids & Family", formatLiveCategoryLabel("AM | USA KIDS&FAMLIY "))
        assertEquals("USA · 24/7 Series", formatLiveCategoryLabel("AM | USA 24/7 SEREIS"))
        assertEquals("USA · Sports", formatLiveCategoryLabel("AM | USA SPORTS "))
        assertEquals("USA · ESPN+", formatLiveCategoryLabel("AM | USA ESPN PLUS"))
    }
}
