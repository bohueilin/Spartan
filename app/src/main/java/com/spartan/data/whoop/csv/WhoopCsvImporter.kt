package com.spartan.data.whoop.csv

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.spartan.data.repository.HealthRepository
import com.spartan.diagnostics.DebugLog
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Imports a WHOOP data export (the CSV files WHOOP emails from App Settings → Data Export) into
 * Spartan's local store. This is the no-credentials path to the user's REAL data: cycles land in
 * `whoop_cycles` (which [com.spartan.data.whoop.LocalFirstWhoopClient] then serves instead of
 * sample data), readings flow through the normal metric pipeline, and consent is recorded the
 * same way an OAuth connection would be. Everything stays on-device.
 */
@Singleton
class WhoopCsvImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: HealthRepository,
) {

    data class Summary(
        val days: Int,
        val firstDayEpoch: Long,
        val lastDayEpoch: Long,
        val workouts: Int,
        val journalDays: Int,
        val recognizedFiles: List<String>,
        val skippedFiles: List<String>,
    )

    sealed class ImportError(message: String) : Exception(message) {
        /** None of the picked files looked like a WHOOP export CSV. */
        class NoWhoopData(val skipped: List<String>) :
            ImportError("No WHOOP data recognized")

        /** Files were recognized (e.g. journal only) but contained nothing a plan can run on. */
        class NoUsableData(val recognized: List<String>) :
            ImportError("No usable cycles, sleeps or workouts")

        class Unreadable : ImportError("Could not read a selected file")
        class TooLarge : ImportError("Selection exceeds CSV import limits")
    }

    /**
     * What [read] made of the picked files, ready for [persist]: the merged records, the kinds of
     * export file they came from, and which files were recognized or skipped.
     */
    data class Staged(
        val data: WhoopImportData,
        val kinds: Set<WhoopCsvKind>,
        val recognized: List<String>,
        val skipped: List<String>,
    )

    /**
     * The slow half of an import, which writes nothing and so needs no lock: reads every picked
     * file (a slow or cloud-backed provider can take seconds), parses and merges them. Fails when
     * nothing usable was found. Unknown formats may be skipped. An unreadable or oversized file
     * fails the selection so a partial import cannot masquerade as a complete one.
     */
    suspend fun read(uris: List<Uri>): Result<Staged> = withContext(Dispatchers.IO) {
        if (uris.size > 16) return@withContext Result.failure(ImportError.TooLarge())
        val budget = CsvBudget()
        val parsed = mutableListOf<ParsedWhoopFile>()
        val recognized = mutableListOf<String>()
        val skipped = mutableListOf<String>()

        try {
            runInterruptible {
                uris.forEach { uri ->
                    ensureActive()
                    val stream = context.contentResolver.openInputStream(uri) ?: throw IOException()
                    val file = stream.use { WhoopCsvParser.parse(it, budget) { ensureActive() } }
                    ensureActive()
                    val name = displayName(uri)
                    if (file == null) {
                        skipped += name
                    } else {
                        parsed += file
                        recognized += name
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: CsvTooLarge) {
            return@withContext Result.failure(ImportError.TooLarge())
        } catch (_: Exception) {
            // Never attach a provider's message or cause: both can contain private URIs.
            ensureActive()
            return@withContext Result.failure(ImportError.Unreadable())
        }

        ensureActive()
        val data = WhoopCsvMerger.merge(parsed, importedAtMillis = System.currentTimeMillis())
        ensureActive()
        if (data.cycles.isEmpty() && data.workouts.isEmpty()) {
            return@withContext Result.failure(
                if (recognized.isEmpty()) ImportError.NoWhoopData(skipped)
                else ImportError.NoUsableData(recognized),
            )
        }
        Result.success(Staged(data, parsed.map { it.kind }.toSet(), recognized, skipped))
    }

    /**
     * The write half: saves what [read] staged and records consent. Quick, and the only part a
     * caller runs under the store lock ([HealthRepository.writeUnlessErasedSince]), so an erasure
     * never waits on file reads.
     */
    suspend fun persist(staged: Staged): Result<Summary> = withContext(Dispatchers.IO) {
        val data = staged.data

        val scopes = buildList {
            if (WhoopCsvKind.PHYSIOLOGICAL_CYCLES in staged.kinds) add("csv:cycles")
            if (WhoopCsvKind.SLEEPS in staged.kinds) add("csv:sleeps")
            if (WhoopCsvKind.WORKOUTS in staged.kinds) add("csv:workouts")
            if (WhoopCsvKind.JOURNAL_ENTRIES in staged.kinds) add("csv:journal")
        }.joinToString(" ")
        try {
            repository.persistWhoopImport(data, scopes)
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            DebugLog.log("import", "persist failed: ${failure.javaClass.simpleName}")
            return@withContext Result.failure(IOException("Could not save WHOOP import"))
        }

        val days = (data.cycles.map { it.dateEpochDay } + data.workouts.map { it.dateEpochDay })
        val summary = Summary(
            days = data.cycles.size,
            firstDayEpoch = days.min(),
            lastDayEpoch = days.max(),
            workouts = data.workouts.size,
            journalDays = data.cycles.count { it.journalCaffeine != null || it.journalAlcohol != null || it.journalLateMeal != null },
            recognizedFiles = staged.recognized,
            skippedFiles = staged.skipped,
        )

        DebugLog.log("import", "whoop csv ok: days=${summary.days} workouts=${summary.workouts} skipped=${staged.skipped.size}")
        Result.success(summary)
    }

    /** Optional metadata for local UI only. A provider may omit it or return a whole path. */
    private fun displayName(uri: Uri): String {
        val label = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        return (label ?: uri.lastPathSegment.orEmpty())
            .substringAfterLast('/').substringAfterLast('\\')
            .take(128).filterNot { it.isISOControl() }.ifBlank { "file" }
    }
}
