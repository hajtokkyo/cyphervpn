package com.v2ray.ang.core

/**
 * Cypher connection selection (owner order 2026-12-16): «خودکار» tries
 * the priority path first and, when that path fails, falls back to the
 * other one; «دستی» connects only through the path the user picked
 * (the Aether / sent-servers switch). The servers path in automatic
 * mode means the best measured server, with the existing failover to
 * the next server before the path itself is given up. The chain after
 * the first hop (Psiphon / Tor / user exit config) is unchanged in
 * both selections. This file is the deterministic plan only; the
 * ViewModel runs it and reports every step in the UI state, so a
 * fallback is never silent.
 */
object CypherConnectMode {

    /** خودکار (automatic fallback) or دستی (the user-picked path only). */
    enum class Selection {
        AUTO,
        MANUAL;

        val stored: String get() = name

        companion object {
            /** The stored selection; anything unknown reads as manual, the pre-existing behaviour. */
            fun fromStored(stored: String?): Selection =
                entries.firstOrNull { it.name == stored?.trim()?.uppercase() } ?: MANUAL
        }
    }

    /** Which path automatic mode tries first. */
    enum class Priority {
        AETHER_FIRST,
        SERVERS_FIRST;

        val stored: String get() = name

        /** The first path this priority tries. */
        val first: CypherHomeMode
            get() = if (this == AETHER_FIRST) CypherHomeMode.AETHER else CypherHomeMode.SERVERS

        companion object {
            /** The stored priority; anything unknown reads as Aether first. */
            fun fromStored(stored: String?): Priority =
                entries.firstOrNull { it.name == stored?.trim()?.uppercase() } ?: AETHER_FIRST
        }
    }

    /** The other path, the automatic fallback target. */
    fun other(path: CypherHomeMode): CypherHomeMode = when (path) {
        CypherHomeMode.AETHER -> CypherHomeMode.SERVERS
        CypherHomeMode.SERVERS -> CypherHomeMode.AETHER
    }

    /**
     * The ordered paths one connect tap will try. Manual is exactly the
     * picked path. Automatic is the priority path, then the other one,
     * unless the other path cannot run at all ([serversAvailable]
     * false removes the servers path: no sent server is listed, so
     * there is nothing truthful to fall back to or start from).
     */
    fun plan(
        selection: Selection,
        priority: Priority,
        manualPath: CypherHomeMode,
        serversAvailable: Boolean,
    ): List<CypherHomeMode> = when (selection) {
        Selection.MANUAL -> listOf(manualPath)
        Selection.AUTO -> {
            val ordered = listOf(priority.first, other(priority.first))
            if (serversAvailable) ordered
            else ordered.filter { it != CypherHomeMode.SERVERS }
                .ifEmpty { listOf(CypherHomeMode.AETHER) }
        }
    }

    /**
     * The next path to try after [failed] failed inside [plan], or
     * null when the plan is exhausted (manual failure, or both
     * automatic paths failed). A path is never retried in one plan.
     */
    fun nextAfterFailure(
        plan: List<CypherHomeMode>,
        failed: CypherHomeMode,
        alreadyTried: Set<CypherHomeMode>,
    ): CypherHomeMode? =
        plan.firstOrNull { it != failed && it !in alreadyTried }

    /**
     * The next sent server automatic mode should try when no ping
     * measurement exists to rank by: the first listed server that has
     * not been tried in this connect. Null when every listed server
     * was tried, which is when the servers path itself has failed.
     */
    fun nextUntriedServer(names: List<String>, tried: Set<String>): String? =
        names.firstOrNull { it !in tried }
}
