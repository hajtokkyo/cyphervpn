package com.v2ray.ang.core

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherFingerprint
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.AetherPsiphon
import com.v2ray.ang.enums.AetherTor
import com.v2ray.ang.enums.AetherTorBridges
import com.v2ray.ang.enums.AetherTransport
import com.v2ray.ang.enums.EConfigType
import java.util.Locale

/**
 * Cypher: the post-connect hop (Psiphon or Tor) as ONE app-wide choice,
 * for every config — the built-in WARP and the owner-sent configs alike
 * (owner spec 2026-12-11: post-Psiphon for all configs; owner report
 * 2026-12-12: the toggles did nothing on the sent server).
 *
 * How it runs, per config kind:
 * - Built-in WARP (Aether profile): the choice is written onto the
 *   profile as CHAIN, so the daemon runs WARP first and Psiphon/Tor
 *   inside it, as before.
 * - Owner config (an Xray profile): [CoreConfigContextBuilder] wraps
 *   the primary outbound in a two-hop chain — a synthetic Aether
 *   profile in ONLY mode (Psiphon-only / Tor-only, no WARP) as the
 *   exit hop the app dials, and the owner profile as the entry hop
 *   the daemon dials out through (the existing chain machinery tags
 *   it exit-node and routes the daemon's upstream through it). Traffic
 *   flows device → owner server → Psiphon/Tor → internet (owner
 *   confirmed 2026-12-12): the config tunnel is established first,
 *   Psiphon/Tor connects through it and is the final exit, and the
 *   network sees only the owner server, never Psiphon/Tor.
 *
 * The choice itself lives in MMKV ([com.v2ray.ang.handler.MmkvManager]
 * post-hop mode), not on any one profile: an owner profile is replaced
 * wholesale on every server-list refresh, which used to lose the
 * toggles, and switching between WARP and an owner config must keep
 * the same choice. Psiphon and Tor never run together; turning one on
 * turns the other off. Both are off by default.
 */
object CypherPostHop {

    enum class Mode {
        NONE,
        PSIPHON,
        TOR;

        companion object {
            /** The stored mode; null (never stored) and strangers read as null so callers can migrate. */
            fun fromStored(stored: String?): Mode? = entries.firstOrNull { it.name == stored }
        }
    }

    /** The mode a profile's own CHAIN flags name (the pre-global storage, and the WARP profile's). */
    fun modeOf(profile: ProfileItem?): Mode = when {
        profile?.aetherPsiphon == AetherPsiphon.CHAIN.type -> Mode.PSIPHON
        profile?.aetherTor == AetherTor.CHAIN.type -> Mode.TOR
        else -> Mode.NONE
    }

    /** Writes [mode] onto the built-in WARP profile as its CHAIN flags; the other hop is cleared. */
    fun applyToWarp(profile: ProfileItem, mode: Mode) {
        profile.aetherPsiphon = if (mode == Mode.PSIPHON) AetherPsiphon.CHAIN.type else null
        profile.aetherTor = if (mode == Mode.TOR) AetherTor.CHAIN.type else null
    }

    /**
     * The synthetic Aether profile that carries [mode] in front of an
     * owner config: Psiphon-only or Tor-only, no WARP tunnel of its
     * own. Null for [Mode.NONE]. The bundled Psiphon server list stays
     * on, as in the WARP profile's CHAIN mode. Tor bridges are NEVER
     * here (owner decision 2026-12-12): Tor dials out through the
     * owner server, whose exit is abroad where plain Tor works, and
     * bridge fetching / pluggable-transport dialing is not guaranteed
     * to follow the upstream route.
     */
    fun syntheticProfile(mode: Mode): ProfileItem? = when (mode) {
        Mode.NONE -> null
        Mode.PSIPHON -> ProfileItem.create(EConfigType.AETHER).apply {
            remarks = "Cypher Psiphon"
            aetherPsiphon = AetherPsiphon.ONLY.type
        }
        Mode.TOR -> ProfileItem.create(EConfigType.AETHER).apply {
            remarks = "Cypher Tor"
            aetherTor = AetherTor.ONLY.type
            aetherTorBridges = AetherTorBridges.NEVER.type
        }
    }

    /**
     * Whether [profile] takes the synthetic hop in front of it: a plain
     * Xray profile (an owner config) with a hop chosen. The built-in
     * WARP carries the hop itself as CHAIN; complex types (group,
     * chain, custom) are not owner configs and keep their own shape.
     */
    fun shouldWrap(profile: ProfileItem, mode: Mode): Boolean =
        mode != Mode.NONE && profile.configType !in COMPLEX_TYPES

    /**
     * Whether a home-screen hop switch can be flipped right now (owner
     * order 2026-12-13: Tor and Psiphon are selectable BEFORE connecting,
     * not only after). Disconnected, connected, and the failed/blocked
     * escape state all allow it: the stored mode is read when the next
     * connection is built (WARP CHAIN flags / the synthetic wrap), and
     * flipping it while connected restarts into the change. Only a
     * connect already in flight locks the switches — its profile is
     * already built, so a flip then would show a hop the session does
     * not carry — and a restart already applying a flip.
     */
    fun homeSwitchEnabled(connecting: Boolean, applying: Boolean): Boolean =
        !connecting && !applying

    private val COMPLEX_TYPES = setOf(
        EConfigType.AETHER,
        EConfigType.CUSTOM,
        EConfigType.POLICYGROUP,
        EConfigType.PROXYCHAIN,
        EConfigType.CUSTOM_OUTBOUND,
    )

    /**
     * The truthful protocol line for the home screen: the selected
     * config's real protocol (never a hardcoded MASQUE — owner report
     * 2026-12-12), plus the post hop when one is on. Only the protocol
     * family, transport and security are named; no address, SNI, host
     * or key of an owner config is ever shown.
     */
    fun protocolLabel(profile: ProfileItem?, mode: Mode): String {
        val base = when {
            profile == null -> "MASQUE + h2 · Firefox"
            profile.configType == EConfigType.AETHER -> aetherLabel(profile)
            else -> xrayLabel(profile)
        }
        return when (mode) {
            Mode.NONE -> base
            Mode.PSIPHON -> "$base + Psiphon"
            Mode.TOR -> "$base + Tor"
        }
    }

    private fun aetherLabel(profile: ProfileItem): String {
        val protocol = AetherProtocol.fromString(profile.aetherProtocol)
        val name = when (protocol) {
            AetherProtocol.MASQUE -> "MASQUE"
            AetherProtocol.WIREGUARD -> "WireGuard"
            AetherProtocol.GOOL -> "WARP-in-WARP"
            AetherProtocol.MIM -> "MASQUE-in-MASQUE"
            AetherProtocol.WG_OVER_MASQUE -> "WireGuard over MASQUE"
        }
        val parts = mutableListOf(name)
        if (protocol.overMasque) {
            parts += AetherTransport.fromString(profile.aetherTransport).type
            val fingerprint = AetherFingerprint.fromString(profile.aetherFingerprint)
            parts += fingerprint.name.lowercase(Locale.US).replaceFirstChar { it.uppercase(Locale.US) }
        }
        // The chosen exit country, when this profile carries one (the
        // built-in WARP with a country selected): the code is part of
        // the truth of the path, and the post hop appended by the caller
        // is still named as the final exit above it. An owner config
        // never reaches here, so a stored country is never claimed for it.
        CypherExitCountry.selectionOf(profile).code?.let { parts += it }
        return parts.joinToString(" · ").replace("MASQUE · h2", "MASQUE + h2")
    }

    private fun xrayLabel(profile: ProfileItem): String {
        val name = when (profile.configType) {
            EConfigType.VMESS -> "VMess"
            EConfigType.VLESS -> "VLESS"
            EConfigType.TROJAN -> "Trojan"
            EConfigType.SHADOWSOCKS -> "Shadowsocks"
            EConfigType.SOCKS -> "SOCKS"
            EConfigType.WIREGUARD -> "WireGuard"
            EConfigType.HYSTERIA2 -> "Hysteria2"
            EConfigType.HYSTERIA -> "Hysteria"
            EConfigType.HTTP -> "HTTP"
            EConfigType.MASQUE -> "MASQUE"
            else -> profile.configType.name
        }
        val parts = mutableListOf(name)
        networkLabel(profile.network)?.let { parts += it }
        securityLabel(profile.security)?.let { parts += it }
        return parts.joinToString(" · ")
    }

    private fun networkLabel(network: String?): String? =
        when (network?.trim()?.lowercase(Locale.US)) {
            null, "", "tcp", "raw", "none" -> null
            "ws" -> "WS"
            "grpc" -> "gRPC"
            "xhttp" -> "XHTTP"
            "httpupgrade" -> "HTTPUpgrade"
            "kcp" -> "KCP"
            "quic" -> "QUIC"
            "h2", "http" -> "H2"
            else -> network.trim().uppercase(Locale.US)
        }

    private fun securityLabel(security: String?): String? =
        when (security?.trim()?.lowercase(Locale.US)) {
            null, "", "none" -> null
            "tls" -> "TLS"
            "reality" -> "REALITY"
            else -> security.trim().uppercase(Locale.US)
        }
}
