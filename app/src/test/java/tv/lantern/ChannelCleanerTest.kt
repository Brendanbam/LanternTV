package tv.lantern

import org.junit.Assert.*
import org.junit.Test

class ChannelCleanerTest {

    @Test
    fun cleansPromptCanonicalExamplesAccurately() {
        val espn = cleanChannelName("US| VIP ESPN FHD 60FPS RAW")
        assertEquals("ESPN", espn.displayTitle)
        assertEquals(listOf("FHD", "60FPS"), espn.qualityBadges)
        assertEquals("US", espn.regionBadge)
        assertFalse(espn.isBackupFeed)
        assertEquals("espn", espn.brandInfo?.canonicalKey)

        val cbsDenver = cleanChannelName("US| CBS (KCNC) DENVER HEVC")
        assertEquals("CBS Denver", cbsDenver.displayTitle)
        assertTrue(cbsDenver.qualityBadges.isEmpty())
        assertEquals("US", cbsDenver.regionBadge)
        assertFalse(cbsDenver.isBackupFeed)
        assertEquals("cbs", cbsDenver.brandInfo?.canonicalKey)

        val fs1 = cleanChannelName("US| FS1 4K BACKUP")
        assertEquals("Fox Sports 1", fs1.displayTitle)
        assertEquals(listOf("4K"), fs1.qualityBadges)
        assertEquals("US", fs1.regionBadge)
        assertTrue(fs1.isBackupFeed)
        assertEquals("fs1", fs1.brandInfo?.canonicalKey)

        val fs2 = cleanChannelName("US| FS2 FHD")
        assertEquals("Fox Sports 2", fs2.displayTitle)
        assertEquals(listOf("FHD"), fs2.qualityBadges)
        assertEquals("US", fs2.regionBadge)
        assertEquals("fs2", fs2.brandInfo?.canonicalKey)

        val nfl = cleanChannelName("US| NFL NETWORK 60FPS")
        assertEquals("NFL Network", nfl.displayTitle)
        assertEquals(listOf("60FPS"), nfl.qualityBadges)
        assertEquals("US", nfl.regionBadge)
        assertEquals("nfl_network", nfl.brandInfo?.canonicalKey)

        val nhl = cleanChannelName("US| NHL NETWORK RAW")
        assertEquals("NHL Network", nhl.displayTitle)
        assertTrue(nhl.qualityBadges.isEmpty())
        assertEquals("US", nhl.regionBadge)
        assertEquals("nhl_network", nhl.brandInfo?.canonicalKey)

        val nba = cleanChannelName("US| NBA TV")
        assertEquals("NBA TV", nba.displayTitle)
        assertTrue(nba.qualityBadges.isEmpty())
        assertEquals("US", nba.regionBadge)
        assertEquals("nba_tv", nba.brandInfo?.canonicalKey)

        val hboEast = cleanChannelName("US| HBO EAST FHD")
        assertEquals("HBO East", hboEast.displayTitle)
        assertEquals(listOf("FHD"), hboEast.qualityBadges)
        assertEquals("US", hboEast.regionBadge)
        assertEquals("hbo", hboEast.brandInfo?.canonicalKey)
    }

    @Test
    fun stripsMessyIptvPrefixesSuffixesBracketsAndDecorations() {
        data class Case(
            val raw: String,
            val expectedTitle: String,
            val expectedBadges: List<String> = emptyList(),
            val expectedRegion: String = "",
            val expectedBackup: Boolean = false,
            val expectedBrandKey: String? = null,
        )

        val cases =
            listOf(
                Case("##### ENTERTAINMENT #####", "Entertainment"),
                Case("*** US| VIP ESPN2 UHD 60FPS ***", "ESPN2", listOf("UHD", "60FPS"), "US", false, "espn"),
                Case("[US] [FHD] [HEVC] TNT (BACKUP)", "TNT", listOf("FHD"), "US", true, "tnt"),
                Case("UK| SKY SPORTS F1 UHD 50FPS (BKUP)", "Sky Sports F1", listOf("UHD", "50FPS"), "UK", true, "sky_sports"),
                Case("CA| TSN 1 FHD (H265)", "TSN 1", listOf("FHD"), "CA", false, "tsn"),
                Case("US| VIP H.265 TBS 1080P BK", "TBS", listOf("1080P"), "US", true, "tbs"),
                Case("US: FOX 5 NEW YORK (WNYW) 1080P", "FOX 5 New York", listOf("1080P"), "US", false, "fox"),
                Case("US - NBC CHICAGO WMAQ-TV HD", "NBC Chicago", listOf("HD"), "US", false, "nbc"),
                Case("US| ABC LOS ANGELES KABC FHD", "ABC Los Angeles", listOf("FHD"), "US", false, "abc"),
                Case("101 | CNN INTERNATIONAL FHD", "CNN International", listOf("FHD"), "", false, "cnn"),
                Case("USA| USA NETWORK 4K HDR10+", "USA Network", listOf("4K", "HDR10+"), "US", false, "usa_network"),
                Case("UK| BBC ONE [HD] (ALT)", "BBC One", listOf("HD"), "UK", true, "bbc"),
                Case("US| NFL REDZONE 60 FPS FEED", "NFL RedZone", listOf("60FPS"), "US", false, "nfl_network"),
                Case("US| MLB NETWORK H.264 RAW", "MLB Network", emptyList(), "US", false, "mlb_network"),
                Case("US| UFC PPV 4K UHD", "UFC PPV", listOf("4K", "UHD"), "US", false, "ufc"),
                Case("US| WWE NETWORK SD", "WWE Network", listOf("SD"), "US", false, "wwe"),
                Case("US| BIG TEN NETWORK FHD", "Big Ten Network", listOf("FHD"), "US", false, "btn"),
                Case("US| SEC NETWORK 60FPS", "SEC Network", listOf("60FPS"), "US", false, "sec_network"),
                Case("US| ACC NETWORK RAW", "ACC Network", emptyList(), "US", false, "acc_network"),
                Case("US| PBS KIDS (S)", "PBS Kids", emptyList(), "US", false, "pbs"),
                Case("US| AMC EAST (H.265) [HD]", "AMC East", listOf("HD"), "US", false, "amc"),
                Case("US| A&E (WEST) FHD", "A&E West", listOf("FHD"), "US", false, "ae"),
                Case("US| HGTV [720P] (ALT FEED)", "HGTV", listOf("720P"), "US", true, "hgtv"),
                Case("US| SYFY 1080P DIRECT", "SYFY", listOf("1080P"), "US", false, "syfy"),
                Case("US| TCM TURNER CLASSIC MOVIES", "TCM Turner Classic Movies", emptyList(), "US", false, "tcm"),
                Case("US| COMEDY CENTRAL (BACKUP) HEVC", "Comedy Central", emptyList(), "US", true, "comedy_central"),
                Case("US| TRUTV HD", "truTV", listOf("HD"), "US", false, "trutv"),
                Case("US| BEIN SPORTS FHD", "beIN Sports", listOf("FHD"), "US", false, "bein_sports"),
                Case("US| CBS SPORTS NETWORK 60FPS", "CBS Sports Network", listOf("60FPS"), "US", false, "cbs_sports"),
                Case("US| NBC SPORTS BOSTON FHD", "NBC Sports Boston", listOf("FHD"), "US", false, "nbc_sports"),
                Case("US| FOX NEWS CHANNEL (BK)", "Fox News", emptyList(), "US", true, "fox_news"),
            )

        for (c in cases) {
            val res = cleanChannelName(c.raw)
            assertEquals("displayTitle mismatch for '${c.raw}'", c.expectedTitle, res.displayTitle)
            assertEquals("badges mismatch for '${c.raw}'", c.expectedBadges, res.qualityBadges)
            assertEquals("region mismatch for '${c.raw}'", c.expectedRegion, res.regionBadge)
            assertEquals("backup mismatch for '${c.raw}'", c.expectedBackup, res.isBackupFeed)
            assertEquals("brandKey mismatch for '${c.raw}'", c.expectedBrandKey, res.brandInfo?.canonicalKey)
        }
    }

    @Test
    fun preservesAcronymsAndDoesNotOverStripValidWords() {
        val acronyms =
            listOf(
                "ESPN", "CBS", "NBC", "ABC", "FOX", "CNN", "TNT", "TBS", "USA", "HBO",
                "NFL", "NHL", "NBA", "MLB", "UFC", "WWE", "BTN", "SEC", "ACC", "PBS",
                "FX", "AMC", "A&E", "BET", "HGTV", "MTV", "SYFY", "TCM", "BBC",
            )
        for (acr in acronyms) {
            val cleaned = cleanChannelName("US| $acr FHD")
            assertTrue(
                "Acronym $acr should be preserved in '${cleaned.displayTitle}'",
                cleaned.displayTitle.startsWith(acr),
            )
            assertNotNull("Catalog should match $acr", cleaned.brandInfo)
        }

        // WEST / KIDS / US Open must not be stripped as callsigns or region prefixes
        assertEquals("HBO West", cleanChannelName("US| HBO WEST FHD").displayTitle)
        assertEquals("PBS Kids", cleanChannelName("PBS KIDS").displayTitle)
        assertEquals("US Open Tennis", cleanChannelName("US Open Tennis HD").displayTitle)
        assertEquals("WGN 9 Chicago", cleanChannelName("WGN 9 CHICAGO HD").displayTitle)
    }

    @Test
    fun brandCatalogCoversAtLeastFortyNetworksWithoutFalsePositives() {
        assertTrue(
            "Expected 40+ brands in ChannelBrandCatalog, found ${ChannelBrandCatalog.entries.size}",
            ChannelBrandCatalog.entries.size >= 40,
        )
        val keys = ChannelBrandCatalog.entries.map { it.canonicalKey }
        assertEquals("Canonical keys must be unique", keys.size, keys.distinct().size)
        for (brand in ChannelBrandCatalog.entries) {
            assertTrue(brand.monogram.isNotBlank())
            assertNotEquals(brand.accentColor, brand.secondaryColor)
        }

        // Specific sub-networks take precedence over parent networks
        assertEquals("fs1", ChannelBrandCatalog.match("Fox Sports 1")?.canonicalKey)
        assertEquals("fs2", ChannelBrandCatalog.match("Fox Sports 2")?.canonicalKey)
        assertEquals("fox_news", ChannelBrandCatalog.match("Fox News")?.canonicalKey)
        assertEquals("cbs_sports", ChannelBrandCatalog.match("CBS Sports Network")?.canonicalKey)
        assertEquals("nbc_sports", ChannelBrandCatalog.match("NBC Sports Bay Area")?.canonicalKey)
        assertEquals("fox", ChannelBrandCatalog.match("FOX Denver")?.canonicalKey)
        assertEquals("cbs", ChannelBrandCatalog.match("CBS Denver")?.canonicalKey)

        // Word-boundary safety: no false-positive matches on unrelated words
        assertNull(ChannelBrandCatalog.match("Access Hollywood"))
        assertNull(ChannelBrandCatalog.match("Better Homes"))
        assertNull(ChannelBrandCatalog.match("Entertainment"))

        // Deterministic fallback badge for uncatalogued channels
        val fallback = ChannelBrandCatalog.fallbackFor("Spectrum Sports 1")
        assertEquals("SS1", fallback.monogram)
        assertEquals(fallback, ChannelBrandCatalog.fallbackFor("Spectrum Sports 1"))
    }

    @Test
    fun cleanChannelNeverMutatesItemIdentityOrUrlAndHandlesEmptyInput() {
        val originalTitle = "US| VIP ESPN FHD 60FPS RAW"
        val originalUrl = "https://stream.example.invalid/live/12345.m3u8"
        val originalChannelId = "ESPN.us"
        val item =
            Item(
                title = originalTitle,
                url = originalUrl,
                art = 0,
                live = true,
                channel = originalChannelId,
            )
        val idBefore = item.id

        val cleaned = cleanChannel(item)
        assertEquals("ESPN", cleaned.displayTitle)
        assertEquals(listOf("FHD", "60FPS"), cleaned.qualityBadges)
        assertEquals("US", cleaned.regionBadge)
        assertEquals("espn", cleaned.brandInfo?.canonicalKey)

        // Underlying Item properties must remain 100% untouched
        assertEquals(originalTitle, item.title)
        assertEquals(originalUrl, item.url)
        assertEquals(originalChannelId, item.channel)
        assertEquals(idBefore, item.id)

        // Region inferred from Item.channel suffix when title lacks a region tag
        val noPrefixItem =
            Item(
                title = "CNN HD",
                url = "https://stream.example.invalid/cnn.m3u8",
                art = 0,
                live = true,
                channel = "CNN.us",
            )
        val inferred = cleanChannel(noPrefixItem)
        assertEquals("CNN", inferred.displayTitle)
        assertEquals("US", inferred.regionBadge)
        assertEquals("CNN.us", noPrefixItem.channel)

        // Blank / whitespace input is safe
        val blank = cleanChannelName("   ")
        assertEquals("", blank.displayTitle)
        assertTrue(blank.qualityBadges.isEmpty())
        assertEquals("", blank.regionBadge)
        assertNull(blank.brandInfo)
        assertFalse(blank.isBackupFeed)
    }
}
