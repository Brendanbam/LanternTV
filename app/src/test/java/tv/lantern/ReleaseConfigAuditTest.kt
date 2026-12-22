package tv.lantern

import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.google.android.gms.cast.framework.OptionsProvider
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReleaseConfigAuditTest {
    private fun appFile(relativePath: String): File {
        val candidates =
            listOf(
                File(relativePath),
                File("app", relativePath),
            )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath from ${File(".").absolutePath}")
    }

    @Test
    fun proguardRulesCoverAllReflectionAndRuntimeEntryPoints() {
        val rules = appFile("proguard-rules.pro").readText()
        val requiredSnippets =
            listOf(
                // Manifest & system components
                "-keep class tv.lantern.Main",
                "-keep class tv.lantern.GuideJob",
                "-keep class tv.lantern.GameReminderReceiver",
                "-keep class androidx.core.content.FileProvider",
                // Cast
                "-keep class tv.lantern.CastOptionsProvider",
                "com.google.android.gms.cast.framework.OptionsProvider",
                "-keep class com.google.android.gms.cast.**",
                // Media3 / ExoPlayer
                "-keep class androidx.media3.**",
                "-keep class tv.lantern.SlowSource",
                "-keep class tv.lantern.LanternLoadErrorHandlingPolicy",
                // Compose
                "androidx.compose.ui.node.ModifierNodeElement",
                "androidx.compose.ui.platform.AndroidComposeView",
                // OkHttp / Okio
                "okhttp3.internal.publicsuffix.PublicSuffixDatabase",
                "-dontwarn okio.**",
                // SAX / XML / JSON attributes
                "org.xml.sax.helpers.DefaultHandler",
                "-keepattributes",
                // Coroutines
                "-keepclassmembers class kotlinx.coroutines.**",
                "kotlin.coroutines.SafeContinuation",
                "kotlinx.coroutines.android.AndroidDispatcherFactory",
                "kotlinx.coroutines.android.AndroidExceptionPreHandler",
            )
        for (snippet in requiredSnippets) {
            assertTrue("Missing ProGuard rule snippet: $snippet", rules.contains(snippet))
        }
    }

    @Test
    fun releaseBuildConfigEnablesMinificationAndPreservesVersion() {
        val buildGradle = appFile("build.gradle").readText()
        assertTrue(buildGradle.contains("applicationId 'tv.lantern.us'"))
        assertTrue(buildGradle.contains("minSdk 26"))
        assertTrue(buildGradle.contains("targetSdk 35"))
        assertTrue(buildGradle.contains("compileSdk 35"))
        assertTrue(buildGradle.contains("versionCode 59"))
        assertTrue(buildGradle.contains("versionName \"2.48\""))
        assertTrue(buildGradle.contains("minifyEnabled true"))
        assertTrue(buildGradle.contains("shrinkResources true"))
        assertTrue(buildGradle.contains("'proguard-rules.pro'"))
    }

    @Test
    fun manifestAndRuntimeComponentsAreValidForRelease() {
        val ctx = RuntimeEnvironment.getApplication()
        val pm = ctx.packageManager
        val pkgInfo =
            if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(
                    ctx.packageName,
                    PackageManager.PackageInfoFlags.of(
                        (PackageManager.GET_META_DATA or
                            PackageManager.GET_PROVIDERS or
                            PackageManager.GET_RECEIVERS or
                            PackageManager.GET_SERVICES or
                            PackageManager.GET_PERMISSIONS)
                            .toLong()
                    ),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(
                    ctx.packageName,
                    PackageManager.GET_META_DATA or
                        PackageManager.GET_PROVIDERS or
                        PackageManager.GET_RECEIVERS or
                        PackageManager.GET_SERVICES or
                        PackageManager.GET_PERMISSIONS,
                )
            }

        assertEquals("tv.lantern.us", pkgInfo.packageName)
        assertEquals("2.48", pkgInfo.versionName)
        @Suppress("DEPRECATION")
        assertEquals(59, pkgInfo.versionCode)

        val appInfo = checkNotNull(pkgInfo.applicationInfo)
        val castProviderName =
            appInfo.metaData?.getString("com.google.android.gms.cast.framework.OPTIONS_PROVIDER_CLASS_NAME")
        assertEquals("tv.lantern.CastOptionsProvider", castProviderName)

        // Verify CastOptionsProvider can be reflectively instantiated (as CastContext does at runtime)
        val castProviderClass = Class.forName(castProviderName!!)
        assertTrue(OptionsProvider::class.java.isAssignableFrom(castProviderClass))
        val castProvider = castProviderClass.getDeclaredConstructor().newInstance() as OptionsProvider
        assertNotNull(castProvider.getCastOptions(ctx))

        // Verify FileProvider authority and update_paths.xml match AppUpdater
        val fileProvider =
            pkgInfo.providers?.firstOrNull { it.name == FileProvider::class.java.name }
        assertNotNull("FileProvider missing from merged manifest", fileProvider)
        assertEquals("tv.lantern.us.fileprovider", fileProvider!!.authority)
        assertFalse(fileProvider.exported)
        assertTrue(fileProvider.grantUriPermissions)
        val updatePathsXml = appFile("src/main/res/xml/update_paths.xml").readText()
        assertTrue(updatePathsXml.contains("path=\"updates/\""))

        // Verify GuideJob service configuration
        val guideService =
            pm.getServiceInfo(ComponentName(ctx, GuideJob::class.java), 0)
        assertEquals("android.permission.BIND_JOB_SERVICE", guideService.permission)
        assertFalse(guideService.exported)
        assertTrue(JobService::class.java.isAssignableFrom(GuideJob::class.java))

        // Verify GameReminderReceiver configuration
        val reminderReceiver =
            pm.getReceiverInfo(ComponentName(ctx, GameReminderReceiver::class.java), 0)
        assertFalse(reminderReceiver.exported)
        assertTrue(BroadcastReceiver::class.java.isAssignableFrom(GameReminderReceiver::class.java))

        // Verify source AndroidManifest.xml security & permission flags
        val manifestDoc =
            DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(appFile("src/main/AndroidManifest.xml"))
        val appNode = manifestDoc.getElementsByTagName("application").item(0)
        assertEquals("false", appNode.attributes.getNamedItem("android:allowBackup")?.nodeValue)

        val declaredPermissions = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(
            declaredPermissions.containsAll(
                listOf(
                    android.Manifest.permission.INTERNET,
                    android.Manifest.permission.WAKE_LOCK,
                    android.Manifest.permission.RECEIVE_BOOT_COMPLETED,
                    android.Manifest.permission.ACCESS_NETWORK_STATE,
                    android.Manifest.permission.ACCESS_WIFI_STATE,
                    android.Manifest.permission.CHANGE_WIFI_MULTICAST_STATE,
                    android.Manifest.permission.REQUEST_INSTALL_PACKAGES,
                    android.Manifest.permission.POST_NOTIFICATIONS,
                )
            )
        )
    }
}
