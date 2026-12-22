package com.spartan.data.profile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Rect
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/** Normalized crop controls; they describe the oriented, downsampled private copy only. */
data class ProfileCrop(val zoom: Float = 1f, val horizontal: Float = .5f, val vertical: Float = .5f) {
    fun bounds(width: Int, height: Int): Rect {
        val side = (minOf(width, height) / zoom.coerceIn(1f, 3f)).roundToInt().coerceAtLeast(1)
        val left = ((width - side) * horizontal.coerceIn(0f, 1f)).roundToInt()
        val top = ((height - side) * vertical.coerceIn(0f, 1f)).roundToInt()
        return Rect(left, top, left + side, top + side)
    }
}

data class ProfilePhotoUiState(
    val photo: Bitmap? = null,
    val cropSource: Bitmap? = null,
    val hasSavedPhoto: Boolean = false,
    val isWorking: Boolean = false,
    val hasError: Boolean = false,
)

/**
 * The picker grants access to an input stream; this store never receives or persists its URI.
 * Originals stay untouched. A pending copy survives recreation, and only Save replaces profile.jpg.
 * All filesystem work runs on IO in the ViewModel. A generation check prevents late writes after
 * cancel/remove/erase; invalidate is deliberately nonblocking even while a copy is in progress.
 */
class ProfilePhotoStore(filesDir: File) {
    private val directory = File(filesDir, "profile")
    val photoFile = File(directory, "profile.jpg")
    private val pending = File(directory, "source.pending")
    private val copyTemp = File(directory, "source.tmp")
    private val saveTemp = File(directory, "photo.tmp")
    private val version = AtomicLong()
    val generation: Long get() = version.get()
    fun invalidate(): Long = version.incrementAndGet()

    @Synchronized
    fun restore(): ProfilePhotoUiState {
        copyTemp.delete()
        saveTemp.delete()
        val saved = if (photoFile.isFile) runCatching { decode(photoFile) }.getOrNull() else null
        val hadPending = pending.isFile
        val crop = if (hadPending) runCatching { decode(pending) }.getOrElse { pending.delete(); null } else null
        val error = (photoFile.isFile && saved == null) || (hadPending && crop == null)
        return ProfilePhotoUiState(photo = if (error) null else saved, cropSource = crop, hasSavedPhoto = photoFile.isFile,
            hasError = error)
    }

    @Synchronized
    fun stage(input: InputStream, expectedGeneration: Long): Bitmap {
        requireCurrent(expectedGeneration)
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create private photo folder" }
        try {
            FileOutputStream(copyTemp).use { output ->
                val buffer = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    requireCurrent(expectedGeneration)
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_SOURCE_BYTES) { "Photo exceeds private import limit" }
                    output.write(buffer, 0, count)
                }
                output.fd.sync()
            }
            val bitmap = decode(copyTemp)
            requireCurrent(expectedGeneration)
            check(copyTemp.renameTo(pending)) { "Cannot stage private photo" }
            return bitmap
        } finally {
            copyTemp.delete()
        }
    }

    @Synchronized
    fun saveCrop(crop: ProfileCrop, expectedGeneration: Long): Bitmap {
        requireCurrent(expectedGeneration)
        val original = decode(pending)
        val bounds = crop.bounds(original.width, original.height)
        val square = Bitmap.createBitmap(original, bounds.left, bounds.top, bounds.width(), bounds.height())
        val result = Bitmap.createScaledBitmap(square, OUTPUT_EDGE, OUTPUT_EDGE, true)
        try {
            FileOutputStream(saveTemp).use { output ->
                // Re-encoding pixels intentionally strips EXIF, including location and device tags.
                check(result.compress(Bitmap.CompressFormat.JPEG, 92, output)) { "Cannot encode photo" }
                output.fd.sync()
            }
            requireCurrent(expectedGeneration)
            // Same-directory rename replaces the old JPEG atomically; never delete it first.
            check(saveTemp.renameTo(photoFile)) { "Cannot save private photo" }
            pending.delete()
            return result
        } finally {
            saveTemp.delete()
            if (original !== square && original !== result) original.recycle()
            if (square !== result) square.recycle()
        }
    }

    @Synchronized
    fun cancelCrop(expectedGeneration: Long = generation) {
        requireCurrent(expectedGeneration)
        pending.delete()
        copyTemp.delete()
        saveTemp.delete()
    }

    @Synchronized
    fun remove(expectedGeneration: Long = generation) {
        requireCurrent(expectedGeneration)
        check(!directory.exists() || directory.deleteRecursively()) { "Cannot remove private photo" }
    }

    private fun requireCurrent(expected: Long) {
        if (version.get() != expected) throw CancellationException("Photo operation was cancelled")
    }

    private fun decode(file: File): Bitmap {
        val dimensions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, dimensions)
        require(dimensions.outWidth > 0 && dimensions.outHeight > 0) { "Unreadable photo" }
        var sample = 1
        while ((dimensions.outWidth.toLong() + sample - 1) / sample > MAX_DECODE_EDGE ||
            (dimensions.outHeight.toLong() + sample - 1) / sample > MAX_DECODE_EDGE) sample *= 2
        val raw = requireNotNull(BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        })) { "Unreadable photo" }
        val orientation = runCatching {
            ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val transform = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(270f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
            }
        }
        if (transform.isIdentity) return raw
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, transform, true).also {
            if (it !== raw) raw.recycle()
        }
    }

    private companion object {
        const val MAX_SOURCE_BYTES = 32L * 1024 * 1024
        const val MAX_DECODE_EDGE = 2048
        const val OUTPUT_EDGE = 768
    }
}
