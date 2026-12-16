package com.v2ray.ang.core

import com.v2ray.ang.enums.AetherScanMode

/**
 * Cypher: the escalating attempts of one connect, decided as pure data so the
 * choice is unit-testable without a service. The reason for a ladder: the
 * Balanced scan only verifies handshake + UDP datagrams, so a gateway that
 * passes it can still carry no TCP, and the app's exit check is the only
 * data-plane validation. When the check fails, including a chosen exit
 * country that could not be confirmed, the next attempt re-scans with the
 * core's own real-traffic verification instead of stopping at once.
 *
 * The attempts run serially, one daemon at a time, and never race two tunnels
 * on one WARP identity. Attempt 1 is the current fast path, unchanged. Each
 * later attempt keeps the same SNI candidate order first (isolating the
 * variable: only the scan changes), and only the last attempt rotates the
 * candidate list so another name leads it.
 */
object CypherConnectLadder {
    /** The connect gives up after this many attempts. */
    const val MAX_ATTEMPTS = 3

    /** One attempt: which scan the daemon runs, and whether it may reuse lastconn. */
    data class Attempt(
        /** 1-based, for the log and the status line. */
        val number: Int,
        /** The scan mode the daemon runs for this attempt. */
        val scanMode: AetherScanMode,
        /**
         * Whether the daemon may reconnect quickly to the gateway it last used.
         * A quick reconnect only re-verifies with the datagram check, which the
         * dead gateway passes, so every attempt after the first forces a fresh
         * scan instead of reusing it.
         */
        val quickReconnect: Boolean,
        /** Whether to rotate the SNI candidate list for this attempt, so another name leads. */
        val rotatedSni: Boolean,
    )

    /** The first attempt: Balanced scan, quick reconnect, the current fast path. */
    fun first(): Attempt = Attempt(
        number = 1,
        scanMode = AetherScanMode.BALANCED,
        quickReconnect = true,
        rotatedSni = false,
    )

    /**
     * The attempt after [attemptNumber], or null when the ladder is exhausted.
     * Attempt 2 switches to the ironclad scan, a real HTTP request through a
     * full netstack over a fresh MASQUE tunnel per candidate, the exact path
     * the exit check exercises, so a gateway that passes datagrams but
     * carries no TCP fails the probe and is excluded. Attempt 3 repeats the
     * ironclad scan with the SNI candidate list rotated, in case the leading
     * name itself is the variable that changed.
     */
    fun next(attemptNumber: Int): Attempt? = when (attemptNumber) {
        1 -> Attempt(
            number = 2,
            scanMode = AetherScanMode.IRONCLAD,
            quickReconnect = false,
            rotatedSni = false,
        )
        2 -> Attempt(
            number = 3,
            scanMode = AetherScanMode.IRONCLAD,
            quickReconnect = false,
            rotatedSni = true,
        )
        else -> null
    }
}
