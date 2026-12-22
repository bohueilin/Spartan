package com.spartan.data

import com.spartan.data.local.WhoopCycleDao
import com.spartan.data.local.WhoopCycleEntity
import com.spartan.data.local.WhoopImportInfoRow
import com.spartan.data.local.WhoopWorkoutEntity
import com.spartan.data.whoop.LocalFirstWhoopClient
import com.spartan.data.whoop.MockWhoopClient
import com.spartan.data.whoop.WhoopClient
import com.spartan.data.whoop.WhoopSource
import com.spartan.domain.model.WhoopSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class LocalFirstWhoopClientTest {

    private class FakeWhoopCycleDao : WhoopCycleDao {
        val cycles = mutableListOf<WhoopCycleEntity>()
        override suspend fun upsertCycles(cycles: List<WhoopCycleEntity>) { this.cycles += cycles }
        override suspend fun upsertWorkouts(workouts: List<WhoopWorkoutEntity>) = Unit
        override suspend fun latestCycles(limit: Int): List<WhoopCycleEntity> =
            cycles.sortedByDescending { it.dateEpochDay }.take(limit)
        override suspend fun cycleCount(): Int = cycles.size
        override fun observeWorkouts(): Flow<List<WhoopWorkoutEntity>> = MutableStateFlow(emptyList())
        override fun observeImportInfo(): Flow<WhoopImportInfoRow> = MutableStateFlow(
            WhoopImportInfoRow(
                dayCount = cycles.size,
                firstDay = cycles.minOfOrNull { it.dateEpochDay },
                lastDay = cycles.maxOfOrNull { it.dateEpochDay },
            ),
        )
        override fun observeRecentCycles(): Flow<List<WhoopCycleEntity>> =
            MutableStateFlow(cycles.sortedByDescending { it.dateEpochDay }.take(60))
    }

    private fun cycle(day: Long, recovery: Int) = WhoopCycleEntity(dateEpochDay = day, recoveryScore = recovery)

    @Test
    fun withoutImportedData_delegatesToMock_andStaysLabeledSample() = runTest {
        val client = LocalFirstWhoopClient(MockWhoopClient(), FakeWhoopCycleDao())
        assertTrue(client.isMock)
        val days = client.fetchRecentDays(7)
        assertEquals(7, days.size)
        assertTrue(days.all { it.isMock })
        assertTrue(client.isMock)
    }

    @Test
    fun withImportedData_servesRealData_oldestFirst_neverLabeledSample() = runTest {
        val dao = FakeWhoopCycleDao()
        dao.upsertCycles((1L..20L).map { cycle(day = 1000 + it, recovery = 50 + it.toInt()) })
        val client = LocalFirstWhoopClient(MockWhoopClient(), dao)

        val days = client.fetchRecentDays(7)
        assertEquals(7, days.size)
        // The most recent 7 imported days, oldest first.
        assertEquals((1014L..1020L).toList(), days.map { it.dateEpochDay })
        assertTrue(days.zipWithNext().all { (a, b) -> a.dateEpochDay < b.dateEpochDay })
        assertTrue(days.none { it.isMock })
        assertFalse(client.isMock)
        assertEquals(70, days.last().recoveryScore)
    }

    @Test
    fun importArrivingBetweenFetches_switchesSourceOnNextFetch() = runTest {
        val dao = FakeWhoopCycleDao()
        val client = LocalFirstWhoopClient(MockWhoopClient(), dao)
        assertTrue(client.fetchRecentDays(7).all { it.isMock })

        dao.upsertCycles(listOf(cycle(day = 2000, recovery = 80)))
        val afterImport = client.fetchRecentDays(7)
        assertEquals(1, afterImport.size)
        assertFalse(afterImport.single().isMock)
        assertFalse(client.isMock)
    }

    // --- A signed-in live source ---

    /** Signed-in WHOOP: returns [days] or throws [failure], and counts its calls. */
    private class FakeLiveClient(private val days: List<WhoopSnapshot> = emptyList(), private val failure: Exception? = null) : WhoopClient {
        var calls = 0
        override val isMock = false
        override suspend fun fetchRecentDays(days: Int): List<WhoopSnapshot> {
            calls++
            failure?.let { throw it }
            return this.days
        }
    }

    private fun importedWeek() = FakeWhoopCycleDao().apply { cycles += (1001L..1007L).map { cycle(day = it, recovery = 60) } }

    @Test
    fun signedOut_usesImportOrNeutralEmptyState_withoutNetworkOrFailure() = runTest {
        val signedOut = object : WhoopClient {
            override val canFetch = false
            override val isMock = false
            override suspend fun fetchRecentDays(days: Int): List<WhoopSnapshot> = error("unexpected request")
        }
        val dao = importedWeek()
        val client = LocalFirstWhoopClient(signedOut, dao)
        val fromFile = client.fetchWithSource(7)
        assertEquals(WhoopSource.IMPORT, fromFile.source)
        assertFalse(fromFile.usedImportFallback)
        assertFalse(fromFile.liveFailed)
        dao.cycles.clear()
        val none = client.fetchWithSource(7)
        assertEquals(WhoopSource.NONE, none.source)
        assertTrue(none.readings.isEmpty())
    }

    @Test
    fun offlineAndNotScoredYet_useTheSameFile_butOnlyOfflineIsAFailure() = runTest {
        val offline = LocalFirstWhoopClient(FakeLiveClient(failure = IOException()), importedWeek()).fetchWithSource(7)
        val pending = LocalFirstWhoopClient(FakeLiveClient(), importedWeek()).fetchWithSource(7)
        assertEquals(WhoopSource.IMPORT, offline.source)
        assertTrue(offline.usedImportFallback)
        assertTrue(offline.liveFailed)
        assertEquals(offline.copy(liveFailed = false), pending)
    }

    @Test
    fun liveData_winsOverAnOlderImport() = runTest {
        val live = FakeLiveClient(days = (1008L..1010L).map { WhoopSnapshot(dateEpochDay = it, recoveryScore = 70) })
        val client = LocalFirstWhoopClient(live, importedWeek())

        assertEquals((1008L..1010L).toList(), client.fetchRecentDays(7).map { it.dateEpochDay })
        assertFalse(client.isMock)
    }

    @Test
    fun liveFailure_fallsBackToTheImport() = runTest {
        val client = LocalFirstWhoopClient(FakeLiveClient(failure = IOException("offline")), importedWeek())

        assertEquals((1001L..1007L).toList(), client.fetchRecentDays(7).map { it.dateEpochDay })
    }

    @Test
    fun liveWithNothingYet_fallsBackToTheImport() = runTest {
        val client = LocalFirstWhoopClient(FakeLiveClient(days = emptyList()), importedWeek())

        assertEquals((1001L..1007L).toList(), client.fetchRecentDays(7).map { it.dateEpochDay })
    }

    @Test
    fun liveFailure_withoutAnImport_isReported_andNotRetried() = runTest {
        val live = FakeLiveClient(failure = IOException("offline"))
        val client = LocalFirstWhoopClient(live, FakeWhoopCycleDao())

        assertThrows(IOException::class.java) { kotlinx.coroutines.runBlocking { client.fetchRecentDays(7) } }
        assertEquals(1, live.calls)
    }

    @Test
    fun cancellation_isNeverSwallowed_evenWithAnImport() = runTest {
        val client = LocalFirstWhoopClient(FakeLiveClient(failure = CancellationException("left the screen")), importedWeek())

        assertThrows(CancellationException::class.java) { kotlinx.coroutines.runBlocking { client.fetchRecentDays(7) } }
    }
}
