package tv.lantern

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.speech.RecognizerIntent
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.lifecycleScope
import java.io.File
import kotlinx.coroutines.*

class Main : ComponentActivity() {
    var scoreNote by mutableStateOf("Checking scores…")
    lateinit var p: Playback
    lateinit var libraryState: LibraryState
    val sportsHubEngine: SportsHubEngine by lazy { SportsHubEngine(lifecycleScope) }
    val healthSweeper: ChannelHealthSweeper by lazy { ChannelHealthSweeper(applicationContext) }
    private var cachedSportsPrefsRevision = -1
    private var cachedSportsPrefsSnapshot: Map<String, Any?> = emptyMap()
    var vodCategories by mutableStateOf<Map<String, List<VodCategory>>>(emptyMap())
    var selectedVodCategories by mutableStateOf<Map<String, VodCategory>>(emptyMap())
    var refreshingCatalog by mutableStateOf<String?>(null)
    var catalogErrors by mutableStateOf<Map<String, String>>(emptyMap())
    var vodLoads by mutableStateOf<Map<String, CatalogLoad?>>(emptyMap(), referentialEqualityPolicy())
    var provider by mutableStateOf<Xtream?>(null)
    var loginStatus by mutableStateOf("")
    var sectionsLoading by mutableStateOf(emptySet<String>())
    var connecting by mutableStateOf(false)
    var pendingSeries by mutableStateOf<Item?>(null)
    var episodeRequest = 0L
    var episodeJob: Job? = null
    fun dismissPendingSeries() {
        episodeRequest++
        episodeJob?.cancel()
        episodeJob = null
        pendingSeries = null
    }
    val loadingEpisodes get() = pendingSeries != null
    val providerInfo = mutableStateMapOf<String, VodDetails>()
    val extraInfo = mutableStateMapOf<String, VodDetails>()
    fun clearTitleDetails() {
        dismissPendingSeries()
        providerInfo.clear()
        extraInfo.clear()
        vodDetailsCache.clear()
    }
    var tv: Television? = null
    var channels by mutableStateOf(Demo.channels, referentialEqualityPolicy())
    var catalogIndex by mutableStateOf(CatalogIndex.EMPTY)
    internal var indexedChannels: List<Item> = emptyList()
        private set
    internal var indexedCatalog: List<Item> = emptyList()
        private set
    var programs by mutableStateOf<Map<String, List<Program>>>(emptyMap(), referentialEqualityPolicy())
    var page by mutableIntStateOf(0)
    internal var sportsReader: (String, String?) -> org.json.JSONObject = SportsFeed::read
    internal var xtreamFactory: (Account, Boolean) -> Xtream = { account, includeUntagged ->
        Xtream(account, includeUntagged)
    }
    internal var restoreAuthJob: Job? = null
    internal var startupCacheJob by mutableStateOf<Job?>(null)
    var statsOpen by mutableStateOf(false)
    var full by mutableStateOf(false)
    var inPipMode by mutableStateOf(false)
    var multiViewOpen by mutableStateOf(false)
    var multiViewSecondChannel by mutableStateOf<Item?>(null)
    var heroAccent by mutableStateOf(amber)
    var searchOpen by mutableStateOf(false)
    var trailerItem by mutableStateOf<Pair<Item, String>?>(null)
    internal val creditCache = object : LinkedHashMap<String, Credits>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Credits>?) = size > 24
    }
    var actorLibrary by mutableStateOf<Map<String, List<Item>>>(emptyMap())
    var searchInitialQuery by mutableStateOf("")
    var pendingReminder by mutableStateOf<Pair<String, String>?>(null)
    var detail by mutableStateOf<Item?>(null)
    var show by mutableStateOf("Harbor Patrol")
    var season by mutableIntStateOf(2)
    var sheet by mutableStateOf("")
    var editing by mutableStateOf<Item?>(null)
    var importing by mutableStateOf(false)
    var initialized by mutableStateOf(false)
    var clock by mutableLongStateOf(System.currentTimeMillis())
    val scheduleCache = mutableStateMapOf<java.time.LocalDate, List<Match>>()
    val vodDetailsCache = mutableStateMapOf<String, VodDetails>()
    var liveMatches by mutableStateOf<List<Match>>(emptyList())
    private var scorePollingStarted = false
    private val scoreRefreshSignal =
        kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    @Volatile private var forceScoreRefresh = false
    var availableUpdate by mutableStateOf<AppRelease?>(null)
    var updateDismissed by mutableStateOf(false)
    var showUpdateDialog by mutableStateOf(false)
    var checkingUpdate by mutableStateOf(false)
    var updateDownloading by mutableStateOf(false)
    var updateProgress by mutableFloatStateOf(0f)
    var updateError by mutableStateOf("")
    var downloadedApk by mutableStateOf<File?>(null)

    internal val bgExceptionHandler = CoroutineExceptionHandler { _, throwable ->
        if (throwable !is CancellationException) {
            runCatching { android.util.Log.w("LanternTV", "Background task failed", throwable) }
        }
    }

    fun currentAppVersion(): String = installedVersion

    private val installedVersion by lazy {
        runCatching {
                packageManager.getPackageInfo(packageName, 0).versionName
                    ?.takeIf { it.isNotBlank() }
                    ?: "2.52"
            }
            .getOrDefault("2.52")
    }

    fun checkUpdates(manual: Boolean = false) {
        if (checkingUpdate) return
        checkingUpdate = true
        updateError = ""
        lifecycleScope.launch(bgExceptionHandler) {
            try {
                val currentVer = currentAppVersion()
                val result = runCatching { withContext(Dispatchers.IO) { AppUpdater.checkForUpdate(currentVer) } }
                result.onSuccess { release ->
                    if (release != null) {
                        if (availableUpdate?.tag != release.tag) downloadedApk = null
                        availableUpdate = release
                        updateDismissed = false
                        if (manual) showUpdateDialog = true
                    } else if (manual) {
                        p.notice = "Lantern TV is up to date (v$currentVer)."
                    }
                }.onFailure {
                    if (manual) p.notice = "Couldn’t check for updates right now."
                }
            } finally {
                checkingUpdate = false
            }
        }
    }

    fun installAvailableUpdate() {
        val release = availableUpdate ?: return
        if (updateDownloading) return
        val existing = downloadedApk
        if (existing != null && existing.exists()) {
            if (!AppUpdater.installApk(this, existing)) {
                p.notice = "Allow Lantern TV to install updates, then tap Install again."
            }
            return
        }
        updateDownloading = true
        updateProgress = 0f
        updateError = ""
        lifecycleScope.launch(bgExceptionHandler) {
            try {
                val result =
                    runCatching {
                        withContext(Dispatchers.IO) {
                            AppUpdater.downloadApk(applicationContext, release) { progress ->
                                lifecycleScope.launch(Dispatchers.Main + bgExceptionHandler) {
                                    updateProgress = progress
                                }
                            }
                        }
                    }
                result.onSuccess { file ->
                    downloadedApk = file
                    if (!AppUpdater.installApk(this@Main, file)) {
                        p.notice = "Allow Lantern TV to install updates, then tap Install again."
                    }
                }.onFailure {
                    updateError = "Download failed. Check your connection and try again."
                }
            } finally {
                updateDownloading = false
            }
        }
    }

    internal fun syncSportsHubEngine(immediate: Boolean = false) {
        if (!::p.isInitialized) return
        val rev = p.revision
        if (rev != cachedSportsPrefsRevision) {
            cachedSportsPrefsSnapshot = HashMap(p.prefs.all)
            cachedSportsPrefsRevision = rev
        }
        if (immediate) {
            sportsHubEngine.updateImmediate(
                rawMatches = liveMatches,
                channels = channels,
                programs = programs,
                clockMs = clock,
                prefsSnapshot = cachedSportsPrefsSnapshot,
                healthSweeper = healthSweeper,
                mirrorHealth = p.mirrorHealth,
                scoreNote = scoreNote,
            )
        } else {
            sportsHubEngine.update(
                rawMatches = liveMatches,
                channels = channels,
                programs = programs,
                clockMs = clock,
                prefsSnapshot = cachedSportsPrefsSnapshot,
                healthSweeper = healthSweeper,
                mirrorHealth = p.mirrorHealth,
                scoreNote = scoreNote,
            )
        }
    }

    /**
     * Triggers an immediate full scoreboard refresh across all leagues for pull-to-refresh
     * or manual refresh CTAs without disturbing the silent 30-second background polling loop.
     */
    fun refreshScoresNow() {
        forceScoreRefresh = true
        sportsHubEngine.setRefreshing(true)
        if (!scorePollingStarted) {
            ensureScorePolling()
        } else {
            scoreRefreshSignal.trySend(Unit)
        }
    }

    fun ensureScorePolling() {
        if (scorePollingStarted) return
        scorePollingStarted = true
        lifecycleScope.launch(bgExceptionHandler) {
            val paths = leagues.keys.toList()
            val limit = kotlinx.coroutines.sync.Semaphore(3)
            scoreNote = "Checking scores…"
            syncSportsHubEngine()
            val cache = mutableMapOf<String, List<Match>>()
            var cycle = 0
            val unavailable = mutableSetOf<String>()
            while (isActive) {
                if (!p.foreground) {
                    if (forceScoreRefresh) {
                        forceScoreRefresh = false
                        sportsHubEngine.setRefreshing(false)
                    }
                    delay(1000)
                    continue
                }
                val manualRefresh = forceScoreRefresh
                forceScoreRefresh = false
                scoreRefreshSignal.tryReceive()
                val cycleStart = System.currentTimeMillis()
                try {
                    val fetchAll = manualRefresh || cycle % 6 == 0
                    coroutineScope {
                        paths
                            .filter {
                                fetchAll ||
                                    it in unavailable ||
                                    cache[it]?.any { m ->
                                        m.live || m.state == "pre" && m.start <= cycleStart + 60000
                                    } == true
                            }
                            .map { l ->
                                launch {
                                    limit.acquire()
                                    try {
                                        val results =
                                            withContext(Dispatchers.IO) {
                                                parseBoard(
                                                    sportsReader(l, null),
                                                    l,
                                                    System.currentTimeMillis(),
                                                )
                                            }
                                        unavailable.remove(l)
                                        cache[l] = results
                                        liveMatches = cache.values.flatten()
                                        syncSportsHubEngine()
                                    } catch (e: kotlinx.coroutines.CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        unavailable.add(l)
                                        cache.remove(l)
                                        liveMatches = cache.values.flatten()
                                        syncSportsHubEngine()
                                    } finally {
                                        limit.release()
                                    }
                                }
                            }
                            .joinAll()
                    }
                    scoreNote =
                        if (cache.isEmpty()) "Scores unavailable"
                        else
                            "ESPN · " +
                                localTime(System.currentTimeMillis()) +
                                if (unavailable.isNotEmpty()) " · Partial results" else ""
                } finally {
                    sportsHubEngine.setRefreshing(false)
                    syncSportsHubEngine()
                }
                cycle++
                val waitMs = (30000 - (System.currentTimeMillis() - cycleStart)).coerceAtLeast(5000)
                if (!forceScoreRefresh) {
                    withTimeoutOrNull(waitMs) { scoreRefreshSignal.receive() }
                }
            }
        }
    }
    private var voiceCallback: ((String) -> Unit)? = null
    private val voicePicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val text =
                res.data
                    ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull()
                    .orEmpty()
            if (text.isNotBlank()) voiceCallback?.invoke(text)
            voiceCallback = null
        }

    private var onNotificationGrant: (() -> Unit)? = null
    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val action = onNotificationGrant
            onNotificationGrant = null
            if (granted) action?.invoke() else p.notice = "Reminder not set. Enable notifications in Android settings."
        }

    fun requestReminderPermission(action: () -> Unit) {
        if (onNotificationGrant != null) return
        onNotificationGrant = action
        runCatching { notifPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
            .onFailure {
                onNotificationGrant = null
                p.notice = "Couldn’t request notifications. Check Android settings."
            }
    }

    fun launchVoiceSearch(onResult: (String) -> Unit) {
        voiceCallback = onResult
        val intent =
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                )
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Search channels, games, movies, or shows")
            }
        runCatching { voicePicker.launch(intent) }
            .onFailure {
                voiceCallback = null
                p.notice = "Voice search isn’t available on this device."
            }
    }

    fun enterPip() {
        runCatching {
            val params = PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
            enterPictureInPictureMode(params)
        }.onFailure { p.notice = "Picture-in-Picture is unavailable on this device." }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipMode = isInPictureInPictureMode
    }

    private fun handleReminderIntent(intent: Intent?) {
        val net = intent?.getStringExtra(EXTRA_REMIND_NETWORK).orEmpty()
        val title = intent?.getStringExtra(EXTRA_REMIND_TITLE).orEmpty()
        if (title.isBlank() && net.isBlank()) return
        pendingReminder = title to net
    }

    private fun processPendingReminder() {
        val (title, net) = pendingReminder ?: return
        if (!initialized) return
        if (connecting || "live" in sectionsLoading) return
        pendingReminder = null
        val netParts = net.split('/').map { it.trim() }.filter { it.isNotEmpty() }
        val matchCh =
            channels.firstOrNull { it.live && it.title.equals(net, true) }
                ?: channels.firstOrNull { ch ->
                    ch.live && netParts.any { part -> ch.title.contains(part, true) }
                }
        if (matchCh != null) tune(matchCh)
        else {
            go(SPORTS_PAGE)
            p.notice = "Game starting soon: $title"
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleReminderIntent(intent)
    }

    private var kind = ""
    private val picker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null && kind.isNotEmpty()) {
                runCatching {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                ingest(kind, uri)
            }
        }

    fun choose(type: String) {
        kind = type
        picker.launch(arrayOf("*/*"))
    }

    fun file(key: String) = File(filesDir, key)

    var syncing by mutableStateOf(false)
    var lastGuide by mutableLongStateOf(0L)

    fun sync(source: String? = null) {
        if (syncing || (connecting && provider == null)) return
        if (source == null && p.text("guideUri").isBlank()) return
        syncing = true
        val expectedProvider = provider
        lifecycleScope.launch(bgExceptionHandler) {
            try {
                runCatching {
                        val result =
                            withContext(Dispatchers.IO) {
                                val guideFile = file("guide")
                                GuideSync.refresh(applicationContext, source)
                                    ?: if (lastGuide != p.prefs.getLong("guideOK", 0) && guideFile.exists())
                                        guideFile.inputStream().use {
                                            guide(it, System.currentTimeMillis())
                                        }
                                    else null
                            }
                        if (result != null && provider === expectedProvider) {
                            programs = result
                            lastGuide = p.prefs.getLong("guideOK", 0)
                            clock = System.currentTimeMillis()
                            GuideSync.schedule(applicationContext)
                            if (source != null)
                                p.notice = "Guide updated. Automatic refresh every 6 hours."
                        }
                    }
                    .onFailure {
                        if (source != null || provider != null)
                            p.notice = "Couldn’t update the guide. Previous listings kept."
                    }
            } finally {
                syncing = false
            }
        }
    }

    fun ingest(key: String, uri: Uri) {
        if (key == "guide") {
            sync(uri.toString())
            return
        }
        if (importing) return
        if (p.destination.isNotEmpty()) {
            p.notice = "Return to the tablet before importing."
            return
        }
        importing = true
        lifecycleScope.launch(bgExceptionHandler) {
            try {
                runCatching {
                        val temp = file("incoming")
                        val result =
                            withContext(Dispatchers.IO) {
                                val stream =
                                    contentResolver.openInputStream(uri)
                                        ?: throw java.io.IOException("Unable to open selected file")
                                stream.use { src ->
                                    temp.outputStream().use { dst ->
                                        val buf = ByteArray(32768)
                                        var count = 0
                                        while (true) {
                                            val n = src.read(buf)
                                            if (n < 0) break
                                            count += n
                                            require(count <= 64 * 1024 * 1024)
                                            dst.write(buf, 0, n)
                                        }
                                    }
                                }
                                val parsed: Any =
                                    when (key) {
                                        "playlist" -> playlist(temp.inputStream())
                                        "catalog" -> FileCatalog(temp).titles()
                                        else -> error("Unexpected file type")
                                    }
                                java.nio.file.Files.move(
                                    temp.toPath(),
                                    file(key).toPath(),
                                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                                )
                                parsed
                            }
                        @Suppress("UNCHECKED_CAST")
                        when (key) {
                            "playlist" -> {
                                channels = result as List<Item>
                                p.save("demoLive", false)
                                p.release()
                                channels.firstOrNull()?.let { firstCh ->
                                    p.current = firstCh
                                    p.save("channel", firstCh.id)
                                    p.save("current", firstCh.id)
                                }
                                p.length = 0
                                p.position = 0
                            }
                            "catalog" -> {
                                p.catalog = result as List<Item>
                                p.save("demoVod", false)
                                show = ""
                                detail = null
                            }
                        }
                        p.notice =
                            when (key) {
                                "playlist" -> "${channels.size} US channels added."
                                "catalog" -> "${p.catalog.size} US titles added."
                                else -> "Guide updated for ${programs.size} channels."
                            }
                    }
                    .onFailure {
                        file("incoming").delete()
                        p.notice =
                            if (it is NoUS)
                                "No US entries found. Check country tags. Previous library kept."
                            else
                                "Couldn’t read that file. Check the format, times and stream addresses."
                    }
            } finally {
                importing = false
            }
        }
    }

    fun preferredStart(): Int? = when (p.text("startup")) {
        "Home" -> HOME_PAGE
        "Live TV" -> 0
        "Sports" -> SPORTS_PAGE
        "Movies" -> 1
        "TV Shows" -> 2
        else -> null
    }

    fun restore(demo: Boolean = false) {
        lifecycleScope.launch(bgExceptionHandler) {
            val skipLive = demo || p.flag("demoLive")
            val skipVod = demo || p.flag("demoVod")
            val (live, vod) =
                withContext(Dispatchers.IO) {
                    val live =
                        if (skipLive) null
                        else {
                            val playlistFile = file("playlist")
                            if (playlistFile.exists()) {
                                runCatching { playlist(playlistFile.inputStream()) }.getOrNull()
                            } else null
                        }
                    val vod =
                        if (skipVod) null
                        else {
                            val catalogFile = file("catalog")
                            if (catalogFile.exists()) {
                                runCatching { FileCatalog(catalogFile).titles() }.getOrNull()
                            } else null
                        }
                    live to vod
                }
            channels = live ?: Demo.channels
            p.catalog = vod ?: Demo.titles()
            if (vod == null && !p.flag("seed")) {
                p.catalog.firstOrNull()?.let { p.save("p" + it.id, 18000L) }
                p.catalog
                    .filter { it.season == 1 || (it.season == 2 && it.episode < 3) }
                    .forEach { p.save("done" + it.id, true) }
                p.save("seed", true)
            }
            val currentId = p.text("current")
            val m =
                channels.firstOrNull { it.id == currentId }
                    ?: p.catalog.firstOrNull { it.id == currentId }
                    ?: channels.firstOrNull()
                    ?: Demo.channels.first()
            val preferred = if (demo) null else preferredStart()
            page =
                if (demo) HOME_PAGE
                else
                    preferred
                        ?: p.text("page", HOME_PAGE.toString()).toIntOrNull()?.takeIf {
                            it in 0..SPORTS_PAGE
                        }
                        ?: HOME_PAGE
            show =
                if (preferred != null) ""
                else if (vod == null) p.text("show", "Harbor Patrol")
                else p.text("show").takeIf { s -> vod.any { it.show == s } } ?: ""
            season = p.text("season", "2").toIntOrNull() ?: 2
            full = !demo && preferred == null && !m.live && p.flag("full")
            initialized = true
            if (page == 0 && !full) liveChannel() else if (full) p.start(m) else p.current = m
            if (p.text("guideUri").isNotBlank()) {
                val cachedGuide =
                    withContext(Dispatchers.IO) {
                        GuideSync.schedule(applicationContext)
                        val guideFile = file("guide")
                        if (guideFile.exists()) {
                            runCatching { guideFile.inputStream().use { guide(it, clock) } }
                                .getOrDefault(emptyMap())
                        } else emptyMap()
                    }
                programs = cachedGuide
                lastGuide = p.prefs.getLong("guideOK", 0)
                sync()
            }
        }
    }

    fun liveChannel() {
        if (channels.isEmpty()) return
        val targetId = p.text("channel")
        val m =
            (if (indexedChannels === channels) catalogIndex.channelById(targetId)
            else channels.find { it.id == targetId }) ?: channels.first()
        if (p.destination.isNotEmpty()) return
        if (p.current != m || p.player == null) p.start(m)
        else if (!p.pauseRequested) p.player?.play()
    }

    fun go(n: Int) {
        if (n == 0 && p.destination.isNotEmpty() && !p.current.live) {
            p.notice = "Use Back to tablet before changing programs."
            return
        }
        full = false
        statsOpen = false
        dismissPendingSeries()
        page = n
        detail = null
        sheet = ""
        if (n == 0) liveChannel()
        else if (p.destination.isEmpty()) {
            p.checkpoint()
            p.release()
            p.counter = 0
        }
        p.save("page", n.toString())
        p.save("full", false)
    }

    fun closePlayer() {
        val openedMovie = detail
        go(page)
        detail = openedMovie
    }

    fun watch(m: Item, from: Long = p.progress(m), cast: Boolean = false) {
        if (p.destination.isNotEmpty()) {
            p.notice = "Use Back to tablet before changing programs."
            return
        }
        if (m.url.isBlank()) {
            p.notice = "Stream unavailable for this title."
            return
        }
        p.start(m, from)
        full = true
        p.save("full", true)
        if (cast) sheet = "Watch on TV"
    }

    fun openTv() {
        if (p.current.url.isBlank() && detail == null && show.isBlank()) {
            p.notice = "Choose a program first."
            return
        }
        if (p.destination.isNotEmpty()) {
            if (!p.current.live) full = true else page = 0
            tv?.back()
            return
        }
        val openDetail = detail
        if (openDetail != null && !full) {
            watch(openDetail, cast = true)
            return
        }
        if (page == 2 && !full && show != "") {
            upNext()?.let {
                watch(it, cast = true)
                return
            }
        }
        if (page == 1 && !full) {
            val movie =
                p.catalog.firstOrNull { it.id == p.text("movie") && it.show == "" }
                    ?: p.catalog.firstOrNull { it.show == "" }
            if (movie != null) {
                watch(movie, cast = true)
                return
            }
        }
        if (p.player == null && !p.failed) {
            if (p.current.live) go(0) else watch(p.current)
        }
        sheet = "Watch on TV"
    }

    fun upNext(): Item? {
        val all =
            if (show.isBlank()) emptyList()
            else if (indexedCatalog === p.catalog) catalogIndex.episodesFor(show)
            else
                p.catalog
                    .filter { it.seriesKey == show }
                    .sortedWith(compareBy({ it.season }, { it.episode }))
        val last = all.find { it.id == p.text("episode" + show, p.text("episode" + it.show)) }
        return if (last != null && !p.flag("done" + last.id)) last
        else
            last?.let { item ->
                if (item.show.isEmpty()) null
                else all.zipWithNext().find { it.first.id == item.id }?.second
            }
                ?: all.firstOrNull { !p.flag("done" + it.id) }
                ?: all.firstOrNull()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        LanternHttp.init(applicationContext)
        ArtworkCache.init(applicationContext)
        ArtworkCache.networkBytesFetcher = LanternHttp::fetchPosterBytes
        kind = state?.getString("kind").orEmpty()
        p = Playback(this, lifecycleScope)
        p.channelsProvider = { channels }
        p.healthSweeper = healthSweeper
        libraryState = LibraryState(p)
        p.onStarted = { m -> libraryState.started(m, provider?.account) }
        // Instantiate engine early; LaunchedEffect and ensureScorePolling feed snapshots once initialized.
        sportsHubEngine
        androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF)
        setContent {
            val snapshotChannels = channels
            val snapshotCatalog = p.catalog
            val snapshotLiveMatches = liveMatches
            val snapshotPrograms = programs
            val snapshotClockMinute = clock / 60_000L
            val snapshotRevision = p.revision
            val snapshotScoreNote = scoreNote
            LaunchedEffect(LibraryKey(snapshotChannels), LibraryKey(snapshotCatalog)) {
                // Coalesce consecutive cache and provider updates before indexing.
                delay(120)
                val built = CatalogIndex.buildAsync(snapshotChannels, snapshotCatalog)
                indexedChannels = snapshotChannels
                indexedCatalog = snapshotCatalog
                catalogIndex = built

                // Only actual playback should consume provider stream slots and update health.
            }
            LaunchedEffect(
                snapshotLiveMatches,
                LibraryKey(snapshotChannels),
                LibraryKey(snapshotPrograms),
                snapshotClockMinute,
                snapshotRevision,
                snapshotScoreNote,
            ) {
                syncSportsHubEngine()
            }
            Lantern()
        }
        if (Vault.saved(this)) connect(null, true, restoreLogin = true)
        else {
            if (p.text("guideUri") == XGUIDE) {
                p.prefs.edit().remove("guideUri").remove("guideOK").remove("guideTry").apply()
                lifecycleScope.launch(Dispatchers.IO + bgExceptionHandler) { runCatching { file("guide").delete() } }
            }
            restore()
        }
        lifecycleScope.launch(bgExceptionHandler) {
            delay(4000)
            if (!android.os.Build.FINGERPRINT.contains("robolectric", ignoreCase = true)) {
                checkUpdates(manual = false)
            }
        }
        lifecycleScope.launch(bgExceptionHandler) {
            while (isActive) {
                delay(60000)
                if (initialized && p.foreground) sync()
            }
        }
        lifecycleScope.launch(bgExceptionHandler) {
            while (isActive) {
                if (p.foreground) {
                    if (initialized) {
                        processPendingReminder()
                        p.tick()
                        if (p.failed && p.status.startsWith("Check")) {
                            if (p.current.live) page = 0 else full = true
                        }
                    }
                    val tickInterval = if (full && p.flag("ticker")) 15_000L else 60_000L
                    if (System.currentTimeMillis() - clock >= tickInterval) clock = System.currentTimeMillis()
                }
                delay(250)
            }
        }
        handleReminderIntent(intent)
    }

    override fun onSaveInstanceState(out: Bundle) {
        out.putString("kind", kind)
        super.onSaveInstanceState(out)
    }

    override fun onStop() {
        if (::p.isInitialized) {
            p.foreground = false
            p.checkpoint()
            if (p.destination.isEmpty()) p.release()
            else p.loudnessController.release()
        }
        super.onStop()
    }

    override fun onStart() {
        super.onStart()
        p.foreground = true
        if (initialized) sync()
        if (
            initialized &&
                (full || (page == 0 && channels.isNotEmpty())) &&
                p.destination.isEmpty() &&
                p.player == null &&
                !p.failed &&
                !p.finished
        )
            p.prepare()
    }

    override fun onDestroy() {
        tv?.close()
        if (::p.isInitialized) p.release()
        super.onDestroy()
    }
}

// Immutable library snapshots are replaced wholesale. Never traverse their contents
// to decide whether an effect needs restarting on the UI thread.
internal class LibraryKey(private val snapshot: Any) {
    override fun equals(other: Any?) = other is LibraryKey && snapshot === other.snapshot
    override fun hashCode() = System.identityHashCode(snapshot)
}
