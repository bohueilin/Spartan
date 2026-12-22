package com.spartan.robolectric

import android.app.Application
import android.os.Looper
import androidx.lifecycle.viewModelScope
import com.spartan.data.local.DailyActivityEntity
import com.spartan.domain.model.ActivityCategory
import com.spartan.domain.model.ActivityPriority
import com.spartan.domain.model.ActivityStatus
import com.spartan.domain.model.Intensity
import com.spartan.domain.model.ReflectionMood
import com.spartan.domain.model.TimeOfDay
import com.spartan.ui.screens.MainViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.TimeZone

/**
 * The evening reflection offer across local midnight. The wall clock is moved by changing the
 * default time zone, and the view model's 60-second ticks by the main looper's virtual time.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReflectionRolloverTest {
    private val app = MainViewModelHarness()
    private val originalZone = TimeZone.getDefault()

    /** The offset, in minutes, at which it is 23:30 now. */
    private val eveningOffset =
        Math.floorMod(23 * 60 + 30 - LocalTime.now(ZoneOffset.UTC).toSecondOfDay() / 60 + 720, 1440) - 720
    private var evening = 0L

    @Before
    fun setUp() {
        app.setUp()
        setOffset(eveningOffset)
        evening = LocalDate.now().toEpochDay()
        runBlocking { app.preferences.setFirstOpenMillis(System.currentTimeMillis() - Duration.ofDays(7).toMillis()) }
    }

    @After
    fun tearDown() {
        app.tearDown()
        TimeZone.setDefault(originalZone)
    }

    @Test
    fun theOfferIsNotMadeForTheNewDay_justAfterMidnight() {
        val vm = offeredInTheEvening()
        passMidnight(vm)
        assertNull(vm.reflectionDay.value)
    }

    @Test
    fun aSaveAfterMidnight_landsOnTheDayOffered() {
        val vm = offeredInTheEvening()
        val offered = checkNotNull(vm.reflectionDay.value)
        passMidnight(vm)

        vm.saveReflection(offered, ReflectionMood.OKAY, "Long day")
        app.settle(vm, "the reflection to save") { app.repository.reflections.first().isNotEmpty() }
        assertEquals("Long day", runBlocking { app.repository.reflectionForDay(evening) }?.note)
        assertNull(runBlocking { app.repository.reflectionForDay(evening + 1) })
    }

    @Test
    fun aDismissAfterMidnight_landsOnTheDayOffered() {
        val vm = offeredInTheEvening()
        val offered = checkNotNull(vm.reflectionDay.value)
        passMidnight(vm)

        vm.dismissReflection(offered)
        app.settle(vm, "the dismissal to save") { app.preferences.reflectionDismissedDay.first() != null }
        assertEquals(evening, runBlocking { app.preferences.reflectionDismissedDay.first() })
    }

    /** A view model offering the sheet at 23:30, with activities on that day and the next. */
    private fun offeredInTheEvening(): MainViewModel {
        val vm = app.start()
        planned(evening)
        planned(evening + 1)
        // Subscribing half a tick after start leaves the day free to advance before the hour does.
        idleFor(30)
        vm.uiState.launchIn(vm.viewModelScope)
        vm.reflectionDay.launchIn(vm.viewModelScope)
        app.settle(vm, "the evening offer") { vm.reflectionDay.value == evening }
        return vm
    }

    /** An hour later, 00:30, once the view model has shown the new day's plan. */
    private fun passMidnight(vm: MainViewModel) {
        setOffset(eveningOffset + 60)
        idleFor(35)
        app.settle(vm, "the new day's plan") { vm.uiState.value.todayActivities.any { it.id == "walk-${evening + 1}" } }
    }

    private fun planned(day: Long) = runBlocking {
        app.db.healthDao().upsertActivity(
            DailyActivityEntity(
                id = "walk-$day", dateEpochDay = day, title = "Walk", category = ActivityCategory.MOVEMENT,
                priority = ActivityPriority.RECOMMENDED, whyItMatters = "", relatedMetric = null,
                instructions = "", estimatedMinutes = 20, intensity = Intensity.EASY,
                bestTimeOfDay = TimeOfDay.MIDDAY, status = ActivityStatus.PLANNED, ruleId = "walk",
            ),
        )
    }

    private fun idleFor(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    private fun setOffset(minutes: Int) =
        TimeZone.setDefault(TimeZone.getTimeZone(ZoneOffset.ofTotalSeconds(minutes * 60)))
}
