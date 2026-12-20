package tv.lantern

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import okhttp3.CacheControl
import okhttp3.Request
import org.json.JSONObject

data class AppRelease(
    val tag: String,
    val version: String,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
)

fun isNewerVersion(remote: String, current: String): Boolean {
    fun parts(v: String) =
        v.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .split(".")
            .map { it.toIntOrNull() ?: 0 }
    val r = parts(remote)
    val c = parts(current)
    val len = maxOf(r.size, c.size)
    for (i in 0 until len) {
        val rv = r.getOrElse(i) { 0 }
        val cv = c.getOrElse(i) { 0 }
        if (rv != cv) return rv > cv
    }
    return false
}

fun parseLatestRelease(root: JSONObject, currentVersion: String): AppRelease? {
    val tag = root.optString("tag_name").trim()
    if (tag.isEmpty() || !isNewerVersion(tag, currentVersion)) return null
    val assets = root.optJSONArray("assets") ?: return null
    var chosenName = ""
    var chosenUrl = ""
    for (i in 0 until assets.length()) {
        val a = assets.optJSONObject(i) ?: continue
        val name = a.optString("name").trim()
        val url = a.optString("browser_download_url").trim()
        if (!name.endsWith(".apk", ignoreCase = true) || !url.startsWith("https://")) continue
        chosenName = name
        chosenUrl = url
        if (name.startsWith("LanternTV-US-", ignoreCase = true)) break
    }
    if (chosenUrl.isEmpty()) return null
    val cleanVersion = tag.removePrefix("v").removePrefix("V")
    val title = root.optString("name").trim().ifBlank { "Lantern TV $tag" }
    val notes = root.optString("body").trim()
    return AppRelease(
        tag = tag,
        version = cleanVersion,
        title = title,
        notes = notes,
        apkUrl = chosenUrl,
        apkName = chosenName,
    )
}

object AppUpdater {
    const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/Brendanbam/LanternTV/releases/latest"

    fun checkForUpdate(currentVersion: String): AppRelease? {
        val body =
            LanternHttp.fetchTextDeduped(
                url = LATEST_RELEASE_URL,
                headers = mapOf("Accept" to "application/vnd.github+json"),
                ttlMs = 0L,
                userAgent = "LanternTV/$currentVersion",
                bypassHttpCache = true,
            )
        return parseLatestRelease(JSONObject(body), currentVersion)
    }

    fun downloadApk(
        ctx: Context,
        release: AppRelease,
        onProgress: (Float) -> Unit,
    ): File {
        LanternHttp.init(ctx)
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
        val safeName = release.apkName.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
        val target = File(dir, safeName)
        val temp = File(dir, "$safeName.part")
        var currentUrl = release.apkUrl
        var redirects = 0
        while (true) {
            require(currentUrl.startsWith("https://"))
            val request =
                Request.Builder()
                    .url(currentUrl)
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .get()
                    .build()
            val response = LanternHttp.downloadClient.newCall(request).execute()
            try {
                val code = response.code
                if (code in 300..399) {
                    val location = response.header("Location").orEmpty()
                    require(location.startsWith("https://") && redirects++ < 5)
                    currentUrl = location
                    continue
                }
                require(code == 200)
                val body = requireNotNull(response.body)
                val total = body.contentLength()
                val maxBytes = 100L * 1024L * 1024L
                body.byteStream().use { input ->
                    temp.outputStream().use { out ->
                        val buf = ByteArray(32768)
                        var copied = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            copied += n
                            require(copied <= maxBytes)
                            out.write(buf, 0, n)
                            if (total > 0L) onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                onProgress(1f)
                return target
            } finally {
                response.close()
            }
        }
    }

    fun installApk(ctx: Context, apkFile: File): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            val permIntent =
                Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${ctx.packageName}"),
                    )
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(permIntent)
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apkFile)
        val installIntent =
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(installIntent)
        return true
    }
}
