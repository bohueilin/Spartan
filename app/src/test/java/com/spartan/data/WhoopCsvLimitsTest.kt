package com.spartan.data

import com.spartan.data.whoop.csv.CsvBudget
import com.spartan.data.whoop.csv.CsvTooLarge
import com.spartan.data.whoop.csv.WhoopCsvParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.time.LocalDate

class WhoopCsvLimitsTest {
    private val header = "Cycle start time,Recovery score %\r\n"
    private val cycle = "2030-01-01 05:20:00,72"

    @Test
    fun aDecadeOfDailyCyclesParsesInFull() {
        val first = LocalDate.of(2020, 1, 1)
        val csv = buildString {
            append(header)
            repeat(3653) { append("${first.plusDays(it.toLong())} 05:20:00,72\r\n") }
        }
        val rows = WhoopCsvParser.parse(csv)!!.cycles
        assertEquals(3653, rows.size)
        assertEquals(LocalDate.of(2029, 12, 31).toEpochDay(), rows.last().dateEpochDay)
    }

    @Test
    fun bomCrLfUnicodeEscapedQuotesAndMultilineFieldsSurviveOneByteReads() {
        val csv = "\uFEFFWorkout start time,Duration (min),Activity name\r\n" +
            "2030-01-01 05:20:00,15,\"Bike, \"\"easy\"\"\r\n日\"\r\n2030-01-02 05:20:00,20,Walk"
        val stream = object : ByteArrayInputStream(csv.toByteArray()) {
            override fun read(buffer: ByteArray, offset: Int, length: Int) =
                super.read(buffer, offset, minOf(length, 1))
            override fun available() = 0
        }
        val workouts = WhoopCsvParser.parse(stream, CsvBudget())!!.workouts
        assertEquals(listOf("Bike, \"easy\"\r\n日", "Walk"), workouts.map { it.activityName })
    }

    @Test
    fun selectionSharesByteLimitAcrossFilesUsingEncodedSizeAndDetectsOneExtraByte() {
        val bytes = (header + cycle + ",日").toByteArray()
        val budget = CsvBudget(bytesRemaining = bytes.size * 2)
        repeat(2) { assertEquals(1, WhoopCsvParser.parse(bytes.inputStream(), budget)!!.cycles.size) }
        assertThrows(CsvTooLarge::class.java) {
            WhoopCsvParser.parse("x".byteInputStream(), budget)
        }
    }

    @Test
    fun bytesAloneCannotBoundRowOrFieldExpansion() {
        val cases = listOf(
            header + cycle + ",\"" + "x".repeat(16_385) + "\"",
            header + ",".repeat(128),
            header + "\r\n".repeat(100_000),
        )
        for (text in cases) {
            assertThrows(CsvTooLarge::class.java) { WhoopCsvParser.parse(text) }
        }
    }

    @Test
    fun rowsAndCellsAreChargedAcrossFilesEvenForBlankOrUnknownRows() {
        val rows = CsvBudget(rowsRemaining = 2)
        WhoopCsvParser.parse((header + cycle).byteInputStream(), rows)
        assertThrows(CsvTooLarge::class.java) { WhoopCsvParser.parse("\n".byteInputStream(), rows) }
        val cells = CsvBudget(cellsRemaining = 3)
        assertThrows(CsvTooLarge::class.java) { WhoopCsvParser.parse("unknown\n,,\n".byteInputStream(), cells) }
        val history = CsvBudget(historyRowsRemaining = 1)
        assertThrows(CsvTooLarge::class.java) {
            WhoopCsvParser.parse((header + cycle + "\n" + cycle).byteInputStream(), history)
        }
    }
}
