package tv.lantern

import android.os.Looper
import androidx.activity.compose.setContent
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-land-mdpi")
class ComposePerfAuditTest {
    private fun idle(ms: Long = 200) =
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms, TimeUnit.MILLISECONDS)

    @Test
    fun libraryFilteringDeduplicatesKeysAndSupportsAllSortModes() {
        val m1 =
            Item(
                title = "Zebra Horizon (2022)",
                url = "https://example.invalid/m1.mp4",
                art = 0,
                genre = "Sci-Fi",
                version = "v1",
                addedAt = 100L,
                year = "2022",
            )
        val m1Dup = m1.copy(title = "Zebra Horizon Duplicate")
        val m2 =
            Item(
                title = "Alpha Dawn (2024)",
                url = "https://example.invalid/m2.mp4",
                art = 0,
                genre = "Action",
                version = "v2",
                addedAt = 300L,
                year = "2024",
            )
        val m3 =
            Item(
                title = "Midday Storm (2020)",
                url = "https://example.invalid/m3.mp4",
                art = 0,
                genre = "Action",
                version = "v3",
                addedAt = 200L,
                year = "2020",
            )
        val raw = listOf(m1, m1Dup, m2, m3)

        // Deduplicates duplicate IDs cleanly
        val providerOrder = filterAndSortLibraryItems(raw, "", "All", sort = 0, series = false)
        assertEquals(3, providerOrder.size)
        assertEquals(3, providerOrder.map { it.id }.distinct().size)

        // Alphabetical A-Z
        val alpha = filterAndSortLibraryItems(raw, "", "All", sort = 1, series = false)
        assertEquals(listOf("Alpha Dawn (2024)", "Midday Storm (2020)", "Zebra Horizon (2022)"), alpha.map { it.title })

        // Release year descending
        val byYear = filterAndSortLibraryItems(raw, "", "All", sort = 2, series = false)
        assertEquals(listOf(2024, 2022, 2020), byYear.map { it.releaseYear })

        // Recently added descending + genre filter + trimmed search query
        val actionFiltered = filterAndSortLibraryItems(raw, "  storm ", "Action", sort = 3, series = false)
        assertEquals(listOf(m3), actionFiltered)

        // Chunk first-item keys remain 100% unique
        val chunkKeys = providerOrder.chunked(2).map { it.first().id }
        assertEquals(chunkKeys.size, chunkKeys.distinct().size)
    }

    @Test
    fun largeCatalogFilteringOffMainThreadProducesUniqueKeysFast() = runBlocking {
        val largeCatalog =
            (0 until 1500).map { idx ->
                Item(
                    title = "Movie #$idx (${2000 + (idx % 25)})",
                    url = "https://example.invalid/movie_$idx.mp4",
                    art = 0,
                    genre = if (idx % 3 == 0) "Action" else if (idx % 3 == 1) "Drama" else "Sci-Fi",
                    version = "v_$idx",
                    addedAt = idx.toLong(),
                    year = (2000 + (idx % 25)).toString(),
                )
            } +
                listOf(
                    Item(
                        title = "Movie #0 Duplicate",
                        url = "https://example.invalid/movie_0.mp4",
                        art = 0,
                        genre = "Action",
                        version = "v_0",
                        addedAt = 9999L,
                        year = "2024",
                    )
                )

        val result =
            withContext(Dispatchers.Default) {
                filterAndSortLibraryItems(largeCatalog, "Movie #1", "Action", sort = 1, series = false)
            }
        assertTrue(result.isNotEmpty())
        assertTrue(result.all { it.genre == "Action" && it.displayTitle.contains("Movie #1", true) })
        assertEquals(result.size, result.map { it.id }.distinct().size)

        val chunkKeys = result.chunked(6).map { it.first().id }
        assertEquals(chunkKeys.size, chunkKeys.distinct().size)
    }

    @Test
    fun assignedUiFilesHaveNoIndexCoupledKeysOrInfiniteAnimationsOrShadow() {
        val files =
            listOf(
                "Screens.kt",
                "Home.kt",
                "Theme.kt",
                "TvGuideGrid.kt",
                "SportsScreen.kt",
                "Dashboard.kt",
                "Discovery.kt",
                "CategoryManager.kt",
            )
        val root = File("src/main/java/tv/lantern")
        assertTrue(root.isDirectory)
        files.forEach { name ->
            val src = File(root, name).readText()
            assertFalse("$name must not use rememberInfiniteTransition", src.contains("rememberInfiniteTransition"))
            assertFalse("$name must not use itemsIndexed", src.contains("itemsIndexed("))
            if (name == "Theme.kt" || name == "Home.kt") {
                assertFalse("$name must not use Modifier.shadow(", src.contains(".shadow("))
            }
        }
    }

    @Test
    fun largeLibraryAndDuplicateChannelsRenderWithoutKeyCollisions() {
        val ctrl = Robolectric.buildActivity(Main::class.java).setup()
        val a = ctrl.get()
        repeat(30) {
            if (!a.initialized) {
                Thread.sleep(20)
                idle(50)
            }
        }
        assertTrue(a.initialized)

        // Inject >200 movies (with an intentional duplicate) + duplicate channels to verify key safety
        val extraMovies =
            (0 until 240).map { idx ->
                Item(
                    title = "Perf Title $idx",
                    url = "https://example.invalid/vod_$idx.mp4",
                    art = R.drawable.ridge,
                    genre = if (idx % 2 == 0) "Action" else "Comedy",
                    version = "vod_$idx",
                    addedAt = idx.toLong(),
                    year = "2024",
                )
            }
        val dupMovie = extraMovies.first()
        a.p.catalog = a.p.catalog + extraMovies + dupMovie
        a.channels = a.channels + a.channels.first()

        // Navigate through Home, Live, Movies (>200 async path), Shows, Sports, Guide
        listOf(HOME_PAGE, 0, 1, 2, SPORTS_PAGE).forEach { page ->
            a.go(page)
            idle(300)
            assertEquals(page, a.page)
        }

        // Exercise TvGuideGrid with duplicate channel entries
        val start = a.clock - a.clock % 1800000L
        a.programs =
            a.channels.associate { ch ->
                ch.channel to listOf(Program(start, start + 3600000L, ch.now))
            }
        a.setContent { a.TvGuideGrid(a.channels) {} }
        idle(250)
    }
}
