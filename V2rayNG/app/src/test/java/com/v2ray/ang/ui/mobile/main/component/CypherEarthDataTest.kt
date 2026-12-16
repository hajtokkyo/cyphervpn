package com.v2ray.ang.ui.mobile.main.component

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.PI
import kotlin.math.abs

/**
 * The Earth globe's pure rules: dotted continents cover every
 * continent and no open ocean, and the blue verified-country claim
 * exists only while connected with a known country.
 */
class CypherEarthDataTest {

    @Test
    fun continentsAreCoveredAndOceansAreEmpty() {
        // Thresholds sit well under the generated counts (NA 507,
        // SA 281, AF 544, EU 194, AS 1042, AU 132 at the 2.3° grid),
        // so coastline tweaks do not break them, but a lost continent
        // or a filled ocean does.
        assertTrue(CypherEarthData.landPointCountInBox(15.0, 70.0, -170.0, -50.0) > 300, "North America")
        assertTrue(CypherEarthData.landPointCountInBox(-55.0, 10.0, -82.0, -34.0) > 150, "South America")
        assertTrue(CypherEarthData.landPointCountInBox(-35.0, 37.0, -18.0, 52.0) > 300, "Africa")
        assertTrue(CypherEarthData.landPointCountInBox(36.0, 71.0, -11.0, 40.0) > 120, "Europe")
        assertTrue(CypherEarthData.landPointCountInBox(5.0, 77.0, 40.0, 180.0) > 600, "Asia")
        assertTrue(CypherEarthData.landPointCountInBox(-39.0, -10.0, 112.0, 154.0) > 80, "Australia")
        assertEquals(0, CypherEarthData.landPointCountInBox(-20.0, 20.0, -170.0, -120.0), "Pacific")
        assertEquals(0, CypherEarthData.landPointCountInBox(-30.0, 0.0, -25.0, -5.0), "South Atlantic")
        // Lightweight enough for weak phones: a few thousand dots total.
        assertTrue(CypherEarthData.landPoints.size in 2_000..4_000)
    }

    @Test
    fun likelyExitCountriesResolveWithSaneAreas() {
        for (code in listOf("NL", "GB", "FI", "US", "DE")) {
            val highlight = CypherEarthData.countryHighlight(code)
            assertNotNull(highlight, code)
            assertEquals(code, highlight!!.code)
            assertTrue(highlight.latDeg in -60.0..85.0, code)
            assertTrue(highlight.lonDeg in -180.0..180.0, code)
            assertTrue(highlight.radiusDeg in 0.5..25.0, code)
            assertTrue(CypherEarthData.highlightMask(highlight).any { it }, "$code mask")
        }
        // Broad Psiphon/Cloudflare coverage, every area usable.
        assertTrue(CypherEarthData.knownCountryCodes.size >= 90)
        for (code in CypherEarthData.knownCountryCodes) {
            val highlight = CypherEarthData.countryHighlight(code)!!
            assertTrue(highlight.radiusDeg in 0.5..25.0, code)
            assertTrue(CypherEarthData.highlightMask(highlight).any { it }, "$code mask")
        }
    }

    @Test
    fun highlightIsGatedOnConnectedAndKnownCountry() {
        assertNotNull(CypherEarthData.resolveExitHighlight(connected = true, "NL"))
        // Disconnected/connecting/failed pass connected=false: no claim.
        assertNull(CypherEarthData.resolveExitHighlight(connected = false, "NL"))
        // Connected but unverified or unknown: green continents, no country.
        assertNull(CypherEarthData.resolveExitHighlight(connected = true, null))
        assertNull(CypherEarthData.resolveExitHighlight(connected = true, ""))
        assertNull(CypherEarthData.resolveExitHighlight(connected = true, "XX"))
        assertNull(CypherEarthData.resolveExitHighlight(connected = true, "ZZZ"))
        assertNull(CypherEarthData.countryHighlight("1A"))
    }

    @Test
    fun countryCodesNormalizeAndUkAliasesToGb() {
        assertEquals("NL", CypherEarthData.normalizeCountryCode(" nl "))
        assertEquals("GB", CypherEarthData.normalizeCountryCode("UK"))
        assertEquals("GB", CypherEarthData.countryHighlight("uk")!!.code)
        assertNull(CypherEarthData.normalizeCountryCode(null))
        assertNull(CypherEarthData.normalizeCountryCode("NLD"))
    }

    @Test
    fun globeTurnsTheShortWayToTheVerifiedCountry() {
        val nl = CypherEarthData.countryHighlight("NL")!!
        val target = CypherEarthData.targetPhaseRad(nl)
        // From any starting phase the eased turn is at most half a turn.
        var phase = -PI.toFloat()
        while (phase <= PI) {
            val delta = CypherEarthData.shortestAngleDeltaRad(phase, target)
            assertTrue(abs(delta) <= PI.toFloat() + 0.001f, "phase $phase")
            phase += 0.37f
        }
        assertEquals(0f, CypherEarthData.shortestAngleDeltaRad(target, target), 0.0001f)
    }
}
