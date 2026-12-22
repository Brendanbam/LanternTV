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
import android.webkit.WebChromeClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class TrailerSource(val videoId: String? = null, val media: String? = null)
private val youtubeId = Regex("[a-zA-Z0-9_-]{11}")
internal fun trailerSource(raw: String): TrailerSource? {
    val address = raw.trim()
    if (youtubeId.matches(address)) return TrailerSource(videoId = address)
    if (!isWebAddress(address)) return null
    val uri = runCatching { URI(address) }.getOrNull() ?: return null
    val host = uri.host?.lowercase()?.removePrefix("www.")?.removePrefix("m.") ?: return null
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


internal fun matchingPreview(q: ArtworkQuery, json: JSONObject): String? {
    if (q.series) return null
    fun normalize(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    val rows = json.optJSONArray("results") ?: return null
    for (i in 0 until rows.length()) {
        val row = rows.optJSONObject(i) ?: continue
        if (normalize(row.optString("trackName")) != normalize(q.title)) continue
        val year = row.optString("releaseDate").take(4).toIntOrNull()
        if (q.year != null && year != q.year) continue
        val url = row.optString("previewUrl")
        if (url.startsWith("https://") && trailerSource(url)?.media != null) return url
    }
    return null
}

internal fun trailerPage(id: String, origin: String): String {
    require(youtubeId.matches(id))
    require(origin.matches(Regex("https://[a-zA-Z0-9_.]+")))
    return """
        <!doctype html><html><head>
        <meta name="viewport" content="width=device-width,initial-scale=1">
        <meta name="referrer" content="strict-origin-when-cross-origin">
        <style>html,body,#player{width:100%;height:100%;margin:0;border:0;background:black}</style>
        </head><body><div id="player"></div><script>
        function onYouTubeIframeAPIReady(){
          new YT.Player('player',{width:'100%',height:'100%',videoId:'$id',
            playerVars:{origin:'$origin',playsinline:1,controls:1,fs:0,autoplay:1},
            events:{
              onReady:function(e){e.target.playVideo()},
              onAutoplayBlocked:function(){document.title='trailer:tap'},
              onStateChange:function(e){
                if(e.data===1 || e.data===0 || e.data===2) document.title='trailer:visible';
                if(e.data===3) document.title='trailer:buffering';
              },
              onError:function(e){document.title='trailer:error:'+e.data}
            }
          });
        }
        </script><script src="https://www.youtube.com/iframe_api"
        onerror="document.title='trailer:error:network'"></script></body></html>
    """.trimIndent()
}

@Composable
internal fun TrailerDialog(item: Item, address: String, close: () -> Unit) {
    val title = item.displayShow.ifBlank { item.displayTitle }
    val original = remember(address) { trailerSource(address) }
    var attempt by remember { mutableIntStateOf(0) }
    var alternate by remember { mutableStateOf(false) }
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
                if (original?.media != null || item.artworkQuery()?.series == false) B("Fix picture") { alternate = !alternate; attempt++ }
                B("Close", true) { close() }
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                key(attempt) {
                    var source by remember { mutableStateOf(original) }
                    var reason by remember { mutableStateOf<String?>(if (alternate && original?.videoId != null && !item.local && !item.live && item.artworkQuery()?.series == false) "No matching alternative preview. Tap Fix picture to return." else null) }
                    var searching by remember { mutableStateOf(false) }
                    val active = source
                    if (active == null || reason != null) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = gap) {
                            T(if (searching) "Looking for another preview…" else reason ?: "Unsupported trailer link.")
                            B("Retry") { alternate = false; attempt++ }
                        }
                    } else key(active) {
                        TrailerPlayer(active, alternate) { reason = it }
                    }
                    LaunchedEffect(reason) {
                        if (reason == null || source?.videoId == null || item.local || item.live) return@LaunchedEffect
                        val q = item.artworkQuery()?.takeUnless { it.series } ?: return@LaunchedEffect
                        searching = true
                        val preview = withContext(Dispatchers.IO) {
                            runCatching {
                                val term = java.net.URLEncoder.encode(q.title, "UTF-8")
                                val url = "https://itunes.apple.com/search?media=movie&entity=movie&limit=10&term=$term"
                                matchingPreview(q, JSONObject(MetadataEnricher.fetchString(url)))
                            }.getOrNull()
                        }
                        searching = false
                        if (preview != null) {
                            source = TrailerSource(media = preview)
                            reason = null
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TrailerPlayer(source: TrailerSource, alternate: Boolean, fail: (String) -> Unit) {
    var loading by remember { mutableStateOf(true) }
    var tap by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(loading) {
        if (loading) {
            delay(15000)
            fail("Trailer timed out. Check your connection and retry.")
        }
    }
    if (source.videoId != null) {
        val web = remember { runCatching { WebView(context) }.getOrNull() }
        if (web == null) {
            LaunchedEffect(Unit) { fail("Android System WebView is unavailable.") }
        } else AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                web.apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            request.isForMainFrame || request.url.scheme != "https"
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onReceivedTitle(view: WebView, title: String?) {
                            when {
                                title == "trailer:visible" -> { loading = false; tap = false }
                                title == "trailer:tap" -> { loading = false; tap = true }
                                title == "trailer:buffering" -> { loading = true; tap = false }
                                title?.startsWith("trailer:error:") == true ->
                                    fail("YouTube trailer unavailable (" + title.substringAfterLast(':').take(10) + ").")
                            }
                        }
                    }
                    val origin = "https://${ctx.packageName}"
                    loadDataWithBaseURL("$origin/", trailerPage(source.videoId, origin), "text/html", "UTF-8", null)
                }
            },
            onRelease = { it.webChromeClient = null; it.stopLoading(); it.onPause(); it.destroy() },
            update = {},
        )
    } else {
        val player = remember { ExoPlayer.Builder(context).build() }
        DisposableEffect(player) {
            player.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) { fail("Preview unavailable (" + error.errorCodeName + ").") }
                override fun onRenderedFirstFrame() { loading = false }
            })
            player.setMediaItem(MediaItem.fromUri(requireNotNull(source.media)))
            player.prepare()
            player.playWhenReady = true
            onDispose { player.release() }
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val view = if (alternate) PlayerView(ctx) else android.view.LayoutInflater.from(ctx).inflate(R.layout.trailer_player, null) as PlayerView
                view.player = player
                view
            },
            onRelease = { it.player = null },
            update = {},
        )
    }
    if (loading) T("Loading trailer…", 17, true, cream)
    else if (tap) T("Tap the video to play", 16, true, cream, Modifier.padding(bottom = 90.dp))
}
