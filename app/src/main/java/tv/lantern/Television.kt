@file:Suppress("DEPRECATION")

package tv.lantern

import android.content.Context
import androidx.compose.runtime.*
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.*
import com.google.android.gms.cast.framework.*
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import kotlinx.coroutines.*

class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context) =
        CastOptions.Builder()
            .setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID)
            .setResumeSavedSession(false)
            .setStopReceiverApplicationWhenEndingSession(true)
            .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

interface TvRoute {
    fun toggle()

    fun seek(ms: Long)

    fun poll()

    fun back()
}

class Television(val pb: Playback) : TvRoute, SessionManagerListener<CastSession> {
    val cast = runCatching { CastContext.getSharedInstance(pb.ctx) }.getOrNull()
    val manager = cast?.sessionManager
    val router = MediaRouter.getInstance(pb.ctx)
    var routes by mutableStateOf<List<MediaRouter.RouteInfo>>(emptyList())
    var networkReceivers by mutableStateOf<List<NetworkReceiver>>(emptyList())
    var scanningNetwork by mutableStateOf(false)
    var activeNetworkReceiver: NetworkReceiver? = null
    private var lanProxy: LanStreamProxy? = null
    private var pendingPlayer: androidx.media3.exoplayer.ExoPlayer? = null
    private var resumeLocal = false
    @Volatile private var networkAttempt = 0L
    var networkScanJob: Job? = null
    var client: RemoteMediaClient? = null
    var pending = false
    var loaded = false
    var returning = false
    var timeout: Job? = null
    private val scan =
        object : MediaRouter.Callback() {
            override fun onRouteAdded(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()

            override fun onRouteChanged(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()

            override fun onRouteRemoved(r: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        }

    init {
        manager?.addSessionManagerListener(this, CastSession::class.java)
        pb.remote = this
    }

    fun refresh() {
        val selector = cast?.mergedSelector ?: return
        routes =
            router.routes
                .filter { it.matchesSelector(selector) && it.isEnabled && !it.isDefault }
                .sortedByDescending { it.name == pb.text("tv") }
    }

    fun scan(on: Boolean) {
        if (on) {
            cast?.mergedSelector?.let {
                router.addCallback(
                    it,
                    scan,
                    MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or
                        MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN,
                )
                refresh()
            }
            rescanNetwork()
        } else {
            router.removeCallback(scan)
            networkScanJob?.cancel()
            scanningNetwork = false
        }
    }

    fun rescanNetwork() {
        networkScanJob?.cancel()
        scanningNetwork = true
        networkScanJob =
            pb.scope.launch {
                val found =
                    withContext(Dispatchers.IO) {
                        UniversalCast.discoverReceivers(pb.ctx)
                    }
                val fav = pb.text("tv")
                networkReceivers = found.sortedByDescending { it.name == fav }
                scanningNetwork = false
            }
    }

    fun connectManualIp(rawIp: String, onFound: (NetworkReceiver) -> Unit) {
        val ip = rawIp.trim()
        if (ip.isEmpty()) return
        networkScanJob?.cancel()
        scanningNetwork = true
        networkScanJob =
            pb.scope.launch {
                try {
                    val found = withContext(Dispatchers.IO) { UniversalCast.probeManualIp(ip) }
                    if (!isActive) return@launch
                    if (found != null) {
                        networkReceivers = (listOf(found) + networkReceivers).distinctBy { it.id }
                        onFound(found)
                    } else {
                        pb.notice = "No TV found at $ip. Check Wi-Fi and IP."
                    }
                } finally {
                    if (isActive) scanningNetwork = false
                }
            }
    }

    private fun mimeFor(m: Item): String =
        m.mime
            ?: when (m.url.substringBefore('?').substringAfterLast('.').lowercase()) {
                "m3u8" -> "application/vnd.apple.mpegurl"
                "mpd" -> "application/dash+xml"
                "ts" -> "video/mp2t"
                "mkv" -> "video/x-matroska"
                "avi" -> "video/x-msvideo"
                "mov" -> "video/quicktime"
                "webm" -> "video/webm"
                "mp4", "m4v" -> "video/mp4"
                else -> if (m.live) "video/mp2t" else "video/mp4"
            }

    fun chooseNetwork(receiver: NetworkReceiver) {
        if (pending || pb.destination.isNotEmpty() || pb.current.local) return
        val m = pb.current
        val mime = mimeFor(m)
        pending = true
        activeNetworkReceiver = receiver
        pb.destination = "Connecting to ${receiver.name}"
        val attempt = ++networkAttempt
        pb.handOff()
        lanProxy?.stop()
        val proxy = if (receiver.protocol == CastProtocol.DLNA) LanStreamProxy().also { lanProxy = it } else null
        pb.scope.launch {
            var error: String? = null
            val ok =
                withContext(Dispatchers.IO) {
                    when (receiver.protocol) {
                        CastProtocol.DLNA -> {
                            val streamUrl = proxy?.start(m.url, mime, m.live, receiver.host) ?: m.url
                            val dlnaMime = proxy?.effectiveMime ?: mime
                            val sizeBytes = proxy?.cachedContentLength ?: -1L
                            error = DlnaController.startReceiver(
                                receiver,
                                streamUrl,
                                m.label,
                                dlnaMime,
                                live = m.live,
                                sizeBytes = sizeBytes,
                            ) {
                                networkAttempt == attempt
                            }
                            error == null
                        }
                        CastProtocol.ROKU -> RokuController.castStream(receiver, m.url, m.label, mime)
                    }
                }
            if (networkAttempt != attempt || activeNetworkReceiver?.id != receiver.id || returning) {
                proxy?.stop()
                return@launch
            }
            if (ok) {
                pending = false
                loaded = true
                if (pendingPlayer != null) {
                    pendingPlayer = null
                    pb.handOff()
                }
                pb.destination = receiver.name
                pb.save("tv", receiver.name)
                pb.playing = true
            } else {
                lanProxy?.stop()
                lanProxy = null
                activeNetworkReceiver = null
                if (error == null) fail() else {
                    pb.notice = error.orEmpty()
                    finish(false)
                }
            }
        }
    }

    fun choose(route: MediaRouter.RouteInfo) {
        if (pending || pb.destination.isNotEmpty() || pb.current.local) return
        pending = true
        pb.destination = "Connecting to ${route.name}"
        timeout =
            pb.scope.launch {
                delay(18000)
                if (!loaded) fail("Cast timed out. Open the receiver app on your TV and rescan.")
            }
        runCatching { route.select() }.onFailure { fail() }
    }

    override fun onSessionStarted(s: CastSession, id: String) {
        if (activeNetworkReceiver != null) return
        if (!pending || returning) {
            manager?.endCurrentSession(true)
            return
        }
        val remote = s.remoteMediaClient ?: return fail()
        val m = pb.current
        val mime =
            m.mime
                ?: when (m.url.substringBefore('?').substringAfterLast('.').lowercase()) {
                    "m3u8" -> "application/x-mpegURL"
                    "mpd" -> "application/dash+xml"
                    "ts" -> "video/mp2t"
                    else -> "video/mp4"
                }
        if (!m.live && pb.player != null) {
            pendingPlayer = pb.player
            resumeLocal = pb.player?.playWhenReady == true
            pendingPlayer?.pause()
        } else pb.handOff()
        client = remote
        runCatching {
                val media =
                    MediaInfo.Builder(m.url)
                        .setContentType(mime)
                        .setStreamType(
                            if (m.live) MediaInfo.STREAM_TYPE_LIVE
                            else MediaInfo.STREAM_TYPE_BUFFERED
                        )
                        .build()
                remote.load(media, true, if (m.live) 0 else pb.position).setResultCallback { r ->
                    if (client === remote && !returning) {
                        if (!r.status.isSuccess) fail("Cast receiver rejected playback (${r.status.statusCode}). Try the DLNA entry.")
                        else {
                            pending = false
                            loaded = true
                            timeout?.cancel()
                            if (pendingPlayer != null) {
                                pendingPlayer = null
                                pb.handOff()
                            }
                            pb.destination = s.castDevice?.friendlyName ?: "TV"
                            pb.save("tv", pb.destination)
                        }
                    }
                }
            }
            .onFailure { fail() }
    }

    override fun toggle() {
        val net = activeNetworkReceiver
        if (net != null) {
            val nextPlay = !pb.playing
            pb.playing = nextPlay
            pb.scope.launch(Dispatchers.IO) {
                when (net.protocol) {
                    CastProtocol.DLNA -> if (nextPlay) DlnaController.play(net) else DlnaController.pause(net)
                    CastProtocol.ROKU -> RokuController.toggle(net)
                }
            }
            return
        }
        client?.let { if (it.isPlaying) it.pause() else it.play() }
    }

    override fun seek(ms: Long) {
        val net = activeNetworkReceiver
        if (net != null) {
            pb.position = ms
            if (net.protocol == CastProtocol.DLNA) {
                pb.scope.launch(Dispatchers.IO) { DlnaController.seek(net, ms) }
            }
            return
        }
        client?.seek(ms)
    }

    override fun poll() {
        // LAN receivers have no Google Cast status client. Polling must never send commands.
        if (activeNetworkReceiver != null) return
        val r = client ?: return
        if (!loaded || returning) return
        pb.playing = r.isPlaying
        if (!pb.current.live && r.streamDuration > 0) {
            pb.length = r.streamDuration
            pb.seekable = true
            if (r.approximateStreamPosition > 0) pb.position = r.approximateStreamPosition
        }
        val status = r.mediaStatus ?: return
        if (status.playerState == MediaStatus.PLAYER_STATE_IDLE)
            when (status.idleReason) {
                MediaStatus.IDLE_REASON_ERROR -> fail()
                MediaStatus.IDLE_REASON_FINISHED -> {
                    pb.ended()
                    back()
                }
            }
    }

    fun fail(message: String = "TV connection failed. Returning to the tablet.") {
        if (activeNetworkReceiver != null || returning || pb.destination.isEmpty()) return
        pb.notice = message
        back()
    }

    override fun back() {
        if (returning || pb.destination.isEmpty()) return
        networkAttempt++
        returning = true
        pending = false
        timeout?.cancel()
        pb.destination = "Returning to tablet…"
        val net = activeNetworkReceiver
        if (net != null) {
            activeNetworkReceiver = null
            lanProxy?.stop()
            lanProxy = null
            pb.scope.launch(Dispatchers.IO) {
                when (net.protocol) {
                    CastProtocol.DLNA -> DlnaController.stop(net)
                    CastProtocol.ROKU -> RokuController.stop(net)
                }
            }
            finish(false)
            return
        }
        val r = client
        if (loaded && !pb.current.live && r != null && r.approximateStreamPosition > 0)
            pb.position = r.approximateStreamPosition
        timeout =
            pb.scope.launch {
                delay(5000)
                if (returning) finish(true)
            }
        if (r == null) finish(false)
        else
            runCatching {
                    r.stop().setResultCallback { if (returning) finish(!it.status.isSuccess) }
                }
                .onFailure { finish(true) }
    }

    private fun finish(uncertain: Boolean) {
        if (pb.destination.isEmpty()) return
        timeout?.cancel()
        pending = false
        returning = false
        loaded = false
        client = null
        activeNetworkReceiver = null
        lanProxy?.stop()
        lanProxy = null
        networkScanJob?.cancel()
        pb.destination = ""
        manager?.endCurrentSession(true)
        val held = pendingPlayer
        pendingPlayer = null
        if (held != null && held === pb.player && (!pb.foreground || held.playerError != null)) pb.release()
        pb.returnToTablet(!uncertain)
        if (held != null && held === pb.player && resumeLocal && !uncertain && pb.foreground) held.play()
        resumeLocal = false
    }

    fun close() {
        networkAttempt++
        lanProxy?.stop()
        lanProxy = null
        scan(false)
        manager?.removeSessionManagerListener(this, CastSession::class.java)
        if (pb.destination.isNotEmpty()) manager?.endCurrentSession(true)
    }

    override fun onSessionEnded(s: CastSession, reason: Int) {
        if (activeNetworkReceiver == null && pb.destination.isNotEmpty()) finish(loaded && reason != 0)
    }

    override fun onSessionStartFailed(s: CastSession, reason: Int) = fail()

    override fun onSessionResumeFailed(s: CastSession, reason: Int) = fail()

    override fun onSessionSuspended(s: CastSession, reason: Int) = fail()

    override fun onSessionResumed(s: CastSession, suspended: Boolean) {
        if (pending) onSessionStarted(s, "")
    }

    override fun onSessionEnding(s: CastSession) {}

    override fun onSessionResuming(s: CastSession, id: String) {}

    override fun onSessionStarting(s: CastSession) {}
}
