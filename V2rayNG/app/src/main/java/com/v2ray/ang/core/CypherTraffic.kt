package com.v2ray.ang.core

import com.v2ray.ang.dto.CypherTrafficStats
import kotlin.math.ln
import kotlin.math.max

/**
 * Cypher: accumulates the core's reset-on-query outbound deltas into
 * session totals and EMA rates. Pure, so the math is unit-tested; the
 * single sampler in NotificationManager feeds it once a second.
 */
class CypherTrafficAccumulator {
    private var sessionDown = 0L
    private var sessionUp = 0L
    private var emaDown = 0.0
    private var emaUp = 0.0
    private var started = false

    fun reset() {
        sessionDown = 0
        sessionUp = 0
        emaDown = 0.0
        emaUp = 0.0
        started = false
    }

    /** [downDelta]/[upDelta] bytes since the last query, over [elapsedSeconds]. */
    fun sample(downDelta: Long, upDelta: Long, elapsedSeconds: Double): CypherTrafficStats {
        val down = max(0L, downDelta)
        val up = max(0L, upDelta)
        sessionDown += down
        sessionUp += up
        val secs = if (elapsedSeconds > 0.05) elapsedSeconds else 1.0
        val downRate = down / secs
        val upRate = up / secs
        if (!started) {
            emaDown = downRate
            emaUp = upRate
            started = true
        } else {
            emaDown += ALPHA * (downRate - emaDown)
            emaUp += ALPHA * (upRate - emaUp)
        }
        return current()
    }

    fun current(): CypherTrafficStats = CypherTrafficStats(
        downBps = emaDown.toLong(),
        upBps = emaUp.toLong(),
        sessionDownBytes = sessionDown,
        sessionUpBytes = sessionUp,
    )

    /** Rates to zero, totals frozen (stop / kill-switch blocked). */
    fun frozen(): CypherTrafficStats {
        emaDown = 0.0
        emaUp = 0.0
        return current()
    }

    companion object {
        private const val ALPHA = 0.4

        /** Speedometer ring fraction 0..1 for [bps], log scale (1 Mbps..1 Gbps). Pure. */
        fun ringFraction(bps: Long): Float {
            if (bps <= 0) return 0f
            val bits = bps * 8.0
            val min = ln(1_000_000.0)
            val maxLog = ln(1_000_000_000.0)
            return ((ln(bits) - min) / (maxLog - min)).toFloat().coerceIn(0f, 1f)
        }
    }
}
