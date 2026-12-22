package com.spartan.data.whoop

import com.spartan.diagnostics.DebugLog
import com.spartan.domain.model.WhoopSnapshot
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.Duration
import java.time.Instant

/**
 * Real WHOOP Developer API client. Pulls recovery, sleep, and cycle collections for the window and
 * normalizes them via [WhoopResponseMapper] into per-day [WhoopSnapshot]s — so [WhoopMapper] and
 * everything above the client stay unchanged. Bearer auth is injected by the OkHttp interceptor
 * configured in DI. Bound only in a debug build with `USE_MOCK_WHOOP = false` and credentials;
 * release builds always use the mock client.
 *
 * Deliberately does not call `v2/activity/workout`: exercise minutes come from the WHOOP CSV import,
 * and pain/RPE adaptation comes from the user's own exercise debriefs.
 */
class RealWhoopClient(
    private val api: WhoopApi,
    private val signedIn: () -> Boolean,
    private val hasConsent: suspend () -> Boolean,
    private val mapper: WhoopResponseMapper = WhoopResponseMapper(),
) : WhoopClient {

    override val isMock: Boolean = false
    override val canFetch: Boolean get() = signedIn()

    override suspend fun fetchRecentDays(days: Int): List<WhoopSnapshot> {
        if (days <= 0 || !canFetch) return emptyList()
        val end = Instant.now()
        val start = end.minus(Duration.ofDays(days.toLong()))
        val startIso = start.toString()
        val endIso = end.toString()
        val recovery = allPages("recovery") { api.recovery(startIso, endIso, nextToken = it) } ?: return emptyList()
        val sleep = allPages("sleep") { api.sleep(startIso, endIso, nextToken = it) } ?: return emptyList()
        val cycle = allPages("cycle") { api.cycle(startIso, endIso, nextToken = it) } ?: return emptyList()
        currentCoroutineContext().ensureActive()
        if (!canFetch || !hasConsent()) return emptyList()
        return mapper.toSnapshots(recovery, sleep, cycle).takeLast(days)
    }

    /**
     * Follow next_token until blank, repeated or capped. Recheck permission between requests:
     * null means sign-out interrupted the fetch and even previously read pages must be discarded.
     */
    private suspend fun <T> allPages(name: String, fetch: suspend (String?) -> WhoopCollection<T>): List<T>? {
        val records = mutableListOf<T>()
        val seen = mutableSetOf<String>()
        var token: String? = null
        repeat(MAX_PAGES) {
            currentCoroutineContext().ensureActive()
            if (!hasConsent() || !canFetch) return null
            val page = fetch(token)
            records += page.records
            val next = page.nextToken
            if (next.isNullOrBlank() || !seen.add(next)) return records
            token = next
        }
        DebugLog.log("whoop", "$name paging capped at $MAX_PAGES pages (${records.size} records)")
        return records
    }

    companion object {
        // 25 records/page (WHOOP's max) x 10 = 250 — far above the 7-day window we sync.
        const val MAX_PAGES = 10
    }
}
