package com.v2ray.ang.core

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.AetherProtocol
import com.v2ray.ang.enums.AetherTransport
import java.util.Locale

/**
 * Cypher: the one-tap exit-country choice for the built-in WARP profile.
 *
 * [Kind.AUTO] is the original MASQUE + h2 path. [Kind.H2] runs gool
 * (WireGuard inside MASQUE) over h2 through a public NAT64 in one of the
 * four countries the core knows. [Kind.H3] runs MASQUE over HTTP/3 and
 * makes its handshake through Psiphon in the chosen country; the core then
 * moves the connection onto the user's own line, so the exit stays in that
 * country without Psiphon carrying the traffic.
 *
 * The choice is stored app-wide, separately from the profile, and is
 * written onto the built-in profile whenever it is provisioned or changed.
 * Owner configs never carry it: choosing a country selects Cypher WARP.
 */
object CypherExitCountry {

    enum class Kind { AUTO, H2, H3 }

    data class Selection(val kind: Kind = Kind.AUTO, val code: String? = null) {
        val stored: String get() = if (kind == Kind.AUTO) AUTO_STORED else "${kind.name}:$code"
        val isAuto: Boolean get() = kind == Kind.AUTO
    }

    val AUTO = Selection()

    /** The countries with a public NAT64 the core can use for gool over h2. */
    val H2_COUNTRIES: List<String> = listOf("NL", "GB", "FI", "US")

    private const val AUTO_STORED = "AUTO"

    /** A stored selection; absent or unrecognised values read as [AUTO]. */
    fun fromStored(stored: String?): Selection {
        val text = stored?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (text.isEmpty() || text == AUTO_STORED) return AUTO
        val kind = Kind.entries.firstOrNull { text.startsWith("${it.name}:") } ?: return AUTO
        val code = text.substringAfter(':').takeIf(::isCountryCode) ?: return AUTO
        if (kind == Kind.H2 && code !in H2_COUNTRIES) return AUTO
        return Selection(kind, code)
    }

    fun isCountryCode(code: String?): Boolean =
        code != null && code.length == 2 && code.all { it in 'A'..'Z' }

    /** The flag emoji for a two-letter [code], empty for anything else. */
    fun flagEmoji(code: String?): String {
        if (!isCountryCode(code)) return ""
        return code!!.map { letter ->
            String(Character.toChars(0x1F1E6 + (letter - 'A')))
        }.joinToString("")
    }

    /**
     * The menu's h3 countries: exactly the egress regions the bundled or
     * remembered Psiphon server list offers, de-duplicated and sorted, with
     * Germany first when present (the post's known path from Iran). No
     * country is invented when the list has not loaded yet.
     */
    fun h3Countries(regions: Collection<String>): List<String> {
        val codes = regions.map { it.trim().uppercase(Locale.ROOT) }
            .filter(::isCountryCode)
            .toSortedSet()
        return if ("DE" in codes) listOf("DE") + (codes - "DE") else codes.toList()
    }

    /** Every selectable entry, in menu order. */
    fun menuSelections(h3Regions: Collection<String>): List<Selection> =
        listOf(AUTO) +
            H2_COUNTRIES.map { Selection(Kind.H2, it) } +
            h3Countries(h3Regions).map { Selection(Kind.H3, it) }

    /**
     * Writes [selection] onto the built-in WARP [profile]. The SNI list,
     * fingerprint, scan mode, IP version and post-hop flags are the
     * provisioner's / post-hop owner's business and are left alone.
     */
    fun applyToWarp(profile: ProfileItem, selection: Selection) {
        when (selection.kind) {
            Kind.AUTO -> {
                profile.aetherProtocol = AetherProtocol.MASQUE.type
                profile.aetherTransport = AetherTransport.HTTP2.type
                profile.aetherNat64 = null
                profile.aetherHandshakeVia = null
                profile.aetherExitLoc = null
            }
            Kind.H2 -> {
                profile.aetherProtocol = AetherProtocol.WG_OVER_MASQUE.type
                profile.aetherTransport = AetherTransport.HTTP2.type
                profile.aetherNat64 = selection.code
                profile.aetherHandshakeVia = null
                profile.aetherExitLoc = selection.code
            }
            Kind.H3 -> {
                profile.aetherProtocol = AetherProtocol.MASQUE.type
                profile.aetherTransport = AetherTransport.HTTP3.type
                profile.aetherNat64 = null
                profile.aetherHandshakeVia = selection.code
                profile.aetherExitLoc = selection.code
            }
        }
        // Endpoint pins from another shape must never leak into this one:
        // the core scans for its gateway, and gool dials the endpoint its
        // inner identity names.
        profile.server = null
        profile.serverPort = null
        profile.aetherWiwOuter = null
        profile.aetherWiwInner = null
        // A hand-written command or a named exit-node would run another
        // tunnel than the country the menu names; the built-in profile
        // follows the selection alone.
        profile.aetherCommand = null
        profile.aetherExitNode = null
    }

    /** The selection a built-in profile's own fields name, for migration and labels. */
    fun selectionOf(profile: ProfileItem?): Selection {
        if (profile == null) return AUTO
        val nat64 = profile.aetherNat64?.trim()?.uppercase(Locale.ROOT)
        if (AetherProtocol.fromString(profile.aetherProtocol) == AetherProtocol.WG_OVER_MASQUE &&
            nat64 in H2_COUNTRIES
        ) {
            return Selection(Kind.H2, nat64)
        }
        val via = profile.aetherHandshakeVia?.trim()?.uppercase(Locale.ROOT)
        if (AetherProtocol.fromString(profile.aetherProtocol) == AetherProtocol.MASQUE &&
            AetherTransport.fromString(profile.aetherTransport) == AetherTransport.HTTP3 &&
            isCountryCode(via)
        ) {
            return Selection(Kind.H3, via)
        }
        return AUTO
    }

    /**
     * Quick reconnect reuses the last gateway, so it is kept only when the
     * selection is the one that last verified. A changed country scans
     * fresh instead of trusting a gateway chosen for another exit.
     */
    fun quickReconnectAllowed(selection: Selection, lastVerified: Selection?): Boolean =
        selection == (lastVerified ?: AUTO)

    /** Whether [selection] is one the menu may store: auto, a known h2 country, or any h3 country code. */
    fun isValidSelection(selection: Selection): Boolean = when (selection.kind) {
        Kind.AUTO -> selection.code == null
        Kind.H2 -> selection.code in H2_COUNTRIES
        Kind.H3 -> isCountryCode(selection.code)
    }

    /**
     * Whether the country menu can be changed right now. Before connecting
     * and while connected it can (a connected change restarts into it, like
     * the Psiphon/Tor switches); a connect already in flight has its
     * profile built, so it locks, as does a restart already applying one.
     */
    fun menuEnabled(ready: Boolean, connecting: Boolean, applying: Boolean): Boolean =
        ready && !connecting && !applying

    /**
     * Whether the clear «connect with auto» escape belongs on screen: the
     * country that actually failed (or dropped into the kill-switch
     * blocked state) is still the selected one, Cypher WARP is the
     * selected config, and nothing is connected or connecting. A failure
     * of an owner config never shows it, and changing the selection
     * clears the snapshot instead of blaming the new country.
     */
    fun showAutoFallback(
        selection: Selection,
        failedSelection: Selection?,
        ownerSelected: Boolean,
        connected: Boolean,
        connecting: Boolean,
        connectFailed: Boolean,
        killSwitchBlocked: Boolean,
    ): Boolean =
        !selection.isAuto &&
            failedSelection == selection &&
            !ownerSelected &&
            !connected &&
            !connecting &&
            (connectFailed || killSwitchBlocked)
}
