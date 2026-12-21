package tv.lantern

import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VodMetadataNormalizerTest {

    @Test
    fun `cleanVodTitle strips scene dots codecs audio and release groups`() {
        val matrix =
            cleanVodTitle("The.Matrix.1999.2160p.UHD.BluRay.x265.HEVC.10bit.HDR.Atmos-SPARKS")
        assertEquals("The Matrix", matrix.title)
        assertEquals(1999, matrix.year)
        assertEquals(listOf("4K", "HDR"), matrix.qualityBadges)

        val dune =
            cleanVodTitle("4K | US | Dune_Part_Two_(2024)_UHD_BDRip_x265_AAC_PROPER-RARBG")
        assertEquals("Dune Part Two", dune.title)
        assertEquals(2024, dune.year)
        assertEquals(listOf("4K"), dune.qualityBadges)

        val batman =
            cleanVodTitle("The.Batman.2022.REPACK.1080p.HDRip.MULTI.DUAL.DDP5.1.H265-EVO")
        assertEquals("The Batman", batman.title)
        assertEquals(2022, batman.year)
        assertEquals(listOf("1080p"), batman.qualityBadges)
        assertFalse("HDRip must not emit HDR badge", "HDR" in batman.qualityBadges)
    }

    @Test
    fun `cleanVodTitle strips provider prefixes bracketed years and preserves hyphens in titles`() {
        val stranger =
            cleanVodTitle("NF - Stranger Things [2024] [1080p] WEB-DL DDP5.1 H.264-NTb")
        assertEquals("Stranger Things", stranger.title)
        assertEquals(2024, stranger.year)
        assertEquals(listOf("1080p"), stranger.qualityBadges)

        val spider =
            cleanVodTitle("EN - Spider-Man: Across the Spider-Verse (2023) 2160p HDR10+ REMUX Atmos-FGT")
        assertEquals("Spider-Man: Across the Spider-Verse", spider.title)
        assertEquals(2023, spider.year)
        assertEquals(listOf("4K", "HDR10+"), spider.qualityBadges)

        val blacklist = cleanVodTitle("EN - The Blacklist 4K (2013) (US)")
        assertEquals("The Blacklist", blacklist.title)
        assertEquals(2013, blacklist.year)
        assertEquals(listOf("4K"), blacklist.qualityBadges)
    }

    @Test
    fun `cleanVodTitle protects numeric titles and respects fallback year`() {
        val warFilm = cleanVodTitle("1917 (2019) 1080p WEBRip x264-YTS.MX")
        assertEquals("1917", warFilm.title)
        assertEquals(2019, warFilm.year)
        assertEquals(listOf("1080p"), warFilm.qualityBadges)

        val warFilmDotted = cleanVodTitle("1917.2019.1080p.BluRay.x264-SPARKS")
        assertEquals("1917", warFilmDotted.title)
        assertEquals(2019, warFilmDotted.year)

        val show1899 = cleanVodTitle("1899 4K", fallbackYear = 2022)
        assertEquals("1899", show1899.title)
        assertEquals(2022, show1899.year)
        assertEquals(listOf("4K"), show1899.qualityBadges)

        val bladeRunner = cleanVodTitle("Blade Runner 2049 (2017) 4K HDR")
        assertEquals("Blade Runner 2049", bladeRunner.title)
        assertEquals(2017, bladeRunner.year)
        assertEquals(listOf("4K", "HDR"), bladeRunner.qualityBadges)

        val dottedSpaces = cleanVodTitle("Mr. Robot (2015)")
        assertEquals("Mr. Robot", dottedSpaces.title)
        assertEquals(2015, dottedSpaces.year)

        val shortWordTitle = cleanVodTitle("It (2017) 1080p BluRay")
        assertEquals("It", shortWordTitle.title)
        assertEquals(2017, shortWordTitle.year)
        assertEquals(listOf("1080p"), shortWordTitle.qualityBadges)

        val lastOfUs = cleanVodTitle("The.Last.of.Us.2023.2160p.WEB-DL.DDP5.1.Atmos.HDR-NTb")
        assertEquals("The Last of Us", lastOfUs.title)
        assertEquals(2023, lastOfUs.year)
        assertEquals(listOf("4K", "HDR"), lastOfUs.qualityBadges)
    }

    @Test
    fun `formatRuntime normalizes minutes seconds and HH MM SS formats`() {
        assertEquals("2h 16m", formatRuntime("136 min"))
        assertEquals("2h 16m", formatRuntime("02:16:00"))
        assertEquals("2h 16m", formatRuntime("136"))
        assertEquals("2h 16m", formatRuntime("8160"))
        assertEquals("45m", formatRuntime("45 min"))
        assertEquals("45m", formatRuntime("45"))
        assertEquals("45m", formatRuntime("2700"))
        assertEquals("2h", formatRuntime("120 min"))
        assertEquals("46m", formatRuntime("00:45:30"))
        assertEquals("", formatRuntime("00:00:00"))
        assertEquals("", formatRuntime("0"))
        assertEquals("", formatRuntime("N/A"))
        assertEquals("", formatRuntime(""))
    }

    @Test
    fun `cleanSynopsis strips HTML tags and decodes common HTML entities`() {
        val raw =
            "<p>Neo&nbsp;discovers the <b>Matrix</b> &mdash; a simulated world &amp; " +
                "Morpheus&#39;s crew fights &quot;agents&quot; &ndash; every day.&hellip;</p>"
        assertEquals(
            "Neo discovers the Matrix \u2014 a simulated world & Morpheus's crew fights \"agents\" \u2013 every day.\u2026",
            cleanSynopsis(raw),
        )
        assertEquals("First line. Second line.", cleanSynopsis("<p>First line.</p><p>Second line.</p>"))
        assertEquals("Tom & Jerry's Big Adventure", cleanSynopsis("Tom &amp; Jerry&#x27;s<br/>Big Adventure"))
        assertEquals("", cleanSynopsis("   <p><br/></p>  "))
    }

    @Test
    fun `buildFallbackVodVisual never returns blank visuals and leaves Item identity intact`() {
        val originalUrl = "https://provider.invalid/movie/12345.mkv"
        val originalChannel = "vod-ch-99"
        val item =
            Item(
                title = "The.Matrix.1999.2160p.UHD.BluRay.x265-SPARKS",
                url = originalUrl,
                art = 0,
                channel = originalChannel,
                genre = "Sci-Fi, Action",
                year = "1999",
                duration = "02:16:00",
            )
        val expectedId = item.id
        val visual = buildFallbackVodVisual(item, "The Matrix")

        assertTrue(visual.gradientColors.size >= 3)
        assertFalse(visual.gradientColors.any { it == Color.Gray || it == Color.Transparent })
        assertNotEquals(Color.Gray, visual.accentColor)
        assertEquals("MA", visual.monogram)
        assertEquals("4K", visual.badge)
        assertEquals("Sci-Fi", visual.genreTag)
        assertTrue(visual.fallbackSynopsis.contains("1999"))
        assertTrue(visual.fallbackSynopsis.contains("2h 16m"))
        assertTrue(visual.fallbackSynopsis.contains("Sci-Fi"))

        // Underlying Item properties remain strictly untouched
        assertEquals(originalUrl, item.url)
        assertEquals(expectedId, item.id)
        assertEquals(originalChannel, item.channel)

        val showItem =
            Item(
                title = "Pilot",
                url = "https://provider.invalid/ep/1.mp4",
                art = 0,
                show = "Breaking Bad",
                season = 1,
                episode = 1,
                description = "<p>A chemistry teacher &amp; former student team up.</p>",
            )
        val showVisual = buildFallbackVodVisual(showItem, "")
        assertEquals("BB", showVisual.monogram)
        assertEquals("S1 · E1", showVisual.badge)
        assertEquals("Series", showVisual.genreTag)
        assertEquals("A chemistry teacher & former student team up.", showVisual.fallbackSynopsis)
    }

    @Test
    fun `artworkQuery handles dot separated bracketed years codecs and episode markers`() {
        val matrix =
            Item(
                title = "The.Matrix.1999.2160p.UHD.BluRay.x265.HEVC.10bit.HDR.Atmos-SPARKS",
                url = "https://example.invalid/matrix.mkv",
                art = 0,
            )
        assertEquals(ArtworkQuery("The Matrix", 1999, false), matrix.artworkQuery())

        val dune =
            Item(
                title = "Dune.Part.Two.[2024].1080p.WEB-DL.DDP5.1.H264-FLUX",
                url = "https://example.invalid/dune.mkv",
                art = 0,
            )
        assertEquals(ArtworkQuery("Dune Part Two", 2024, false), dune.artworkQuery())

        val episodeFromTitle =
            Item(
                title = "Breaking.Bad.S01E01.Pilot.2008.1080p.BluRay.x264-DEMAND",
                url = "https://example.invalid/bb.mkv",
                art = 0,
            )
        assertEquals(ArtworkQuery("Breaking Bad", 2008, true), episodeFromTitle.artworkQuery())

        val explicitShow =
            Item(
                title = "Episode 1",
                url = "https://example.invalid/tlou.mkv",
                art = 0,
                show = "NF - The.Last.of.Us.[2023].4K",
                season = 1,
                episode = 1,
            )
        assertEquals(ArtworkQuery("The Last of Us", 2023, true), explicitShow.artworkQuery())
    }

    @Test
    fun `MetadataEnricher cleans synopsis formats runtime and extracts high res backdrops`() {
        val itunes =
            JSONObject(
                """
                {
                  "results": [{
                    "trackName": "The Matrix",
                    "releaseDate": "1999-03-31T08:00:00Z",
                    "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/100x100bb.jpg",
                    "trackTimeMillis": 8160000,
                    "contentAdvisoryRating": "R",
                    "previewUrl": "https://example.invalid/trailer.m4v",
                    "longDescription": "<p>Reality &amp; illusion collide &mdash; Neo&#39;s choice.</p>"
                  }]
                }
                """.trimIndent()
            )
        val movieDetails =
            MetadataEnricher.parseItunesMovie(itunes, ArtworkQuery("The Matrix", 1999, false))!!
        assertEquals("https://is1-ssl.mzstatic.com/image/thumb/1200x1200bb.jpg", movieDetails.backdropUrl)
        assertEquals("2h 16m", movieDetails.duration)
        assertEquals("Reality & illusion collide \u2014 Neo's choice.", movieDetails.plot)

        val tvmaze =
            JSONObject(
                """
                {
                  "summary": "<p>Walter White&rsquo;s <b>story</b> &mdash; chemistry &amp; survival.</p>",
                  "averageRuntime": 47,
                  "premiered": "2008-01-20",
                  "genres": ["Drama", "Crime"],
                  "rating": {"average": 9.5},
                  "image": {"medium": "https://static.tvmaze.com/medium.jpg", "original": "https://static.tvmaze.com/portrait.jpg"},
                  "_embedded": {
                    "images": [
                      {"type": "poster", "resolutions": {"original": {"url": "https://static.tvmaze.com/poster.jpg"}}},
                      {"type": "background", "resolutions": {"original": {"url": "https://static.tvmaze.com/widescreen-bg.jpg"}}}
                    ],
                    "cast": [{"person": {"name": "Bryan Cranston"}}]
                  }
                }
                """.trimIndent()
            )
        val tvDetails = MetadataEnricher.parseTvMaze(tvmaze)!!
        assertEquals("https://static.tvmaze.com/widescreen-bg.jpg", tvDetails.backdropUrl)
        assertEquals("47m", tvDetails.duration)
        assertEquals("Walter White\u2019s story \u2014 chemistry & survival.", tvDetails.plot)

        val tmdb =
            JSONObject(
                """
                {
                  "overview": "A&nbsp;journey &ndash; beyond space.",
                  "runtime": 169,
                  "backdrop_path": "/fallback_bg.jpg",
                  "poster_path": "/poster.jpg",
                  "images": {
                    "backdrops": [
                      {"file_path": "/hd_wide.jpg", "aspect_ratio": 1.778, "width": 1920}
                    ]
                  },
                  "vote_average": 8.7
                }
                """.trimIndent()
            )
        val tmdbDetails = MetadataEnricher.parseTmdbDetail(tmdb, series = false)
        assertEquals("https://image.tmdb.org/t/p/w1280/hd_wide.jpg", tmdbDetails.backdropUrl)
        assertEquals("2h 49m", tmdbDetails.duration)
        assertEquals("A journey \u2013 beyond space.", tmdbDetails.plot)

        val merged =
            mergeVodDetails(
                VodDetails(
                    plot = "<p>Provider &amp; Plot</p>",
                    duration = "00:00:00",
                    backdropUrl = "",
                ),
                tmdbDetails,
            )!!
        assertEquals("Provider & Plot", merged.plot)
        assertEquals("2h 49m", merged.duration)
        assertEquals("https://image.tmdb.org/t/p/w1280/hd_wide.jpg", merged.backdropUrl)
    }
}
