package com.supernova.launcher.search

import com.supernova.launcher.runLogged
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// Two-tier fan-out for the global search overlay. The immediate tier (apps,
// calculator, web fallback) runs synchronously on the caller so
// every keystroke paints without a frame of latency; the async tier
// (shortcuts, contacts - binder and content-provider backed) runs in a
// cancel-and-restart coroutine and re-delivers the merged list. A new query
// cancels the previous async pass; a stale pass that already finished is
// dropped by the generation check on the main dispatcher.
@Suppress("LongParameterList")
class SearchOrchestrator(
    private val immediateProviders: List<SearchProvider>,
    private val asyncProviders: List<SearchProvider>,
    private val scope: CoroutineScope,
    private val backgroundDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main,
    // Per-provider enable flags, keyed by SearchProvider.id; the controller
    // backs this with the search prefs.
    private val isEnabled: (String) -> Boolean = { true },
    private val timing: SearchTiming = SearchTiming()
) {

    private var asyncJob: Job? = null
    private var generation = 0

    // Must be called from the main thread (the generation guard relies on
    // callbacks and searches sharing the main dispatcher).
    fun search(
        query: String,
        bang: LocalBang? = null,
        onResults: (List<SearchResult>) -> Unit
    ) {
        asyncJob?.cancel()
        generation++
        val startedGeneration = generation

        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onResults(emptyList())
            return
        }

        val allowed: (String) -> Boolean = { id ->
            if (bang != null) id in bang.providers else isEnabled(id)
        }
        val immediate = collect(immediateProviders, trimmed, allowed)
        val immediateResults = sectioned(immediate)
        onResults(immediateResults)

        val active = asyncProviders.filter { allowed(it.id) }
        if (active.isEmpty()) return
        asyncJob = scope.launch(backgroundDispatcher) {
            // The immediate tier has already painted. Give the user a beat
            // to finish the word before waking binder/content providers; a
            // new keystroke cancels this job before it gets here.
            if (timing.debounceMs > 0) delay(timing.debounceMs)
            ensureActive()
            val async = active.map { provider ->
                async {
                    withTimeoutOrNull(timing.providerTimeoutMs) {
                        runLogged("search provider") { provider.search(trimmed) }.getOrDefault(emptyList())
                    } ?: emptyList()
                }
            }.awaitAll().flatten()
            ensureActive()
            if (async.isEmpty()) return@launch
            val merged = sectioned((immediate + async).distinct())
            withContext(mainDispatcher) {
                if (generation == startedGeneration && merged != immediateResults) {
                    onResults(merged)
                }
            }
        }
    }

    fun cancel() {
        asyncJob?.cancel()
        asyncJob = null
        // Orphans any async pass already past its ensureActive check.
        generation++
    }

    private fun collect(
        providers: List<SearchProvider>,
        query: String,
        allowed: (String) -> Boolean
    ): List<SearchResult> =
        providers.filter { allowed(it.id) }.flatMap { provider ->
            runLogged("search provider") { provider.search(query) }.getOrDefault(emptyList())
        }

    // Stable sort groups results into display sections regardless of which
    // tier produced them, keeping each provider's own ordering within a group.
    private fun sectioned(results: List<SearchResult>): List<SearchResult> =
        results.sortedBy(::sectionRank)

    private fun sectionRank(result: SearchResult): Int = when (result) {
        is SearchResult.Command -> 0
        is SearchResult.Calculation -> 0
        is SearchResult.App -> 1
        is SearchResult.Card -> 2
        is SearchResult.Folder -> 3
        is SearchResult.Shortcut -> 4
        is SearchResult.Contact -> 5
        is SearchResult.Web -> 6
        is SearchResult.ProviderChips -> 7
    }

    data class SearchTiming(
        val debounceMs: Long = 60L,
        val providerTimeoutMs: Long = 1_500L
    )
}
