package com.v2ray.ang.core

import com.v2ray.ang.core.CypherExitCountry.Kind
import com.v2ray.ang.core.CypherExitCountry.Selection
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.AetherTransport
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The exit-country menu's pure rules: storage, menu order, profile shape, fallback. */
class CypherExitCountryTest {

    private fun warp() = ProfileItem.create(EConfigType.AETHER).apply {
        remarks = "Cypher WARP"
        server = "162.159.197.3"
        serverPort = "443"
        aetherWiwOuter = "outer.example"
        aetherWiwInner = "inner.example"
        aetherCommand = "--protocol masque"
        aetherExitNode = "exit.example"
        aetherMasqueSni = "chatgpt.com,chess.com"
        aetherFingerprint = "firefox"
    }

    @Test
    fun storedSelectionsRoundTripAndStrangersReadAsAuto() {
        assertEquals("AUTO", CypherExitCountry.AUTO.stored)
        assertEquals("H2:NL", Selection(Kind.H2, "NL").stored)
        assertEquals("H3:DE", Selection(Kind.H3, "DE").stored)

        assertEquals(CypherExitCountry.AUTO, CypherExitCountry.fromStored(null))
        assertEquals(CypherExitCountry.AUTO, CypherExitCountry.fromStored(""))
        assertEquals(CypherExitCountry.AUTO, CypherExitCountry.fromStored("AUTO"))
        assertEquals(Selection(Kind.H2, "GB"), CypherExitCountry.fromStored(" h2:gb "))
        assertEquals(Selection(Kind.H3, "DE"), CypherExitCountry.fromStored("H3:DE"))

        // An h2 country the core has no NAT64 for, and malformed values,
        // never become a menu selection the core would refuse.
        assertEquals(CypherExitCountry.AUTO, CypherExitCountry.fromStored("H2:DE"))
        assertEquals(CypherExitCountry.AUTO, CypherExitCountry.fromStored("H3:DEU"))
        assertEquals(CypherExitCountry.AUTO, CypherExitCountry.fromStored("H3:"))
        assertEquals(CypherExitCountry.AUTO, CypherExitCountry.fromStored("country"))
    }

    @Test
    fun h3CountriesAreExactlyTheRealRegionsWithGermanyFirst() {
        assertEquals(
            listOf("DE", "AT", "CH", "NL"),
            CypherExitCountry.h3Countries(listOf("nl", "CH", "de", "AT", "NL", "bad", "D", "")),
        )
        assertEquals(listOf("AT", "CH"), CypherExitCountry.h3Countries(listOf("CH", "at")))
        assertTrue(CypherExitCountry.h3Countries(emptyList()).isEmpty())
    }

    @Test
    fun flagEmojiIsTheRegionalIndicatorPair() {
        assertEquals("🇩🇪", CypherExitCountry.flagEmoji("DE"))
        assertEquals("🇳🇱", CypherExitCountry.flagEmoji("NL"))
        assertEquals("🇬🇧", CypherExitCountry.flagEmoji("GB"))
        assertEquals("", CypherExitCountry.flagEmoji(null))
        assertEquals("", CypherExitCountry.flagEmoji("de"))
        assertEquals("", CypherExitCountry.flagEmoji("DEU"))
    }

    @Test
    fun menuOrderIsAutoThenH2ThenH3() {
        assertEquals(
            listOf(
                CypherExitCountry.AUTO,
                Selection(Kind.H2, "NL"),
                Selection(Kind.H2, "GB"),
                Selection(Kind.H2, "FI"),
                Selection(Kind.H2, "US"),
                Selection(Kind.H3, "DE"),
                Selection(Kind.H3, "AT"),
            ),
            CypherExitCountry.menuSelections(listOf("AT", "DE")),
        )
    }

    @Test
    fun autoAppliesTheOriginalMasqueH2Shape() {
        val profile = warp().apply {
            aetherProtocol = AetherProtocol.WG_OVER_MASQUE.type
            aetherTransport = AetherTransport.HTTP3.type
            aetherNat64 = "NL"
            aetherHandshakeVia = "DE"
            aetherExitLoc = "DE"
        }
        CypherExitCountry.applyToWarp(profile, CypherExitCountry.AUTO)

        assertEquals(AetherProtocol.MASQUE.type, profile.aetherProtocol)
        assertEquals(AetherTransport.HTTP2.type, profile.aetherTransport)
        assertNull(profile.aetherNat64)
        assertNull(profile.aetherHandshakeVia)
        assertNull(profile.aetherExitLoc)
        assertEquals(CypherExitCountry.AUTO, CypherExitCountry.selectionOf(profile))
        assertPinsCleared(profile)
    }

    @Test
    fun h2AppliesGoolWithNat64AndExitCountry() {
        val profile = warp()
        val selection = Selection(Kind.H2, "FI")
        CypherExitCountry.applyToWarp(profile, selection)

        assertEquals(AetherProtocol.WG_OVER_MASQUE.type, profile.aetherProtocol)
        assertEquals(AetherTransport.HTTP2.type, profile.aetherTransport)
        assertEquals("FI", profile.aetherNat64)
        assertNull(profile.aetherHandshakeVia)
        assertEquals("FI", profile.aetherExitLoc)
        assertEquals(selection, CypherExitCountry.selectionOf(profile))
        assertPinsCleared(profile)
    }

    @Test
    fun h3AppliesMasqueWithHandshakeViaAndExitCountry() {
        val profile = warp()
        val selection = Selection(Kind.H3, "DE")
        CypherExitCountry.applyToWarp(profile, selection)

        assertEquals(AetherProtocol.MASQUE.type, profile.aetherProtocol)
        assertEquals(AetherTransport.HTTP3.type, profile.aetherTransport)
        assertNull(profile.aetherNat64)
        assertEquals("DE", profile.aetherHandshakeVia)
        assertEquals("DE", profile.aetherExitLoc)
        assertEquals(selection, CypherExitCountry.selectionOf(profile))
        assertPinsCleared(profile)
    }

    private fun assertPinsCleared(profile: ProfileItem) {
        // Stale endpoint pins, a hand-written command, or an exit-node
        // must never bypass the country the menu names. The SNI list and
        // fingerprint belong to their owners and stay.
        assertNull(profile.server)
        assertNull(profile.serverPort)
        assertNull(profile.aetherWiwOuter)
        assertNull(profile.aetherWiwInner)
        assertNull(profile.aetherCommand)
        assertNull(profile.aetherExitNode)
        assertEquals("chatgpt.com,chess.com", profile.aetherMasqueSni)
        assertEquals("firefox", profile.aetherFingerprint)
    }

    @Test
    fun selectionOfIgnoresStaleOrInvalidFields() {
        assertEquals(CypherExitCountry.AUTO, CypherExitCountry.selectionOf(null))

        val staleNat64 = warp().apply {
            aetherProtocol = AetherProtocol.MASQUE.type
            aetherTransport = AetherTransport.HTTP2.type
            aetherNat64 = "NL"
        }
        assertEquals(CypherExitCountry.AUTO, CypherExitCountry.selectionOf(staleNat64))

        val unknownNat64 = warp().apply {
            aetherProtocol = AetherProtocol.WG_OVER_MASQUE.type
            aetherTransport = AetherTransport.HTTP2.type
            aetherNat64 = "DE"
        }
        assertEquals(CypherExitCountry.AUTO, CypherExitCountry.selectionOf(unknownNat64))

        val h2Handshake = warp().apply {
            aetherProtocol = AetherProtocol.MASQUE.type
            aetherTransport = AetherTransport.HTTP2.type
            aetherHandshakeVia = "DE"
        }
        assertEquals(CypherExitCountry.AUTO, CypherExitCountry.selectionOf(h2Handshake))
    }

    @Test
    fun quickReconnectIsKeptOnlyForTheLastVerifiedSelection() {
        val nl = Selection(Kind.H2, "NL")
        val de = Selection(Kind.H3, "DE")

        // Existing installs have no last-verified record: their previous
        // verified state was auto, so only auto may reuse the gateway.
        assertTrue(CypherExitCountry.quickReconnectAllowed(CypherExitCountry.AUTO, null))
        assertFalse(CypherExitCountry.quickReconnectAllowed(nl, null))

        assertTrue(CypherExitCountry.quickReconnectAllowed(nl, nl))
        assertFalse(CypherExitCountry.quickReconnectAllowed(de, nl))
        assertFalse(CypherExitCountry.quickReconnectAllowed(CypherExitCountry.AUTO, nl))
    }

    @Test
    fun validityMenuAndFallbackRules() {
        assertTrue(CypherExitCountry.isValidSelection(CypherExitCountry.AUTO))
        assertFalse(CypherExitCountry.isValidSelection(Selection(Kind.AUTO, "NL")))
        assertTrue(CypherExitCountry.isValidSelection(Selection(Kind.H2, "US")))
        assertFalse(CypherExitCountry.isValidSelection(Selection(Kind.H2, "DE")))
        assertTrue(CypherExitCountry.isValidSelection(Selection(Kind.H3, "DE")))
        assertFalse(CypherExitCountry.isValidSelection(Selection(Kind.H3, "de")))

        assertTrue(CypherExitCountry.menuEnabled(ready = true, connecting = false, applying = false))
        assertFalse(CypherExitCountry.menuEnabled(ready = false, connecting = false, applying = false))
        assertFalse(CypherExitCountry.menuEnabled(ready = true, connecting = true, applying = false))
        assertFalse(CypherExitCountry.menuEnabled(ready = true, connecting = false, applying = true))

        val de = Selection(Kind.H3, "DE")
        assertTrue(
            CypherExitCountry.showAutoFallback(
                selection = de,
                failedSelection = de,
                ownerSelected = false,
                connected = false,
                connecting = false,
                connectFailed = true,
                killSwitchBlocked = false,
            ),
        )
        assertTrue(
            CypherExitCountry.showAutoFallback(
                selection = de,
                failedSelection = de,
                ownerSelected = false,
                connected = false,
                connecting = false,
                connectFailed = false,
                killSwitchBlocked = true,
            ),
        )
        // A changed selection, an owner config, a live/connecting tunnel,
        // or no failure at all never shows the escape for this country.
        assertFalse(
            CypherExitCountry.showAutoFallback(
                de, Selection(Kind.H2, "NL"), false, false, false, true, false,
            ),
        )
        assertFalse(
            CypherExitCountry.showAutoFallback(de, de, true, false, false, true, false),
        )
        assertFalse(
            CypherExitCountry.showAutoFallback(de, de, false, true, false, true, false),
        )
        assertFalse(
            CypherExitCountry.showAutoFallback(de, de, false, false, true, true, false),
        )
        assertFalse(
            CypherExitCountry.showAutoFallback(de, de, false, false, false, false, false),
        )
        assertFalse(
            CypherExitCountry.showAutoFallback(
                CypherExitCountry.AUTO, CypherExitCountry.AUTO, false, false, false, true, false,
            ),
        )
    }
}
