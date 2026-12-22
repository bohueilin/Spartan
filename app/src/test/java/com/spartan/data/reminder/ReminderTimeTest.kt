package com.spartan.data.reminder

import androidx.work.workDataOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/** A reminder's next run and its early check follow local time, through DST gaps and overlaps. */
class ReminderTimeTest {
    private val pacific = ZoneId.of("America/Los_Angeles")

    private fun pacific(month: Int, day: Int, hour: Int, minute: Int) =
        ZonedDateTime.of(2027, month, day, hour, minute, 0, 0, pacific)

    @Test
    fun nextRunIsTheNextChosenLocalTimeAcrossDstChanges() {
        assertEquals(pacific(6, 1, 8, 0), ReminderScheduler.nextReminderAt(pacific(6, 1, 7, 59), 8, 0))
        assertEquals(pacific(6, 2, 8, 0), ReminderScheduler.nextReminderAt(pacific(6, 1, 8, 0), 8, 0))
        assertEquals(pacific(6, 2, 8, 0), ReminderScheduler.nextReminderAt(pacific(6, 1, 23, 59), 8, 0))
        // 40 minutes late the day before DST ends, then starts: 24 h 20 min and 22 h 20 min to go.
        assertEquals(pacific(11, 7, 8, 0), ReminderScheduler.nextReminderAt(pacific(11, 6, 8, 40), 8, 0))
        assertEquals(pacific(3, 14, 8, 0), ReminderScheduler.nextReminderAt(pacific(3, 13, 8, 40), 8, 0))
    }

    @Test
    fun aTimeInTheSpringGapMovesOnlyThatDayAndARepeatedHourRunsOnce() {
        // 02:30 does not exist on 14 March 2027. That day it comes at 03:30 PDT, then at 02:30 again.
        val gapDay = ReminderScheduler.nextReminderAt(pacific(3, 14, 0, 10), 2, 30)
        assertEquals(OffsetDateTime.of(2027, 3, 14, 3, 30, 0, 0, ZoneOffset.ofHours(-7)), gapDay.toOffsetDateTime())
        assertEquals(pacific(3, 15, 2, 30), ReminderScheduler.nextReminderAt(gapDay.plusSeconds(5), 2, 30))
        // 01:30 comes twice on 7 November 2027. The first one is the reminder; the second is not.
        val first = ReminderScheduler.nextReminderAt(pacific(11, 7, 0, 10), 1, 30)
        assertEquals(OffsetDateTime.of(2027, 11, 7, 1, 30, 0, 0, ZoneOffset.ofHours(-7)), first.toOffsetDateTime())
        assertEquals(pacific(11, 8, 1, 30), ReminderScheduler.nextReminderAt(first.plusSeconds(5), 1, 30))
        assertEquals(pacific(11, 8, 1, 30), ReminderScheduler.nextReminderAt(first.plusHours(1).plusSeconds(5), 1, 30))
    }

    @Test
    fun aRunBeforeItsLocalTimeIsEarlyButALateRunNeverIs() {
        val due = workDataOf(
            ReminderWorker.KEY_HOUR to 8,
            ReminderWorker.KEY_MINUTE to 0,
            ReminderWorker.KEY_DUE_DAY to LocalDate.of(2027, 6, 1).toEpochDay(),
        )
        assertTrue(ReminderWorker.isBeforeDueTime(due, pacific(6, 1, 7, 59)))
        assertTrue(ReminderWorker.isBeforeDueTime(due, pacific(5, 31, 9, 0)))
        assertFalse(ReminderWorker.isBeforeDueTime(due, pacific(6, 1, 8, 0)))
        assertFalse(ReminderWorker.isBeforeDueTime(due, pacific(6, 2, 0, 20)))
        assertFalse(ReminderWorker.isBeforeDueTime(due, pacific(6, 9, 8, 0)))
        // The chosen time counts in the current zone: 08:30 in California is 05:30 in Honolulu.
        assertTrue(ReminderWorker.isBeforeDueTime(due, pacific(6, 1, 8, 30).withZoneSameInstant(ZoneId.of("Pacific/Honolulu"))))
        // After a move east, a run can land after local midnight: 08:00 in California is midnight in
        // Tokyo. Its due day has passed there, so it posts, and the reminder posts again at 08:00.
        val tokyo = pacific(6, 1, 8, 0).withZoneSameInstant(ZoneId.of("Asia/Tokyo"))
        assertFalse(ReminderWorker.isBeforeDueTime(due, tokyo))
        assertEquals(tokyo.withHour(8), ReminderScheduler.nextReminderAt(tokyo, 8, 0))
        // A job scheduled before reminders carried a due day is never held back.
        val legacy = workDataOf(ReminderWorker.KEY_HOUR to 8, ReminderWorker.KEY_MINUTE to 0)
        assertFalse(ReminderWorker.isBeforeDueTime(legacy, pacific(6, 1, 7, 0)))
        assertFalse(ReminderWorker.isBeforeDueTime(workDataOf(), pacific(6, 1, 7, 0)))
    }
}
