package com.v2ray.ang.service

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * Per-app settings (split tunneling, owner order 2026-12-12): the
 * pure decision behind CoreVpnService.configurePerAppProxy — which
 * apps the VpnService builder allows and which it disallows.
 */
class PerAppPlanTest {

    private val self = "com.cypher.sali"
    private val selected = setOf("org.telegram.messenger", "com.whatsapp")

    @Test
    fun disabledRoutesEverythingExceptCypher() {
        val plan = perAppPlan(enabled = false, bypass = false, selected = selected, selfPackage = self)
        assertEquals(emptySet<String>(), plan.allowed)
        assertEquals(setOf(self), plan.disallowed)

        val bypassPlan = perAppPlan(enabled = false, bypass = true, selected = selected, selfPackage = self)
        assertEquals(plan, bypassPlan)
    }

    @Test
    fun emptySelectionRoutesEverythingExceptCypher() {
        // Android has no "allow none" list; the screen warns about
        // this state in words instead of pretending nothing proxies.
        for (bypass in listOf(false, true)) {
            val plan = perAppPlan(enabled = true, bypass = bypass, selected = emptySet(), selfPackage = self)
            assertEquals(emptySet<String>(), plan.allowed)
            assertEquals(setOf(self), plan.disallowed)
        }
    }

    @Test
    fun allowlistRoutesOnlyTheSelectedApps() {
        val plan = perAppPlan(enabled = true, bypass = false, selected = selected, selfPackage = self)
        assertEquals(selected, plan.allowed)
        assertEquals(emptySet<String>(), plan.disallowed)
    }

    @Test
    fun allowlistNeverRoutesCypherItself() {
        val plan = perAppPlan(
            enabled = true,
            bypass = false,
            selected = selected + self,
            selfPackage = self,
        )
        assertEquals(selected, plan.allowed)
        assertEquals(emptySet<String>(), plan.disallowed)
    }

    @Test
    fun bypassRoutesEverythingExceptTheSelectedApps() {
        val plan = perAppPlan(enabled = true, bypass = true, selected = selected, selfPackage = self)
        assertEquals(emptySet<String>(), plan.allowed)
        assertEquals(selected + self, plan.disallowed)
    }
}
