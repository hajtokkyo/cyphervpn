package com.v2ray.ang.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CypherLogTest {

    @Test
    fun formatLinePutsTheTimestampFirst() {
        assertEquals(
            "[2026-12-11 16:40:02] WARP keys fetched",
            CypherLog.formatLine("2026-12-11 16:40:02", "WARP keys fetched")
        )
    }

    @Test
    fun trimLinesKeepsEverythingUnderTheCap() {
        val lines = listOf("a", "b", "c")
        assertEquals(lines, CypherLog.trimLines(lines, 500))
    }

    @Test
    fun trimLinesKeepsOnlyTheNewestLinesOverTheCap() {
        val lines = (1..7).map { "line $it" }
        assertEquals(
            listOf("line 4", "line 5", "line 6", "line 7"),
            CypherLog.trimLines(lines, 4)
        )
    }

    @Test
    fun trimLinesKeepsOrder() {
        val lines = (1..600).map { "line $it" }
        val kept = CypherLog.trimLines(lines, CypherLog.MAX_LINES)
        assertEquals(CypherLog.MAX_LINES, kept.size)
        assertEquals("line 101", kept.first())
        assertEquals("line 600", kept.last())
    }
}
