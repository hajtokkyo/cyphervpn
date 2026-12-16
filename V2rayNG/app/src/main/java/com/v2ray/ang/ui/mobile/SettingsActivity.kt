package com.v2ray.ang.ui.mobile

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CypherAppConfig
import com.v2ray.ang.core.CypherLog
import com.v2ray.ang.core.CypherHomeMode
import com.v2ray.ang.core.CypherSni
import com.v2ray.ang.core.CypherSniPing
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.CypherManualUpdate
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.MmkvManager.rememberMmkvBool
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.ThemeManager
import com.v2ray.ang.ui.mobile.main.component.CypherBackground
import com.v2ray.ang.ui.mobile.main.component.CypherColors
import com.v2ray.ang.ui.mobile.main.component.cypherColors
import com.v2ray.ang.vm.SettingsViewModel
import kotlinx.coroutines.launch

class SettingsActivity : BaseComponentActivity() {

    companion object {
        /** Deep link from the home failure card straight to the SNI picker. */
        const val EXTRA_OPEN_SNI_PICKER = "cypher_open_sni_picker"
    }

    private val viewModel: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.refreshSystemVpnSettingsAvailability()
            }
        }
    }

    @Composable
    override fun ScreenContent() {
        SettingsScreen(
            viewModel = viewModel,
            openSniPicker = intent?.getBooleanExtra(EXTRA_OPEN_SNI_PICKER, false) == true,
            onBackClick = { finish() },
            onSystemVpnSettingsClicked = { viewModel.openSystemVpnSettings(this) },
        )
    }
}

/**
 * Cypher: the settings screen, rebuilt for 1.1.0 in the same indigo design
 * as the home screen. The app is closed-entry and WARP-first, so everything
 * that lets the user change the server, the config, the protocol, core
 * internals, routing, or subscriptions is NOT here — it is not
 * user-reachable anywhere. What is here, and every control works:
 *
 * - Connection: kill switch (the same real switch as home), per-app
 *   settings (split tunneling, owner order 2026-12-12 — the real
 *   VpnService per-app mechanism), start on boot, the system VPN
 *   settings row (when the system offers it).
 * - Appearance: language, theme, dynamic colour (Android 12+ only).
 * - About: check for updates, logs, about.
 * - A footer note: servers, protocol and routing are managed by Cypher.
 *
 * The legacy settings groups (UI extras, VPN internals, core, mux,
 * observatory, advanced internals, mode) are gone with the old screen;
 * [SettingsViewModel] keeps only the system-VPN-settings availability it
 * still owns.
 */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    openSniPicker: Boolean = false,
    onBackClick: () -> Unit,
    onSystemVpnSettingsClicked: () -> Unit,
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val colors = cypherColors()
    val systemVpnSettingsAvailable by viewModel.systemVpnSettingsAvailable.collectAsStateWithLifecycle()

    var killSwitch by remember { mutableStateOf(MmkvManager.isCypherKillSwitchEnabled()) }
    var killSwitchBlocked by remember { mutableStateOf(MmkvManager.isCypherKillSwitchBlocked()) }
    var isBooted by rememberMmkvBool(AppConfig.PREF_IS_BOOTED, false)

    // Per-app state is edited on its own screen; re-read it on every
    // resume so the summary below is live when the user comes back.
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val perAppEnabled = remember(resumeTick) {
        MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY, false)
    }
    val perAppBypass = remember(resumeTick) {
        MmkvManager.decodeSettingsBool(AppConfig.PREF_BYPASS_APPS, false)
    }
    val perAppCount = remember(resumeTick) {
        MmkvManager.decodeSettingsStringSet(AppConfig.PREF_PER_APP_PROXY_SET)
            ?.count { it != AppConfig.ANG_PACKAGE } ?: 0
    }

    var language by remember {
        mutableStateOf(
            MmkvManager.decodeSettingsString(AppConfig.PREF_LANGUAGE, "auto") ?: "auto",
        )
    }
    var uiModeNight by remember {
        mutableStateOf(
            MmkvManager.decodeSettingsString(AppConfig.PREF_UI_MODE_NIGHT, "0") ?: "0",
        )
    }
    var dynamicColor by rememberMmkvBool(AppConfig.PREF_DYNAMIC_COLOR, true)
    val dynamicColorSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    LaunchedEffect(dynamicColorSupported) {
        if (!dynamicColorSupported && dynamicColor) {
            dynamicColor = false
            ThemeManager.setDynamicColorEnabled(false)
        }
    }

    val languageEntries = stringArrayResource(R.array.language_select).toList()
    val languageValues = stringArrayResource(R.array.language_select_value).toList()
    val uiModeNightEntries = stringArrayResource(R.array.ui_mode_night).toList()
    val uiModeNightValues = stringArrayResource(R.array.ui_mode_night_value).toList()

    CypherBackground(colors = colors) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                IconButton(onClick = onBackClick) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_back_24dp),
                        contentDescription = null,
                        tint = colors.title,
                    )
                }
                Text(
                    text = stringResource(R.string.title_settings),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.title,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            // Two-mode home: settings follow the active mode. The
            // banner names it in its logo-half colour; SNI belongs to
            // Aether, the selected server to servers mode.
            val homeMode = CypherHomeMode.fromStored(MmkvManager.getCypherHomeMode())
                ?: CypherHomeMode.derived(MmkvManager.decodeSettingsString("CYPHER_OWNER_NAME"))
            val serversMode = homeMode == CypherHomeMode.SERVERS
            CypherSettingsSection(title = stringResource(R.string.cypher_settings_connection))
            CypherSettingsMenuRow(
                title = stringResource(R.string.cypher_settings_mode),
                summary = stringResource(
                    if (serversMode) R.string.cypher_owner_configs
                    else R.string.cypher_mode_aether,
                ),
                onClick = { onBackClick() },
            )
            if (serversMode) {
                CypherSettingsMenuRow(
                    title = stringResource(R.string.cypher_selected_server),
                    summary = MmkvManager.decodeSettingsString("CYPHER_OWNER_NAME")
                        ?: MmkvManager.getCypherOwnerRememberedName()
                        ?: stringResource(R.string.cypher_no_server_selected),
                    onClick = { onBackClick() },
                )
            }
            CypherSettingsSwitchRow(
                title = stringResource(R.string.cypher_kill_switch),
                summary = if (killSwitchBlocked) {
                    stringResource(R.string.cypher_kill_switch_blocked_hint)
                } else {
                    stringResource(R.string.cypher_kill_switch_hint)
                },
                checked = killSwitch,
                onCheckedChange = { enabled ->
                    MmkvManager.setCypherKillSwitchEnabled(enabled)
                    MmkvManager.setCypherKillSwitchFor(serversMode, enabled)
                    killSwitch = enabled
                    CypherLog.append(
                        context,
                        context.getString(
                            R.string.cypher_log_kill_switch,
                            context.getString(if (enabled) R.string.cypher_log_on else R.string.cypher_log_off),
                        ),
                    )
                    if (!enabled && killSwitchBlocked) {
                        LauncherManager.stopService(context)
                        MmkvManager.setCypherKillSwitchBlocked(false)
                        killSwitchBlocked = false
                    }
                },
            )
            CypherSettingsMenuRow(
                title = stringResource(R.string.per_app_proxy_settings),
                summary = when {
                    !perAppEnabled -> stringResource(R.string.cypher_per_app_summary_off)
                    perAppBypass -> stringResource(R.string.cypher_per_app_summary_bypass, perAppCount)
                    else -> stringResource(R.string.cypher_per_app_summary_allow, perAppCount)
                },
                onClick = {
                    context.startActivity(Intent(context, PerAppProxyActivity::class.java))
                },
            )
            if (!serversMode) CypherSniSelectorRow(openInitially = openSniPicker)
            CypherSettingsSwitchRow(
                title = stringResource(R.string.title_pref_is_booted),
                summary = stringResource(R.string.summary_pref_is_booted),
                checked = isBooted,
                onCheckedChange = { isBooted = it },
            )
            if (systemVpnSettingsAvailable) {
                CypherSettingsMenuRow(
                    title = stringResource(R.string.title_system_vpn_settings),
                    summary = stringResource(R.string.summary_system_vpn_settings),
                    onClick = onSystemVpnSettingsClicked,
                )
            }

            CypherSettingsSection(title = stringResource(R.string.cypher_settings_appearance))
            CypherSettingsListRow(
                title = stringResource(R.string.title_language),
                entries = languageEntries,
                values = languageValues,
                selectedValue = language,
                onSelected = {
                    language = it
                    AppLocaleManager.setApplicationLanguage(it)
                },
            )
            CypherSettingsListRow(
                title = stringResource(R.string.title_pref_ui_mode_night),
                entries = uiModeNightEntries,
                values = uiModeNightValues,
                selectedValue = uiModeNight,
                onSelected = {
                    uiModeNight = it
                    ThemeManager.setThemeMode(it)
                },
            )
            CypherSettingsSwitchRow(
                title = stringResource(R.string.title_pref_dynamic_color),
                summary = stringResource(R.string.summary_pref_dynamic_color),
                checked = dynamicColor,
                enabled = dynamicColorSupported,
                onCheckedChange = {
                    dynamicColor = it
                    ThemeManager.setDynamicColorEnabled(it)
                },
            )

            CypherSettingsSection(title = stringResource(R.string.cypher_settings_about))
            // Cypher: the ONE manual update check, both builds. No entry
            // check, no in-app download: newer opens the direct APK link
            // (Play listing on Play), current says so exactly.
            CypherManualUpdateRow()
            CypherSettingsMenuRow(
                title = stringResource(R.string.cypher_logs),
                onClick = { context.startActivity(Intent(context, CypherLogActivity::class.java)) },
            )
            CypherSettingsMenuRow(
                title = stringResource(R.string.title_about),
                onClick = { context.startActivity(Intent(context, AboutActivity::class.java)) },
            )

            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = stringResource(R.string.cypher_settings_managed_note),
                style = MaterialTheme.typography.bodySmall,
                color = colors.subtitle,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun CypherSettingsSection(title: String) {
    val colors = cypherColors()
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = colors.accent,
        modifier = Modifier.padding(start = 8.dp, top = 16.dp, bottom = 8.dp),
    )
}

@Composable
private fun CypherSettingsCard(
    colors: CypherColors,
    modifier: Modifier = Modifier,
    // RowScope receiver: the row children use Modifier.weight(1f) to take
    // the remaining width (a plain @Composable () -> Unit cannot resolve it).
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.card)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(20.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

@Composable
private fun CypherSettingsSwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val colors = cypherColors()
    CypherSettingsCard(colors = colors) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.title,
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = colors.subtitle,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = colors.accent,
                checkedThumbColor = colors.card,
                uncheckedTrackColor = colors.cardBorder,
                uncheckedThumbColor = colors.subtitle,
            ),
        )
    }
    Spacer(modifier = Modifier.height(8.dp))
}

@Composable
private fun CypherSettingsMenuRow(
    title: String,
    summary: String? = null,
    onClick: () -> Unit,
) {
    val colors = cypherColors()
    CypherSettingsCard(
        colors = colors,
        modifier = Modifier.clickable { onClick() },
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.title,
            )
            summary?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.subtitle,
                )
            }
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
}

@Composable
private fun CypherSettingsListRow(
    title: String,
    entries: List<String>,
    values: List<String>,
    selectedValue: String,
    onSelected: (String) -> Unit,
) {
    val colors = cypherColors()
    var showDialog by remember { mutableStateOf(false) }
    val selectedEntry = entries.getOrNull(values.indexOf(selectedValue)) ?: selectedValue
    CypherSettingsCard(
        colors = colors,
        modifier = Modifier.clickable { showDialog = true },
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.title,
            )
            Text(
                text = selectedEntry,
                style = MaterialTheme.typography.bodySmall,
                color = colors.subtitle,
            )
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = colors.card,
            title = {
                Text(text = title, color = colors.title)
            },
            text = {
                Column {
                    entries.forEachIndexed { index, entry ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelected(values[index])
                                    showDialog = false
                                }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(
                                selected = values[index] == selectedValue,
                                onClick = {
                                    onSelected(values[index])
                                    showDialog = false
                                },
                                colors = RadioButtonDefaults.colors(selectedColor = colors.accent),
                            )
                            Text(text = entry, color = colors.title)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text(text = stringResource(R.string.action_ok), color = colors.accent)
                }
            },
        )
    }
}


/** Manual update row: tap → manifest check → version+link, exact latest line, or plain failure. */
@Composable
private fun CypherManualUpdateRow() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var summary by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val checkingText = stringResource(R.string.update_checking_for_update)
    val latestText = stringResource(R.string.cypher_update_latest)
    val failedText = stringResource(R.string.cypher_update_check_failed)
    CypherSettingsMenuRow(
        title = stringResource(R.string.update_check_for_update),
        summary = summary,
        onClick = {
            if (checking) return@CypherSettingsMenuRow
            checking = true
            summary = checkingText
            scope.launch {
                try {
                    val result = CypherManualUpdate.check()
                    when (CypherManualUpdate.decide(result, failed = false)) {
                        CypherManualUpdate.Decision.UPDATE -> {
                            // Show the human versionName only; the raw
                            // versionCode is internal and never displayed.
                            summary = result.latestVersion?.let { name ->
                                context.getString(R.string.cypher_update_available, name)
                            } ?: context.getString(R.string.cypher_update_available_generic)
                            if (!CypherManualUpdate.openUpdate(context, result)) summary = failedText
                        }
                        CypherManualUpdate.Decision.LATEST -> summary = latestText
                        CypherManualUpdate.Decision.FAILED -> summary = failedText
                    }
                } catch (_: Exception) {
                    summary = failedText
                } finally {
                    checking = false
                }
            }
        },
    )
}

/**
 * SNI selector: خودکار first, then the effective names, each with its
 * honest «پینگ تا میزبان SNI» (TCP to host:443). Choosing rewrites the
 * WARP profile so the next connect leads with it and flags a restart;
 * the core may still promote a remembered working name internally.
 */
@Composable
private fun CypherSniSelectorRow(openInitially: Boolean = false) {
    val colors = cypherColors()
    val scope = rememberCoroutineScope()
    val effective = remember { CypherAppConfig.effectiveSnis(CypherAppConfig.cached()) }
    var chosen by remember {
        mutableStateOf(
            MmkvManager.getCypherSniChoice()?.trim()?.lowercase()?.takeIf { it in effective }
                .also { if (it == null) MmkvManager.setCypherSniChoice(null) },
        )
    }
    var showDialog by remember { mutableStateOf(openInitially) }
    val pingResults by CypherSniPing.results.collectAsStateWithLifecycle()
    val autoLabel = stringResource(R.string.cypher_sni_auto)
    val summary = if (chosen == null) {
        // Auto leads with the best-pinging SNI (probed on entry);
        // before any probe, say so instead of naming the list head.
        val best = CypherSniPing.bestKnown(effective)
        if (best != null) {
            stringResource(R.string.cypher_sni_auto_summary, best.first)
        } else {
            autoLabel
        }
    } else {
        chosen.orEmpty()
    }
    CypherSettingsMenuRow(
        title = stringResource(R.string.cypher_sni_choice),
        summary = summary,
        onClick = { showDialog = true },
    )
    if (showDialog) {
        LaunchedEffect(Unit) { CypherSniPing.probe(scope, effective) }
        DisposableEffect(Unit) { onDispose { CypherSniPing.cancel() } }
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = colors.card,
            title = { Text(text = stringResource(R.string.cypher_sni_choice), color = colors.title) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 480.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = stringResource(R.string.cypher_sni_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.subtitle,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.cypher_sni_ping_label),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.subtitle,
                    )
                    val options: List<String?> = listOf(null) + effective
                    options.forEach { option ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    chosen = option
                                    MmkvManager.setCypherSniChoice(option)
                                    // Rewrite WARP so next connect leads with the choice.
                                    MmkvManager.decodeAllServerList().forEach { guid ->
                                        val profile = MmkvManager.decodeServerConfig(guid)
                                        if (profile?.configType == EConfigType.AETHER) {
                                            profile.aetherMasqueSni =
                                                CypherSni.orderedValue(
                                                    effective,
                                                    option ?: CypherSniPing.bestKnown(effective)?.first,
                                                )
                                            MmkvManager.encodeServerConfig(guid, profile)
                                        }
                                    }
                                    SettingsChangeManager.makeRestartService()
                                    showDialog = false
                                }
                                .padding(vertical = 4.dp),
                        ) {
                            RadioButton(
                                selected = option == chosen,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(selectedColor = colors.accent),
                            )
                            Text(
                                text = option ?: autoLabel,
                                color = colors.title,
                                modifier = Modifier.weight(1f),
                            )
                            if (option != null) {
                                Text(
                                    text = when (val r = pingResults[option]) {
                                        is CypherSniPing.Result.Ok -> "${r.ms} ms"
                                        CypherSniPing.Result.Failed ->
                                            "✕ " + stringResource(R.string.cypher_sni_ping_failed)
                                        else -> "…"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.subtitle,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { CypherSniPing.probe(scope, effective, force = true) }) {
                    Text(text = stringResource(R.string.cypher_sni_ping_refresh), color = colors.accent)
                }
                TextButton(onClick = { showDialog = false }) {
                    Text(text = stringResource(R.string.action_ok), color = colors.accent)
                }
            },
        )
    }
}
