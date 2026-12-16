package com.v2ray.ang.core

import com.v2ray.ang.handler.SpeedtestManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Cypher: ping to each SNI host — a plain TCP connect to host:443 (DNS
 * included), NOT a tunnel measurement and never shown as one. Parallel,
 * capped, session-cached; a failure is a failure, never an invented number.
 */
object CypherSniPing {
    sealed interface Result {
        data object Loading : Result
        data class Ok(val ms: Long) : Result
        data object Failed : Result
    }

    private val _results = MutableStateFlow<Map<String, Result>>(emptyMap())
    val results: StateFlow<Map<String, Result>> = _results.asStateFlow()

    private var job: Job? = null
    private const val TIMEOUT_MS = 1800
    private const val MAX_PARALLEL = 8
    private const val AUTO_TIMEOUT_MS = 1200
    private const val AUTO_MAX_PARALLEL = 12
    private const val AUTO_BUDGET_MS = 3_000L

    /** Probes [hosts]; cached results are kept unless [force]. Cancel with [cancel]. */
    fun probe(scope: CoroutineScope, hosts: List<String>, force: Boolean = false) {
        val todo = hosts.filter { force || _results.value[it] !is Result.Ok }
        if (todo.isEmpty()) return
        _results.value = _results.value + todo.associateWith { Result.Loading }
        job?.cancel()
        job = scope.launch {
            val gate = Semaphore(MAX_PARALLEL)
            todo.forEach { host ->
                launch {
                    gate.withPermit {
                        val ms = withContext(Dispatchers.IO) {
                            SpeedtestManager.socketConnectTime(host, 443, TIMEOUT_MS)
                        }
                        _results.value = _results.value + (host to if (ms >= 0) Result.Ok(ms) else Result.Failed)
                    }
                }
            }
        }
    }

    /**
     * Amendment (owner 2026-12-15): SNI auto = best ping. Probes every
     * host in parallel under a hard time budget and returns the
     * lowest-pinging host with its measured ms, or null when none
     * answered in time (caller falls back to list order; the connect
     * ladder rotation still applies if the best then fails). Results
     * also land in [results], so the SNI picker shows the same numbers.
     */
    suspend fun bestByPing(hosts: List<String>): Pair<String, Long>? {
        val list = CypherSni.sanitized(hosts)
        if (list.isEmpty()) return null
        val gate = Semaphore(AUTO_MAX_PARALLEL)
        val measured = withTimeoutOrNull(AUTO_BUDGET_MS) {
            coroutineScope {
                list.map { host ->
                    async {
                        gate.withPermit {
                            val ms = withContext(Dispatchers.IO) {
                                SpeedtestManager.socketConnectTime(host, 443, AUTO_TIMEOUT_MS)
                            }
                            host to ms
                        }
                    }
                }.map { it.await() }
            }
        }
        val answers = (measured ?: emptyList()).filter { it.second >= 0 }
        if (answers.isNotEmpty()) {
            _results.value = _results.value + answers.associate { (host, ms) -> host to Result.Ok(ms) }
        }
        return answers.minByOrNull { it.second }
    }

    /** Best host among already-measured [results] for [hosts], or null. Pure. */
    fun bestKnown(hosts: List<String>): Pair<String, Long>? =
        hosts.mapNotNull { host ->
            (_results.value[host] as? Result.Ok)?.let { host to it.ms }
        }.minByOrNull { it.second }

    fun cancel() {
        job?.cancel()
        job = null
        // Loading entries never finished; drop them so a reopen re-probes.
        _results.value = _results.value.filterValues { it !is Result.Loading }
    }
}
