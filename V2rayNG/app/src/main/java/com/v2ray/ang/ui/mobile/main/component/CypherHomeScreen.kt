package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.core.CypherExitCountry
import com.v2ray.ang.core.CypherPostHop
import com.v2ray.ang.extension.toSpeedString
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.ui.mobile.main.CypherRefreshResult
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainStatus
import com.v2ray.ang.ui.mobile.main.MainUiState
import com.v2ray.ang.vm.MainViewModel
import java.util.Locale

/**
 * Cypher: the one-click home screen. One big connect button, WARP-first, with the
 * connection verified by real traffic before it ever shows "connected". The
 * owner-config picker ("Servers") and settings sit at the top; logs live only
 * in settings. This screen never shows the server list itself.
 */
@Composable
fun CypherHomeScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onAdvanced: () -> Unit,
    onServers: () -> Unit,
    onOpenSniPicker: () -> Unit = onAdvanced,
) {
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val isRunning = uiState.isRunning
    val connected = isRunning && uiState.status == MainStatus.Connected
    val connecting = uiState.status is MainStatus.Connecting
    val colors = cypherColors()
    var exitMenuOpenSignal by remember { mutableStateOf(0) }

    // Owner order (2026-12-15): enabling Psiphon/Tor first shows a
    // warning dialog — the exit country becomes random and the chosen
    // country does not apply — with a confirm button and a
    // «دیگر نمایش نده» (don't show again) button. The dialog shows on
    // every enable until the user opts out; the opt-out is persisted
    // (MmkvManager). Dismissing the dialog cancels the enable.
    var pendingPostHopEnable by remember { mutableStateOf<CypherPostHop.Mode?>(null) }

    fun enablePostHop(mode: CypherPostHop.Mode) {
        val changed = when (mode) {
            CypherPostHop.Mode.PSIPHON -> mainViewModel.setPostPsiphon(true)
            CypherPostHop.Mode.TOR -> mainViewModel.setPostTor(true)
            CypherPostHop.Mode.NONE -> false
        }
        if (changed && connected) {
            onAction(MainAction.RestartService)
        }
    }

    fun requestPostHopEnable(mode: CypherPostHop.Mode) {
        if (MmkvManager.isCypherPostHopWarningHidden()) {
            enablePostHop(mode)
        } else {
            pendingPostHopEnable = mode
        }
    }

    pendingPostHopEnable?.let { mode ->
        AlertDialog(
            onDismissRequest = { pendingPostHopEnable = null },
            title = { Text(text = stringResource(R.string.cypher_posthop_warning_title)) },
            text = { Text(text = stringResource(R.string.cypher_posthop_random_exit_warning)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingPostHopEnable = null
                        enablePostHop(mode)
                    },
                ) {
                    Text(text = stringResource(R.string.cypher_posthop_warning_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        MmkvManager.setCypherPostHopWarningHidden(true)
                        pendingPostHopEnable = null
                        enablePostHop(mode)
                    },
                ) {
                    Text(text = stringResource(R.string.cypher_posthop_warning_dont_show_again))
                }
            },
        )
    }

    // First-entry setup: WARP keys first, then the built-in profile. Runs once.
    LaunchedEffect(Unit) { mainViewModel.ensureCypherReady() }

    val statusText = when {
        uiState.cypherKillSwitchBlocked -> stringResource(R.string.cypher_kill_switch_blocked)
        !uiState.cypherReady && uiState.cypherPrepareFailed -> stringResource(R.string.cypher_prepare_failed)
        !uiState.cypherReady && uiState.cypherFetchingKeys -> stringResource(R.string.cypher_fetching_keys)
        !uiState.cypherReady -> stringResource(R.string.cypher_preparing)
        connected -> stringResource(R.string.cypher_connected)
        connecting -> (uiState.status as MainStatus.Connecting).message
        else -> stringResource(R.string.cypher_tap_to_connect)
    }
    val statusColor by animateColorAsState(
        targetValue = when {
            uiState.cypherKillSwitchBlocked -> colors.statusConnecting
            connected -> colors.statusConnected
            connecting -> colors.statusConnecting
            else -> colors.statusIdle
        },
        label = "statusDot",
    )

    // The button gradient follows the state: violet to connect, green once verified,
    // muted while the app is still preparing.
    val (gradientStart, gradientEnd) = when {
        connected -> colors.connectedStart to colors.connectedEnd
        !uiState.cypherReady -> colors.buttonDisabledStart to colors.buttonDisabledEnd
        else -> colors.buttonStart to colors.buttonEnd
    }
    val animatedGradientStart by animateColorAsState(gradientStart, label = "buttonStart")
    val animatedGradientEnd by animateColorAsState(gradientEnd, label = "buttonEnd")

    // A soft press scale on the one button; the ring around it turns into a progress
    // ring while a connect is in flight.
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val buttonScale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        label = "buttonScale",
    )

    CypherBackground(colors = colors) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                color = colors.title,
            )
            Text(
                text = stringResource(R.string.cypher_home_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.subtitle,
                textAlign = TextAlign.Center,
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Owner order: Servers and Settings live at the top of home.
            // Logs deliberately has no home entry; it is in Settings only.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CypherTopActionButton(
                    text = stringResource(R.string.cypher_owner_configs),
                    iconRes = R.drawable.ic_cloud_download_24dp,
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    onClick = onServers,
                )
                CypherTopActionButton(
                    text = stringResource(R.string.title_settings),
                    iconRes = R.drawable.ic_settings_24dp,
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    onClick = onAdvanced,
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // The status: a coloured dot and the state in words, one display only.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(statusColor, CircleShape)
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.title,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            // The globe is the connect button: wireframe sphere, speedometer
            // ring from real throughput, power icon + label at the centre.
            CypherGlobe(
                colors = colors,
                connected = connected,
                connecting = connecting,
                failed = uiState.cypherConnectFailed || uiState.cypherKillSwitchBlocked,
                enabled = uiState.cypherReady,
                throughputBps = uiState.cypherTraffic.downBps + uiState.cypherTraffic.upBps,
                verifiedExitCountry = if (connected) uiState.cypherVerifiedExitCountry else null,
                onClick = { onAction(MainAction.ToggleService) },
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    when {
                        connecting -> CircularProgressIndicator(
                            color = colors.neonMagenta,
                            modifier = Modifier.size(40.dp),
                        )
                        connected -> Icon(
                            painter = painterResource(R.drawable.ic_stop_24dp),
                            contentDescription = null,
                            tint = colors.neonCyan,
                            modifier = Modifier.size(40.dp),
                        )
                        else -> Icon(
                            painter = painterResource(R.drawable.ic_play_24dp),
                            contentDescription = null,
                            tint = colors.title,
                            modifier = Modifier.size(40.dp),
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = when {
                            uiState.cypherKillSwitchBlocked -> stringResource(R.string.cypher_reconnect)
                            connected -> stringResource(R.string.cypher_disconnect)
                            connecting -> stringResource(R.string.cypher_connecting)
                            else -> stringResource(R.string.cypher_connect)
                        },
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.title,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Real stats strip, height reserved in every state so the
            // layout never jumps: down/up rate, session totals, tunnel ping.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(72.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.card)
                        .border(1.dp, colors.cardBorder, RoundedCornerShape(20.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "↓ " + uiState.cypherTraffic.downBps.toSpeedString(),
                            color = if (connected) colors.neonCyan else colors.subtitle,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "↑ " + uiState.cypherTraffic.upBps.toSpeedString(),
                            color = if (connected) colors.neonMagenta else colors.subtitle,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = stringResource(R.string.cypher_traffic_session),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.subtitle,
                        )
                        Text(
                            text = "↓ " + uiState.cypherTraffic.sessionDownBytes.toTrafficString() +
                                "  ↑ " + uiState.cypherTraffic.sessionUpBytes.toTrafficString(),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.title,
                        )
                    }
                    Column(
                        horizontalAlignment = Alignment.End,
                        modifier = Modifier.clickable(enabled = connected) {
                            mainViewModel.measureCypherPing()
                        },
                    ) {
                        Text(
                            text = stringResource(R.string.cypher_ping_tunnel),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.subtitle,
                        )
                        Text(
                            text = uiState.cypherPingMs?.let { "$it ms" } ?: "—",
                            color = colors.title,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Clear server-refresh row on home (same manual state as picker).
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.card)
                    .border(1.dp, colors.cardBorder, RoundedCornerShape(20.dp))
                    .clickable(enabled = !uiState.cypherOwnerLoading) {
                        mainViewModel.refreshServersManually()
                    }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.cypher_refresh_servers_row),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.title,
                    )
                    uiState.cypherOwnerRefreshResult?.let { result ->
                        Text(
                            text = stringResource(
                                when (result) {
                                    CypherRefreshResult.UPDATED -> R.string.cypher_refresh_updated
                                    CypherRefreshResult.CURRENT -> R.string.cypher_refresh_current
                                    CypherRefreshResult.FAILED -> R.string.cypher_refresh_failed
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (result == CypherRefreshResult.FAILED) {
                                colors.neonMagenta
                            } else {
                                colors.neonCyan
                            },
                        )
                    }
                }
                if (uiState.cypherOwnerLoading) {
                    CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(22.dp))
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_refresh_24dp),
                        contentDescription = stringResource(R.string.cypher_refresh_servers_row),
                        tint = colors.accent,
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Verified session facts, only once the exit check has passed.
            if (connected) {
                val sessionRows = buildList {
                    uiState.cypherExitIp?.let { exitIp ->
                        add(stringResource(R.string.cypher_label_exit_ip) to exitIp)
                    }
                    // The verified final exit country, when the trace named
                    // one. With Psiphon/Tor on it is that hop's country, and
                    // the hop is named with it so the chosen WARP country
                    // beneath is never read as the final exit.
                    uiState.cypherVerifiedExitCountry?.let { country ->
                        val hop = when {
                            uiState.postPsiphon -> " · Psiphon"
                            uiState.tor -> " · Tor"
                            else -> ""
                        }
                        add(
                            stringResource(R.string.cypher_label_exit_country) to
                                countryDisplayName(country) + hop,
                        )
                    }
                    // The selected config's real protocol, plus the post
                    // hop when one is on, never a hardcoded MASQUE.
                    add(stringResource(R.string.cypher_label_protocol) to uiState.cypherProtocolLabel)
                    uiState.cypherSni?.let { sni ->
                        add(stringResource(R.string.cypher_label_sni) to sni)
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.card)
                        .border(1.dp, colors.cardBorder, RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                ) {
                    sessionRows.forEachIndexed { index, (label, value) ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = colors.cardBorder,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                        CypherInfoRow(label = label, value = value, colors = colors)
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            // Exit country: خودکار, the h2-stable countries, and the h3
            // full-speed countries from the real Psiphon list. Choosing one
            // activates Cypher WARP; while connected it restarts into the
            // change, before connecting it is stored for the next connect.
            CypherExitCountryCard(
                uiState = uiState,
                connecting = connecting,
                colors = colors,
                openSignal = exitMenuOpenSignal,
                onSelect = { selection ->
                    if (mainViewModel.selectExitCountry(selection) && connected) {
                        onAction(MainAction.RestartService)
                    }
                },
            )

            Spacer(modifier = Modifier.height(16.dp))

            // The clear escape when the chosen country failed or dropped
            // into the kill-switch blocked state: one tap back to خودکار
            // and a fresh connect, never a silent exit from elsewhere.
            if (CypherExitCountry.showAutoFallback(
                    selection = uiState.cypherExitCountry,
                    failedSelection = uiState.cypherFailedExitCountry,
                    ownerSelected = uiState.cypherOwnerSelectedName != null,
                    connected = connected,
                    connecting = connecting,
                    connectFailed = uiState.cypherConnectFailed,
                    killSwitchBlocked = uiState.cypherKillSwitchBlocked,
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.card)
                        .border(1.dp, colors.cardBorder, RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(
                            R.string.cypher_exit_country_failed,
                            uiState.cypherExitCountry.code?.let { countryDisplayName(it) }.orEmpty(),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.title,
                    )
                    Button(
                        onClick = {
                            if (mainViewModel.selectExitCountry(CypherExitCountry.AUTO)) {
                                onAction(MainAction.ToggleService)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.onButton,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(R.string.cypher_connect_with_auto))
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
            }

            // Owner order (2026-12-15): a failed connection must tell
            // the user what to change — SNI or exit country — with
            // buttons straight to both pickers, beside the
            // connect-with-Auto escape above where it applies.
            if (uiState.cypherConnectFailed && !connecting && !connected) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.card)
                        .border(1.dp, colors.statusConnecting, RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = stringResource(R.string.cypher_connect_failed_guidance),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.title,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onOpenSniPicker,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accent,
                                contentColor = colors.onButton,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(text = stringResource(R.string.cypher_change_sni))
                        }
                        Button(
                            onClick = { exitMenuOpenSignal++ },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accent,
                                contentColor = colors.onButton,
                            ),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(text = stringResource(R.string.cypher_change_exit_country))
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            // Compact post-hop / kill-switch controls. Psiphon and Tor are
            // selectable before connecting and mutually exclusive; flipping
            // either while connected restarts into the change. Kill switch
            // is the stored flag stopOrBlock reads when a tunnel drops.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CypherCompactToggle(
                    text = stringResource(R.string.cypher_psiphon),
                    checked = uiState.postPsiphon,
                    enabled = CypherPostHop.homeSwitchEnabled(connecting, uiState.postPsiphonApplying),
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            requestPostHopEnable(CypherPostHop.Mode.PSIPHON)
                        } else if (mainViewModel.setPostPsiphon(false) && connected) {
                            onAction(MainAction.RestartService)
                        }
                    },
                )
                CypherCompactToggle(
                    text = stringResource(R.string.cypher_tor),
                    checked = uiState.tor,
                    enabled = CypherPostHop.homeSwitchEnabled(connecting, uiState.torApplying),
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            requestPostHopEnable(CypherPostHop.Mode.TOR)
                        } else if (mainViewModel.setPostTor(false) && connected) {
                            onAction(MainAction.RestartService)
                        }
                    },
                )
                CypherCompactToggle(
                    text = stringResource(R.string.cypher_kill_switch),
                    checked = uiState.cypherKillSwitch,
                    enabled = true,
                    colors = colors,
                    modifier = Modifier.weight(1f),
                    onCheckedChange = { enabled ->
                        mainViewModel.setKillSwitch(enabled)
                    },
                )
            }
            val compactToggleHint = when {
                uiState.cypherKillSwitchBlocked -> stringResource(R.string.cypher_kill_switch_blocked_hint)
                uiState.postPsiphonApplying -> stringResource(R.string.cypher_psiphon_applying)
                uiState.torApplying -> stringResource(R.string.cypher_tor_applying)
                else -> null
            }
            // The random-exit warning itself is the enable dialog
            // above (confirm / don't-show-again), not a permanent line
            // here — otherwise the opt-out would mean nothing.
            compactToggleHint?.let { hint ->
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.subtitle,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (!uiState.cypherReady && uiState.cypherPrepareFailed) {
                Button(
                    onClick = { mainViewModel.ensureCypherReady() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.onButton,
                    ),
                ) {
                    Text(text = stringResource(R.string.cypher_retry))
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun CypherTopActionButton(
    text: String,
    iconRes: Int,
    colors: CypherColors,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.card)
            .border(1.dp, colors.cardBorder, RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.size(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
            color = colors.title,
            maxLines = 1,
        )
    }
}

@Composable
private fun CypherCompactToggle(
    text: String,
    checked: Boolean,
    enabled: Boolean,
    colors: CypherColors,
    modifier: Modifier = Modifier,
    onCheckedChange: (Boolean) -> Unit,
) {
    Column(
        modifier = modifier
            .height(78.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.card)
            .border(
                1.dp,
                if (checked) colors.accent else colors.cardBorder,
                RoundedCornerShape(16.dp),
            )
            .clickable(enabled = enabled, role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 16.sp,
            ),
            color = if (enabled) colors.title else colors.subtitle,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.height(32.dp),
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            modifier = Modifier.scale(0.82f),
            colors = SwitchDefaults.colors(
                checkedTrackColor = colors.accent,
                checkedThumbColor = colors.onButton,
                uncheckedTrackColor = colors.cardBorder,
                uncheckedThumbColor = colors.subtitle,
            ),
        )
    }
}

/** A country code as flag + localized name with the code, e.g. 🇩🇪 آلمان (DE). */
@Composable
internal fun countryDisplayName(code: String): String {
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    val name = remember(code, locale) {
        Locale.Builder().setRegion(code).build().getDisplayCountry(locale)
    }
    val label = if (name.isBlank() || name == code) code else "$name ($code)"
    val flag = CypherExitCountry.flagEmoji(code)
    return if (flag.isEmpty()) label else "$flag $label"
}

/** The chosen exit country as the card names it: 🌐 خودکار, or flag + country with its h2/h3 path. */
@Composable
internal fun exitCountrySelectionText(selection: CypherExitCountry.Selection): String =
    if (selection.isAuto) {
        "🌐 " + stringResource(R.string.cypher_exit_country_auto)
    } else {
        countryDisplayName(selection.code.orEmpty()) + " · " + selection.kind.name.lowercase()
    }

/**
 * Cypher: the exit-country menu. خودکار is the original WARP h2 path; the
 * h2 countries run gool through that country's NAT64; the h3 countries run
 * MASQUE over HTTP/3 with the handshake through Psiphon there, full-speed
 * after connecting and slower to start. The h3 list is exactly the real
 * Psiphon egress regions, loaded by the ViewModel; no country is invented
 * or promised to connect. With Psiphon/Tor on, that hop stays the final
 * exit and the chosen country only sets the WARP path beneath it, which
 * the protocol label and the verified-country row say out loud.
 */
@Composable
internal fun CypherExitCountryCard(
    uiState: MainUiState,
    connecting: Boolean,
    colors: CypherColors,
    openSignal: Int = 0,
    onSelect: (CypherExitCountry.Selection) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    // Failure-guidance quick action: open the menu on signal.
    LaunchedEffect(openSignal) {
        if (openSignal > 0) expanded = true
    }
    val selection = uiState.cypherExitCountry
    val enabled = CypherExitCountry.menuEnabled(
        ready = uiState.cypherReady,
        connecting = connecting,
        applying = uiState.cypherExitCountryApplying,
    )
    val subtitle = when {
        uiState.cypherExitCountryApplying -> stringResource(R.string.cypher_exit_country_applying)
        uiState.cypherOwnerSelectedName != null -> stringResource(R.string.cypher_exit_country_owner_hint)
        selection.kind == CypherExitCountry.Kind.H2 -> stringResource(R.string.cypher_exit_country_h2_hint)
        selection.kind == CypherExitCountry.Kind.H3 -> stringResource(R.string.cypher_exit_country_h3_hint)
        else -> stringResource(R.string.cypher_exit_country_auto_hint)
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(colors.card)
                .border(1.dp, colors.cardBorder, RoundedCornerShape(20.dp))
                .clickable(enabled = enabled, role = Role.Button) { expanded = true }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.cypher_exit_country),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.title,
                )
                Text(
                    text = exitCountrySelectionText(selection),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 24.sp,
                    ),
                    color = if (enabled) colors.title else colors.subtitle,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.subtitle,
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_expand_more_24dp),
                contentDescription = stringResource(R.string.cypher_exit_country),
                tint = if (enabled) colors.accent else colors.subtitle,
            )
        }
        DropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 480.dp),
            containerColor = colors.menuSurface,
        ) {
            DropdownMenuItem(
                text = { CountryMenuText("🌐 " + stringResource(R.string.cypher_exit_country_auto), colors) },
                onClick = {
                    expanded = false
                    onSelect(CypherExitCountry.AUTO)
                },
                trailingIcon = { SelectionCheck(selection.isAuto, colors) },
            )
            HorizontalDivider(color = colors.cardBorder)
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.cypher_exit_country_group_h2),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.accent,
                    )
                },
                onClick = {},
                enabled = false,
            )
            CypherExitCountry.H2_COUNTRIES.forEach { code ->
                val item = CypherExitCountry.Selection(CypherExitCountry.Kind.H2, code)
                DropdownMenuItem(
                    text = { CountryMenuText(countryDisplayName(code), colors) },
                    onClick = {
                        expanded = false
                        onSelect(item)
                    },
                    trailingIcon = { SelectionCheck(selection == item, colors) },
                )
            }
            HorizontalDivider(color = colors.cardBorder)
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.cypher_exit_country_group_h3),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.accent,
                    )
                },
                onClick = {},
                enabled = false,
            )
            if (uiState.cypherH3Countries.isEmpty()) {
                DropdownMenuItem(
                    text = { CountryMenuText(stringResource(R.string.cypher_exit_country_h3_empty), colors) },
                    onClick = {},
                    enabled = false,
                )
            } else {
                uiState.cypherH3Countries.forEach { code ->
                    val item = CypherExitCountry.Selection(CypherExitCountry.Kind.H3, code)
                    DropdownMenuItem(
                        text = { CountryMenuText(countryDisplayName(code), colors) },
                        onClick = {
                            expanded = false
                            onSelect(item)
                        },
                        trailingIcon = { SelectionCheck(selection == item, colors) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CountryMenuText(text: String, colors: CypherColors) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge.copy(
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 24.sp,
        ),
        color = colors.title,
    )
}

@Composable
private fun SelectionCheck(selected: Boolean, colors: CypherColors) {
    if (selected) {
        Icon(
            painter = painterResource(R.drawable.ic_fab_check),
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.size(24.dp),
        )
    } else {
        Spacer(modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun CypherInfoRow(label: String, value: String, colors: CypherColors) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.subtitle,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = colors.title,
            textAlign = TextAlign.End,
        )
    }
}
