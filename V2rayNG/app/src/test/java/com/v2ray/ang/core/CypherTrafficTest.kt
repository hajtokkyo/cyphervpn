package com.v2ray.ang.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CypherTrafficTest {
    @Test
    fun accumulatorTotalsAndEma() {
        val acc = CypherTrafficAccumulator()
        val first = acc.sample(1000, 500, 1.0)
        assertEquals(1000, first.downBps)
        assertEquals(500, first.upBps)
        assertEquals(1000, first.sessionDownBytes)
        val second = acc.sample(0, 0, 1.0)
        assertEquals(1000, second.sessionDownBytes)
        assertTrue(second.downBps in 1..999)
        val frozen = acc.frozen()
        assertEquals(0, frozen.downBps)
        assertEquals(1000, frozen.sessionDownBytes)
    }

    @Test
    fun ringFractionIsLogScale() {
        assertEquals(0f, CypherTrafficAccumulator.ringFraction(0))
        assertTrue(CypherTrafficAccumulator.ringFraction(125_000) < 0.1f)
        assertTrue(CypherTrafficAccumulator.ringFraction(12_500_000) > 0.4f)
        assertEquals(1f, CypherTrafficAccumulator.ringFraction(1_000_000_000))
    }
}
