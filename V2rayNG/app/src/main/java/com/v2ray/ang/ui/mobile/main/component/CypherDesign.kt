package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Cypher: neon-cyber visual language (concepts 4+6+7) — black ground,
 * cyan ONLY once the exit is verified, magenta while connecting or
 * failed, never connected colours before verification. Menus sit on an
 * opaque surface so lists stay readable over the globe.
 */
data class CypherColors(
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val title: Color,
    val subtitle: Color,
    val card: Color,
    val cardBorder: Color,
    val buttonStart: Color,
    val buttonEnd: Color,
    val buttonDisabledStart: Color,
    val buttonDisabledEnd: Color,
    val connectedStart: Color,
    val connectedEnd: Color,
    val accent: Color,
    val statusConnected: Color,
    val statusConnecting: Color,
    val statusIdle: Color,
    val onButton: Color,
    val logCard: Color,
    val logText: Color,
    val menuSurface: Color,
    val neonCyan: Color,
    val neonMagenta: Color,
)

private val NeonCypherColors = CypherColors(
    backgroundTop = Color(0xFF020409),
    backgroundBottom = Color(0xFF070B16),
    title = Color(0xFFF2FBFF),
    subtitle = Color(0xFF8FA3B8),
    card = Color(0xFF0B1220),
    cardBorder = Color(0xFF1B2A44),
    buttonStart = Color(0xFFB026FF),
    buttonEnd = Color(0xFFFF2E9A),
    buttonDisabledStart = Color(0xFF334155),
    buttonDisabledEnd = Color(0xFF1E293B),
    connectedStart = Color(0xFF00E5FF),
    connectedEnd = Color(0xFF00B8D9),
    accent = Color(0xFF00E5FF),
    statusConnected = Color(0xFF00E5FF),
    statusConnecting = Color(0xFFFF2E9A),
    statusIdle = Color(0xFF64748B),
    onButton = Color(0xFFFFFFFF),
    logCard = Color(0xFF050A14),
    logText = Color(0xFFC7E8F5),
    menuSurface = Color(0xFF0B1220),
    neonCyan = Color(0xFF00E5FF),
    neonMagenta = Color(0xFFFF2E9A),
)

private val LightNeonCypherColors = NeonCypherColors.copy(
    backgroundTop = Color(0xFF05070F),
    backgroundBottom = Color(0xFF0A0F1E),
)

@Composable
fun cypherColors(): CypherColors =
    if (isSystemInDarkTheme()) NeonCypherColors else LightNeonCypherColors

/** The full-screen black gradient both Cypher screens sit on. */
@Composable
fun CypherBackground(
    colors: CypherColors = cypherColors(),
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(colors.backgroundTop, colors.backgroundBottom)))
    ) {
        content()
    }
}
