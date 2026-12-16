package com.spartan.robolectric

import android.app.Application
import android.content.Context
import android.content.res.XmlResourceParser
import android.graphics.Bitmap
import android.graphics.Color
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import com.spartan.R
import com.spartan.data.local.PREFERENCES_DATASTORE_NAME
import com.spartan.data.profile.ProfileCrop
import com.spartan.data.profile.ProfilePhotoStore
import com.spartan.di.AppModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Health data never leaves the device through Android cloud backup or device-to-device transfer.
 * allowBackup="false" stops cloud backup, but on Android 12+ device transfer still follows
 * data_extraction_rules.xml. Both of its sections must exclude every local store: the Room
 * databases (health records), every shared-preferences file (the encrypted OAuth token store), the
 * preferences DataStore and the private profile photo. WorkManager keeps its database (reminder
 * text) in noBackupFilesDir on Android 6+, and exports are written only below cacheDir; Android never
 * backs up or transfers either folder.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BackupRulesTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    private data class Rule(val domain: String, val path: String)

    private class Section(val attributes: Map<String, String>, val excludes: List<Rule>, val includes: List<Rule>) {
        /** True when an exclude names the whole domain, the file itself or one of its folders. */
        fun excludes(domain: String, relative: String) = excludes.any { rule ->
            val path = rule.path.trim().trimEnd('/')
            rule.domain == domain && (path == "." || path.isEmpty() || relative == path ||
                relative.startsWith("$path/") || (domain == "sharedpref" && relative == "$path.xml"))
        }

        fun excludesWholeDomain(domain: String) = excludes.any { it.domain == domain && it.path.trim() in WHOLE_DOMAIN }
    }

    @Test
    fun bothTransferPathsExcludeEveryHealthStore() {
        val sections = sections()
        assertEquals(setOf("cloud-backup", "device-transfer"), sections.keys)
        assertEquals("true", sections.getValue("cloud-backup").attributes["disableIfNoEncryptionCapabilities"])
        val dataStore = checkNotNull(backupLocation(app.preferencesDataStoreFile(PREFERENCES_DATASTORE_NAME)))
        val photo = checkNotNull(backupLocation(ProfilePhotoStore(app.filesDir).photoFile))
        val gaps = sections.flatMap { (name, section) ->
            listOfNotNull(
                "$name: include rules".takeIf { section.includes.isNotEmpty() },
                "$name: every Room database".takeUnless { section.excludesWholeDomain("database") },
                // Includes the encrypted token store, whatever its file name.
                "$name: every preferences file".takeUnless { section.excludesWholeDomain("sharedpref") },
                "$name: DataStore $dataStore".takeUnless { section.excludes(dataStore.first, dataStore.second) },
                "$name: profile photo $photo".takeUnless { section.excludes(photo.first, photo.second) },
            )
        }
        assertEquals(emptyList<String>(), gaps)
        // FileProvider shares only cacheDir/exports, which is outside both transfer paths.
        assertEquals(listOf("cache-path" to "exports/"), fileProviderRoots())
    }

    @Test
    fun everyFileTheLocalStoresWriteIsExcluded() {
        val database = AppModule.provideDatabase(app)
        try {
            val written = mutableListOf(File(checkNotNull(database.openHelper.writableDatabase.path)))
            val photos = ProfilePhotoStore(app.filesDir)
            photos.stage(ByteArrayInputStream(syntheticJpeg(Color.RED)), photos.generation)
            photos.saveCrop(ProfileCrop(), photos.generation)
            written += photos.photoFile
            // A second pick waits for Save as a private copy of the untouched original.
            photos.stage(ByteArrayInputStream(syntheticJpeg(Color.BLUE)), photos.generation)
            written += writeSyntheticPreference()
            // EncryptedTokenStore's file name; the real store needs the Android Keystore, absent here.
            val tokens = app.getSharedPreferences("spartan_secure_tokens", Context.MODE_PRIVATE)
            check(tokens.edit().putString("synthetic", "x").commit())
            written += File(app.dataDir, "shared_prefs/spartan_secure_tokens.xml")
            val files = app.dataDir.walkTopDown().filter { it.isFile }.map { it.canonicalFile }.toList()
            assertTrue("$written in $files", files.containsAll(written.map { it.canonicalFile }))
            val photoFolder = checkNotNull(photos.photoFile.canonicalFile.parentFile)
            assertTrue("staged original in $files", files.count { it.parentFile == photoFolder } >= 2)
            val sections = sections()
            val transferred = files.mapNotNull { file ->
                val (domain, relative) = backupLocation(file) ?: return@mapNotNull null
                sections.filterValues { !it.excludes(domain, relative) }.keys.takeIf { it.isNotEmpty() }
                    ?.let { "$domain:$relative in $it" }
            }
            assertEquals(emptyList<String>(), transferred)
        } finally {
            database.close()
        }
    }

    /** The backup domain and relative path Android uses for [file], or null when never copied. */
    private fun backupLocation(file: File): Pair<String, String>? {
        val path = file.canonicalFile.toPath()
        fun File.root() = canonicalFile.toPath()
        // Android always leaves these folders out of both cloud backup and device transfer.
        if (listOf(app.cacheDir, app.codeCacheDir, app.noBackupFilesDir).any { path.startsWith(it.root()) }) return null
        val domains = listOf(
            "file" to app.filesDir,
            "database" to checkNotNull(app.getDatabasePath("any.db").parentFile),
            "sharedpref" to File(app.dataDir, "shared_prefs"),
            "root" to app.dataDir,
        )
        val (domain, root) = domains.first { path.startsWith(it.second.root()) }
        return domain to root.root().relativize(path).toString().replace(File.separatorChar, '/')
    }

    private fun sections(): Map<String, Section> {
        val result = linkedMapOf<String, Section>()
        var name = ""
        var attributes = emptyMap<String, String>()
        val excludes = mutableListOf<Rule>()
        val includes = mutableListOf<Rule>()
        read(R.xml.data_extraction_rules) { parser ->
            when {
                parser.eventType == XmlPullParser.START_TAG && parser.depth == 2 -> {
                    name = parser.name
                    attributes = (0 until parser.attributeCount)
                        .associate { parser.getAttributeName(it) to parser.getAttributeValue(it) }
                    excludes.clear()
                    includes.clear()
                }
                parser.eventType == XmlPullParser.START_TAG && parser.depth == 3 -> {
                    val rule = Rule(
                        parser.getAttributeValue(null, "domain").orEmpty(),
                        parser.getAttributeValue(null, "path").orEmpty(),
                    )
                    if (parser.name == "exclude") excludes += rule else includes += rule
                }
                parser.eventType == XmlPullParser.END_TAG && parser.depth == 2 ->
                    result[name] = Section(attributes, excludes.toList(), includes.toList())
            }
        }
        return result
    }

    private fun fileProviderRoots(): List<Pair<String, String>> {
        val roots = mutableListOf<Pair<String, String>>()
        read(R.xml.file_paths) { parser ->
            if (parser.eventType == XmlPullParser.START_TAG && parser.depth == 2) {
                roots += parser.name to parser.getAttributeValue(null, "path").orEmpty()
            }
        }
        return roots
    }

    private fun read(xml: Int, onEvent: (XmlResourceParser) -> Unit) {
        val parser = app.resources.getXml(xml)
        try {
            while (parser.next() != XmlPullParser.END_DOCUMENT) onEvent(parser)
        } finally {
            parser.close()
        }
    }

    /**
     * Writes one synthetic preference to PreferencesStore's DataStore file through the same library and
     * returns the file. PreferencesStore's own instance is cached across tests, bound to the folder of
     * whichever test used it first, so this test opens its own store on that file name.
     */
    private fun writeSyntheticPreference(): File {
        val file = app.preferencesDataStoreFile(PREFERENCES_DATASTORE_NAME)
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { file }
            runBlocking { store.edit { it[stringPreferencesKey("synthetic")] = "x" } }
        } finally {
            scope.cancel()
        }
        return file
    }

    private fun syntheticJpeg(color: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        return ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output)
            bitmap.recycle()
            output.toByteArray()
        }
    }

    private companion object {
        val WHOLE_DOMAIN = setOf(".", "./", "")
    }
}
