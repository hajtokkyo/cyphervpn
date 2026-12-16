package com.v2ray.ang.ui.mobile.compose

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.core.view.WindowCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.handler.AppNotificationManager
import com.v2ray.ang.handler.MmkvManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Cypher typeface (owner order 2026-12-16): Vazirmatn across the UI.
 * It is a clean Persian/Arabic face with Latin, and scripts it does
 * not cover (Chinese, Russian, and the rest) fall back to the system
 * font for those glyphs, so every shipped language stays readable.
 * The font files are unmodified under the SIL Open Font License 1.1;
 * the licence ships in assets/fonts/Vazirmatn-OFL.txt. Only Regular
 * and Bold are bundled: medium and semibold map to them instead of
 * synthesised weights.
 */
val CypherFontFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_regular, FontWeight.Medium),
    Font(R.font.vazirmatn_bold, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

/** Material 3 type scale in Vazirmatn; sizes stay the platform scale. */
private val CypherTypography = Typography().let { base ->
    fun TextStyle.cypher(): TextStyle = copy(fontFamily = CypherFontFamily)
    Typography(
        displayLarge = base.displayLarge.cypher(),
        displayMedium = base.displayMedium.cypher(),
        displaySmall = base.displaySmall.cypher(),
        headlineLarge = base.headlineLarge.cypher(),
        headlineMedium = base.headlineMedium.cypher(),
        headlineSmall = base.headlineSmall.cypher(),
        titleLarge = base.titleLarge.cypher(),
        titleMedium = base.titleMedium.cypher(),
        titleSmall = base.titleSmall.cypher(),
        bodyLarge = base.bodyLarge.cypher(),
        bodyMedium = base.bodyMedium.cypher(),
        bodySmall = base.bodySmall.cypher(),
        labelLarge = base.labelLarge.cypher(),
        labelMedium = base.labelMedium.cypher(),
        labelSmall = base.labelSmall.cypher(),
    )
}

/**
 * Native Material 3 schemes on the same calm neutrals as the Cypher
 * home palette: blue is the primary (the Aether logo half), pink the
 * secondary (the servers half), each only where it names its path.
 * Text pairs meet WCAG AA in both themes.
 */
private val LightColor = lightColorScheme(
    primary = Color(0xFF0B5FA5),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE8F1F9),
    onPrimaryContainer = Color(0xFF0B3A5F),
    secondary = Color(0xFFB0124F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFBEAF1),
    onSecondaryContainer = Color(0xFF5F0A2B),
    tertiary = Color(0xFF0E7A3E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE2F2E7),
    onTertiaryContainer = Color(0xFF0A3D20),
    error = Color(0xFFB3261E),
    errorContainer = Color(0xFFF9DEDC),
    onError = Color(0xFFFFFFFF),
    onErrorContainer = Color(0xFF410E0B),
    background = Color(0xFFF7F8FA),
    onBackground = Color(0xFF14181F),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF14181F),
    surfaceVariant = Color(0xFFE9EDF2),
    onSurfaceVariant = Color(0xFF4A5568),
    outline = Color(0xFF6B7686),
    outlineVariant = Color(0xFFD8DEE6),
    inverseSurface = Color(0xFF232830),
    inverseOnSurface = Color(0xFFF2F4F8),
    inversePrimary = Color(0xFF8FC7F5),
    scrim = Color(0xFF000000),
    surfaceTint = Color(0xFF0B5FA5),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F8FA),
    surfaceContainer = Color(0xFFF1F3F6),
    surfaceContainerHigh = Color(0xFFE9EDF2),
    surfaceContainerHighest = Color(0xFFE2E7EE),
)

private val DarkColor = darkColorScheme(
    primary = Color(0xFF8FC7F5),
    onPrimary = Color(0xFF0B3A5F),
    primaryContainer = Color(0xFF16283A),
    onPrimaryContainer = Color(0xFFD6EAFB),
    secondary = Color(0xFFF59AC0),
    onSecondary = Color(0xFF5F0A2B),
    secondaryContainer = Color(0xFF331A26),
    onSecondaryContainer = Color(0xFFFBDCE9),
    tertiary = Color(0xFF7BD88F),
    onTertiary = Color(0xFF0A3D20),
    tertiaryContainer = Color(0xFF14301E),
    onTertiaryContainer = Color(0xFFD9F2DF),
    error = Color(0xFFF2B8B5),
    errorContainer = Color(0xFF8C1D18),
    onError = Color(0xFF601410),
    onErrorContainer = Color(0xFFF9DEDC),
    background = Color(0xFF101318),
    onBackground = Color(0xFFF2F4F8),
    surface = Color(0xFF1A1F27),
    onSurface = Color(0xFFF2F4F8),
    surfaceVariant = Color(0xFF2E3642),
    onSurfaceVariant = Color(0xFFB8C0CC),
    outline = Color(0xFF8A94A3),
    outlineVariant = Color(0xFF2E3642),
    inverseSurface = Color(0xFFE9EDF2),
    inverseOnSurface = Color(0xFF14181F),
    inversePrimary = Color(0xFF0B5FA5),
    scrim = Color(0xFF000000),
    surfaceTint = Color(0xFF8FC7F5),
    surfaceContainerLowest = Color(0xFF0C0F13),
    surfaceContainerLow = Color(0xFF14181F),
    surfaceContainer = Color(0xFF1A1F27),
    surfaceContainerHigh = Color(0xFF232A34),
    surfaceContainerHighest = Color(0xFF2E3642),
)

// Semantic Colors
val colorPing = Color(0xFF0E7A3E)
val colorPingRed = Color(0xFFB3261E)
val colorConfigType = Color(0xFF0B5FA5)
val colorFabActive = Color(0xFF0B5FA5)
val colorFabInactiveLight = Color(0xFF6B7686)
val colorFabInactiveDark = Color(0xFF8A94A3)
val dividerColorLight = Color(0xFFD8DEE6)
val dividerColorDark = Color(0xFF2E3642)

object ThemeManager {
    /** Stored theme choice: "0" automatic (system), "1" day, "2" night. */
    const val MODE_AUTO = "0"
    const val MODE_DAY = "1"
    const val MODE_NIGHT = "2"

    private val _themeMode = MutableStateFlow(
        MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, MODE_AUTO) ?: MODE_AUTO
    )
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

    private val _dynamicColorEnabled = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, true)
    )
    val dynamicColorEnabled: StateFlow<Boolean> = _dynamicColorEnabled.asStateFlow()

    fun setThemeMode(mode: String) {
        MmkvManager.encodeSettings(AppConfig.PREF_UI_MODE_NIGHT, mode)
        _themeMode.value = mode
    }

    /** The home sun/moon button: automatic, then day, then night, then automatic. */
    fun cycleThemeMode() {
        setThemeMode(
            when (_themeMode.value) {
                MODE_AUTO -> MODE_DAY
                MODE_DAY -> MODE_NIGHT
                else -> MODE_AUTO
            },
        )
    }

    fun setDynamicColorEnabled(enabled: Boolean) {
        MmkvManager.encodeSettings(AppConfig.PREF_DYNAMIC_COLOR, enabled)
        _dynamicColorEnabled.value = enabled
    }

    fun refresh() {
        _themeMode.value =
            MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, MODE_AUTO) ?: MODE_AUTO
        _dynamicColorEnabled.value =
            MmkvManager.decodeSettingsBool(AppConfig.PREF_DYNAMIC_COLOR, true)
    }
}

@Composable
fun resolveDarkTheme(): Boolean {
    val mode by ThemeManager.themeMode.collectAsState()
    return when (mode) {
        ThemeManager.MODE_DAY -> false
        ThemeManager.MODE_NIGHT -> true
        else -> isSystemInDarkTheme()
    }
}

val LocalDarkTheme = compositionLocalOf { false }

@Composable
fun AppTheme(
    darkTheme: Boolean = resolveDarkTheme(),
    content: @Composable () -> Unit
) {
    val dynamicColor by ThemeManager.dynamicColorEnabled.collectAsState()
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColor
        else -> LightColor
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalDarkTheme provides darkTheme,
        LocalAppNotification provides AppNotificationManager
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CypherTypography
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                AppNotificationBridge()
                content()
            }
        }
    }
}
