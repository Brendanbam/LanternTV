package tv.lantern

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MirrorHealthTest {
    @Test
    fun `mirror health scores clamp and pickBestMirror switches away from failing mirror`() {
        val ctx = RuntimeEnvironment.getApplication()
        val health = MirrorHealth(ctx)
        val ch1 = Item("US| ESPN 4K", "https://example.invalid/1", 0, true)
        val ch2 = Item("US| ESPN FHD", "https://example.invalid/2", 0, true)
        health.reset(ch1.id)
        health.reset(ch2.id)

        health.recordFailure(ch1.id)
        health.recordSuccess(ch2.id)
        assertEquals(-3, health.score(ch1.id))
        assertEquals(2, health.score(ch2.id))

        val chosen = pickBestMirror(ch1, listOf(ch1, ch2), health, enabled = true)
        assertEquals(ch2.id, chosen.id)

        val backup = findBackupStream(ch1, listOf(ch1, ch2), emptySet(), health)
        assertEquals(ch2.id, backup?.id)
    }
}
