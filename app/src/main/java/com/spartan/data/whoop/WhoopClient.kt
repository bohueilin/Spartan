package com.spartan.data.whoop

import com.spartan.domain.model.WhoopSnapshot

/**
 * The seam Spartan depends on for wearable data. Implementations:
 *  - [MockWhoopClient]  — clearly-labeled sample data; the default when no credentials exist.
 *  - [RealWhoopClient]  — Phase-2 OAuth2 + REST against the WHOOP Developer API.
 *
 * Returning normalized [WhoopSnapshot]s (not raw WHOOP DTOs) keeps everything above this
 * boundary wearable-agnostic, so additional wearables can be added as new WhoopClient-style
 * adapters without touching the coaching engine or UI.
 */
interface WhoopClient {
    /** A real provider can decline a fetch before any network request, e.g. while signed out. */
    val canFetch: Boolean get() = true

    /** Most recent [days] of data, oldest first, today last. May be empty if unavailable. */
    suspend fun fetchRecentDays(days: Int = 7): List<WhoopSnapshot>

    /** Whether this client is serving mock/sample data (surfaced in the UI for honesty). */
    val isMock: Boolean

    /** Return provenance with this response so two concurrent refreshes cannot swap labels. */
    suspend fun fetchWithSource(days: Int): WhoopFetch {
        if (!canFetch) return WhoopFetch(emptyList(), WhoopSource.NONE)
        val readings = fetchRecentDays(days)
        return WhoopFetch(readings, if (isMock) WhoopSource.SAMPLE else WhoopSource.LIVE)
    }
}

enum class WhoopSource { NONE, SAMPLE, IMPORT, LIVE }

data class WhoopFetch(
    val readings: List<WhoopSnapshot>,
    val source: WhoopSource,
    val usedImportFallback: Boolean = false,
    val liveFailed: Boolean = false,
)
