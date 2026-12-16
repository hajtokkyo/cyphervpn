package com.v2ray.ang.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/**
 * The native core's raw version string names its upstream project;
 * the About/update screens show [CoreNativeManager.getLibVersion],
 * so only version numbers may survive (owner order 2026-12-12:
 * no upstream name anywhere in the app).
 */
class CoreNativeManagerVersionTest {

    @Test
    fun keepsOnlyVersionNumbers() {
        assertEquals(
            "v3 · v26.2.6",
            CoreNativeManager.sanitizeLibVersion("Lib v3, somefork/Xray-core v26.2.6"),
        )
    }

    @Test
    fun unknownWhenNoVersionPresent() {
        assertEquals("Unknown", CoreNativeManager.sanitizeLibVersion(""))
        assertEquals("Unknown", CoreNativeManager.sanitizeLibVersion("no numbers here"))
    }
}
