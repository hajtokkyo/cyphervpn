package com.v2ray.ang.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** Automatic/manual connection selection: plan, fallback and storage. */
class CypherConnectModeTest {

    @Test
    fun storedValuesRoundTripAndStrangersReadAsDefaults() {
        assertEquals(
            CypherConnectMode.Selection.AUTO,
            CypherConnectMode.Selection.fromStored(" auto "),
        )
        assertEquals(
            CypherConnectMode.Selection.MANUAL,
            CypherConnectMode.Selection.fromStored(null),
        )
        assertEquals(
            CypherConnectMode.Selection.MANUAL,
            CypherConnectMode.Selection.fromStored("sometimes"),
        )
        assertEquals(
            CypherConnectMode.Priority.SERVERS_FIRST,
            CypherConnectMode.Priority.fromStored("SERVERS_FIRST"),
        )
        assertEquals(
            CypherConnectMode.Priority.AETHER_FIRST,
            CypherConnectMode.Priority.fromStored(""),
        )
    }

    @Test
    fun manualPlanIsOnlyThePickedPath() {
        assertEquals(
            listOf(CypherHomeMode.SERVERS),
            CypherConnectMode.plan(
                CypherConnectMode.Selection.MANUAL,
                CypherConnectMode.Priority.AETHER_FIRST,
                CypherHomeMode.SERVERS,
                serversAvailable = true,
            ),
        )
    }

    @Test
    fun automaticPlanTriesPriorityThenTheOtherPath() {
        assertEquals(
            listOf(CypherHomeMode.AETHER, CypherHomeMode.SERVERS),
            CypherConnectMode.plan(
                CypherConnectMode.Selection.AUTO,
                CypherConnectMode.Priority.AETHER_FIRST,
                CypherHomeMode.SERVERS,
                serversAvailable = true,
            ),
        )
        assertEquals(
            listOf(CypherHomeMode.SERVERS, CypherHomeMode.AETHER),
            CypherConnectMode.plan(
                CypherConnectMode.Selection.AUTO,
                CypherConnectMode.Priority.SERVERS_FIRST,
                CypherHomeMode.AETHER,
                serversAvailable = true,
            ),
        )
    }

    @Test
    fun automaticPlanWithoutSentServersIsAetherOnly() {
        assertEquals(
            listOf(CypherHomeMode.AETHER),
            CypherConnectMode.plan(
                CypherConnectMode.Selection.AUTO,
                CypherConnectMode.Priority.SERVERS_FIRST,
                CypherHomeMode.AETHER,
                serversAvailable = false,
            ),
        )
    }

    @Test
    fun failureFallsBackOnceAndThenThePlanIsExhausted() {
        val plan = listOf(CypherHomeMode.AETHER, CypherHomeMode.SERVERS)
        assertEquals(
            CypherHomeMode.SERVERS,
            CypherConnectMode.nextAfterFailure(
                plan, CypherHomeMode.AETHER, setOf(CypherHomeMode.AETHER),
            ),
        )
        assertNull(
            CypherConnectMode.nextAfterFailure(
                plan,
                CypherHomeMode.SERVERS,
                setOf(CypherHomeMode.AETHER, CypherHomeMode.SERVERS),
            ),
        )
        assertNull(
            CypherConnectMode.nextAfterFailure(
                listOf(CypherHomeMode.AETHER),
                CypherHomeMode.AETHER,
                setOf(CypherHomeMode.AETHER),
            ),
        )
    }

    @Test
    fun nextUntriedServerSkipsTriedAndEndsAtNull() {
        assertEquals(
            "b",
            CypherConnectMode.nextUntriedServer(listOf("a", "b", "c"), setOf("a")),
        )
        assertNull(CypherConnectMode.nextUntriedServer(listOf("a"), setOf("a")))
        assertNull(CypherConnectMode.nextUntriedServer(emptyList(), emptySet()))
    }
}
