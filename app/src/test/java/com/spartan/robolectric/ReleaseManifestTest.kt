package com.spartan.robolectric

import android.Manifest
import android.app.Application
import android.app.job.JobService
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.content.res.XmlResourceParser
import androidx.test.core.app.ApplicationProvider
import com.spartan.BuildConfig
import com.spartan.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser
import java.net.URI

/**
 * Release posture of the packaged manifest: requested permissions, exported components and their
 * guards, backup and cleartext settings (including the network security config), and the version
 * and SDK identity.
 *
 * Robolectric parses each unit-test variant's own merged manifest through PackageManager, so a
 * debug run asserts the debug expectations (debuggable, Compose tooling activities) instead of
 * skipping. This is a proxy: scripts/release-evidence/inspect_artifacts.py re-checks the built
 * candidate APK and AAB (docs/RELEASE_EVIDENCE.md). CI runs only the debug variant.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReleaseManifestTest {

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val dynamicReceiverPermission = "${context.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"

    private fun packageInfo(flags: Int): PackageInfo =
        context.packageManager.getPackageInfo(context.packageName, flags)

    @Test
    fun requestsOnlyTheSixDocumentedPermissions() {
        val info = packageInfo(PackageManager.GET_PERMISSIONS)
        val expected = setOf(
            Manifest.permission.POST_NOTIFICATIONS,
            // Authenticated, consented WHOOP / Google Calendar syncs over TLS only.
            Manifest.permission.INTERNET,
            // Merged from androidx.work:work-runtime (local reminders).
            Manifest.permission.WAKE_LOCK,
            Manifest.permission.ACCESS_NETWORK_STATE,
            Manifest.permission.RECEIVE_BOOT_COMPLETED,
            dynamicReceiverPermission,
        )
        assertEquals(expected, info.requestedPermissions.orEmpty().toSet())
        // PackageManager leaves out a request whose maxSdkVersion is below the emulated SDK, so a
        // permission limited to older Android versions shows only in the packaged manifest.
        val packaged = mutableSetOf<String>()
        forEachStartTag(packagedManifest()) { tag ->
            if (tag.name in PERMISSION_TAGS) packaged += tag.getAttributeValue(ANDROID, "name").orEmpty()
        }
        assertEquals(expected, packaged)
        // The app defines one permission, androidx.core's signature guard for non-exported receivers.
        assertEquals(
            mapOf(dynamicReceiverPermission to PermissionInfo.PROTECTION_SIGNATURE),
            info.permissions.orEmpty().associate { it.name to it.protection },
        )
    }

    @Test
    fun exportsOnlyTheAllowlistedComponentsWithTheirGuards() {
        val info = packageInfo(
            PackageManager.GET_ACTIVITIES or PackageManager.GET_RECEIVERS or PackageManager.GET_SERVICES or
                PackageManager.GET_PROVIDERS or PackageManager.MATCH_DISABLED_COMPONENTS,
        )
        val exported = buildMap {
            info.activities.orEmpty().filter { it.exported }.forEach { put(it.name, it.permission) }
            info.receivers.orEmpty().filter { it.exported }.forEach { put(it.name, it.permission) }
            info.services.orEmpty().filter { it.exported }.forEach { put(it.name, it.permission) }
            info.providers.orEmpty().filter { it.exported }
                .forEach { put(it.name, "provider read=${it.readPermission} write=${it.writePermission}") }
        }
        val calendarHost = runCatching { URI(BuildConfig.GOOGLE_OAUTH_REDIRECT_URI).host }.getOrNull()
        val expected = buildMap<String, String?> {
            // Launcher and spartan://today|connections links; the home-screen widget's update broadcast.
            put("com.spartan.MainActivity", null)
            put("com.spartan.ui.widget.NextActivityWidgetReceiver", null)
            put("androidx.glance.appwidget.GlanceRemoteViewsService", Manifest.permission.BIND_REMOTEVIEWS)
            put("androidx.work.impl.background.systemjob.SystemJobService", JobService.PERMISSION_BIND)
            put("androidx.work.impl.diagnostics.DiagnosticsReceiver", Manifest.permission.DUMP)
            put("androidx.profileinstaller.ProfileInstallReceiver", Manifest.permission.DUMP)
            // Health Connect client (USE_HEALTH_CONNECT off): bindable without a permission, and each
            // binder call verifies the caller is the Health Connect package. Keeping or removing it
            // from the public build is an open owner decision (docs/RELEASE_EVIDENCE.md).
            put("androidx.health.platform.client.impl.sdkservice.HealthDataSdkService", null)
            if (BuildConfig.DEBUG) {
                // debugImplementation Compose tooling and test-manifest activities.
                put("androidx.compose.ui.tooling.PreviewActivity", null)
                put("androidx.activity.ComponentActivity", null)
            }
            // OAuth callbacks exist only where that provider can actually start sign-in.
            if (BuildConfig.DEBUG && !BuildConfig.USE_MOCK_WHOOP) put("com.spartan.WhoopRedirect", null)
            if (!BuildConfig.USE_MOCK_CALENDAR && BuildConfig.GOOGLE_OAUTH_CLIENT_ID.isNotBlank() &&
                calendarHost != null && calendarHost != "whoop"
            ) {
                put("com.spartan.CalendarRedirect", null)
            }
        }
        assertEquals(expected, exported)
    }

    @Test
    fun disablesBackupAndCleartextAndMatchesTheBuildIdentity() {
        val info = packageInfo(0)
        val app = checkNotNull(info.applicationInfo)
        fun resource(id: Int) = if (id == 0) null else context.resources.getResourceEntryName(id)
        val actual = linkedMapOf<String, Any?>(
            "allowBackup" to (app.flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0),
            "usesCleartextTraffic" to (app.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC != 0),
            "debuggable" to (app.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0),
            "versionCode" to info.longVersionCode,
            "versionName" to info.versionName,
            "minSdk" to app.minSdkVersion,
            "targetSdk" to app.targetSdkVersion,
        )
        // Read from the packaged manifest: Android reads fullBackupContent only while allowBackup is
        // true (it keeps Auto Backup off on Android 11 and lower if allowBackup is ever turned on), and
        // Robolectric's parser predates dataExtractionRules, which governs Android 12+ transfers.
        forEachStartTag(packagedManifest()) { tag ->
            if (tag.name == "application") {
                actual["fullBackupContent"] = tag.getAttributeValue(ANDROID, "fullBackupContent")
                for (key in listOf("dataExtractionRules", "networkSecurityConfig")) {
                    actual[key] = resource(tag.getAttributeResourceValue(ANDROID, key, 0))
                }
            }
        }
        // With a network security config, Android ignores usesCleartextTraffic and follows the config's
        // cleartextTrafficPermitted values, so only base-config may set one, and it must be false.
        val cleartext = mutableListOf<String>()
        forEachStartTag(context.resources.getXml(R.xml.network_security_config)) { tag ->
            tag.getAttributeValue(null, "cleartextTrafficPermitted")?.let { cleartext += "${tag.name}=$it" }
        }
        actual["cleartextTrafficPermitted"] = cleartext
        val expected = linkedMapOf<String, Any?>(
            "allowBackup" to false,
            "usesCleartextTraffic" to false,
            "debuggable" to BuildConfig.DEBUG,
            // 1.1.0 (2) is already used by QA builds. The owner chooses the release values; change this
            // pin together with app/build.gradle.kts and docs/RELEASE_EVIDENCE.md.
            "versionCode" to 2L,
            "versionName" to "1.1.0",
            "minSdk" to 26,
            "targetSdk" to 36,
            "fullBackupContent" to "false",
            "dataExtractionRules" to "data_extraction_rules",
            "networkSecurityConfig" to "network_security_config",
            "cleartextTrafficPermitted" to listOf("base-config=false"),
        )
        assertEquals(expected, actual)
    }

    /** The packaged binary manifest of this unit-test variant. */
    private fun packagedManifest(): XmlResourceParser = context.assets.openXmlResourceParser("AndroidManifest.xml")

    /** Runs [onTag] on every start tag of [parser], then closes it. */
    private fun forEachStartTag(parser: XmlResourceParser, onTag: (XmlResourceParser) -> Unit) {
        try {
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG) onTag(parser)
            }
        } finally {
            parser.close()
        }
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
        val PERMISSION_TAGS = setOf("uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m")
    }
}
