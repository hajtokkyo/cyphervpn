package com.v2ray.ang.core

import kotlin.random.Random

/**
 * Cypher: the MASQUE SNI list, fetched 2026-12-11 from https://t.me/xsfilterrnet/3681
 * (29 unique names). The core's own default (www.cloudflare.com) is blocked for masque-h2
 * on IPv4 and is never used; the fixed fallback is www.chess.com (AppConfig.AETHER_MASQUE_SNI).
 * The whole list is handed to the core (Aether 2.5.0 multi-name --masque-sni): it prefers
 * the first name, tries others across its scan, adopts the one that worked, and remembers
 * it for the next connect. The provisioner stores the list on the profile in an order
 * rotated once per app entry, so every build of that session's arguments agrees and the
 * app can recognise its own running session; buildArguments itself never rolls one. The
 * SNI shown for a session is the one the core recorded in its last-connection file, never
 * a guess from the list order.
 */
object CypherSni {
    val SNIS: List<String> = listOf(
        "www.chess.com",
        "chatgpt.com",
        "www.chatgpt.com",
        "chat.openai.com",
        "ws.chatgpt.com",
        "android.chat.openai.com",
        "tcr9i.chat.openai.com",
        "chess.com",
        "cloudflareinsights.com",
        "grok.com",
        "elsevier.com",
        "qaraati.ir",
        "iranva.ir",
        "app.hubspot.com",
        "masterwow.ir",
        "ilovepdf.com",
        "tgju.org",
        "hcaptcha.com",
        "github.com",
        "sciencedirect.com",
        "researchgate.net",
        "hyundai.com",
        "verizon.com",
        "scopus.com",
        "sourceforge.net",
        "speedtest.net",
        "npmjs.com",
        "tandfonline.com",
        "speedtest.org",
        "yahoo.com",
    )

    /** The core's own default, blocked for masque-h2 on IPv4; never handed to the core. */
    const val BLOCKED_DEFAULT = "www.cloudflare.com"

    /**
     * The usable names in [snis]: trimmed, lower-cased, de-duplicated, plain
     * domain names only, and never [BLOCKED_DEFAULT] or the core's `auto`
     * word. A bot-published list is untrusted input — one bad name must not
     * make the core refuse the whole list, and a list with nothing usable
     * falls back to the baked-in [SNIS] in [rotated].
     */
    fun sanitized(snis: Collection<String>): List<String> =
        snis.map { it.trim().lowercase().removeSuffix(".") }
            .filter { it != BLOCKED_DEFAULT && it != "auto" && isDomainName(it) }
            .distinct()

    /** A plain domain name: at least two labels, letters/digits/hyphens, no label edged with a hyphen. */
    fun isDomainName(name: String): Boolean {
        if (name.isEmpty() || name.length > 253) return false
        val labels = name.split('.')
        if (labels.size < 2) return false
        if (labels.last().length < 2 || !labels.last().all { it in 'a'..'z' }) return false
        return labels.all { label ->
            label.length in 1..63 &&
                !label.startsWith('-') &&
                !label.endsWith('-') &&
                label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' }
        }
    }

    /**
     * The whole list to hand the core for one app entry, in an order rotated
     * at random so the same name is not always first. The core prefers the
     * first name, tries others across its scan, adopts the one that worked,
     * and remembers it in its last-connection file for the next connect.
     * An empty or unusable [snis] means the baked-in list.
     */
    fun rotated(snis: Collection<String>, random: Random = Random.Default): List<String> {
        val list = sanitized(snis).ifEmpty { SNIS }
        if (list.size < 2) return list
        val offset = random.nextInt(list.size)
        return list.drop(offset) + list.take(offset)
    }

    /** [rotated] as the comma-separated value the profile and --masque-sni carry. */
    fun rotatedValue(snis: Collection<String>, random: Random = Random.Default): String =
        rotated(snis, random).joinToString(",")

    /**
     * The list to hand the core when the user picked [chosen] (null/blank =
     * خودکار): the chosen name leads, the rest follow rotated; خودکار keeps
     * the effective list's head first and rotates the rest. A chosen name
     * no longer in the list falls back to خودکار. Pure.
     */
    fun ordered(snis: Collection<String>, chosen: String?, random: Random = Random.Default): List<String> {
        val list = sanitized(snis).ifEmpty { SNIS }
        val pick = chosen?.trim()?.lowercase()?.removeSuffix(".")?.takeIf { it in list }
        val head = pick ?: list.first()
        val rest = list - head
        if (rest.size < 2) return listOf(head) + rest
        val offset = random.nextInt(rest.size)
        return listOf(head) + rest.drop(offset) + rest.take(offset)
    }

    /** [ordered] as the comma-separated value the profile carries. */
    fun orderedValue(snis: Collection<String>, chosen: String?, random: Random = Random.Default): String =
        ordered(snis, chosen, random).joinToString(",")

    /**
     * The stored candidate list [value] turned to a different order, for the
     * connect ladder's last attempt: the names stay the same, the lead
     * changes. A value with fewer than two usable names means the baked-in
     * list, rotated.
     */
    fun rotateExisting(value: String?, random: Random = Random.Default): String {
        val list = sanitized(value.orEmpty().split(','))
        if (list.size < 2) return rotatedValue(SNIS, random)
        val offset = 1 + random.nextInt(list.size - 1)
        return (list.drop(offset) + list.take(offset)).joinToString(",")
    }

    /** The first candidate in a stored comma-separated [value], or null when it names none. */
    fun first(value: String?): String? = sanitized(value.orEmpty().split(',')).firstOrNull()

    /**
     * The SNI the core actually adopted, from its last-connection file
     * (`aether-lastconn.toml`, where it records the working name beside the
     * gateway), or null when the file names none of [candidates] — a stale
     * file from another list must never be shown as this session's SNI.
     */
    fun parseLastConnSni(text: String, candidates: Collection<String>): String? {
        val match = lastConnSni.find(text) ?: return null
        val name = match.groupValues[1].trim().lowercase().removeSuffix(".")
        val usable = sanitized(candidates)
        return name.takeIf { it in usable }
    }

    private val lastConnSni = Regex("""(?m)^\s*sni\s*=\s*"([^"]+)"\s*$""")

    /** A random SNI from the list, one per connection. */
    fun random(random: Random = Random.Default): String = randomFrom(SNIS, random)

    /** A random SNI from [snis] (the app config's list when the bot published one, else [SNIS]). */
    fun randomFrom(snis: List<String>, random: Random = Random.Default): String {
        val list = sanitized(snis).ifEmpty { SNIS }
        return list[random.nextInt(list.size)]
    }
}
