package com.v2ray.ang.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class CypherSniTest {

    @Test
    fun theListIsTheFetchedOne() {
        assertEquals(30, CypherSni.SNIS.size)
        assertEquals(30, CypherSni.SNIS.toSet().size)
        assertEquals("www.chess.com", CypherSni.SNIS.first())
        assertTrue("chess.com" in CypherSni.SNIS)
        // The core's own default is blocked for masque-h2 on IPv4 and must never be picked.
        assertTrue("www.cloudflare.com" !in CypherSni.SNIS)
    }

    @Test
    fun everyEntryIsAPlainDomainName() {
        val domain = Regex("^[a-z0-9-]+(\\.[a-z0-9-]+)+$")
        for (sni in CypherSni.SNIS) {
            assertTrue(domain.matches(sni), sni)
        }
    }

    @Test
    fun randomPicksOnlyFromTheList() {
        val seeded = Random(11)
        repeat(200) {
            assertTrue(CypherSni.SNIS.contains(CypherSni.random(seeded)))
        }
    }

    @Test
    fun randomPicksVary() {
        val seeded = Random(11)
        val picks = (1..50).map { CypherSni.random(seeded) }.toSet()
        assertTrue(picks.size > 1)
    }

    @Test
    fun sanitizedKeepsOnlyUsableNamesOnce() {
        assertEquals(
            listOf("chatgpt.com", "chess.com"),
            CypherSni.sanitized(
                listOf(
                    " ChatGPT.com. ",
                    "www.cloudflare.com",
                    "auto",
                    "not a domain",
                    "chatgpt.com",
                    "chess.com",
                    "-bad.example",
                    "localhost",
                ),
            ),
        )
    }

    @Test
    fun rotatedHandsTheCoreTheWholeListInAnotherOrder() {
        val rotated = CypherSni.rotated(CypherSni.SNIS, Random(7))
        assertEquals(CypherSni.SNIS.toSet(), rotated.toSet())
        assertEquals(CypherSni.SNIS.size, rotated.size)
        assertEquals(rotated.joinToString(","), CypherSni.rotatedValue(CypherSni.SNIS, Random(7)))

        // A bot list with nothing usable falls back to the baked-in list,
        // never to the blocked core default.
        val fallback = CypherSni.rotated(listOf("www.cloudflare.com", "auto", "bad"), Random(7))
        assertEquals(CypherSni.SNIS.toSet(), fallback.toSet())
        assertFalse(CypherSni.BLOCKED_DEFAULT in fallback)
    }

    @Test
    fun rotateExistingChangesTheLeadButNotTheNames() {
        val original = "chatgpt.com,chess.com,github.com"
        repeat(20) { seed ->
            val rotated = CypherSni.rotateExisting(original, Random(seed))
            assertEquals(original.split(',').toSet(), rotated.split(',').toSet())
            assertTrue(rotated != original, rotated)
        }
        assertEquals("chatgpt.com", CypherSni.first(original))
        assertNull(CypherSni.first("www.cloudflare.com,auto"))
    }

    @Test
    fun orderedLeadsWithTheChosenNameOrTheHeadForAuto() {
        val list = listOf("www.chess.com", "chatgpt.com", "grok.com", "github.com")
        val chosen = CypherSni.ordered(list, "grok.com", Random(3))
        assertEquals("grok.com", chosen.first())
        assertEquals(list.toSet(), chosen.toSet())
        val auto = CypherSni.ordered(list, null, Random(3))
        assertEquals("www.chess.com", auto.first())
        assertEquals(list.toSet(), auto.toSet())
        // A choice no longer in the list falls back to خودکار (the head).
        assertEquals("www.chess.com", CypherSni.ordered(list, "gone.example", Random(3)).first())
        assertEquals(chosen.joinToString(","), CypherSni.orderedValue(list, "grok.com", Random(3)))
    }

    @Test
    fun lastConnectionSniIsReadOnlyWhenItWasACandidate() {
        val text = """
            peer = "162.159.197.3:443"
            sni = "chess.com"
        """.trimIndent()
        assertEquals("chess.com", CypherSni.parseLastConnSni(text, CypherSni.SNIS))
        assertNull(CypherSni.parseLastConnSni(text, listOf("chatgpt.com")))
        assertNull(CypherSni.parseLastConnSni("peer = \"162.159.197.3:443\"", CypherSni.SNIS))
    }
}
