package com.v2ray.ang.core

import com.v2ray.ang.enums.AetherScanMode
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CypherConnectLadderTest {

    @Test
    fun firstAttemptIsTheCurrentFastPath() {
        val attempt = CypherConnectLadder.first()
        assertEquals(1, attempt.number)
        assertEquals(AetherScanMode.BALANCED, attempt.scanMode)
        assertTrue(attempt.quickReconnect)
        assertFalse(attempt.rotatedSni)
    }

    @Test
    fun secondAttemptIsIroncladWithoutQuickReconnect() {
        // The Balanced scan only verifies handshake + UDP datagrams, so a
        // gateway that passes it can still carry no TCP; the second attempt
        // re-scans with the core's real-traffic verification and must not
        // reuse the dead gateway through a quick reconnect.
        val attempt = CypherConnectLadder.next(1)
        assertEquals(2, attempt?.number)
        assertEquals(AetherScanMode.IRONCLAD, attempt?.scanMode)
        assertFalse(attempt?.quickReconnect ?: true)
        assertFalse(attempt?.rotatedSni ?: true)
    }

    @Test
    fun thirdAttemptIsIroncladWithARotatedSniList() {
        // Only the last attempt rotates the SNI candidate list, so the first
        // two isolate the scan as the variable that changed.
        val attempt = CypherConnectLadder.next(2)
        assertEquals(3, attempt?.number)
        assertEquals(AetherScanMode.IRONCLAD, attempt?.scanMode)
        assertFalse(attempt?.quickReconnect ?: true)
        assertTrue(attempt?.rotatedSni ?: false)
    }

    @Test
    fun ladderEndsAfterThreeAttempts() {
        assertNull(CypherConnectLadder.next(3))
        assertNull(CypherConnectLadder.next(4))
        assertEquals(3, CypherConnectLadder.MAX_ATTEMPTS)
    }
}
