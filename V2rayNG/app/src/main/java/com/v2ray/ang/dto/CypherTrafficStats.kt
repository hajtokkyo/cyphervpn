package com.v2ray.ang.dto

import java.io.Serializable

/** Cypher: one real traffic sample from the daemon (bytes/sec EMA + session totals). */
data class CypherTrafficStats(
    val downBps: Long = 0,
    val upBps: Long = 0,
    val sessionDownBytes: Long = 0,
    val sessionUpBytes: Long = 0,
) : Serializable {
    companion object {
        val ZERO = CypherTrafficStats()
    }
}
