package com.v2ray.ang.core

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CypherKillSwitchTest {

    @Test
    fun offSwitchStopsOnAnyDrop() {
        assertFalse(CypherKillSwitch.shouldBlockOnUnexpectedDrop(false))
        assertFalse(CypherKillSwitch.shouldBlockOnUserStop(false))
    }

    @Test
    fun onSwitchBlocksUnexpectedDrops() {
        assertTrue(CypherKillSwitch.shouldBlockOnUnexpectedDrop(true))
    }

    @Test
    fun onSwitchBlocksUserStopsToo() {
        // A kill switch that let the user leak by tapping disconnect would be a decoration.
        assertTrue(CypherKillSwitch.shouldBlockOnUserStop(true))
    }

    @Test
    fun restartAlwaysBypassesTheBlock() {
        assertTrue(CypherKillSwitch.restartBypassesBlock())
    }
}
