package com.v2ray.ang.core

import com.v2ray.ang.core.CypherPostHop.Mode
import com.v2ray.ang.dto.CoreConfigContext
import com.v2ray.ang.dto.entities.ProfileEntry
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.CoreResolvedType
import com.v2ray.ang.enums.AetherPsiphon
import com.v2ray.ang.enums.AetherTor
import com.v2ray.ang.enums.AetherTorBridges
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Post-Psiphon/Tor on every config (owner orders 2026-12-11 and
 * 2026-12-12): the app-wide mode, the synthetic hop that carries it
 * in front of an owner config, and the truthful protocol label.
 */
class CypherPostHopTest {

    private fun warp() = ProfileItem.create(EConfigType.AETHER).apply {
        remarks = "Cypher WARP"
        aetherProtocol = "masque"
        aetherTransport = "h2"
        aetherFingerprint = "firefox"
    }

    private fun ownerVless() = ProfileItem.create(EConfigType.VLESS).apply {
        remarks = "Super Tunnel 3"
        server = "example.invalid"
        serverPort = "443"
        network = "ws"
        security = "tls"
    }

    @Test
    fun storedModeRoundTripsAndStrangersMigrate() {
        assertEquals(Mode.PSIPHON, Mode.fromStored("PSIPHON"))
        assertEquals(Mode.TOR, Mode.fromStored("TOR"))
        assertEquals(Mode.NONE, Mode.fromStored("NONE"))
        // Never stored (pre-global installs) and strangers read as
        // null, so the caller migrates from the WARP profile's flags.
        assertNull(Mode.fromStored(null))
        assertNull(Mode.fromStored("chain"))
    }

    @Test
    fun modeOfReadsTheWarpChainFlags() {
        assertEquals(Mode.NONE, CypherPostHop.modeOf(warp()))
        assertEquals(
            Mode.PSIPHON,
            CypherPostHop.modeOf(warp().apply { aetherPsiphon = AetherPsiphon.CHAIN.type }),
        )
        assertEquals(
            Mode.TOR,
            CypherPostHop.modeOf(warp().apply { aetherTor = AetherTor.CHAIN.type }),
        )
        assertEquals(Mode.NONE, CypherPostHop.modeOf(null))
    }

    @Test
    fun applyToWarpWritesOneHopAndClearsTheOther() {
        val profile = warp().apply { aetherTor = AetherTor.CHAIN.type }
        CypherPostHop.applyToWarp(profile, Mode.PSIPHON)
        assertEquals(AetherPsiphon.CHAIN.type, profile.aetherPsiphon)
        assertNull(profile.aetherTor)

        CypherPostHop.applyToWarp(profile, Mode.TOR)
        assertNull(profile.aetherPsiphon)
        assertEquals(AetherTor.CHAIN.type, profile.aetherTor)

        CypherPostHop.applyToWarp(profile, Mode.NONE)
        assertNull(profile.aetherPsiphon)
        assertNull(profile.aetherTor)
    }

    @Test
    fun syntheticHopIsPsiphonOnlyOrTorOnlyWithoutWarp() {
        val psiphon = CypherPostHop.syntheticProfile(Mode.PSIPHON)!!
        assertEquals(EConfigType.AETHER, psiphon.configType)
        assertEquals(AetherPsiphon.ONLY.type, psiphon.aetherPsiphon)
        assertNull(psiphon.aetherTor)

        val tor = CypherPostHop.syntheticProfile(Mode.TOR)!!
        assertEquals(EConfigType.AETHER, tor.configType)
        assertEquals(AetherTor.ONLY.type, tor.aetherTor)
        assertNull(tor.aetherPsiphon)
        // Owner decision 2026-12-12: no bridges on the synthetic Tor
        // hop — Tor dials out through the owner server abroad.
        assertEquals(AetherTorBridges.NEVER.type, tor.aetherTorBridges)

        assertNull(CypherPostHop.syntheticProfile(Mode.NONE))
    }

    @Test
    fun ownerConfigsWrapAndWarpDoesNot() {
        // The owner report: toggles must take effect on the sent
        // server, which is a plain Xray profile.
        assertTrue(CypherPostHop.shouldWrap(ownerVless(), Mode.PSIPHON))
        assertTrue(CypherPostHop.shouldWrap(ownerVless(), Mode.TOR))
        assertFalse(CypherPostHop.shouldWrap(ownerVless(), Mode.NONE))
        // WARP carries the hop itself as CHAIN; wrapping it would run
        // two Aether cores.
        assertFalse(CypherPostHop.shouldWrap(warp(), Mode.PSIPHON))
        // Complex types are not owner configs and keep their shape.
        for (type in listOf(
            EConfigType.CUSTOM,
            EConfigType.POLICYGROUP,
            EConfigType.PROXYCHAIN,
            EConfigType.CUSTOM_OUTBOUND,
        )) {
            assertFalse(
                CypherPostHop.shouldWrap(ProfileItem.create(type), Mode.PSIPHON),
                "$type must not wrap",
            )
        }
    }

    @Test
    fun protocolLabelIsTruthfulPerConfig() {
        assertEquals(
            "MASQUE + h2 · Firefox",
            CypherPostHop.protocolLabel(warp(), Mode.NONE),
        )
        assertEquals(
            "MASQUE + h2 · Firefox + Psiphon",
            CypherPostHop.protocolLabel(warp(), Mode.PSIPHON),
        )
        // The owner report: connected via the sent server, the label
        // still said MASQUE. It must name the real protocol.
        assertEquals(
            "VLESS · WS · TLS",
            CypherPostHop.protocolLabel(ownerVless(), Mode.NONE),
        )
        assertEquals(
            "VLESS · WS · TLS + Psiphon",
            CypherPostHop.protocolLabel(ownerVless(), Mode.PSIPHON),
        )
        assertEquals(
            "VLESS · WS · TLS + Tor",
            CypherPostHop.protocolLabel(ownerVless(), Mode.TOR),
        )
    }

    @Test
    fun protocolLabelNamesTheChosenCountryAndTheFinalHop() {
        val h2 = warp().apply {
            CypherExitCountry.applyToWarp(
                this,
                CypherExitCountry.Selection(CypherExitCountry.Kind.H2, "NL"),
            )
        }
        assertEquals(
            "WireGuard over MASQUE + h2 · Firefox · NL",
            CypherPostHop.protocolLabel(h2, Mode.NONE),
        )
        assertEquals(
            "WireGuard over MASQUE + h2 · Firefox · NL + Psiphon",
            CypherPostHop.protocolLabel(h2, Mode.PSIPHON),
        )

        val h3 = warp().apply {
            CypherExitCountry.applyToWarp(
                this,
                CypherExitCountry.Selection(CypherExitCountry.Kind.H3, "DE"),
            )
        }
        assertEquals(
            "MASQUE · h3 · Firefox · DE",
            CypherPostHop.protocolLabel(h3, Mode.NONE),
        )
        assertEquals(
            "MASQUE · h3 · Firefox · DE + Tor",
            CypherPostHop.protocolLabel(h3, Mode.TOR),
        )

        // A stored WARP country is never claimed for an owner config:
        // its label stays its real protocol plus the final hop.
        assertEquals(
            "VLESS · WS · TLS + Psiphon",
            CypherPostHop.protocolLabel(ownerVless(), Mode.PSIPHON),
        )
    }

    @Test
    fun protocolLabelNamesNoConfigDetails() {
        val profile = ownerVless().apply {
            host = "secret-host.example"
            sni = "secret-sni.example"
            password = "secret-uuid"
            path = "/secret-path"
        }
        val label = CypherPostHop.protocolLabel(profile, Mode.PSIPHON)
        assertFalse(label.contains("secret"), label)
        assertFalse(label.contains("example"), label)
    }

    @Test
    fun protocolLabelCoversPlainTransports() {
        val trojan = ProfileItem.create(EConfigType.TROJAN).apply {
            network = "tcp"
            security = "tls"
        }
        assertEquals("Trojan · TLS", CypherPostHop.protocolLabel(trojan, Mode.NONE))

        val shadowsocks = ProfileItem.create(EConfigType.SHADOWSOCKS)
        assertEquals("Shadowsocks", CypherPostHop.protocolLabel(shadowsocks, Mode.NONE))

        val grpc = ProfileItem.create(EConfigType.VLESS).apply {
            network = "grpc"
            security = "reality"
        }
        assertEquals("VLESS · gRPC · REALITY", CypherPostHop.protocolLabel(grpc, Mode.NONE))
    }

    @Test
    fun wrappedOwnerConfigChainsThroughTheSyntheticHop() {
        // The exact shape CoreConfigContextBuilder builds: resolved
        // entries exit-first, synthetic hop first, owner profile as
        // the entry hop the daemon dials out through.
        for ((mode, flag) in listOf(Mode.PSIPHON to "--psiphon-only", Mode.TOR to "--tor-only")) {
            val synthetic = CypherPostHop.syntheticProfile(mode)!!
            val owner = ownerVless()
            val outbound = CoreConfigContext.ResolvedOutbound(
                tag = "proxy",
                entry = ProfileEntry("owner-guid", owner),
                resolvedEntries = listOf(
                    ProfileEntry("", synthetic),
                    ProfileEntry("owner-guid", owner),
                ),
                resolvedType = CoreResolvedType.PROXYCHAIN,
            )
            val dependency = AetherDependency.of(listOf(outbound))
            val core = (dependency as AetherDependency.Single).core
            assertTrue(flag in core.arguments, "$mode core must run $flag: ${core.arguments}")
            // Tor on an owner config never fetches or dials bridges.
            if (mode == Mode.TOR) {
                assertTrue("--no-tor-bridges" in core.arguments, core.arguments.toString())
            }
            // The daemon dials out through the owner hop (its
            // exit-node), never directly: the network sees only the
            // owner server.
            assertTrue(core.exit.hops != null, "$mode core must dial through the owner hop")
            // No MASQUE tunnel of its own in ONLY mode.
            assertFalse("--masque-sni" in core.arguments, core.arguments.toString())
        }
    }

    @Test
    fun homeSwitchesAreSelectableBeforeConnecting() {
        // Owner order 2026-12-13: Tor/Psiphon selectable before
        // connecting. Disconnected (not connecting, nothing applying)
        // and connected both allow the flip; the failed/blocked
        // escape state is the disconnected case, so turning the
        // chosen hop off there still works. Only a connect already
        // in flight (its profile is built) or a restart applying a
        // flip locks the switches.
        assertTrue(CypherPostHop.homeSwitchEnabled(connecting = false, applying = false))
        assertFalse(CypherPostHop.homeSwitchEnabled(connecting = true, applying = false))
        assertFalse(CypherPostHop.homeSwitchEnabled(connecting = false, applying = true))
        assertFalse(CypherPostHop.homeSwitchEnabled(connecting = true, applying = true))
    }

    @Test
    fun aHopChosenBeforeConnectingIsBuiltIntoTheConnection() {
        // The pre-connect selection is the stored mode, and building a
        // connection reads exactly that: WARP gets the CHAIN flags,
        // an owner config gets the synthetic ONLY hop in front of it.
        // No fake toggle: what is chosen while disconnected is what
        // the daemon runs from the start of the next connect.
        for (mode in listOf(Mode.PSIPHON, Mode.TOR)) {
            val stored = Mode.fromStored(mode.name)
            assertEquals(mode, stored)
            val warpProfile = warp()
            CypherPostHop.applyToWarp(warpProfile, stored!!)
            assertEquals(mode, CypherPostHop.modeOf(warpProfile))
            assertTrue(CypherPostHop.shouldWrap(ownerVless(), stored))
            assertTrue(CypherPostHop.syntheticProfile(stored) != null)
        }
        // And clearing it before connecting builds a plain connection.
        val warpProfile = warp()
        CypherPostHop.applyToWarp(warpProfile, Mode.NONE)
        assertEquals(Mode.NONE, CypherPostHop.modeOf(warpProfile))
        assertFalse(CypherPostHop.shouldWrap(ownerVless(), Mode.NONE))
        assertNull(CypherPostHop.syntheticProfile(Mode.NONE))
    }
}
