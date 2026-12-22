@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.media.audiofx.LoudnessEnhancer
import android.util.TypedValue
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class AudioPreference(
    val language: String?,
    val label: String? = null,
)

data class SubtitlePreference(
    val language: String?,
    val disabled: Boolean = false,
)

/**
 * Persists preferred audio and subtitle/caption tracks scoped by series (for TV episodes),
 * channel (for live TV), movie (for standalone VOD), and global fallback.
 */
class TrackPreferenceStore(
    private val prefs: SharedPreferences,
) {
    fun scopeKey(item: Item): String =
        when {
            item.live -> "channel:${item.id}"
            item.seriesKey.isNotBlank() -> "series:${item.seriesKey}"
            else -> "movie:${item.id}"
        }

    fun saveAudioPreference(item: Item, language: String?, label: String? = null) {
        saveScopedAudioPreference(scopeKey(item), language, label)
    }

    fun saveGlobalAudioPreference(language: String?, label: String? = null) {
        saveScopedAudioPreference(GLOBAL_SCOPE, language, label)
    }

    fun saveSubtitlePreference(item: Item, language: String?, disabled: Boolean = false) {
        saveScopedSubtitlePreference(scopeKey(item), language, disabled)
    }

    fun saveGlobalSubtitlePreference(language: String?, disabled: Boolean = false) {
        saveScopedSubtitlePreference(GLOBAL_SCOPE, language, disabled)
    }

    fun audioPreference(item: Item): AudioPreference? =
        scopedAudioPreference(scopeKey(item)) ?: scopedAudioPreference(GLOBAL_SCOPE)

    fun scopedAudioPreference(scope: String): AudioPreference? {
        val lang = prefs.getString(audioLangKey(scope), null)?.trim()?.takeIf { it.isNotEmpty() }
        val label = prefs.getString(audioLabelKey(scope), null)?.trim()?.takeIf { it.isNotEmpty() }
        return if (lang != null || label != null) AudioPreference(lang, label) else null
    }

    fun subtitlePreference(item: Item): SubtitlePreference? =
        scopedSubtitlePreference(scopeKey(item)) ?: scopedSubtitlePreference(GLOBAL_SCOPE)

    fun scopedSubtitlePreference(scope: String): SubtitlePreference? {
        val state = prefs.getString(subStateKey(scope), null) ?: return null
        return when (state) {
            SUB_STATE_OFF -> SubtitlePreference(language = null, disabled = true)
            SUB_STATE_ON -> {
                val lang = prefs.getString(subLangKey(scope), null)?.trim()?.takeIf { it.isNotEmpty() }
                SubtitlePreference(language = lang, disabled = false)
            }
            else -> null
        }
    }

    fun clearPreferences(item: Item) {
        val scope = scopeKey(item)
        prefs
            .edit()
            .remove(audioLangKey(scope))
            .remove(audioLabelKey(scope))
            .remove(subStateKey(scope))
            .remove(subLangKey(scope))
            .apply()
    }

    fun applyPreferences(
        base: TrackSelectionParameters,
        item: Item,
        globalCaptionsEnabled: Boolean,
    ): TrackSelectionParameters {
        val builder = base.buildUpon()

        val audioPref = audioPreference(item)
        if (audioPref?.language != null) {
            builder
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                .setPreferredAudioLanguage(audioPref.language)
        }

        val subPref = subtitlePreference(item)
        when {
            subPref?.disabled == true -> {
                builder
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .setPreferredTextLanguage(null)
                    .setSelectUndeterminedTextLanguage(false)
            }
            subPref != null -> {
                builder
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setSelectUndeterminedTextLanguage(true)
                if (subPref.language != null) {
                    builder.setPreferredTextLanguage(subPref.language)
                } else if (base.preferredTextLanguages.isEmpty()) {
                    builder.setPreferredTextLanguage("en")
                }
            }
            globalCaptionsEnabled -> {
                builder
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setSelectUndeterminedTextLanguage(true)
                if (base.preferredTextLanguages.isEmpty()) {
                    builder.setPreferredTextLanguage("en")
                }
            }
            else -> {
                builder
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .setPreferredTextLanguage(null)
                    .setSelectUndeterminedTextLanguage(false)
            }
        }

        return builder.build()
    }

    private fun saveScopedAudioPreference(scope: String, language: String?, label: String?) {
        val cleanLang = language?.trim()?.takeIf { it.isNotEmpty() }
        val cleanLabel = label?.trim()?.takeIf { it.isNotEmpty() }
        val editor = prefs.edit()
        if (cleanLang == null && cleanLabel == null) {
            editor.remove(audioLangKey(scope)).remove(audioLabelKey(scope))
        } else {
            if (cleanLang != null) editor.putString(audioLangKey(scope), cleanLang)
            else editor.remove(audioLangKey(scope))
            if (cleanLabel != null) editor.putString(audioLabelKey(scope), cleanLabel)
            else editor.remove(audioLabelKey(scope))
        }
        editor.apply()
    }

    private fun saveScopedSubtitlePreference(scope: String, language: String?, disabled: Boolean) {
        val cleanLang = language?.trim()?.takeIf { it.isNotEmpty() }
        val isOff = disabled || cleanLang.equals(SUB_STATE_OFF, ignoreCase = true)
        val editor = prefs.edit()
        if (isOff) {
            editor.putString(subStateKey(scope), SUB_STATE_OFF).remove(subLangKey(scope))
        } else {
            editor.putString(subStateKey(scope), SUB_STATE_ON)
            if (cleanLang != null) editor.putString(subLangKey(scope), cleanLang)
            else editor.remove(subLangKey(scope))
        }
        editor.apply()
    }

    private fun audioLangKey(scope: String) = "$KEY_PREFIX$scope.audio.lang"

    private fun audioLabelKey(scope: String) = "$KEY_PREFIX$scope.audio.label"

    private fun subStateKey(scope: String) = "$KEY_PREFIX$scope.sub.state"

    private fun subLangKey(scope: String) = "$KEY_PREFIX$scope.sub.lang"

    companion object {
        const val GLOBAL_SCOPE = "global"
        private const val KEY_PREFIX = "track_pref."
        private const val SUB_STATE_OFF = "off"
        private const val SUB_STATE_ON = "on"
    }
}

val TV_CAPTION_STYLE =
    CaptionStyleCompat(
        0xFFF8FAFC.toInt(),
        0xCC05070B.toInt(),
        Color.TRANSPARENT,
        CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW,
        0xFF000000.toInt(),
        Typeface.SANS_SERIF,
    )

/**
 * Applies high-contrast 10-foot TV caption styling while preserving user text size
 * and dynamic bottom padding when player controls are visible.
 */
fun applyTvCaptionStyle(
    subtitleView: SubtitleView?,
    sizeLabel: String,
    expanded: Boolean,
    controlsOrPaused: Boolean,
) {
    val view = subtitleView ?: return
    view.setStyle(TV_CAPTION_STYLE)
    view.setBottomPaddingFraction(if (expanded && controlsOrPaused) 0.22f else 0.08f)
    val textSizeSp =
        when (sizeLabel) {
            "Small" -> 15f
            "Normal" -> 18f
            "Large" -> 26f
            else -> 34f
        }
    view.setFixedTextSize(TypedValue.COMPLEX_UNIT_SP, textSizeSp)
}

/**
 * Lifecycle-safe wrapper around Android's [LoudnessEnhancer] for subtle speech leveling
 * and cancellable channel-switch volume ramping to prevent sudden TV volume spikes.
 */
class AudioLoudnessController(
    private val targetGainMb: Int = DEFAULT_SPEECH_GAIN_MB,
) {
    private var enhancer: LoudnessEnhancer? = null
    private var attachedSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var volumeRampJob: Job? = null

    val currentSessionId: Int
        get() = attachedSessionId

    val isEnhancerAttached: Boolean
        get() = enhancer != null && attachedSessionId > 0

    val isVolumeRampActive: Boolean
        get() = volumeRampJob?.isActive == true

    fun attach(audioSessionId: Int, enabled: Boolean) {
        if (!enabled || audioSessionId <= 0) {
            releaseEnhancer()
            return
        }
        if (attachedSessionId == audioSessionId && enhancer != null) {
            runCatching {
                enhancer?.setTargetGain(targetGainMb)
                enhancer?.enabled = true
            }.onFailure { releaseEnhancer() }
            return
        }
        releaseEnhancer()
        var instance: LoudnessEnhancer? = null
        val created =
            runCatching {
                LoudnessEnhancer(audioSessionId).also { instance = it }.apply {
                    setTargetGain(targetGainMb)
                    this.enabled = true
                }
            }.onFailure {
                runCatching { instance?.release() }
            }.getOrNull()
        if (created != null) {
            enhancer = created
            attachedSessionId = audioSessionId
        }
    }

    fun smoothChannelVolume(
        player: Player?,
        targetVolume: Float = 1.0f,
        scope: CoroutineScope,
    ) {
        cancelVolumeRamp()
        val p = player ?: return
        val clampedTarget = targetVolume.coerceIn(0f, 1f)
        val startVolume = minOf(CHANNEL_RAMP_START_VOLUME, clampedTarget)
        runCatching { p.volume = startVolume }
        if (startVolume >= clampedTarget) return

        val stepDelayMs = (CHANNEL_RAMP_DURATION_MS / VOLUME_RAMP_STEPS).coerceAtLeast(1L)
        volumeRampJob =
            scope.launch {
                val thisJob = coroutineContext[Job]
                try {
                    for (step in 1..VOLUME_RAMP_STEPS) {
                        delay(stepDelayMs)
                        if (!isActive) return@launch
                        val fraction = step.toFloat() / VOLUME_RAMP_STEPS.toFloat()
                        val nextVol =
                            (startVolume + (clampedTarget - startVolume) * fraction).coerceIn(0f, 1f)
                        if (runCatching { p.volume = nextVol }.isFailure) return@launch
                    }
                    runCatching { p.volume = clampedTarget }
                } finally {
                    if (volumeRampJob === thisJob) {
                        volumeRampJob = null
                    }
                }
            }
    }

    fun cancelVolumeRamp() {
        volumeRampJob?.cancel()
        volumeRampJob = null
    }

    fun release() {
        cancelVolumeRamp()
        releaseEnhancer()
    }

    private fun releaseEnhancer() {
        val current = enhancer
        enhancer = null
        attachedSessionId = C.AUDIO_SESSION_ID_UNSET
        if (current != null) {
            runCatching { current.enabled = false }
            runCatching { current.release() }
        }
    }

    companion object {
        const val DEFAULT_SPEECH_GAIN_MB = 250
        const val CHANNEL_RAMP_START_VOLUME = 0.35f
        const val CHANNEL_RAMP_DURATION_MS = 220L
        private const val VOLUME_RAMP_STEPS = 11
    }
}
