package com.spartan.data.whoop.csv

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.Reader
import java.time.LocalDateTime
import java.time.format.DateTimeParseException
import kotlin.math.round

/**
 * Parses the CSV files inside a WHOOP data export ("my_whoop_data_*") into typed rows —
 * pure Kotlin, no Android dependencies, so the whole format lives under unit test.
 *
 * Format notes, learned from real exports:
 *  - Timestamps ("2026-07-13 01:47:04") are LOCAL time; the "Cycle timezone" column names the
 *    offset but the wall-clock values are already local, so they are used as-is.
 *  - A cycle's day is the calendar date the user WOKE UP (a cycle that starts 23:09 belongs to
 *    the next morning). When wake onset is blank, the cycle start date is the fallback.
 *  - Blank cells are common (no-sleep cycles, missing SpO2) and must parse to null, not fail.
 *  - Sleep debt / asleep durations / sleep need are exported in minutes; Spartan models hours.
 *  - Columns are found by header name, never by position, and every non-key column is optional:
 *    a column an export lacks (e.g. "Sleep need (min)") parses as null exactly like a blank cell.
 */
object WhoopCsvParser {

    /** Detects the file kind from the header and parses it, or null if this isn't a WHOOP CSV. */
    fun parse(text: String): ParsedWhoopFile? {
        if (text.length > MAX_BYTES) throw CsvTooLarge()
        return parse(text.byteInputStream(), CsvBudget())
    }

    /** The caller owns [stream]. Retain only typed records, never a second copy of all CSV cells. */
    internal fun parse(stream: InputStream, budget: CsvBudget, checkActive: () -> Unit = {}): ParsedWhoopFile? {
        val rows = tokenize(budget.reader(stream, checkActive), budget).iterator()
        if (!rows.hasNext()) return null
        val header = rows.next().map { it.trim().lowercase() }
        val body = rows.asSequence()
        val history = body.onEach { budget.historyRow() }
        fun col(name: String): Int = header.indexOf(name)
        fun Row.cell(name: String): String? = col(name).takeIf { it in indices }?.let { this[it].trim().ifEmpty { null } }

        return when {
            "question text" in header -> ParsedWhoopFile(
                kind = WhoopCsvKind.JOURNAL_ENTRIES,
                journal = body.mapNotNull { row ->
                    val start = row.cell("cycle start time") ?: return@mapNotNull null
                    val question = row.cell("question text") ?: return@mapNotNull null
                    WhoopJournalRow(
                        cycleStartRaw = start,
                        dateEpochDay = dateTime(start)?.toLocalDate()?.toEpochDay() ?: return@mapNotNull null,
                        questionText = question,
                        answeredYes = row.cell("answered yes")?.lowercase()?.toBooleanStrictOrNull()
                            ?: return@mapNotNull null,
                    )
                }.toList(),
            )

            "workout start time" in header -> ParsedWhoopFile(
                kind = WhoopCsvKind.WORKOUTS,
                workouts = history.mapNotNull { row ->
                    val start = dateTime(row.cell("workout start time") ?: return@mapNotNull null)
                    val duration = row.cell("duration (min)").number()?.toInt()
                        ?: return@mapNotNull null
                    WhoopWorkoutRow(
                        dateEpochDay = (start ?: return@mapNotNull null).toLocalDate().toEpochDay(),
                        startMinuteOfDay = start.toLocalTime().let { it.hour * 60 + it.minute },
                        durationMinutes = duration,
                        activityName = row.cell("activity name") ?: "Activity",
                        strain = row.cell("activity strain").number(),
                        energyKcal = row.cell("energy burned (cal)").number(),
                        maxHr = row.cell("max hr (bpm)").number()?.toInt(),
                        averageHr = row.cell("average hr (bpm)").number()?.toInt(),
                        hrZonePercents = (1..5).map { z -> row.cell("hr zone $z %").percent() },
                    )
                }.toList(),
            )

            "nap" in header -> ParsedWhoopFile(
                kind = WhoopCsvKind.SLEEPS,
                sleeps = history.mapNotNull { row ->
                    val cycleStart = row.cell("cycle start time") ?: return@mapNotNull null
                    val onset = dateTime(row.cell("sleep onset"))
                    val wake = dateTime(row.cell("wake onset"))
                    val day = (wake ?: onset ?: dateTime(cycleStart))?.toLocalDate()?.toEpochDay()
                        ?: return@mapNotNull null
                    WhoopSleepRow(
                        cycleStartRaw = cycleStart,
                        dateEpochDay = day,
                        nap = row.cell("nap")?.equals("true", ignoreCase = true) == true,
                        sleepPerformance = row.cell("sleep performance %").percent()?.toInt(),
                        respiratoryRate = row.cell("respiratory rate (rpm)").number(),
                        sleepDurationHours = minutesToHours(row.cell("asleep duration (min)")),
                        sleepDebtHours = minutesToHours(row.cell("sleep debt (min)")),
                        bedMinuteOfDay = onset?.minuteOfDay(),
                        wakeMinuteOfDay = wake?.minuteOfDay(),
                        sleepNeedHours = minutesToHours(row.cell(SLEEP_NEED)),
                    )
                }.toList(),
            )

            "recovery score %" in header -> ParsedWhoopFile(
                kind = WhoopCsvKind.PHYSIOLOGICAL_CYCLES,
                cycles = history.mapNotNull { row ->
                    val cycleStart = row.cell("cycle start time") ?: return@mapNotNull null
                    val startAt = dateTime(cycleStart)
                    val onset = dateTime(row.cell("sleep onset"))
                    val wake = dateTime(row.cell("wake onset"))
                    // The recovery in a cycle describes the day the user woke into.
                    val day = (wake ?: startAt)?.toLocalDate()?.toEpochDay() ?: return@mapNotNull null
                    WhoopCycleRow(
                        cycleStartRaw = cycleStart,
                        dateEpochDay = day,
                        recoveryScore = row.cell("recovery score %").percent()?.toInt(),
                        restingHeartRate = row.cell("resting heart rate (bpm)").number(),
                        hrvMs = row.cell("heart rate variability (ms)").number(),
                        dayStrain = row.cell("day strain").number(),
                        energyKcal = row.cell("energy burned (cal)").number(),
                        sleepPerformance = row.cell("sleep performance %").percent()?.toInt(),
                        respiratoryRate = row.cell("respiratory rate (rpm)").number(),
                        sleepDurationHours = minutesToHours(row.cell("asleep duration (min)")),
                        sleepDebtHours = minutesToHours(row.cell("sleep debt (min)")),
                        bedMinuteOfDay = onset?.minuteOfDay(),
                        wakeMinuteOfDay = wake?.minuteOfDay(),
                        sleepNeedHours = minutesToHours(row.cell(SLEEP_NEED)),
                    )
                }.toList(),
            )

            else -> {
                // Unknown files still count towards the selection's limits and may fail mid-read.
                body.forEach { }
                null
            }
        }
    }

    /** WHOOP's own sleep need, in both physiological_cycles.csv and sleeps.csv. */
    private const val SLEEP_NEED = "sleep need (min)"

    // Reject malformed cells before converting to Int: NaN.toInt() would invent a zero score.
    // These are limits of the export format, not interpretations of the user's health.
    private fun String?.number(): Double? =
        this?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 && it <= Int.MAX_VALUE }

    private fun String?.percent(): Double? = number()?.takeIf { it <= 100.0 }

    /** Minutes → hours, rounded to 2 decimals so 83 min reads as 1.38 h, not 1.3833333333333333. */
    private fun minutesToHours(cell: String?): Double? =
        cell.number()?.let { round(it / 60.0 * 100.0) / 100.0 }

    private fun LocalDateTime.minuteOfDay(): Int = hour * 60 + minute

    private fun dateTime(raw: String?): LocalDateTime? {
        val trimmed = raw?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
        // Export format "yyyy-MM-dd HH:mm:ss"; tolerate a T separator and fractional seconds.
        return try {
            LocalDateTime.parse(trimmed.replace(' ', 'T'))
        } catch (_: DateTimeParseException) {
            null
        }
    }

    // --- CSV tokenizer (RFC 4180: quoted fields may contain commas, quotes, and newlines) ---

    private fun tokenize(reader: Reader, budget: CsvBudget): Sequence<Row> = sequence {
        val buffer = CharArray(DEFAULT_BUFFER_SIZE)
        val field = StringBuilder()
        var row = mutableListOf<String>()
        var firstChar = true
        var inQuotes = false
        var justClosedQuote = false
        var skipLf = false

        fun endField() {
            if (row.size >= 128) throw CsvTooLarge()
            budget.cell()
            row.add(field.toString())
            field.setLength(0)
        }

        suspend fun SequenceScope<Row>.endRow() {
            endField()
            budget.row()
            if (row.any { it.isNotBlank() }) yield(row)
            row = mutableListOf()
        }

        while (true) {
            val length = reader.read(buffer)
            if (length < 0) break
            for (i in 0 until length) {
                val ch = buffer[i]
                if (firstChar) {
                    firstChar = false
                    if (ch == '\uFEFF') continue
                }
                if (skipLf) {
                    skipLf = false
                    if (ch == '\n') continue
                }
                // Remember a closing quote across buffer boundaries. An immediate second
                // quote escapes it and continues the field, including any embedded newlines.
                if (ch == '"') {
                    if (justClosedQuote) field.append('"')
                    justClosedQuote = inQuotes
                    inQuotes = !inQuotes
                } else {
                    justClosedQuote = false
                    when {
                        !inQuotes && ch == ',' -> endField()
                        !inQuotes && (ch == '\n' || ch == '\r') -> {
                            skipLf = ch == '\r'
                            endRow()
                        }
                        else -> field.append(ch)
                    }
                }
                if (field.length > 16_384) throw CsvTooLarge()
            }
        }
        if (inQuotes) throw IOException("Unterminated CSV field")
        if (field.isNotEmpty() || row.isNotEmpty()) endRow()
    }
}

private typealias Row = List<String>
private const val MAX_BYTES = 16 * 1024 * 1024

internal class CsvTooLarge : Exception()

/**
 * One budget for the entire selection. A decade of daily cycles, sleeps and workouts fits
 * alongside a much larger journal. Limit history separately: each row can expand into several
 * metric entries. Empty rows and cells count too, before blank or malformed input is filtered.
 */
internal class CsvBudget(
    private var bytesRemaining: Int = MAX_BYTES,
    private var rowsRemaining: Int = 100_000,
    private var cellsRemaining: Int = 2_000_000,
    private var historyRowsRemaining: Int = 24_000,
) {
    fun row() { if (--rowsRemaining < 0) throw CsvTooLarge() }
    fun cell() { if (--cellsRemaining < 0) throw CsvTooLarge() }
    fun historyRow() { if (--historyRowsRemaining < 0) throw CsvTooLarge() }

    /** Bound actual reads, regardless of provider metadata. Probe one extra byte to distinguish EOF. */
    fun reader(source: InputStream, checkActive: () -> Unit): Reader = object : FilterInputStream(source) {
        override fun read(): Int {
            checkActive()
            val byte = super.read()
            if (byte != -1 && --bytesRemaining < 0) throw CsvTooLarge()
            return byte
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            checkActive()
            val count = super.read(buffer, offset, minOf(length, bytesRemaining + 1))
            if (count == 0 && length > 0) throw IOException("No progress reading CSV")
            if (count > bytesRemaining) throw CsvTooLarge()
            if (count > 0) bytesRemaining -= count
            return count
        }
    }.reader(Charsets.UTF_8)
}
