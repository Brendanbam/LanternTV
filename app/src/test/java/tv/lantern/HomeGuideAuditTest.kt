package tv.lantern

import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class HomeGuideAuditTest {
    private val channel = Item("One", "one", 0, live = true, channel = "one")
    private val other = Item("Two", "two", 0, live = true, channel = "two")
    private val hour = 3600000L

    @Test fun unknownProviderDurationNeverUsesDemoLength() {
        val movie = Item("Film", "https://example.invalid/movie", 0)
        assertEquals(0f, movie.watchedFraction(120_000, 0), 0f)
        assertEquals(0f, movie.watchedFraction(120_000, -1), 0f)
        assertEquals(0.5f, movie.watchedFraction(120_000, 240_000), 0f)
        assertEquals(1f, movie.watchedFraction(250_000, 240_000), 0f)
        assertEquals(0.5f, movie.copy(url = "android.resource://demo").watchedFraction(24_000, 0), 0f)
    }

    @Test fun boundariesOrderAndLocalEvening() {
        fun entry(start: Int, name: String) =
            Airing(channel, Program(start * hour, (start + 1) * hour, name), false)
        val finished = entry(14, "News")
        val live = entry(15, "Concert")
        val afternoon = entry(16, "News")
        val evening = entry(17, "Awards")
        val rows = splitHomeGuide(listOf(finished, live, afternoon, evening), 15 * hour, ZoneOffset.ofHours(1))
        assertEquals(listOf(live), rows.current)
        assertEquals(listOf(live), rows.liveSpecials)
        assertEquals(listOf(afternoon, evening), rows.later)
        assertEquals(listOf(evening), rows.tonight)
        assertEquals(listOf(evening), rows.futureSpecials)
    }

    @Test fun favoriteWinsDuplicatesAndTiedScoresKeepGuideOrder() {
        val first = Airing(channel, Program(0, hour, "News"), false)
        val second = first.copy(program = Program(0, hour, "Weather"))
        val third = first.copy(program = Program(0, hour, "Festival"))
        val preferred = third.copy(channel = other)
        assertEquals(listOf(preferred, first, second),
            highlights(listOf(first, second, third, preferred), setOf(other.id)))
    }

    @Test fun gridLookaheadSurvivesRotationAndPartialRows() {
        val titles = (1..31).map { Item("Title $it", "item$it", 0) }
        for (columns in listOf(2, 4, 5, 6)) {
            val grid = LibraryGrid(titles, columns)
            assertEquals(titles, grid.rows.flatten())
            grid.rows.forEachIndexed { i, row ->
                assertEquals(i, grid.rowIndex["lib-row-${row.first().id}"])
            }
        }
        assertTrue(LibraryGrid.Empty.rows.isEmpty())
    }

    @Test fun denseGuideRankingMatchesOriginalOrder() {
        val channels = (0 until 50).map { Item("TV $it", "feed$it", 0, live = true, channel = "ch$it") }
        val favorites = channels.filterIndexed { index, _ -> index % 7 == 0 }.map { it.id }.toSet()
        val entries = List(4000) { i ->
            val label = if (i % 3 == 0) "Concert" else "Awards"
            val program = Program(0, hour, "$label ${i % 601}", image = if (i % 5 == 0) "art" else null)
            Airing(channels[i % channels.size], program, false)
        }
        // Reference ranking from 2.53. Preserve tie order as well as the selected feed.
        fun original() = entries.groupBy { it.program.label.lowercase() }.values
            .sortedByDescending { group ->
                val p = group.first().program
                (if (group.any { it.channel.id in favorites }) 100 else 0) +
                    (if (p.special) 20 else 0) +
                    (if (p.image != null) 5 else 0) +
                    group.map { it.channel.channel }.distinct().size.coerceAtMost(12)
            }
            .map { g -> g.firstOrNull { it.channel.id in favorites } ?: g.first() }
        val expected = original()
        assertEquals(expected, highlights(entries, favorites))
        val before = mutableListOf<Long>()
        val after = mutableListOf<Long>()
        fun record(samples: MutableList<Long>, rank: () -> List<Airing>) {
            val start = System.nanoTime()
            val result = rank()
            samples.add(System.nanoTime() - start)
            assertEquals(expected, result)
        }
        repeat(8) { n ->
            if (n % 2 == 0) record(before, ::original)
            record(after) { highlights(entries, favorites) }
            if (n % 2 != 0) record(before, ::original)
        }
        fun medianMs(values: List<Long>) = values.sorted().let { (it[3] + it[4]) / 2_000_000.0 }
        println("BENCHMARK 4000 guide entries median ms original=${medianMs(before)} updated=${medianMs(after)}")
    }
}
