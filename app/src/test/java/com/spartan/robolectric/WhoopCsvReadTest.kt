package com.spartan.robolectric

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.spartan.data.local.AppDatabase
import com.spartan.data.repository.HealthRepository
import com.spartan.data.whoop.csv.WhoopCsvImporter
import com.spartan.data.whoop.csv.WhoopCsvImporter.ImportError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.io.InputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WhoopCsvReadTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val importer = WhoopCsvImporter(context, HealthRepository(db.healthDao(), db))
    private val valid = "Cycle start time,Recovery score %\n2030-01-01 05:20:00,72"

    private fun pick(name: String, stream: () -> InputStream?): Uri =
        Uri.parse("content://com.spartan.test/private/$name").also { uri ->
            shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { stream() }
        }

    @After
    fun tearDown() = db.close()

    @Test
    fun nullDeniedAndFailedProvidersRejectTheWholeSelectionWithSafeErrors() = runBlocking<Unit> {
        val good = pick("good.csv") { valid.byteInputStream() }
        val bad = listOf(
            pick("secret-null.csv") { null },
            pick("secret-denied.csv") { throw SecurityException("secret location") },
            pick("secret-failed.csv") { object : InputStream() {
                override fun read(): Int = throw IOException("secret provider failure")
            } },
        )
        for (uri in bad) {
            val error = importer.read(listOf(good, uri)).exceptionOrNull()
            assertTrue(error is ImportError.Unreadable)
            assertFalse(error.toString().contains("secret"))
            assertNull(error?.cause)
        }
        assertEquals(0, db.whoopCycleDao().cycleCount())
    }

    @Test
    fun excessiveSelectionOrOversizedCellCannotStageEvenAnEarlierValidFile() = runBlocking<Unit> {
        val good = pick("good.csv") { valid.byteInputStream() }
        val big = pick("secret-big.csv") { (valid + "," + "x".repeat(16_385)).byteInputStream() }
        assertTrue(importer.read(listOf(good, big)).exceptionOrNull() is ImportError.TooLarge)
        assertTrue(importer.read(List(17) { good }).exceptionOrNull() is ImportError.TooLarge)
        assertEquals(0, db.whoopCycleDao().cycleCount())
    }

    @Test
    fun formatFailuresNeverEchoFilenamesInExceptionText() = runBlocking<Unit> {
        val unknown = pick("secret-other.csv") { "other,file".byteInputStream() }
        val journal = pick("secret-journal.csv") { "Cycle start time,Question text".byteInputStream() }
        for (uri in listOf(unknown, journal)) {
            val error = importer.read(listOf(uri)).exceptionOrNull()
            assertTrue(error is ImportError.NoWhoopData || error is ImportError.NoUsableData)
            assertFalse(error.toString().contains("secret"))
        }
    }

    @Test
    fun providerCancellationEscapesTheResultAndClosesTheStream() = runBlocking<Unit> {
        var closed = false
        val uri = pick("cancelled.csv") { object : InputStream() {
            override fun read(): Int = throw CancellationException("stopped")
            override fun close() { closed = true }
        } }
        assertTrue(runCatching { importer.read(listOf(uri)) }.exceptionOrNull() is CancellationException)
        assertTrue(closed)
    }
}
