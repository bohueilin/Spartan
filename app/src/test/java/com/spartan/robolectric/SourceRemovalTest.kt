package com.spartan.robolectric

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.spartan.data.calendar.AvailabilityService
import com.spartan.data.calendar.CalendarAuthManager
import com.spartan.data.calendar.CalendarConfig
import com.spartan.data.calendar.StubCalendarClient
import com.spartan.data.local.AppDatabase
import com.spartan.data.local.ConnectionStatus
import com.spartan.data.local.IntegrationProvider
import com.spartan.data.local.MetricEntryEntity
import com.spartan.data.local.PreferencesStore
import com.spartan.data.reminder.ReminderScheduler
import com.spartan.data.repository.HealthRepository
import com.spartan.data.repository.HealthRepository.Companion.SAMPLE_WHOOP_NOTE
import com.spartan.data.security.InMemoryTokenStore
import com.spartan.data.whoop.LocalFirstWhoopClient
import com.spartan.data.whoop.MockWhoopClient
import com.spartan.data.whoop.WhoopAuthManager
import com.spartan.data.whoop.WhoopConfig
import com.spartan.data.whoop.WhoopSource
import com.spartan.data.whoop.csv.WhoopCsvImporter
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.engine.InsightEngine
import com.spartan.domain.engine.MetricEngine
import com.spartan.domain.engine.PlanEngine
import com.spartan.domain.engine.ReminderEngine
import com.spartan.domain.engine.ReviewEngine
import com.spartan.domain.model.MetricType
import com.spartan.domain.usecase.DailyPlanSync
import com.spartan.ui.screens.LocalAccess
import com.spartan.ui.screens.MainViewModel
import com.spartan.ui.screens.WhoopDisconnect
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * What the welcome choices, removing an imported WHOOP source and Delete local data actually do,
 * through [MainViewModel] with disposable synthetic files. The Privacy policy, the Privacy screen
 * and the Connections removal dialog describe exactly this behavior.
 *
 * "Restart" rebuilds the repository, sync and view model on the same in-memory database. The
 * DataStore is a process-wide singleton, so preferences are not reloaded from disk.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SourceRemovalTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val preferences = PreferencesStore(context)
    private val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
    private val stores = mutableListOf<ViewModelStore>()
    private lateinit var repository: HealthRepository
    private val day = LocalDate.now().toEpochDay()
    // A completed cycle two days back, so no date in the file lies in the future.
    private val cycleDay = LocalDate.now().minusDays(2)

    @Before
    fun setUp() = runBlocking {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().setExecutor { it.run() }.build())
        preferences.clear()
    }

    @After
    fun tearDown() {
        stores.forEach { it.clear() } // cancels the view model's endless midnight ticker first
        WorkManagerTestInitHelper.closeWorkDatabase()
        db.close()
    }

    @Test
    fun choosingASampleDay_showsLabelledSampleData() {
        val vm = start()
        vm.completeOnboarding(sample = true)
        settle(vm, "the sample plan") { preferences.planSource(day) != null }

        assertTrue(read { preferences.sampleDataEnabled.first() })
        assertEquals(WhoopSource.SAMPLE, read { preferences.planSource(day) })
        assertTrue(metrics().any { it.note == SAMPLE_WHOOP_NOTE })
        assertTrue(read { db.healthDao().activitiesForDay(day) }.isNotEmpty())
    }

    @Test
    fun continuingWithoutData_isNotSampleMode() {
        val vm = start()
        vm.completeOnboarding(sample = false)
        settle(vm, "the empty day") { preferences.planSource(day) != null }

        assertFalse(read { preferences.sampleDataEnabled.first() })
        assertEquals(WhoopSource.NONE, read { preferences.planSource(day) })
        assertTrue(metrics().none { it.note == SAMPLE_WHOOP_NOTE })
        assertTrue(read { db.healthDao().activitiesForDay(day) }.isEmpty())
    }

    @Test
    fun removingTheLastImport_deletesItTurnsSampleOff_andKeepsHistoryUntilAReimport() {
        val vm = startWithSample()
        importCycles(vm, recovery = 75)
        assertTrue(read { preferences.sampleDataEnabled.first() }) // still on until the import is removed
        val history = whoopHistory()
        assertTrue(history.any { it.type == MetricType.RECOVERY_SCORE && it.value == 75.0 })
        assertTrue(read { db.healthDao().activitiesForDay(day) }.isNotEmpty())

        vm.disconnectWhoop(WhoopDisconnect.REMOVE_IMPORT)
        settle(vm, "the removal") { db.whoopCycleDao().cycleCount() == 0 }
        assertRemoved(history)
        assertTrue(read { repository.auditEvents().first() }.any { it.action == "WHOOP_IMPORT_SOURCE_CLEARED" })
        assertEquals(
            ConnectionStatus.NOT_CONNECTED,
            read { repository.connections.first() }.single { it.provider == IntegrationProvider.WHOOP }.status,
        )

        // A restart and a later sync do not bring sample data or a plan back.
        val restarted = restart()
        assertRemoved(history)
        val later = read {
            DailyPlanSync(repository, LocalFirstWhoopClient(MockWhoopClient(), db.whoopCycleDao()), CoachingEngine(), preferences, context)
                .sync(day)
        }
        assertEquals(WhoopSource.NONE, later.source)
        assertNull(later.plan)
        assertRemoved(history)

        // A new import replaces the readings for the days it covers; sample data stays off.
        importCycles(restarted, recovery = 60)
        val recovery = whoopHistory().filter { it.type == MetricType.RECOVERY_SCORE }
        assertEquals(listOf(60.0), recovery.map { it.value })
        assertFalse(read { preferences.sampleDataEnabled.first() })
    }

    @Test
    fun deletingLocalData_alsoRemovesHistory_andStaysEmptyAfterRestart() {
        val vm = startWithSample()
        importCycles(vm, recovery = 75)
        assertTrue(whoopHistory().isNotEmpty())
        assertTrue(read { preferences.sampleDataEnabled.first() })

        vm.deleteAllLocalData()
        settle(vm, "the erasure") { vm.localAccess.value == LocalAccess.READY && !preferences.erasurePending.first() }
        assertErased()

        val restarted = restart()
        assertEquals(LocalAccess.READY, restarted.localAccess.value)
        assertErased()
    }

    /** Removal: raw import gone, sample off, no open suggestions, normalized readings untouched. */
    private fun assertRemoved(history: List<MetricEntryEntity>) {
        assertEquals(0, read { db.whoopCycleDao().cycleCount() })
        assertTrue(read { db.whoopCycleDao().observeWorkouts().first() }.isEmpty())
        assertFalse(read { preferences.sampleDataEnabled.first() })
        assertEquals(WhoopSource.NONE, read { preferences.planSource(day) })
        assertTrue(read { db.healthDao().activitiesForDay(day) }.isEmpty())
        assertTrue(metrics().none { it.note == SAMPLE_WHOOP_NOTE })
        assertEquals(history, whoopHistory())
    }

    /** Full deletion: history, plan and connections gone; first run again; one deletion marker. */
    private fun assertErased() {
        assertEquals(0, read { db.whoopCycleDao().cycleCount() })
        assertTrue(metrics().isEmpty())
        assertTrue(read { db.healthDao().activitiesForDay(day) }.isEmpty())
        assertTrue(read { repository.connections.first() }.isEmpty())
        assertNull(read { repository.profile.first() })
        assertEquals(listOf("ALL_DATA_DELETED"), read { repository.auditEvents().first() }.map { it.action })
        assertFalse(read { preferences.onboardingComplete.first() })
        assertFalse(read { preferences.sampleDataEnabled.first() })
    }

    /** The welcome's sample choice, so removal and deletion are seen turning sample data off. */
    private fun startWithSample(): MainViewModel = start().also { vm ->
        vm.completeOnboarding(sample = true)
        settle(vm, "the sample plan") { preferences.planSource(day) == WhoopSource.SAMPLE }
    }

    private fun importCycles(vm: MainViewModel, recovery: Int) {
        vm.importWhoopCsv(listOf(picked("physiological_cycles.csv", cycles(recovery))))
        settle(vm, "the imported plan") { preferences.planSource(day) == WhoopSource.IMPORT }
    }

    private fun start(): MainViewModel {
        repository = HealthRepository(db.healthDao(), db)
        val tokens = InMemoryTokenStore()
        val sync = DailyPlanSync(
            repository, LocalFirstWhoopClient(MockWhoopClient(), db.whoopCycleDao()), CoachingEngine(), preferences, context,
        )
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(
                repository, preferences, MetricEngine(), InsightEngine(), PlanEngine(), ReviewEngine(),
                ReminderScheduler(context, WorkManager.getInstance(context), ReminderEngine()), sync,
                StubCalendarClient(), AvailabilityService(),
                WhoopAuthManager(context, WhoopConfig("", "", enabled = false), tokens),
                CalendarAuthManager(context, CalendarConfig("", ""), tokens),
                WhoopCsvImporter(context, repository), db.whoopCycleDao(), context,
            ) as T
        }
        val store = ViewModelStore().also { stores += it }
        val vm = ViewModelProvider(store, factory)[MainViewModel::class.java]
        settle(vm, "local data to open") { vm.localAccess.value == LocalAccess.READY }
        return vm
    }

    /** As after process death: the old view model's work is cancelled before a new one opens. */
    private fun restart(): MainViewModel {
        stores.forEach { it.clear() }
        return start()
    }

    /**
     * viewModelScope resumes on the paused main looper, so idle it until [done] holds and no
     * tracked view-model job (refresh, source change, import, photo) is still running.
     */
    private fun settle(vm: MainViewModel, what: String, done: suspend () -> Boolean) {
        val looper = shadowOf(Looper.getMainLooper())
        val deadline = System.nanoTime() + 30_000_000_000
        while (true) {
            looper.idle()
            if (read { done() } && vm.jobsIdle() && looper.isIdle) return
            check(System.nanoTime() < deadline) { "Timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    private fun MainViewModel.jobsIdle() = listOf("refreshJob", "authJob", "importJob", "profilePhotoJob").none { name ->
        val job = MainViewModel::class.java.getDeclaredField(name).apply { isAccessible = true }.get(this) as Job?
        job?.isCompleted == false
    }

    private fun <T> read(block: suspend () -> T): T = runBlocking { block() }

    private fun metrics() = read { repository.metrics.first() }

    private fun whoopHistory() = metrics().filter { it.note == "WHOOP" }.sortedBy { it.id }

    private fun picked(name: String, text: String): Uri {
        val uri = Uri.parse("content://com.spartan.test/$name")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { text.byteInputStream() }
        return uri
    }

    private fun cycles(recovery: Int) =
        "Cycle start time,Cycle end time,Cycle timezone,Recovery score %,Resting heart rate (bpm)," +
            "Heart rate variability (ms),Skin temp (celsius),Blood oxygen %,Day Strain,Energy burned (cal)," +
            "Max HR (bpm),Average HR (bpm),Sleep onset,Wake onset,Sleep performance %,Respiratory rate (rpm)," +
            "Asleep duration (min),In bed duration (min),Light sleep duration (min),Deep (SWS) duration (min)," +
            "REM duration (min),Awake duration (min),Sleep need (min),Sleep debt (min),Sleep efficiency %,Sleep consistency %\n" +
            "$cycleDay 00:40:00,${cycleDay.plusDays(1)} 01:00:00,UTC-07:00,$recovery,58,82,33.50,96.00,9.5,2100,168,88," +
            "$cycleDay 00:40:00,$cycleDay 07:40:00,80,14.8,390,420,180,90,120,30,540,90,93,85"
}
