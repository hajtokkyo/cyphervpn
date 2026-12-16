package com.v2ray.ang

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Bundled-cores note (owner order 2026-12-12 09:11): the About screen
 * names NO upstream project — only the generic license types of the
 * open-source cores bundled in the app. This pins that list and
 * guards against an upstream name or URL creeping back in.
 */
class CypherCoreAttributionTest {

    @Test
    fun licensesAreTheBundledOnes() {
        assertEquals(
            listOf(
                "GPL-3.0",
                "AGPL-3.0",
                "LGPL-3.0",
                "MPL-2.0",
                "MIT",
                "Apache-2.0",
                "BSD-3-Clause",
            ),
            AppConfig.BUNDLED_CORE_LICENSES,
        )
    }

    @Test
    fun noUpstreamProjectNameOrUrl() {
        val banned = listOf("patterniha", "pattng", "v2rayng", "v2rayn", "http")
        for (license in AppConfig.BUNDLED_CORE_LICENSES) {
            assertTrue(license.isNotBlank(), "blank license entry")
            for (token in banned) {
                assertTrue(
                    !license.contains(token, ignoreCase = true),
                    "license entry names an upstream project or URL: $license",
                )
            }
        }
        assertEquals(
            AppConfig.BUNDLED_CORE_LICENSES.size,
            AppConfig.BUNDLED_CORE_LICENSES.distinct().size,
            "duplicate license entry",
        )
    }
}
