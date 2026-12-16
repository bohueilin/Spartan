package com.spartan.data.whoop

import com.spartan.data.local.WhoopCycleDao
import com.spartan.data.whoop.csv.toWhoopSnapshot
import com.spartan.domain.model.WhoopSnapshot
import kotlinx.coroutines.CancellationException

/**
 * Picks the freshest real source behind the one [WhoopClient] seam DailyPlanSync calls: a live
 * [delegate] (signed-in WHOOP) first, then the user's imported WHOOP data (CSV export in
 * `whoop_cycles`) when live fails or has nothing yet, and sample data (a mock [delegate]) only
 * when nothing was imported — sample data never beats the user's own import.
 *
 * Removing an import clears `whoop_cycles`, which reverts this client to the delegate on the
 * next sync. DailyPlanSync ignores a mock delegate's sample feed while sample data is off.
 */
class LocalFirstWhoopClient(
    private val delegate: WhoopClient,
    private val cycleDao: WhoopCycleDao,
) : WhoopClient {

    /**
     * Reflects the source of the LAST fetch; real imported data is never labeled sample.
     * Until the first fetch of a process this reports the delegate's value — acceptable because
     * MainViewModel syncs on launch and the UI's primary flag rides on the plan's own isMock.
     */
    @Volatile
    private var lastServedImported = false

    override val isMock: Boolean
        get() = if (lastServedImported) false else delegate.isMock

    override suspend fun fetchRecentDays(days: Int): List<WhoopSnapshot> = fetchWithSource(days).readings

    override suspend fun fetchWithSource(days: Int): WhoopFetch {
        val live = if (delegate.isMock || !delegate.canFetch) null else runCatching { delegate.fetchRecentDays(days) }
        live?.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        live?.getOrNull()?.takeIf { it.isNotEmpty() }?.let {
            lastServedImported = false
            return WhoopFetch(it, WhoopSource.LIVE)
        }
        val imported = cycleDao.latestCycles(days.coerceAtLeast(1))
        lastServedImported = imported.isNotEmpty()
        if (imported.isNotEmpty()) return WhoopFetch(
            imported.sortedBy { it.dateEpochDay }.map { it.toWhoopSnapshot() },
            WhoopSource.IMPORT,
            usedImportFallback = live != null,
            liveFailed = live?.isFailure == true,
        )
        // Nothing imported: a live result (or its failure) stands as it was, without a second call.
        return when {
            live != null -> WhoopFetch(live.getOrThrow(), WhoopSource.LIVE)
            delegate.isMock -> delegate.fetchWithSource(days)
            else -> WhoopFetch(emptyList(), WhoopSource.NONE)
        }
    }
}
