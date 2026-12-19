@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.lantern

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.net.URI

internal data class TrailerSource(val videoId: String? = null, val media: String? = null)
private val youtubeId = Regex("[a-zA-Z0-9_-]{11}")
internal fun trailerSource(raw: String): TrailerSource? {
    val address = raw.trim()
    if (youtubeId.matches(address)) return TrailerSource(videoId = address)
    if (!isWebAddress(address)) return null
    val uri = URI(address)
    val host = uri.host.lowercase().removePrefix("www.").removePrefix("m.")
    val path = uri.path.trim('/')
    val id = when (host) {
        "youtu.be" -> path.substringBefore('/')
        "youtube.com", "youtube-nocookie.com" -> when (path.substringBefore('/')) {
            "watch" -> uri.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("v=") }?.drop(2)
            "embed", "shorts", "live" -> path.substringAfter('/').substringBefore('/')
            else -> null
        }
        else -> return if (path.substringAfterLast('.').lowercase() in
            setOf("mp4", "m4v", "mov", "m3u8", "mpd", "webm")) TrailerSource(media = address) else null
    }
    return id?.takeIf(youtubeId::matches)?.let { TrailerSource(videoId = it) }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun TrailerDialog(title: String, address: String, close: () -> Unit) {
    val source = remember(address) { trailerSource(address) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) close()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding().padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T(title, 18, true, cream, Modifier.weight(1f), lines = 1)
                B("Close", true) { close() }
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                key(attempt) {
                    if (failed || source == null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = gap) {
                            T("This trailer is unavailable right now.")
                            B("Retry") { failed = false; attempt++ }
                        }
                    } else if (source.videoId != null) {
                        val context = LocalContext.current
                        val web = remember {
                            runCatching { WebView(context) }.getOrNull()
                        }
                        if (web == null) T("Android System WebView is unavailable.")
                        else AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                web.apply {
                                    setBackgroundColor(android.graphics.Color.BLACK)
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.javaScriptCanOpenWindowsAutomatically = false
                                    webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                            if (request.isForMainFrame) return true
                                            return request.url.scheme != "https" ||
                                                request.url.host !in setOf("www.youtube.com", "www.youtube-nocookie.com")
                                        }
                                    }
                                    val origin = "https://${ctx.packageName}"
                                    val html = """<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><style>html,body,iframe{width:100%;height:100%;background:black;margin:0;border:0;display:block}</style><iframe src="https://www.youtube.com/embed/${source.videoId}?playsinline=1&amp;fs=0&amp;origin=$origin" referrerpolicy="strict-origin-when-cross-origin" allow="encrypted-media; picture-in-picture"></iframe>"""
                                    loadDataWithBaseURL("$origin/", html, "text/html", "UTF-8", null)
                                }
                            },
                            onRelease = { it.stopLoading(); it.onPause(); it.destroy() },
                            update = {},
                        )
                    } else {
                        val ctx = LocalContext.current
                        val player = remember { ExoPlayer.Builder(ctx).build() }
                        DisposableEffect(player) {
                            player.addListener(object : Player.Listener {
                                override fun onPlayerError(error: PlaybackException) { failed = true }
                            })
                            player.setMediaItem(MediaItem.fromUri(requireNotNull(source.media)))
                            player.prepare()
                            player.playWhenReady = true
                            onDispose { player.release() }
                        }
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { PlayerView(it).also { view -> view.player = player } },
                            onRelease = { it.player = null },
                            update = {},
                        )
                    }
                }
            }
        }
    }
}
