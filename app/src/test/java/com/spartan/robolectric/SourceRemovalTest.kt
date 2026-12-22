package com.spartan.robolectric

import android.app.Application
import android.net.Uri
import com.spartan.data.local.ConnectionStatus
import com.spartan.data.local.IntegrationProvider
import com.spartan.data.local.MetricEntryEntity
import com.spartan.data.repository.HealthRepository.Companion.SAMPLE_WHOOP_NOTE
import com.spartan.data.security.SecureTokenStore
import com.spartan.data.whoop.LocalFirstWhoopClient
import com.spartan.data.whoop.MockWhoopClient
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.engine.CoachingEngine
import com.spartan.domain.model.MetricType
import com.spartan.domain.usecase.DailyPlanSync
import com.spartan.ui.screens.LocalAccess
import com.spartan.ui.screens.MainViewModel
import com.spartan.ui.screens.WhoopDisconnect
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
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class SourceRemovalTest {
    private val app = MainViewModelHarness()
    private val context = app.context
    private val preferences = app.preferences
    private val db = app.db
    private val repository get() = app.repository // rebuilt by each start and restart
    private val day = LocalDate.now().toEpochDay()
    // A completed cycle two days back, so no date in the file lies in the future.
    private val cycleDay = LocalDate.now().minusDays(2)

    @Before
    fun setUp() = app.setUp()

    @After
    fun tearDown() = app.tearDown()

    @Test
    fun choosingASampleDay_showsLabelledSampleData() {
        val vm = app.start()
        vm.completeOnboarding(sample = true)
        app.settle(vm, "the sample plan") { preferences.planSource(day) != null }

        assertTrue(read { preferences.sampleDataEnabled.first() })
        assertEquals(WhoopSource.SAMPLE, read { preferences.planSource(day) })
        assertTrue(metrics().any { it.note == SAMPLE_WHOOP_NOTE })
        assertTrue(read { db.healthDao().activitiesForDay(day) }.isNotEmpty())
    }

    @Test
    fun continuingWithoutData_isNotSampleMode() {
        val vm = app.start()
        vm.completeOnboarding(sample = false)
        app.settle(vm, "the empty day") { preferences.planSource(day) != null }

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
        app.settle(vm, "the removal") { db.whoopCycleDao().cycleCount() == 0 }
        assertRemoved(history)
        assertTrue(read { repository.auditEvents().first() }.any { it.action == "WHOOP_IMPORT_SOURCE_CLEARED" })
        assertEquals(
            ConnectionStatus.NOT_CONNECTED,
            read { repository.connections.first() }.single { it.provider == IntegrationProvider.WHOOP }.status,
        )

        // A restart and a later sync do not bring sample data or a plan back.
        val restarted = app.restart()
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
        app.settle(vm, "the erasure") { vm.localAccess.value == LocalAccess.READY && !preferences.erasurePending.first() }
        assertErased()

        val restarted = app.restart()
        assertEquals(LocalAccess.READY, restarted.localAccess.value)
        assertErased()
    }

    /**
     * Checks what the erase leaves with the in-memory store, not that the clearing runs inside its
     * resumable part. EncryptedTokenStoreTest covers the Keystore store's own WHOOP erase.
     */
    @Test
    fun deletingLocalData_clearsEveryStoredToken() {
        val vm = startWithSample()
        // Every key constant the store defines, so a constant added later is checked too.
        val keys = SecureTokenStore::class.java.fields
            .filter { it.type == String::class.java }
            .map { it.get(null) as String }
        val known = listOf(
            SecureTokenStore.WHOOP_ACCESS, SecureTokenStore.WHOOP_REFRESH,
            SecureTokenStore.GOOGLE_ACCESS, SecureTokenStore.GOOGLE_REFRESH,
        )
        assertTrue("the field scan missed a key", keys.containsAll(known))
        keys.forEach { app.tokens.save(it, "synthetic-token") }

        vm.deleteAllLocalData()
        app.settle(vm, "the erasure") { vm.localAccess.value == LocalAccess.READY && !preferences.erasurePending.first() }

        keys.forEach { assertNull(it, app.tokens.load(it)) }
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
    private fun startWithSample(): MainViewModel = app.start().also { vm ->
        vm.completeOnboarding(sample = true)
        app.settle(vm, "the sample plan") { preferences.planSource(day) == WhoopSource.SAMPLE }
    }

    private fun importCycles(vm: MainViewModel, recovery: Int) {
        vm.importWhoopCsv(listOf(picked("physiological_cycles.csv", cycles(recovery))))
        app.settle(vm, "the imported plan") { preferences.planSource(day) == WhoopSource.IMPORT }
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
