package com.spartan.data.profile

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.IOException

/** Real image/filesystem tests: original ownership, bounded decode, crop, orientation and erasure. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProfilePhotoStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private fun store() = ProfilePhotoStore(folder.root)
    private fun image(width: Int = 100, height: Int = 100, color: Int = Color.RED): ByteArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
        return ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)
            bitmap.recycle()
            output.toByteArray()
        }
    }
    private fun save(store: ProfilePhotoStore, bytes: ByteArray) {
        store.stage(ByteArrayInputStream(bytes), store.generation)
        store.saveCrop(ProfileCrop(), store.generation)
    }

    @Test fun cancel_keepsPriorSavedBytes_andRemovesPrivateStaging() {
        val store = store()
        save(store, image())
        val prior = store.photoFile.readBytes()
        store.stage(ByteArrayInputStream(image(color = Color.BLUE)), store.generation)
        store.cancelCrop()
        assertArrayEquals(prior, store.photoFile.readBytes())
        assertNull(store.restore().cropSource)
        assertEquals(listOf("profile.jpg"), store.photoFile.parentFile!!.list()!!.toList())
    }

    @Test fun replace_usesSamePrivatePath_removeNeverTouchesOriginal() {
        val original = folder.newFile("gallery.jpg").apply { writeBytes(image()) }
        val store = store()
        original.inputStream().use { store.stage(it, store.generation) }
        store.saveCrop(ProfileCrop(), store.generation)
        val samePath = store.photoFile.absolutePath
        val prior = store.photoFile.readBytes()
        save(store, image(color = Color.BLUE))
        assertEquals(samePath, store.photoFile.absolutePath)
        assertFalse(prior.contentEquals(store.photoFile.readBytes()))
        store.remove()
        assertFalse(store.photoFile.exists())
        assertTrue(original.exists())
        assertNotNull(BitmapFactory.decodeFile(original.absolutePath))
        assertFalse(File(folder.root, "profile").exists())
    }

    @Test fun oversizedImage_decodesWithinMemoryBound_andSavesSquareWithoutMetadata() {
        val original = folder.newFile("large.jpg").apply { writeBytes(image(4096, 3072)) }
        ExifInterface(original).apply {
            setAttribute(ExifInterface.TAG_ARTIST, "Sensitive source metadata")
            setLatLong(37.0, -122.0)
            saveAttributes()
        }
        val store = store()
        val staged = original.inputStream().use { store.stage(it, store.generation) }
        assertTrue(staged.width <= 2048 && staged.height <= 2048)
        store.saveCrop(ProfileCrop(), store.generation)
        val saved = BitmapFactory.decodeFile(store.photoFile.absolutePath)
        assertEquals(saved.width, saved.height)
        assertTrue(saved.width in 512..1024)
        val exif = ExifInterface(store.photoFile)
        assertNull(exif.getAttribute(ExifInterface.TAG_ARTIST))
        assertNull(exif.latLong)
    }

    @Test fun allExifOrientations_areNormalizedIncludingMirroredCases() {
        // Distinct corners independently describe each of EXIF's eight orientations.
        val originalBitmap = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)
        for (y in 0 until 60) for (x in 0 until 80) originalBitmap.setPixel(x, y, when {
            x < 40 && y < 30 -> Color.RED
            x >= 40 && y < 30 -> Color.GREEN
            x < 40 -> Color.BLUE
            else -> Color.YELLOW
        })
        val expectedCorners = listOf(
            listOf(Color.RED, Color.GREEN, Color.BLUE, Color.YELLOW),
            listOf(Color.GREEN, Color.RED, Color.YELLOW, Color.BLUE),
            listOf(Color.YELLOW, Color.BLUE, Color.GREEN, Color.RED),
            listOf(Color.BLUE, Color.YELLOW, Color.RED, Color.GREEN),
            listOf(Color.RED, Color.BLUE, Color.GREEN, Color.YELLOW),
            listOf(Color.BLUE, Color.RED, Color.YELLOW, Color.GREEN),
            listOf(Color.YELLOW, Color.GREEN, Color.BLUE, Color.RED),
            listOf(Color.GREEN, Color.YELLOW, Color.RED, Color.BLUE),
        )
        for (orientation in 1..8) {
            val source = folder.newFile("orientation-$orientation.jpg")
            source.outputStream().use { originalBitmap.compress(Bitmap.CompressFormat.JPEG, 100, it) }
            ExifInterface(source).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                saveAttributes()
            }
            val store = store()
            val decoded = source.inputStream().use { store.stage(it, store.generation) }
            assertEquals(if (orientation >= 5) 60 else 80, decoded.width)
            val corners = listOf(decoded.getPixel(8, 8), decoded.getPixel(decoded.width - 9, 8),
                decoded.getPixel(8, decoded.height - 9), decoded.getPixel(decoded.width - 9, decoded.height - 9))
            corners.zip(expectedCorners[orientation - 1]).forEach { (actual, expected) ->
                assertTrue("orientation $orientation: $actual vs $expected", colorDistance(actual, expected) < 25)
            }
        }
    }

    @Test fun cropPosition_changesSelectedPixels() {
        val original = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        for (y in 0 until 100) for (x in 0 until 200) original.setPixel(x, y, if (x < 100) Color.RED else Color.BLUE)
        val bytes = ByteArrayOutputStream().apply { original.compress(Bitmap.CompressFormat.JPEG, 100, this) }.toByteArray()
        val store = store()
        store.stage(ByteArrayInputStream(bytes), store.generation)
        store.saveCrop(ProfileCrop(horizontal = 1f), store.generation)
        val saved = BitmapFactory.decodeFile(store.photoFile.absolutePath)
        assertTrue(colorDistance(saved.getPixel(384, 384), Color.BLUE) < 25)
    }

    @Test fun corruptedReplacement_keepsPriorFile_andRestoresInitialsForError() {
        val store = store()
        save(store, image())
        val prior = store.photoFile.readBytes()
        assertThrows(IllegalArgumentException::class.java) {
            store.stage(ByteArrayInputStream("not an image".toByteArray()), store.generation)
        }
        assertArrayEquals(prior, store.photoFile.readBytes())
        assertNull(store.restore().cropSource)
    }

    @Test fun restoredStore_recoversPendingCropAndSavedPhoto_afterProcessDeath() {
        val store = store()
        save(store, image())
        store.stage(ByteArrayInputStream(image(color = Color.BLUE)), store.generation)
        File(store.photoFile.parentFile, "photo.tmp").writeText("interrupted write")
        val restored = store().restore()
        assertNotNull(restored.photo)
        assertNotNull(restored.cropSource)
        assertFalse(File(store.photoFile.parentFile, "photo.tmp").exists())
    }

    @Test fun interruptedCopy_leavesSavedPhotoAndNoTemporaryFile() {
        val store = store()
        save(store, image())
        val prior = store.photoFile.readBytes()
        val brokenSource = object : InputStream() {
            override fun read(): Int = throw IOException("Provider disconnected")
        }
        assertThrows(IOException::class.java) { store.stage(brokenSource, store.generation) }
        assertArrayEquals(prior, store.photoFile.readBytes())
        assertEquals(listOf("profile.jpg"), store.photoFile.parentFile!!.list()!!.toList())
    }

    @Test fun erasureDuringCopy_stopsBeforeCommittingStagedImage() {
        val store = store()
        val oldGeneration = store.generation
        val bytes = image()
        val source = object : ByteArrayInputStream(bytes) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                store.invalidate()
                return super.read(buffer, offset, length)
            }
        }
        assertThrows(java.util.concurrent.CancellationException::class.java) { store.stage(source, oldGeneration) }
        store.remove()
        assertNull(store.restore().cropSource)
        assertFalse(store.photoFile.exists())
    }

    @Test fun staleWork_afterErasureCannotRecreatePhoto() {
        val store = store()
        val oldGeneration = store.generation
        store.invalidate()
        store.remove()
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            store.stage(ByteArrayInputStream(image()), oldGeneration)
        }
        assertFalse(store.photoFile.exists())
        assertNull(store.restore().cropSource)
    }

    @Test fun cancelledOlderCleanup_cannotDeleteNewerPhotoOrPendingCrop() {
        val store = store()
        val staleGeneration = store.generation
        store.invalidate()
        save(store, image())
        store.stage(ByteArrayInputStream(image(color = Color.BLUE)), store.generation)
        assertThrows(java.util.concurrent.CancellationException::class.java) { store.cancelCrop(staleGeneration) }
        assertThrows(java.util.concurrent.CancellationException::class.java) { store.remove(staleGeneration) }
        assertTrue(store.photoFile.exists())
        assertNotNull(store.restore().cropSource)
    }

    @Test fun corruptedPendingCopy_recoversToInitialsAndKeepsPriorSavedFile() {
        val store = store()
        save(store, image())
        val prior = store.photoFile.readBytes()
        File(store.photoFile.parentFile, "source.pending").writeText("interrupted or corrupt source")
        val restored = store.restore()
        assertTrue(restored.hasError)
        assertNull(restored.photo)
        assertNull(restored.cropSource)
        assertArrayEquals(prior, store.photoFile.readBytes())
        assertFalse(File(store.photoFile.parentFile, "source.pending").exists())
    }

    @Test fun unreadableSavedFile_usesInitials_withoutRetainingDecodedGarbage() {
        val store = store()
        store.photoFile.parentFile!!.mkdirs()
        store.photoFile.writeText("corrupt")
        val restored = store.restore()
        assertNull(restored.photo)
        assertTrue(restored.hasSavedPhoto)
    }

    private fun colorDistance(a: Int, b: Int) =
        kotlin.math.abs(Color.red(a) - Color.red(b)) + kotlin.math.abs(Color.green(a) - Color.green(b)) + kotlin.math.abs(Color.blue(a) - Color.blue(b))
}
