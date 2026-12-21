package tv.lantern

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Format
import androidx.media3.common.text.Cue
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import java.lang.reflect.Proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AudioSubtitleControllerTest {

    private fun freshPrefs(name: String) =
        RuntimeEnvironment.getApplication()
            .getSharedPreferences(name, Context.MODE_PRIVATE)
            .also { it.edit().clear().commit() }

    private fun recordingPlayer(recordedVolumes: MutableList<Float>): Player {
        var currentVolume = 1.0f
        return Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { _, method, args ->
            when (method.name) {
                "setVolume" -> {
                    val v = args[0] as Float
                    currentVolume = v
                    recordedVolumes.add(v)
                    Unit
                }
                "getVolume" -> currentVolume
                "equals" -> false
                "hashCode" -> System.identityHashCode(recordedVolumes)
                "toString" -> "RecordingPlayer"
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    java.lang.Float.TYPE -> 0f
                    java.lang.Double.TYPE -> 0.0
                    else -> null
                }
            }
        } as Player
    }

    @Test
    fun perSeriesChannelAndMoviePreferencesArePersistedAndIsolated() {
        val store = TrackPreferenceStore(freshPrefs("track_prefs_isolation"))

        val showAEp1 =
            Item(
                title = "Pilot",
                url = "https://example.invalid/a1.mp4",
                art = 0,
                show = "Severance",
                season = 1,
                episode = 1,
                version = "acc1:1001",
                seriesId = "serA",
            )
        val showAEp2 =
            Item(
                title = "Half Loop",
                url = "https://example.invalid/a2.mp4",
                art = 0,
                show = "Severance",
                season = 1,
                episode = 2,
                version = "acc1:1002",
                seriesId = "serA",
            )
        val showBEp1 =
            Item(
                title = "Secrets",
                url = "https://example.invalid/b1.mp4",
                art = 0,
                show = "Dark",
                season = 1,
                episode = 1,
                version = "acc1:2001",
                seriesId = "serB",
            )
        val channel1 =
            Item(
                title = "ESPN HD",
                url = "https://example.invalid/ch1.m3u8",
                art = 0,
                live = true,
                channel = "espn.us",
                version = "ch1",
            )
        val channel2 =
            Item(
                title = "BBC World",
                url = "https://example.invalid/ch2.m3u8",
                art = 0,
                live = true,
                channel = "bbc.uk",
                version = "ch2",
            )
        val movie1 =
            Item(
                title = "Dune",
                url = "https://example.invalid/m1.mp4",
                art = 0,
                version = "m1",
            )
        val movie2 =
            Item(
                title = "Arrival",
                url = "https://example.invalid/m2.mp4",
                art = 0,
                version = "m2",
            )

        assertTrue(store.scopeKey(showAEp1).startsWith("series:"))
        assertEquals(store.scopeKey(showAEp1), store.scopeKey(showAEp2))
        assertTrue(store.scopeKey(channel1).startsWith("channel:"))
        assertTrue(store.scopeKey(movie1).startsWith("movie:"))

        store.saveAudioPreference(showAEp1, "es", "Español 5.1")
        store.saveSubtitlePreference(showAEp1, "en", disabled = false)
        store.saveAudioPreference(channel1, "pt", "Português")
        store.saveSubtitlePreference(movie1, "fr", disabled = false)

        val base = TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT

        // Same series episode 2 inherits episode 1 preferences
        val showAEp2Params = store.applyPreferences(base, showAEp2, globalCaptionsEnabled = false)
        assertEquals(listOf("es"), showAEp2Params.preferredAudioLanguages)
        assertEquals(listOf("en"), showAEp2Params.preferredTextLanguages)
        assertFalse(showAEp2Params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
        assertEquals("Español 5.1", store.audioPreference(showAEp2)?.label)

        // Different series remains isolated
        val showBEp1Params = store.applyPreferences(base, showBEp1, globalCaptionsEnabled = false)
        assertTrue(showBEp1Params.preferredAudioLanguages.isEmpty())
        assertTrue(showBEp1Params.preferredTextLanguages.isEmpty())
        assertTrue(showBEp1Params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))

        // Channel 1 vs Channel 2 isolation
        val ch1Params = store.applyPreferences(base, channel1, globalCaptionsEnabled = false)
        val ch2Params = store.applyPreferences(base, channel2, globalCaptionsEnabled = false)
        assertEquals(listOf("pt"), ch1Params.preferredAudioLanguages)
        assertTrue(ch2Params.preferredAudioLanguages.isEmpty())

        // Movie 1 vs Movie 2 isolation
        val m1Params = store.applyPreferences(base, movie1, globalCaptionsEnabled = false)
        val m2Params = store.applyPreferences(base, movie2, globalCaptionsEnabled = false)
        assertEquals(listOf("fr"), m1Params.preferredTextLanguages)
        assertFalse(m1Params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
        assertTrue(m2Params.preferredTextLanguages.isEmpty())
        assertTrue(m2Params.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
    }

    @Test
    fun explicitSubtitleOffOverridesGlobalCaptionsAndGlobalFallback() {
        val store = TrackPreferenceStore(freshPrefs("track_prefs_off_override"))
        val ep1 =
            Item(
                title = "Ep 1",
                url = "https://example.invalid/ep1.mp4",
                art = 0,
                show = "Andor",
                season = 1,
                episode = 1,
            )
        val ep2 =
            Item(
                title = "Ep 2",
                url = "https://example.invalid/ep2.mp4",
                art = 0,
                show = "Andor",
                season = 1,
                episode = 2,
            )
        val otherShow =
            Item(
                title = "Ep 1",
                url = "https://example.invalid/other.mp4",
                art = 0,
                show = "Silo",
                season = 1,
                episode = 1,
            )

        store.saveGlobalAudioPreference("ja", "Japanese")
        store.saveGlobalSubtitlePreference("en", disabled = false)
        store.saveSubtitlePreference(ep1, language = null, disabled = true)

        val staleGroup =
            TrackGroup(
                Format.Builder().setSampleMimeType("text/vtt").setLanguage("en").build(),
            )
        val baseWithConstraintsAndOverride =
            TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT
                .buildUpon()
                .setMaxVideoBitrate(1_800_000)
                .setMaxVideoSize(1280, 720)
                .setPreferredTextLanguage("en")
                .setSelectUndeterminedTextLanguage(true)
                .setOverrideForType(TrackSelectionOverride(staleGroup, 0))
                .build()

        // Explicit "off" on Andor must disable text even with global CC enabled and global sub "en"
        val andorParams =
            store.applyPreferences(baseWithConstraintsAndOverride, ep2, globalCaptionsEnabled = true)
        assertTrue(andorParams.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
        assertTrue(andorParams.preferredTextLanguages.isEmpty())
        assertFalse(andorParams.selectUndeterminedTextLanguage)
        assertFalse(andorParams.overrides.containsKey(staleGroup))
        // Global audio fallback still applies and video constraints are preserved
        assertEquals(listOf("ja"), andorParams.preferredAudioLanguages)
        assertEquals(1_800_000, andorParams.maxVideoBitrate)
        assertEquals(1280, andorParams.maxVideoWidth)
        assertEquals(720, andorParams.maxVideoHeight)

        // Other show without override uses global subtitle preference
        val siloParams =
            store.applyPreferences(
                TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT,
                otherShow,
                globalCaptionsEnabled = true,
            )
        assertFalse(siloParams.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
        assertEquals(listOf("en"), siloParams.preferredTextLanguages)
        assertTrue(siloParams.selectUndeterminedTextLanguage)
        assertEquals(listOf("ja"), siloParams.preferredAudioLanguages)

        // Passing language="off" with disabled=false is also treated as explicit off
        store.saveSubtitlePreference(otherShow, language = "off", disabled = false)
        val siloOffParams =
            store.applyPreferences(
                TrackSelectionParameters.DEFAULT_WITHOUT_CONTEXT,
                otherShow,
                globalCaptionsEnabled = true,
            )
        assertTrue(siloOffParams.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT))
    }

    @Test
    fun applyTvCaptionStyleConfiguresHighContrastStyleTextSizeAndPadding() {
        // Null-safe check
        applyTvCaptionStyle(null, "Large", expanded = true, controlsOrPaused = true)

        val ctx = RuntimeEnvironment.getApplication()
        val subtitleView = SubtitleView(ctx)

        applyTvCaptionStyle(
            subtitleView = subtitleView,
            sizeLabel = "Large",
            expanded = true,
            controlsOrPaused = true,
        )

        val styleField = SubtitleView::class.java.getDeclaredField("style").apply { isAccessible = true }
        val style = styleField.get(subtitleView) as CaptionStyleCompat
        assertEquals(0xFFF8FAFC.toInt(), style.foregroundColor)
        assertEquals(0xCC05070B.toInt(), style.backgroundColor)
        assertEquals(Color.TRANSPARENT, style.windowColor)
        assertEquals(CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, style.edgeType)
        assertEquals(0xFF000000.toInt(), style.edgeColor)
        assertEquals(Typeface.SANS_SERIF, style.typeface)

        val paddingField =
            SubtitleView::class.java.getDeclaredField("bottomPaddingFraction").apply { isAccessible = true }
        assertEquals(0.22f, paddingField.getFloat(subtitleView), 0.0001f)

        val sizeTypeField =
            SubtitleView::class.java.getDeclaredField("defaultTextSizeType").apply { isAccessible = true }
        val sizeField =
            SubtitleView::class.java.getDeclaredField("defaultTextSize").apply { isAccessible = true }
        assertEquals(Cue.TEXT_SIZE_TYPE_ABSOLUTE, sizeTypeField.getInt(subtitleView))

        val dm = ctx.resources.displayMetrics
        assertEquals(
            TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 26f, dm),
            sizeField.getFloat(subtitleView),
            0.01f,
        )

        // Verify remaining size labels and non-controls padding
        val expectedSizes =
            listOf(
                "Small" to 15f,
                "Normal" to 18f,
                "Large" to 26f,
                "Extra large" to 34f,
            )
        expectedSizes.forEach { (label, sp) ->
            applyTvCaptionStyle(subtitleView, label, expanded = true, controlsOrPaused = false)
            assertEquals(0.08f, paddingField.getFloat(subtitleView), 0.0001f)
            assertEquals(
                TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, dm),
                sizeField.getFloat(subtitleView),
                0.01f,
            )
        }
    }

    @Test
    fun audioLoudnessControllerAttachReattachReleaseAndSmoothVolumeAreSafe() = runBlocking {
        val controller = AudioLoudnessController()

        // Invalid / disabled sessions must safely release without throwing
        controller.attach(audioSessionId = 0, enabled = true)
        assertFalse(controller.isEnhancerAttached)
        controller.attach(audioSessionId = -1, enabled = true)
        assertFalse(controller.isEnhancerAttached)

        // Valid session attach/reattach/disable/release never crash on Robolectric
        controller.attach(audioSessionId = 101, enabled = true)
        controller.attach(audioSessionId = 101, enabled = true)
        controller.attach(audioSessionId = 202, enabled = true)
        controller.attach(audioSessionId = 202, enabled = false)
        assertFalse(controller.isEnhancerAttached)
        controller.release()
        assertFalse(controller.isEnhancerAttached)

        // Null player volume ramp is safe
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            controller.smoothChannelVolume(player = null, targetVolume = 1.0f, scope = scope)
            assertFalse(controller.isVolumeRampActive)

            // Smooth ramp starts attenuated at 0.35f and climbs to 1.0f
            val volumes = mutableListOf<Float>()
            val player = recordingPlayer(volumes)
            controller.smoothChannelVolume(player, targetVolume = 1.0f, scope = scope)
            assertTrue(volumes.isNotEmpty())
            assertEquals(0.35f, volumes.first(), 0.001f)

            delay(360L)
            assertFalse(controller.isVolumeRampActive)
            assertEquals(1.0f, volumes.last(), 0.001f)
            assertTrue(volumes.size >= 3)
            for (i in 1 until volumes.size) {
                assertTrue("Volume should ramp monotonically", volumes[i] >= volumes[i - 1] - 0.0001f)
            }

            // Lower target volume (< 0.35f) sets immediately without spiking to 0.35f
            val lowVolumes = mutableListOf<Float>()
            controller.smoothChannelVolume(recordingPlayer(lowVolumes), targetVolume = 0.2f, scope = scope)
            assertEquals(listOf(0.2f), lowVolumes)
            assertFalse(controller.isVolumeRampActive)

            // Release cancels an in-flight ramp immediately
            val cancelledVolumes = mutableListOf<Float>()
            controller.smoothChannelVolume(recordingPlayer(cancelledVolumes), targetVolume = 1.0f, scope = scope)
            assertTrue(controller.isVolumeRampActive)
            controller.release()
            assertFalse(controller.isVolumeRampActive)
            val countAtRelease = cancelledVolumes.size
            delay(280L)
            assertEquals(countAtRelease, cancelledVolumes.size)
        } finally {
            scope.cancel()
        }
    }
}
