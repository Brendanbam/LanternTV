@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import android.app.ActivityManager
import android.content.Context
import android.content.ContextWrapper
import android.view.SurfaceView
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.ui.SubtitleView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlayerEngineConfigTest {
    private val mb = 1024 * 1024

    @Test
    fun liveTvLevel0FastZapProfileMatchesSpecAndRamCaps() {
        val normal = resolveBufferProfile(isLive = true, plan = BufferPlan(initialLevel = 0), lowRam = false)
        assertEquals(650, normal.bufferForPlaybackMs)
        assertEquals(2_000, normal.bufferForPlaybackAfterRebufferMs)
        assertEquals(10_000, normal.minBufferMs)
        assertEquals(25_000, normal.maxBufferMs)
        assertEquals(0, normal.backBufferDurationMs)
        assertEquals(32 * mb, normal.targetBufferBytes)
        assertFalse(normal.prioritizeTimeOverSizeThresholds)

        val lowRam = resolveBufferProfile(isLive = true, plan = BufferPlan(initialLevel = 0), lowRam = true)
        assertEquals(650, lowRam.bufferForPlaybackMs)
        assertEquals(2_000, lowRam.bufferForPlaybackAfterRebufferMs)
        assertEquals(10_000, lowRam.minBufferMs)
        assertEquals(25_000, lowRam.maxBufferMs)
        assertEquals(0, lowRam.backBufferDurationMs)
        assertEquals(20 * mb, lowRam.targetBufferBytes)
        assertFalse(lowRam.prioritizeTimeOverSizeThresholds)
    }

    @Test
    fun liveTvEscalatesSmoothlyAcrossLevels0Through3() {
        val levels = (0..3).map { lvl ->
            resolveBufferProfile(isLive = true, plan = BufferPlan(initialLevel = lvl), lowRam = false)
        }
        val lowRamLevels = (0..3).map { lvl ->
            resolveBufferProfile(isLive = true, plan = BufferPlan(initialLevel = lvl), lowRam = true)
        }

        for (i in 0 until 3) {
            assertTrue(levels[i].minBufferMs < levels[i + 1].minBufferMs)
            assertTrue(levels[i].maxBufferMs < levels[i + 1].maxBufferMs)
            assertTrue(levels[i].bufferForPlaybackMs < levels[i + 1].bufferForPlaybackMs)
            assertTrue(levels[i].bufferForPlaybackAfterRebufferMs < levels[i + 1].bufferForPlaybackAfterRebufferMs)
            assertTrue(levels[i].targetBufferBytes < levels[i + 1].targetBufferBytes)
        }

        (levels + lowRamLevels).forEach { profile ->
            assertEquals(0, profile.backBufferDurationMs)
            assertFalse(profile.prioritizeTimeOverSizeThresholds)
            assertInvariants(profile)
        }

        levels.zip(lowRamLevels).forEach { (normal, low) ->
            assertTrue(low.targetBufferBytes < normal.targetBufferBytes)
        }
    }

    @Test
    fun vodProfilePreservesBackBufferAndRamCaps() {
        val normal = resolveBufferProfile(isLive = false, plan = BufferPlan(initialLevel = 0), lowRam = false)
        assertEquals(1_500, normal.bufferForPlaybackMs)
        assertEquals(3_500, normal.bufferForPlaybackAfterRebufferMs)
        assertEquals(20_000, normal.minBufferMs)
        assertEquals(50_000, normal.maxBufferMs)
        assertEquals(15_000, normal.backBufferDurationMs)
        assertEquals(48 * mb, normal.targetBufferBytes)
        assertFalse(normal.prioritizeTimeOverSizeThresholds)

        val lowRam = resolveBufferProfile(isLive = false, plan = BufferPlan(initialLevel = 0), lowRam = true)
        assertEquals(1_500, lowRam.bufferForPlaybackMs)
        assertEquals(3_500, lowRam.bufferForPlaybackAfterRebufferMs)
        assertEquals(20_000, lowRam.minBufferMs)
        assertEquals(50_000, lowRam.maxBufferMs)
        assertEquals(15_000, lowRam.backBufferDurationMs)
        assertEquals(32 * mb, lowRam.targetBufferBytes)
        assertFalse(lowRam.prioritizeTimeOverSizeThresholds)

        (1..3).forEach { lvl ->
            val escalated = resolveBufferProfile(isLive = false, plan = BufferPlan(initialLevel = lvl), lowRam = false)
            assertEquals(15_000, escalated.backBufferDurationMs)
            assertFalse(escalated.prioritizeTimeOverSizeThresholds)
            assertInvariants(escalated)
        }
    }

    @Test
    fun multiViewSecondaryProfileUsesTightBoundsAndRamCaps() {
        val normal =
            resolveBufferProfile(
                isLive = true,
                plan = BufferPlan(initialLevel = 2),
                lowRam = false,
                multiView = true,
            )
        assertEquals(12_000, normal.minBufferMs)
        assertEquals(30_000, normal.maxBufferMs)
        assertEquals(1_500, normal.bufferForPlaybackMs)
        assertEquals(3_000, normal.bufferForPlaybackAfterRebufferMs)
        assertEquals(0, normal.backBufferDurationMs)
        assertEquals(20 * mb, normal.targetBufferBytes)
        assertFalse(normal.prioritizeTimeOverSizeThresholds)
        assertInvariants(normal)

        val lowRam =
            resolveBufferProfile(
                isLive = true,
                plan = BufferPlan(initialLevel = 0),
                lowRam = true,
                multiView = true,
            )
        assertEquals(12_000, lowRam.minBufferMs)
        assertEquals(30_000, lowRam.maxBufferMs)
        assertEquals(1_500, lowRam.bufferForPlaybackMs)
        assertEquals(3_000, lowRam.bufferForPlaybackAfterRebufferMs)
        assertEquals(16 * mb, lowRam.targetBufferBytes)
        assertFalse(lowRam.prioritizeTimeOverSizeThresholds)
        assertInvariants(lowRam)
    }

    @Test
    fun buildLoadControlBuildsValidInstancesForAllMatrixProfiles() {
        for (isLive in listOf(true, false)) {
            for (level in 0..3) {
                for (lowRam in listOf(false, true)) {
                    for (multiView in listOf(false, true)) {
                        val profile =
                            resolveBufferProfile(
                                isLive = isLive,
                                plan = BufferPlan(initialLevel = level),
                                lowRam = lowRam,
                                multiView = multiView,
                            )
                        assertInvariants(profile)
                        val loadControl = buildLoadControl(profile)
                        assertNotNull(loadControl)
                        assertEquals(
                            profile.backBufferDurationMs * 1000L,
                            loadControl.getBackBufferDurationUs(PlayerId.UNSET),
                        )
                        assertFalse(loadControl.retainBackBufferFromKeyframe(PlayerId.UNSET))
                    }
                }
            }
        }
    }

    @Test
    fun buildRenderersFactoryConstructsWithFallbackAndExtensionPreference() {
        val ctx = RuntimeEnvironment.getApplication()
        val factory: DefaultRenderersFactory = buildRenderersFactory(ctx)
        assertNotNull(factory)
    }

    @Test
    fun isLowRamTvDeviceChecksActivityManagerSafely() {
        val ctx = RuntimeEnvironment.getApplication()
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val shadowAm = Shadows.shadowOf(am)

        shadowAm.setIsLowRamDevice(false)
        shadowAm.setMemoryClass(256)
        assertFalse(isLowRamTvDevice(ctx))

        shadowAm.setMemoryClass(192)
        assertTrue(isLowRamTvDevice(ctx))

        shadowAm.setMemoryClass(512)
        shadowAm.setIsLowRamDevice(true)
        assertTrue(isLowRamTvDevice(ctx))

        val missingServiceCtx =
            object : ContextWrapper(ctx) {
                override fun getSystemService(name: String): Any? =
                    if (name == Context.ACTIVITY_SERVICE) null else super.getSystemService(name)
            }
        assertFalse(isLowRamTvDevice(missingServiceCtx))
    }

    @Test
    fun createSurfacePlayerViewInflatesSurfaceViewAndPreservesExoSubtitles() {
        val ctx = RuntimeEnvironment.getApplication()
        val view = createSurfacePlayerView(ctx)
        assertNotNull(view)
        assertFalse(view.useController)
        assertFalse(view.isFocusable)
        assertFalse(view.isFocusableInTouchMode)
        assertTrue(
            "Expected SurfaceView for hardware-accelerated playback",
            view.videoSurfaceView is SurfaceView,
        )
        assertNotNull(view.subtitleView)
        val subtitleById = view.findViewById<SubtitleView>(androidx.media3.ui.R.id.exo_subtitles)
        assertNotNull("Expected exo_subtitles inside PlayerView for Large-Caption.png", subtitleById)
    }

    private fun assertInvariants(profile: BufferProfile) {
        assertTrue("minBufferMs >= bufferForPlaybackMs", profile.minBufferMs >= profile.bufferForPlaybackMs)
        assertTrue(
            "minBufferMs >= bufferForPlaybackAfterRebufferMs",
            profile.minBufferMs >= profile.bufferForPlaybackAfterRebufferMs,
        )
        assertTrue("maxBufferMs >= minBufferMs", profile.maxBufferMs >= profile.minBufferMs)
        assertTrue("targetBufferBytes > 0", profile.targetBufferBytes > 0)
        assertTrue("backBufferDurationMs >= 0", profile.backBufferDurationMs >= 0)
    }
}
