package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.v2ray.ang.ui.mobile.compose.LocalDarkTheme

/**
 * Cypher visual language (owner order 2026-12-16): native Material 3
 * on calm neutral surfaces, portrait only, adapting to the device
 * size, density and font scale. The logo halves are the only colour
 * identity: blue marks the Aether path, pink marks the sent-servers
 * path, and each appears only where it names that path. Green means
 * the exit was verified with real traffic, never before. No glow, no
 * gradient ground, no gauge.
 *
 * Every text colour below was contrast-checked against the surface it
 * sits on in both themes (WCAG AA, at least 4.5:1 for normal text):
 * title, subtitle, both mode colours on card and on their tinted
 * containers, verified, danger and connecting states, and white on
 * the solid mode colours.
 */
data class CypherColors(
    val background: Color,
    val title: Color,
    val subtitle: Color,
    val card: Color,
    val cardBorder: Color,
    /** Neutral accent for switches and links away from a named path. */
    val accent: Color,
    val statusConnected: Color,
    val statusConnecting: Color,
    val statusIdle: Color,
    val onButton: Color,
    val logCard: Color,
    val logText: Color,
    val menuSurface: Color,
    /** Verified-exit green; only after real traffic passed the check. */
    val verified: Color,
    /** Failure red for text and borders. */
    val danger: Color,
    /** Logo-half mode colours as text: blue = Aether, pink = servers. */
    val modeAether: Color,
    val modeServers: Color,
    /** Tinted container behind the active mode segment. */
    val modeAetherContainer: Color,
    val modeServersContainer: Color,
    /** Solid mode fill that carries white text (the connect button). */
    val modeAetherSolid: Color,
    val modeServersSolid: Color,
)

private val LightCypherColors = CypherColors(
    background = Color(0xFFF7F8FA),
    title = Color(0xFF14181F),
    subtitle = Color(0xFF4A5568),
    card = Color(0xFFFFFFFF),
    cardBorder = Color(0xFFD8DEE6),
    accent = Color(0xFF0B5FA5),
    statusConnected = Color(0xFF0E7A3E),
    statusConnecting = Color(0xFF8A5A00),
    statusIdle = Color(0xFF4A5568),
    onButton = Color(0xFFFFFFFF),
    logCard = Color(0xFFFFFFFF),
    logText = Color(0xFF14181F),
    menuSurface = Color(0xFFFFFFFF),
    verified = Color(0xFF0E7A3E),
    danger = Color(0xFFB3261E),
    modeAether = Color(0xFF0B5FA5),
    modeServers = Color(0xFFB0124F),
    modeAetherContainer = Color(0xFFE8F1F9),
    modeServersContainer = Color(0xFFFBEAF1),
    modeAetherSolid = Color(0xFF0B5FA5),
    modeServersSolid = Color(0xFFB0124F),
)

private val DarkCypherColors = CypherColors(
    background = Color(0xFF101318),
    title = Color(0xFFF2F4F8),
    subtitle = Color(0xFFB8C0CC),
    card = Color(0xFF1A1F27),
    cardBorder = Color(0xFF2E3642),
    accent = Color(0xFF8FC7F5),
    statusConnected = Color(0xFF7BD88F),
    statusConnecting = Color(0xFFF5C66B),
    statusIdle = Color(0xFFB8C0CC),
    onButton = Color(0xFFFFFFFF),
    logCard = Color(0xFF12161D),
    logText = Color(0xFFC7D2DE),
    menuSurface = Color(0xFF1A1F27),
    verified = Color(0xFF7BD88F),
    danger = Color(0xFFF2B8B5),
    modeAether = Color(0xFF8FC7F5),
    modeServers = Color(0xFFF59AC0),
    modeAetherContainer = Color(0xFF16283A),
    modeServersContainer = Color(0xFF331A26),
    modeAetherSolid = Color(0xFF1D6FB8),
    modeServersSolid = Color(0xFFC2185B),
)

/**
 * The palette for the theme the user actually chose (day, night or
 * automatic through [LocalDarkTheme]), not the system theme alone, so
 * the home sun/moon button and the settings row always agree with
 * what is on screen.
 */
@Composable
fun cypherColors(): CypherColors =
    if (LocalDarkTheme.current) DarkCypherColors else LightCypherColors

/** The plain ground every Cypher screen sits on. */
@Composable
fun CypherBackground(
    colors: CypherColors = cypherColors(),
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        content()
    }
}
