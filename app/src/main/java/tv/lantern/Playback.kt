@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.media3.common.*
import androidx.media3.exoplayer.*
import kotlinx.coroutines.*

// Only the bundled demo clips have a known fallback runtime.
internal fun Item.watchedFraction(positionMs: Long, durationMs: Long): Float {
    val total = when {
        durationMs > 0 -> durationMs
        local -> 48_000L
        else -> return 0f
    }
    return (positionMs.toFloat() / total).coerceIn(0f, 1f)
}

class Playback(val ctx: Context, val scope: CoroutineScope) {
    val prefs = ctx.getSharedPreferences("lantern", 0)
    var revision by mutableIntStateOf(0)

    fun flag(key: String, default: Boolean = false): Boolean {
        revision
        return prefs.getBoolean(key, default)
    }

    fun text(key: String, default: String = ""): String {
        revision
        return prefs.getString(key, default) ?: default
    }

    fun save(key: String, value: Any) {
        val e = prefs.edit()
        when (value) {
            is Boolean -> e.putBoolean(key, value)
            is Long -> e.putLong(key, value)
            else -> e.putString(key, value.toString())
        }
        e.apply()
        revision++
    }

    fun progress(m: Item) = prefs.getLong("p" + m.id, 0L)

    fun ratio(m: Item): Float {
        revision
        return if (flag("done" + m.id)) 1f
        else m.watchedFraction(progress(m), prefs.getLong("d" + m.id, 0L))
    }

    var catalog by mutableStateOf(Demo.titles(), referentialEqualityPolicy())
    var current by mutableStateOf(Demo.channels.first())
    var player by mutableStateOf<ExoPlayer?>(null)
    var position by mutableLongStateOf(0)
    var length by mutableLongStateOf(0)
    var playing by mutableStateOf(false)
    var seekable by mutableStateOf(false)
    var notice by mutableStateOf("")
    var status by mutableStateOf("")
    var failed by mutableStateOf(false)
    var testMode by mutableStateOf(false)
    var plan = BufferPlan()
    var retry: Job? = null
    val lifecycleGuard = PlayerLifecycleGuard()
    val reconnectManager = StreamReconnectManager()
    val watchdog = PlaybackWatchdog()
    val failoverManager = StreamFailoverManager()
    val trackPreferences = TrackPreferenceStore(prefs)
    val loudnessController = AudioLoudnessController()
    private var activeListener: Player.Listener? = null
    private var pendingChannelVolumeRamp = false
    var started = false
    var foreground by mutableStateOf(true)
    var pauseRequested by mutableStateOf(false)
    val showPause: Boolean
        get() = if (destination.isNotEmpty()) playing else !finished && !pauseRequested && (player != null || retry?.isActive == true)
    var bufferSince = 0L
    var readySince = 0L
    var counter by mutableIntStateOf(0)
    var cancelled = false
    var deadline = 0L
    var undo by mutableStateOf<Span?>(null)
    var undoUntil = 0L
    var ignored = mutableSetOf<Span>()
    var remote: TvRoute? = null
    var destination by mutableStateOf("")
    var finished by mutableStateOf(false)
    var lastWrite = 0L

    private var cachedNextCatalog: List<Item>? = null
    private var cachedNextForId: String? = null
    private var cachedNextSeriesKey: String? = null
    private var cachedNextItem: Item? = null

    fun next(m: Item = current): Item? {
        if (m.show.isEmpty()) return null
        val cat = catalog
        if (cachedNextCatalog === cat && cachedNextForId == m.id && cachedNextSeriesKey == m.seriesKey) {
            return cachedNextItem
        }
        val found =
            cat
                .filter { it.seriesKey == m.seriesKey }
                .sortedWith(compareBy({ it.season }, { it.episode }))
                .zipWithNext()
                .find { it.first.id == m.id }
                ?.second
        cachedNextCatalog = cat
        cachedNextForId = m.id
        cachedNextSeriesKey = m.seriesKey
        cachedNextItem = found
        return found
    }

    fun checkpoint() {
        if (!current.live && length > 0) {
            prefs
                .edit()
                .putLong("p" + current.id, if (finished) 0 else position)
                .putLong("d" + current.id, length)
                .putBoolean("done" + current.id, finished)
                .apply()
        }
    }

    private fun releasePlayerOnly() {
        loudnessController.release()
        watchdog.reset()
        val old = player
        val oldListener = activeListener
        player = null
        activeListener = null
        lifecycleGuard.safeRelease(old, oldListener)
        playing = false
    }

    fun release() {
        retry?.cancel()
        retry = null
        lifecycleGuard.beginSession()
        releasePlayerOnly()
    }

    fun handOff() {
        if (!current.live) player?.currentPosition?.takeIf { it > 0 }?.let { position = it }
        checkpoint()
        release()
        status = ""
    }

    fun returnToTablet(confirmed: Boolean, remotePosition: Long? = null) {
        if (!current.live && remotePosition != null && remotePosition > 0) position = remotePosition
        checkpoint()
        destination = ""
        if (!confirmed) {
            release()
            status = "Check that the TV has stopped."
            failed = true
            notice = "Couldn’t confirm the TV stopped. Stop it there, then tap Watch on tablet."
        } else if (player == null && !finished) {
            pauseRequested = false
            prepare()
        }
    }

    var onStarted: (Item) -> Unit = {}
    var channelsProvider: () -> List<Item> = { emptyList() }
    val triedFailoverIds = mutableSetOf<String>()
    val mirrorHealth = MirrorHealth(ctx)
    var healthSweeper: ChannelHealthSweeper? = null
    var detectedQuality by mutableStateOf("")
    var detectedFps by mutableIntStateOf(0)
    var detectedHdr by mutableStateOf(false)
    var detectedAudioChannels by mutableIntStateOf(0)
    private var lastHealthyMarkAt = 0L

    private fun liveBufferFloor(m: Item): Int {
        if (!m.live) return 0
        return when (text("liveBuffer", "Auto")) {
            "Balanced" -> 1
            "Deep" -> 2
            "Extra Deep" -> 3
            else -> 0
        }
    }

    private fun initialBufferPlan(m: Item, simulate: Boolean = false): BufferPlan {
        if (simulate) return BufferPlan()
        val floor = liveBufferFloor(m)
        val savedLevel =
            if (flag("autoBuffer", true)) {
                maxOf(
                    prefs.getInt("steadyLevel" + m.id, 0),
                    if (flag("steady" + m.id)) 1 else 0,
                )
            } else 0
        return BufferPlan(initialLevel = maxOf(floor, savedLevel), minLevel = floor)
    }

    fun start(m: Item, at: Long = progress(m), simulate: Boolean = false) {
        if (m.url.isBlank()) return
        if (destination.isNotEmpty()) {
            notice = "Back to tablet first to change programs."
            return
        }
        checkpoint()
        release()
        triedFailoverIds.clear()
        val chosen =
            if (!simulate && m.live && flag("smartMirror", true)) {
                val best = pickBestMirror(m, channelsProvider(), mirrorHealth, enabled = true)
                if (best.id != m.id) {
                    val clean = scrubTitle(best.title, flag("cleanTitles", true)).title
                    notice = "Using more reliable mirror: $clean"
                }
                best
            } else m
        testMode = simulate
        current = chosen
        failoverManager.startSession(chosen)
        reconnectManager.reset()
        pendingChannelVolumeRamp = chosen.live
        detectedQuality = ""
        detectedFps = 0
        detectedHdr = false
        detectedAudioChannels = 0
        lastHealthyMarkAt = 0L
        position = if (chosen.live) 0 else at
        length = 0
        seekable = false
        finished = false
        cancelled = false
        counter = 0
        ignored.clear()
        undo = null
        pauseRequested = false
        plan = initialBufferPlan(chosen, simulate)
        if (chosen.live) {
            if (text("channel") != chosen.id) save("previous", text("channel"))
            save("recentChannels", recordChannel(text("recentChannels"), chosen.id))
            save("channel", chosen.id)
        } else save(if (chosen.show.isEmpty()) "movie" else "episode" + chosen.seriesKey, chosen.id)
        save("current", chosen.id)
        onStarted(chosen)
        prepare()
    }

    fun availableBackups(): List<Item> {
        if (!current.live) return emptyList()
        val channels = channelsProvider()
        if (channels.isEmpty()) return emptyList()
        val tried = triedFailoverIds + failoverManager.triedIds + current.id
        val untried =
            failoverManager.findAlternates(
                failed = current,
                channels = channels,
                triedIds = tried,
                health = mirrorHealth,
            )
        if (untried.isNotEmpty()) return untried
        return failoverManager.findAlternates(
            failed = current,
            channels = channels,
            triedIds = setOf(current.id),
            health = mirrorHealth,
        )
    }

    fun switchToBackup(backup: Item) {
        if (destination.isNotEmpty()) {
            notice = "Back to tablet first to change programs."
            return
        }
        if (backup.url.isBlank()) return
        val previous = current
        checkpoint()
        release()
        failoverManager.recordManualSwitch(previous, backup)
        triedFailoverIds.add(previous.id)
        reconnectManager.reset()
        pendingChannelVolumeRamp = backup.live
        testMode = false
        current = backup
        detectedQuality = ""
        detectedFps = 0
        detectedHdr = false
        detectedAudioChannels = 0
        lastHealthyMarkAt = 0L
        position = 0
        length = 0
        seekable = false
        finished = false
        cancelled = false
        failed = false
        counter = 0
        ignored.clear()
        undo = null
        pauseRequested = false
        val backupFloor = liveBufferFloor(backup)
        plan = BufferPlan(initialLevel = maxOf(backupFloor, 1), minLevel = backupFloor)
        if (backup.live) {
            if (text("channel") != backup.id) save("previous", text("channel"))
            save("recentChannels", recordChannel(text("recentChannels"), backup.id))
            save("channel", backup.id)
        }
        save("current", backup.id)
        val cleanName = scrubTitle(backup.title, flag("cleanTitles", true)).title
        notice = "Switched to backup: $cleanName"
        onStarted(backup)
        prepare()
    }

    fun prepare() {
        if (!foreground || destination.isNotEmpty()) return
        release()
        val token = lifecycleGuard.currentToken
        started = false
        failed = false
        status = if (plan.tries > 0) "Reconnecting…" else "Loading…"
        bufferSince = SystemClock.elapsedRealtime()
        val steady = plan.resilient
        val lowRam = isLowRamTvDevice(ctx)
        val bufferProfile = resolveBufferProfile(isLive = current.live, plan = plan, lowRam = lowRam)
        val load = buildLoadControl(bufferProfile)
        val renderers = buildRenderersFactory(ctx)
        val dataSourceFactory =
            if (testMode && !steady) {
                val normal = androidx.media3.datasource.DefaultDataSource.Factory(ctx)
                androidx.media3.datasource.DataSource.Factory {
                    SlowSource(normal.createDataSource())
                }
            } else {
                androidx.media3.datasource.DefaultDataSource.Factory(ctx)
            }
        val mediaSourceFactory =
            androidx.media3.exoplayer.source.DefaultMediaSourceFactory(dataSourceFactory)
                .setLoadErrorHandlingPolicy(LanternLoadErrorHandlingPolicy(current.live))
        val p =
            lifecycleGuard.registerPlayer(
                ExoPlayer.Builder(ctx, renderers)
                    .setLoadControl(load)
                    .setMediaSourceFactory(mediaSourceFactory)
                    .build()
            )
        try {
            runCatching {
                if (
                    ctx.checkSelfPermission(android.Manifest.permission.WAKE_LOCK) ==
                        android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    p.setWakeMode(C.WAKE_MODE_NETWORK)
                }
            }
            var trackParams =
                trackPreferences.applyPreferences(
                    base = p.trackSelectionParameters,
                    item = current,
                    globalCaptionsEnabled = flag("cc"),
                )
            if (steady && flag("autoBuffer", true)) {
                val maxBitrate = if (plan.level >= 2) 1200000 else 1800000
                val maxWidth = if (plan.level >= 2) 960 else 1280
                val maxHeight = if (plan.level >= 2) 540 else 720
                trackParams =
                    trackParams
                        .buildUpon()
                        .setMaxVideoBitrate(maxBitrate)
                        .setMaxVideoSize(maxWidth, maxHeight)
                        .build()
            }
            p.trackSelectionParameters = trackParams
            player = p
            p.setAudioAttributes(AudioAttributes.DEFAULT, true)
            p.setHandleAudioBecomingNoisy(true)
            if (pendingChannelVolumeRamp && current.live && !pauseRequested) {
                runCatching { p.volume = AudioLoudnessController.CHANNEL_RAMP_START_VOLUME }
            }
        } catch (t: Throwable) {
            if (player === p) player = null
            lifecycleGuard.safeRelease(p, null)
            throw t
        }
        val listener =
            object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    if (!lifecycleGuard.isCurrent(token) || player !== p) return
                    loudnessController.attach(audioSessionId, flag("loudness", true))
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (!lifecycleGuard.isCurrent(token) || player !== p) return
                    val h = videoSize.height
                    detectedQuality =
                        when {
                            h >= 2000 -> "4K"
                            h >= 1000 -> "1080p"
                            h >= 700 -> "720p"
                            h > 0 -> "SD"
                            else -> ""
                        }
                }

                override fun onTracksChanged(tracks: Tracks) {
                    if (!lifecycleGuard.isCurrent(token) || player !== p) return
                    var fps = 0
                    var hdr = false
                    var audioCh = 0
                    for (group in tracks.groups) {
                        if (!group.isSelected) continue
                        for (i in 0 until group.length) {
                            if (!group.isTrackSelected(i)) continue
                            val fmt = group.getTrackFormat(i)
                            if (group.type == C.TRACK_TYPE_VIDEO) {
                                if (fmt.frameRate > 0f) fps = fmt.frameRate.toInt()
                                if (ColorInfo.isTransferHdr(fmt.colorInfo)) hdr = true
                            } else if (group.type == C.TRACK_TYPE_AUDIO) {
                                if (fmt.channelCount > audioCh) audioCh = fmt.channelCount
                            }
                        }
                    }
                    detectedFps = fps
                    detectedHdr = hdr
                    detectedAudioChannels = audioCh
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (!lifecycleGuard.isCurrent(token) || player !== p) return
                    recover(error)
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (!lifecycleGuard.isCurrent(token) || player !== p) return
                    when (state) {
                        Player.STATE_IDLE -> Unit
                        Player.STATE_READY -> {
                            val firstReady = !started
                            started = true
                            if (firstReady && current.live && !current.local && !testMode) {
                                healthSweeper?.markStreamHealthy(current.id, current.url)
                            }
                            bufferSince = 0
                            status = ""
                            readySince = SystemClock.elapsedRealtime()
                            seekable = !current.live && p.isCurrentMediaItemSeekable
                            if (p.duration > 0) length = p.duration
                            if (pendingChannelVolumeRamp && current.live) {
                                pendingChannelVolumeRamp = false
                                if (p.playWhenReady) {
                                    loudnessController.smoothChannelVolume(p, 1.0f, scope)
                                } else {
                                    runCatching { p.volume = 1.0f }
                                }
                            }
                        }
                        Player.STATE_BUFFERING -> {
                            bufferSince = SystemClock.elapsedRealtime()
                            if (started && p.playWhenReady) {
                                status = "Reconnecting…"
                                if (flag("autoBuffer", true) && (testMode || !current.local) && plan.escalate()) {
                                    if (testMode)
                                        notice = "Two stalls detected. Larger buffer enabled."
                                    else {
                                        save("steady" + current.id, true)
                                        prefs.edit().putInt("steadyLevel" + current.id, plan.level).apply()
                                        notice = "Auto-buffer adjusted to ${plan.label}."
                                    }
                                    lifecycleGuard.launchEscalation(scope, token) {
                                        yield()
                                        if (
                                            lifecycleGuard.isCurrent(token) &&
                                                player === p &&
                                                p.playbackState == Player.STATE_BUFFERING
                                        ) {
                                            if (!current.live) position = p.currentPosition
                                            prepare()
                                        }
                                    }
                                }
                            }
                        }
                        Player.STATE_ENDED -> if (current.live) recover() else ended()
                    }
                }
            }
        activeListener = listener
        p.addListener(listener)
        val b = MediaItem.Builder().setUri(current.url)
        current.mime?.let { b.setMimeType(it) }
        if (current.local) {
            b.setSubtitleConfigurations(
                listOf(
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(raw(R.raw.demo)))
                        .setMimeType(MimeTypes.TEXT_VTT)
                        .setLanguage("en")
                        .build()
                )
            )
            if (current.live) p.repeatMode = Player.REPEAT_MODE_ONE
        }
        p.setMediaItem(
            b.build(),
            if (current.live) androidx.media3.common.C.TIME_UNSET else position.coerceAtLeast(0),
        )
        p.prepare()
        p.playWhenReady = !pauseRequested
    }

    @JvmOverloads
    fun recover(error: PlaybackException? = null) {
        if (lifecycleGuard.retryJob?.isActive == true || retry?.isActive == true) return
        val token = lifecycleGuard.currentToken
        when (val action = reconnectManager.onError(error, current.live)) {
            RecoveryAction.SeekLiveEdge -> {
                val p = player
                if (p != null && current.live) {
                    status = "Reconnecting…"
                    bufferSince = SystemClock.elapsedRealtime()
                    watchdog.reset()
                    p.seekToDefaultPosition()
                    p.prepare()
                    p.playWhenReady = !pauseRequested
                } else {
                    prepare()
                }
            }
            is RecoveryAction.SilentReconnect -> {
                val job =
                    lifecycleGuard.launchRetry(scope, token) { sessionToken ->
                        yield()
                        if (!lifecycleGuard.isCurrent(sessionToken)) return@launchRetry
                        val p = player
                        if (p != null && p.currentPosition > 0 && !current.live) {
                            position = p.currentPosition
                        }
                        releasePlayerOnly()
                        plan.tries = action.attempt
                        if (flag("autoBuffer", true) && !current.local && plan.escalateOnReconnect()) {
                            save("steady" + current.id, true)
                            prefs.edit().putInt("steadyLevel" + current.id, plan.level).apply()
                            notice =
                                "Buffer lengthened to ${plan.label} (${plan.minBufferMs / 1000}s) to reduce reconnecting."
                        }
                        status = "Reconnecting…  ${action.attempt} / ${action.maxAttempts}  ·  ${plan.label} buffer"
                        delay(action.delayMs)
                        if (!lifecycleGuard.isCurrent(sessionToken)) return@launchRetry
                        retry = null
                        prepare()
                    }
                retry = job
            }
            RecoveryAction.FailoverOrFail -> {
                val job =
                    lifecycleGuard.launchRetry(scope, token) { sessionToken ->
                        yield()
                        if (!lifecycleGuard.isCurrent(sessionToken)) return@launchRetry
                        val p = player
                        if (p != null && p.currentPosition > 0 && !current.live) {
                            position = p.currentPosition
                        }
                        releasePlayerOnly()
                        if (current.live && !providerRefused(error)) {
                            mirrorHealth.recordFailure(current.id)
                            if (!current.local && !testMode) {
                                healthSweeper?.markStreamDead(current.id, current.url)
                            }
                        }
                        if (current.live && !providerRefused(error) && flag("autoFailover", true)) {
                            triedFailoverIds.add(current.id)
                            failoverManager.triedIds.addAll(triedFailoverIds)
                            val backup =
                                failoverManager.nextBackup(current, channelsProvider(), mirrorHealth)
                            if (backup != null) {
                                triedFailoverIds.addAll(failoverManager.triedIds)
                                val cleanName =
                                    scrubTitle(backup.title, flag("cleanTitles", true)).title
                                notice = "Stream unavailable · Switched to backup: $cleanName"
                                current = backup
                                position = 0
                                reconnectManager.reset()
                                watchdog.reset()
                                pendingChannelVolumeRamp = true
                                val backupFloor = liveBufferFloor(backup)
                                plan =
                                    BufferPlan(
                                        initialLevel = maxOf(backupFloor, 1),
                                        minLevel = backupFloor,
                                    )
                                save("channel", backup.id)
                                save("current", backup.id)
                                retry = null
                                prepare()
                                return@launchRetry
                            }
                        }
                        retry = null
                        failed = true
                        status = playbackFailureMessage(error)
                    }
                retry = job
            }
        }
    }

    fun toggle() {
        if (destination.isNotEmpty()) {
            remote?.toggle()
            return
        }
        if (finished) {
            start(current, 0)
            return
        }
        if (player == null && retry?.isActive == true) pauseRequested = !pauseRequested
        player?.let {
            pauseRequested = it.playWhenReady
            it.playWhenReady = !pauseRequested
        }
    }

    fun seek(t: Long) {
        if (!seekable) return
        position = t.coerceIn(0, length)
        if (destination.isNotEmpty()) remote?.seek(position)
        else
            player?.let {
                started = false
                it.seekTo(position)
                if (finished) it.play()
            }
        finished = false
        counter = 0
    }

    fun mark(m: Item, kind: String): Span? {
        val v = text(kind + m.id)
        if (v == "off") return null
        if (v.isEmpty()) return if (kind == "intro") m.intro else m.credits
        return runCatching { v.split(",").let { Span(it.first().toLong(), it.last().toLong()) } }
            .getOrNull()
    }

    fun active(): Pair<String, Span>? {
        if (!seekable || length <= 0 || current.live || destination.isNotEmpty()) return null
        val a =
            mark(current, "intro")?.takeIf {
                it.valid(length) && it.end < length && it.end <= (current.post ?: length)
            }
        val b = current.safeCredits(mark(current, "credits"), length)
        if (a != null && b != null && a.end > b.start) return null
        if (a != null && position in a && a !in ignored) return "intro" to a
        if (b != null && position in b && b !in ignored) return "credits" to b
        return null
    }

    fun skip(span: Span) {
        ignored.add(span)
        undo = span
        undoUntil = SystemClock.elapsedRealtime() + 8000
        seek(span.end)
    }

    fun undoSkip() {
        undo?.let { seek(it.start) }
        undo = null
        cancelled = true
    }

    fun ended() {
        if (finished) return
        finished = true
        playing = false
        position = length
        checkpoint()
        revision++
        if (!cancelled && next() != null && flag("autoNext", true)) {
            deadline = SystemClock.elapsedRealtime() + 8000
            counter = 8
        }
    }

    fun tick() {
        val now = SystemClock.elapsedRealtime()
        remote?.poll()
        player?.let { p ->
            playing = p.isPlaying
            pauseRequested = !p.playWhenReady
            if (!finished && p.playbackState == Player.STATE_READY) {
                position = p.currentPosition.coerceAtLeast(0)
                if (p.duration > 0) length = p.duration
                seekable = !current.live && p.isCurrentMediaItemSeekable
                if (readySince > 0L && playing) {
                    val healthyElapsed = now - readySince
                    if (healthyElapsed >= reconnectManager.healthyResetThresholdMs) {
                        plan.tries = 0
                        reconnectManager.onHealthyPlayback(healthyElapsed)
                    }
                }
                if (current.live && playing && readySince > 0L && now - readySince >= 60_000L && now - lastHealthyMarkAt >= 60_000L) {
                    mirrorHealth.recordSuccess(current.id)
                    if (!current.local && !testMode) {
                        healthSweeper?.markStreamHealthy(current.id, current.url)
                    }
                    lastHealthyMarkAt = now
                }
                if (flag("autoBuffer", true) && plan.level > 0 && playing && now - readySince > 300_000L) {
                    if (plan.stepDown()) {
                        readySince = now
                        prefs.edit().putInt("steadyLevel" + current.id, plan.level).apply()
                        p.trackSelectionParameters =
                            when {
                                plan.level >= 2 -> {
                                    p.trackSelectionParameters
                                        .buildUpon()
                                        .setMaxVideoBitrate(1200000)
                                        .setMaxVideoSize(960, 540)
                                        .build()
                                }
                                plan.level == 1 -> {
                                    p.trackSelectionParameters
                                        .buildUpon()
                                        .setMaxVideoBitrate(1800000)
                                        .setMaxVideoSize(1280, 720)
                                        .build()
                                }
                                else -> {
                                    save("steady" + current.id, false)
                                    p.trackSelectionParameters
                                        .buildUpon()
                                        .clearVideoSizeConstraints()
                                        .setMaxVideoBitrate(Int.MAX_VALUE)
                                        .build()
                                }
                            }
                    }
                }
            }
            when (
                watchdog.evaluate(
                    nowMs = now,
                    playbackState = p.playbackState,
                    playWhenReady = p.playWhenReady,
                    isPlaying = p.isPlaying,
                    currentPositionMs = p.currentPosition,
                    isLive = current.live,
                    bufferLevel = plan.level,
                )
            ) {
                WatchdogAction.None -> Unit
                WatchdogAction.SoftLiveResync -> {
                    if (current.live && p.playWhenReady) {
                        status = "Reconnecting…"
                        bufferSince = now
                        p.seekToDefaultPosition()
                        p.prepare()
                    }
                }
                WatchdogAction.TriggerReconnect -> recover()
            }
            if (playing) active()?.let { (k, s) -> if (flag("auto$k", k == "intro")) skip(s) }
        }
        if (now > undoUntil) undo = null
        if (counter > 0 && foreground) {
            counter = ((deadline - now + 999) / 1000).toInt().coerceAtLeast(0)
            if (counter == 0 && !cancelled) next()?.let { start(it, 0) }
        }
        if (now - lastWrite > 2500) {
            checkpoint()
            lastWrite = now
        }
    }
}
