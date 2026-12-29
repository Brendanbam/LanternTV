package tv.lantern

import android.app.job.*
import android.content.*
import android.net.Uri
import java.io.*
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.*

const val PERIOD = 6 * 60 * 60 * 1000L

fun due(now: Long, success: Long, attempt: Long) =
    (success == 0L || now < success || now - success >= PERIOD) &&
        (attempt == 0L || now < attempt || now - attempt >= 900000L)

object GuideSync {
    private var session: Account? = null
    private var generation = 0L
    private val downloadLock = Any()

    @Synchronized
    fun activate(c: Context, a: Account, remember: Boolean, restore: Boolean) {
        if (!restore) Vault.write(c, if (remember) a else null)
        generation++
        session = a
        val prefs = c.getSharedPreferences("lantern", 0)
        if (!restore || prefs.getString("guideUri", "") != XGUIDE) {
            File(c.filesDir, "guide").delete()
            prefs.edit().putString("guideUri", XGUIDE).remove("guideOK").remove("guideTry").apply()
        }
    }

    @Synchronized
    fun disconnect(c: Context) {
        Vault.write(c, null)
        generation++
        session = null
        val prefs = c.getSharedPreferences("lantern", 0)
        if (prefs.getString("guideUri", "") == XGUIDE) {
            prefs.edit().remove("guideUri").remove("guideOK").remove("guideTry").apply()
            File(c.filesDir, "guide").delete()
            c.getSystemService(JobScheduler::class.java).cancel(802)
        }
    }

    fun schedule(c: Context) {
        val scheduler = c.getSystemService(JobScheduler::class.java) ?: return
        if (scheduler.getPendingJob(802) == null)
            scheduler.schedule(
                JobInfo.Builder(802, ComponentName(c, GuideJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(PERIOD)
                    .setPersisted(true)
                    .build()
            )
    }

    fun replace(temp: File, target: File, src: InputStream, now: Long,
        beforeCommit: () -> Unit = {},
    ): Map<String, List<Program>> {
        try {
            val buf = src.buffered()
            buf.mark(2)
            val compressed = buf.read() == 31 && buf.read() == 139
            buf.reset()
            val stream = if (compressed) GZIPInputStream(buf) else buf
            stream.use { input ->
                temp.outputStream().use { out ->
                    val bytes = ByteArray(32768)
                    var size = 0
                    while (true) {
                        val n = input.read(bytes)
                        if (n < 0) break
                        size += n
                        require(size <= 64 * 1024 * 1024)
                        out.write(bytes, 0, n)
                    }
                }
            }
            val result = temp.inputStream().buffered(65536).use { guide(it, now) }
            require(result.isNotEmpty())
            synchronized(this) {
                beforeCommit()
                java.nio.file.Files.move(
                    temp.toPath(),
                    target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                )
            }
            return result
        } finally {
            temp.delete()
        }
    }

    // Serialize downloads, but never hold the account monitor during network I/O or XML parsing.
    fun refresh(c: Context, newSource: String? = null): Map<String, List<Program>>? =
        synchronized(downloadLock) { download(c, newSource) }

    private fun download(c: Context, newSource: String?): Map<String, List<Program>>? {
        val prefs = c.getSharedPreferences("lantern", 0)
        val now = System.currentTimeMillis()
        val (ref, source, token) = synchronized(this) {
            val ref = newSource ?: prefs.getString("guideUri", null) ?: return null
            val source =
                if (ref == XGUIDE) (session ?: if (Vault.saved(c)) Vault.read(c) else return null).guide
                else ref
            if (newSource == null &&
                !due(now, prefs.getLong("guideOK", 0), prefs.getLong("guideTry", 0))
            ) return null
            prefs.edit().putLong("guideTry", now).apply()
            Triple(ref, source, generation)
        }
        var connection: HttpURLConnection? = null
        try {
            val input =
                if (isWebAddress(source)) {
                    val http = URL(source).openConnection() as HttpURLConnection
                    connection = http
                    if (ref == XGUIDE) http.instanceFollowRedirects = false
                    http.connectTimeout = 10000
                    http.readTimeout = 20000
                    http.useCaches = false
                    require(http.responseCode == 200)
                    http.inputStream
                } else {
                    val uri = Uri.parse(source)
                    require(uri.scheme == "content")
                    requireNotNull(c.contentResolver.openInputStream(uri))
                }
            val data =
                input.use {
                    replace(File(c.filesDir, "guide.part"), File(c.filesDir, "guide"), it, now) {
                        check(token == generation) { "Account changed during guide refresh" }
                    }
                }
            synchronized(this) {
                if (generation != token) return null
                prefs.edit().putString("guideUri", ref).putLong("guideOK", now).apply()
            }
            return data
        } finally {
            connection?.disconnect()
        }
    }
}

class GuideJob : JobService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var task: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        task?.cancel()
        task =
            serviceScope.launch {
                val retry =
                    runCatching {
                            withContext(Dispatchers.IO) { GuideSync.refresh(applicationContext) }
                        }
                        .onFailure { if (it is CancellationException) throw it }
                        .isFailure
                if (isActive) jobFinished(params, retry)
            }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        task?.cancel()
        task = null
        return true
    }

    override fun onDestroy() {
        task?.cancel()
        task = null
        serviceScope.cancel()
        super.onDestroy()
    }
}
