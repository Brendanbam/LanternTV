package tv.lantern

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.*
import androidx.lifecycle.lifecycleScope
import javax.net.ssl.SSLException
import kotlinx.coroutines.*

const val LOGIN = "Xtream Codes"
const val XGUIDE = "xtream"

private fun problem(e: Throwable) =
    when (e) {
        is Rejected -> e.reason.explanation
        is NoUS -> "No US listings found. Check the provider’s country tags."
        is SSLException -> "Secure connection failed. Check your provider’s HTTPS address and port."
        is java.net.SocketTimeoutException -> "The server took too long. Try again."
        is ProviderHttp ->
            if (e.status == 404) "Server endpoint not found (HTTP 404). Check the address and port."
            else "Your provider returned HTTP ${e.status}."
        is java.io.IOException -> "Can’t reach the provider. Check the address, port and Wi-Fi."
        is java.security.GeneralSecurityException ->
            "Couldn’t save securely. Try without Remember login."
        else -> "Couldn’t read the response. Check that this is an Xtream Codes server."
    }

internal fun catalogProblem(error: Throwable): String =
    when (error) {
        is CatalogRequestException ->
            error.cause?.let(::catalogProblem) ?: "The catalog request failed."
        is Rejected -> "Your provider refused access to this section."
        is ProviderHttp -> "Your provider returned HTTP ${error.status}."
        is java.net.SocketTimeoutException -> "The catalog request timed out."
        is org.json.JSONException -> "Your provider returned an unreadable catalog."
        is java.net.UnknownHostException -> "Couldn’t find the provider. Check Wi-Fi and try again."
        is java.net.ConnectException -> "Couldn’t connect to the provider. Try again."
        is SSLException -> "The secure connection failed. Check the provider address."
        is java.net.SocketException, is java.io.EOFException -> "The channel connection closed early. Try again."
        is java.io.IOException -> "The download was interrupted. Try again."
        else -> "The catalog response could not be processed."
    }

fun Main.refreshCatalog(kind: String, category: VodCategory? = selectedVodCategories[kind]) {
    val api = provider ?: return
    if (kind in sectionsLoading) return
    if (connecting || refreshingCatalog != null) return
    refreshingCatalog = kind
    lifecycleScope.launch(bgExceptionHandler) {
        try {
            val load =
                boundedRead(120000) {
                    api.loadCatalog(kind, categoryFirst = true, category = category)
                }
            if (provider !== api) return@launch
            val previous = p.catalog.filter { it.show.isNotBlank() == (kind == "series") }
            if (category != null && selectedVodCategories[kind] == null)
                actorLibrary = actorLibrary + (kind to previous)
            if (category == null) actorLibrary = actorLibrary - kind
            val other = p.catalog.filterNot { it.show.isNotBlank() == (kind == "series") }
            val refreshed =
                if (kind == "series") {
                    val loadedEpisodes =
                        previous.filter { it.seriesId.isEmpty() }.groupBy { it.seriesKey }
                    load.items.flatMap { loadedEpisodes[it.seriesKey] ?: listOf(it) }
                } else load.items
            p.catalog =
                other +
                    if (load.partial)
                        (refreshed + previous).distinctBy {
                            if (kind == "series" && it.seriesId.isNotEmpty()) it.seriesKey else it.id
                        }
                    else refreshed
            selectedVodCategories =
                if (category == null) selectedVodCategories - kind
                else selectedVodCategories + (kind to category)
            if (category == null) vodCategories = vodCategories + (kind to load.categories)
            vodLoads = vodLoads + (kind to load)
            catalogErrors = catalogErrors - kind
            if (
                category == null &&
                    !load.partial &&
                    Vault.saved(applicationContext) &&
                    (load.items.isNotEmpty() || load.categories.isNotEmpty())
            ) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        CatalogCache.save(
                            applicationContext,
                            api.account,
                            kind,
                            load.items,
                            load.categories,
                        )
                    }
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            if (provider === api) {
                if (category == null && error is CatalogRequestException) {
                    vodCategories = vodCategories + (kind to error.categories)
                }
                if (p.catalog.none { it.show.isNotBlank() == (kind == "series") }) {
                    vodLoads = vodLoads + (kind to null)
                }
                val message = catalogProblem(error)
                catalogErrors = catalogErrors + (kind to message)
                p.notice = message
            }
        } finally {
            refreshingCatalog = null
        }
    }
}

private data class RestoreCache(
    val account: Account,
    val live: List<Item>,
    val vod: Pair<List<Item>, List<VodCategory>>?,
    val series: Pair<List<Item>, List<VodCategory>>?,
    val guide: Map<String, List<Program>>,
)

// Allow the 10s connect and 25s response budgets before the outer deadline.
private suspend fun Main.checkAccount(api: Xtream) {
    providerRead(38_000L, onRetry = { loginStatus = "Account check timed out. Retrying once…" }) {
        api.authenticate()
    }
}

private fun accountProblem(error: Throwable): String =
    when (error) {
        is AccountConnectTimeout -> "Couldn’t connect to the provider. Check the server address, port and Wi-Fi."
        is AccountResponseTimeout -> "Connected, but the provider didn’t finish answering the account check. Try again later."
        is java.net.SocketTimeoutException -> "Account check timed out twice. Check your provider and Wi-Fi."
        is java.net.UnknownHostException -> "Can’t find the provider. Check the server name and Wi-Fi."
        else -> problem(error)
    }

fun Main.connect(
    account: Account?,
    persist: Boolean,
    onlyTest: Boolean = false,
    restoreLogin: Boolean = false,
    includeUntaggedVod: Boolean = p.flag("includeUntaggedVod"),
) {
    if (connecting || refreshingCatalog != null) return
    if (importing || syncing || p.destination != "") {
        loginStatus = "Wait for the current update to finish, then try again."
        return
    }
    restoreAuthJob?.cancel()
    restoreAuthJob = null
    connecting = true
    loginStatus = if (onlyTest) "Testing connection…" else "Checking account…"
    if (restoreLogin && !onlyTest) {
        val job =
            lifecycleScope.launch(bgExceptionHandler) {
                var activeApi: Xtream? = null
                var hasCache = false
                try {
                    val loaded =
                        withContext(Dispatchers.IO) {
                            val savedAccount = account ?: Vault.read(applicationContext)
                            GuideSync.activate(applicationContext, savedAccount, persist, true)
                            if (persist) runCatching { GuideSync.schedule(applicationContext) }
                            val guideFile = file("guide")
                            coroutineScope {
                                val liveDef = async {
                                    runCatching { LiveCache.read(applicationContext, savedAccount) }
                                        .getOrDefault(emptyList())
                                }
                                val vodDef = async {
                                    runCatching {
                                            CatalogCache.readKind(
                                                applicationContext,
                                                savedAccount,
                                                "vod",
                                            )
                                        }
                                        .getOrNull()
                                }
                                val seriesDef = async {
                                    runCatching {
                                            CatalogCache.readKind(
                                                applicationContext,
                                                savedAccount,
                                                "series",
                                            )
                                        }
                                        .getOrNull()
                                }
                                val guideDef = async {
                                    if (guideFile.exists()) {
                                        runCatching { guideFile.inputStream().use { guide(it, clock) } }
                                            .getOrDefault(emptyMap())
                                    } else emptyMap()
                                }
                                RestoreCache(
                                    savedAccount,
                                    liveDef.await(),
                                    vodDef.await(),
                                    seriesDef.await(),
                                    guideDef.await(),
                                )
                            }
                        }

                    val api = xtreamFactory(loaded.account, includeUntaggedVod)
                    activeApi = api
                    val cachedVod = loaded.vod?.first.orEmpty()
                    val cachedSeries = loaded.series?.first.orEmpty()
                    val cachedCatalog =
                        when {
                            cachedVod.isEmpty() -> cachedSeries
                            cachedSeries.isEmpty() -> cachedVod
                            else ->
                                ArrayList<Item>(cachedVod.size + cachedSeries.size).apply {
                                    addAll(cachedVod)
                                    addAll(cachedSeries)
                                }
                        }
                    val cachedCategories = buildMap {
                        loaded.vod?.second?.takeIf { it.isNotEmpty() }?.let { put("vod", it) }
                        loaded.series?.second?.takeIf { it.isNotEmpty() }?.let { put("series", it) }
                    }
                    hasCache = loaded.live.isNotEmpty() || cachedCatalog.isNotEmpty()

                    val startPage = preferredStart()
                    val prior = if (startPage == null) p.text("show") else ""
                    val lastId = p.text("current")
                    val reopen = startPage == null && p.flag("full")

                    p.checkpoint()
                    p.release()
                    clearTitleDetails()
                    provider = api
                    actorLibrary = emptyMap()
                    sectionsLoading = if (hasCache) emptySet() else setOf("live", "vod", "series")
                    vodLoads = emptyMap()
                    vodCategories = cachedCategories
                    selectedVodCategories = emptyMap()
                    catalogErrors = emptyMap()
                    p.save("includeUntaggedVod", includeUntaggedVod)
                    channels = loaded.live
                    p.catalog = cachedCatalog
                    editing = null
                    detail = null
                    show = ""
                    season = p.text("season", "1").toIntOrNull() ?: 1
                    p.length = 0
                    p.position = 0
                    p.failed = false
                    p.finished = false
                    p.status = ""
                    p.current =
                        channels.firstOrNull { it.id == p.text("channel") }
                            ?: channels.firstOrNull()
                            ?: Demo.channels.first().copy(url = "")
                    page =
                        startPage
                            ?: p.text("page", HOME_PAGE.toString()).toIntOrNull()?.takeIf {
                                it in 0..SPORTS_PAGE
                            }
                            ?: HOME_PAGE
                    full = false
                    programs = loaded.guide
                    lastGuide = if (loaded.guide.isNotEmpty()) p.prefs.getLong("guideOK", 0) else 0L
                    initialized = true
                    p.save("page", page.toString())
                    p.save("full", false)
                    sheet = ""
                    loginStatus = ""
                    connecting = false

                    if (page == 0 && !full && p.foreground && p.player == null && channels.isNotEmpty()) {
                        liveChannel()
                    }

                    checkAccount(api)
                    if (provider !== api) return@launch
                    loginStatus = ""
                    if (!hasCache) sectionsLoading = emptySet()

                    loadSection(api, "live")
                    if (selectedVodCategories["vod"] == null && refreshingCatalog != "vod") {
                        loadSection(api, "vod", lastId, prior, reopen, prioritizeLive = true)
                    }
                    if (selectedVodCategories["series"] == null && refreshingCatalog != "series") {
                        loadSection(api, "series", lastId, prior, reopen, prioritizeLive = true)
                    }
                    lifecycleScope.launch(bgExceptionHandler) {
                        awaitLiveHeadStart(api)
                        if (provider === api) sync()
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (activeApi != null && provider !== activeApi) return@launch
                    if (activeApi != null && !hasCache) sectionsLoading = emptySet()
                    loginStatus = accountProblem(e)
                    if (initialized && sheet.isBlank()) p.notice = loginStatus
                    if (e is Rejected) p.release()
                    if (e is Rejected || !hasCache) {
                        initialized = true
                        page = 3
                        sheet = LOGIN
                    }
                } finally {
                    connecting = false
                    if (restoreAuthJob === coroutineContext[Job]) restoreAuthJob = null
                }
            }
        restoreAuthJob = job
        return
    }
    lifecycleScope.launch(bgExceptionHandler) {
        try {
            val resolved = account ?: withContext(Dispatchers.IO) { Vault.read(applicationContext) }
            val api = xtreamFactory(resolved, includeUntaggedVod)
            checkAccount(api)
            if (onlyTest) {
                loginStatus = "Connection successful. Tap Sign in to load your library."
                return@launch
            }
            val sameAccount =
                provider?.account?.let {
                    it.key == api.account.key && it.password == api.account.password
                } == true
            val resumeView = sameAccount
            val prior = p.text("show")
            val lastId = p.text("current")
            val reopen = resumeView && p.flag("full")
            withContext(Dispatchers.IO) {
                if (!sameAccount) {
                    GuideSync.activate(applicationContext, api.account, persist, false)
                } else if (persist != Vault.saved(applicationContext)) {
                    Vault.write(applicationContext, api.account.takeIf { persist })
                }
                if (persist) runCatching { GuideSync.schedule(applicationContext) }
            }
            p.checkpoint()
            p.release()
            clearTitleDetails()
            provider = api
            actorLibrary = emptyMap()
            sectionsLoading = emptySet()
            vodLoads = emptyMap()
            if (!sameAccount) vodCategories = emptyMap()
            selectedVodCategories = emptyMap()
            catalogErrors = emptyMap()
            p.save("includeUntaggedVod", includeUntaggedVod)
            if (!sameAccount) {
                channels = emptyList()
                p.catalog = emptyList()
            }
            editing = null
            detail = null
            show = ""
            season = p.text("season", "1").toIntOrNull() ?: 1
            p.length = 0
            p.position = 0
            p.failed = false
            p.finished = false
            p.status = ""
            p.current =
                channels.firstOrNull { it.id == p.text("channel") }
                    ?: channels.firstOrNull()
                    ?: Demo.channels.first().copy(url = "")
            page =
                if (resumeView)
                    p.text("page", HOME_PAGE.toString()).toIntOrNull()?.takeIf {
                        it in 0..SPORTS_PAGE
                    } ?: HOME_PAGE
                else HOME_PAGE
            full = false
            initialized = true
            p.save("page", page.toString())
            p.save("full", false)
            sheet = ""
            loginStatus = ""
            connecting = false
            loadSection(api, "live")
            loadSection(api, "vod", lastId, prior, reopen, prioritizeLive = true)
            loadSection(api, "series", lastId, prior, reopen, prioritizeLive = true)
            if (!sameAccount) {
                lastGuide = 0
                programs = emptyMap()
            }
            lifecycleScope.launch(bgExceptionHandler) {
                awaitLiveHeadStart(api)
                if (provider === api) sync()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loginStatus = accountProblem(e)
            if (initialized && sheet.isBlank()) p.notice = loginStatus
        } finally {
            connecting = false
        }
    }
}

fun Main.disconnect() {
    if (connecting || p.destination != "") return
    restoreAuthJob?.cancel()
    restoreAuthJob = null
    connecting = true
    lifecycleScope.launch(bgExceptionHandler) {
        try {
            val activeAccount = provider?.account
            withContext(Dispatchers.IO) {
                val resolved =
                    activeAccount
                        ?: runCatching {
                                if (Vault.saved(applicationContext)) Vault.read(applicationContext)
                                else null
                            }
                            .getOrNull()
                resolved?.let {
                    LiveCache.clear(applicationContext, it)
                    CatalogCache.clear(applicationContext, it)
                }
                GuideSync.disconnect(applicationContext)
            }
            sectionsLoading = emptySet()
            vodLoads = emptyMap()
            vodCategories = emptyMap()
            selectedVodCategories = emptyMap()
            catalogErrors = emptyMap()
            refreshingCatalog = null
            p.release()
            clearTitleDetails()
            provider = null
            actorLibrary = emptyMap()
            programs = emptyMap()
            lastGuide = 0
            p.current = Demo.channels.first()
            p.length = 0
            p.position = 0
            loginStatus = ""
            detail = null
            editing = null
            sheet = ""
            p.save("page", HOME_PAGE.toString())
            p.save("full", false)
            p.save("demoLive", true)
            p.save("demoVod", true)
            restore(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loginStatus = "Couldn’t remove the saved account."
        } finally {
            connecting = false
        }
    }
}

fun Main.openSeries(m: Item) {
    fun display() {
        show = m.seriesKey
        season = upNext()?.season ?: m.season
        p.save("show", show)
        p.save("season", season.toString())
    }
    if (m.seriesId.isEmpty()) {
        display()
        return
    }
    val api = provider ?: return
    if (loadingEpisodes) return
    val request = ++episodeRequest
    pendingSeries = m
    episodeJob = lifecycleScope.launch(bgExceptionHandler) {
        try {
            val items = providerRead { api.episodes(m) }
            if (request == episodeRequest && provider === api) {
                p.catalog = p.catalog.filterNot { it.seriesKey == m.seriesKey } + items
                if (page == 2 && !full) display()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (request == episodeRequest && provider === api) p.notice = problem(e)
        } finally {
            if (request == episodeRequest) {
                episodeJob = null
                pendingSeries = null
            }
        }
    }
}

@Composable
fun Main.Login() {
    var host by remember { mutableStateOf("") }
    var port by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var persist by remember { mutableStateOf(false) }
    fun submit(test: Boolean) {
        val a = runCatching { Account.parse(host, port, name, pass) }.getOrNull()
        if (a == null) {
            loginStatus =
                "Enter an HTTP or HTTPS server address, optional port (1–65535), username and password."
            return
        }
        connect(a, persist, test)
    }
    if (loginStatus.isNotBlank()) T(loginStatus, 16, true, amber)
    if (connecting) return
    if (provider != null || Vault.saved(this)) {
        B("Refresh account") { connect(provider?.account, Vault.saved(this)) }
        B("Sign out and forget login") { disconnect() }
    }
    T(
        "Use the full server address from your subscription. Include http:// if your provider uses HTTP.",
        15,
        false,
        muted,
    )
    @Composable
    fun field(label: String, v: String, kind: KeyboardType, set: (String) -> Unit) {
        CinemaTextField(
            value = v,
            onValueChange = set,
            label = label,
            keyboardOptions = KeyboardOptions(keyboardType = kind, autoCorrectEnabled = false),
            visualTransformation =
                if (kind == KeyboardType.Password) PasswordVisualTransformation()
                else VisualTransformation.None,
        )
    }
    field("Server address", host, KeyboardType.Uri) { host = it }
    field("Port · optional", port, KeyboardType.Number) { port = it }
    field("Username", name, KeyboardType.Ascii) { name = it }
    field("Password", pass, KeyboardType.Password) { pass = it }
    if (pass != pass.trim()) {
        T("Password starts or ends with whitespace. Remove it if copied by mistake.", 15, false, amber)
    }
    Setting("Remember login", checked = persist) { persist = !persist }
    if (!persist)
        T(
            "Sign in again after the app closes. Background updates need a saved login.",
            15,
            false,
            muted,
        )
    B("Test connection") { submit(true) }
    B("Sign in", true) { submit(false) }
}
