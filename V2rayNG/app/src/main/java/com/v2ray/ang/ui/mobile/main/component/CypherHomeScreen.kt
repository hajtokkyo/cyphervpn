package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.core.CypherConnectMode
import com.v2ray.ang.core.CypherExitCountry
import com.v2ray.ang.core.CypherHomeMode
import com.v2ray.ang.core.CypherPostHop
import com.v2ray.ang.extension.toSpeedString
import com.v2ray.ang.extension.toTrafficString
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.ui.mobile.compose.ThemeManager
import com.v2ray.ang.ui.mobile.main.CypherRefreshResult
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainStatus
import com.v2ray.ang.ui.mobile.main.MainUiState
import com.v2ray.ang.vm.MainViewModel
import java.util.Locale

/**
 * Cypher home (owner orders 2026-12-16): native Material 3, portrait
 * only, adapting to the device width, density and font scale. One
 * focal point, the globe, with the status in words under it and one
 * clear connect button. «خودکار» tries the priority path first and
 * falls back to the other path on failure, naming every step;
 * «دستی» connects only through the picked path, blue Aether or pink
 * sent servers. Connected is shown only after real traffic verified
 * the exit. The chain after the first hop (Psiphon, Tor, or the user
 * exit config) and the kill switch sit in both selections. Logs live
 * only in settings.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CypherHomeScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onAdvanced: () -> Unit,
    onOpenSniPicker: () -> Unit = onAdvanced,
) {
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val isRunning = uiState.isRunning
    val connected = isRunning && uiState.status == MainStatus.Connected
    val connecting = uiState.status is MainStatus.Connecting
    val colors = cypherColors()
    val mode = uiState.cypherMode
    val serversMode = mode == CypherHomeMode.SERVERS
    val automatic =
        uiState.cypherConnectSelection == CypherConnectMode.Selection.AUTO
    val modeColor = if (serversMode) colors.modeServers else colors.modeAether
    val modeSolid =
        if (serversMode) colors.modeServersSolid else colors.modeAetherSolid
    val noServerSelected = serversMode && uiState.cypherOwnerSelectedName == null
    var exitMenuOpenSignal by remember { mutableStateOf(0) }
    var showUserExitPaste by remember { mutableStateOf(false) }

    // Enabling Psiphon/Tor first shows the random-exit warning with a
    // confirm button and «دیگر نمایش نده»; dismissing cancels.
    var pendingPostHopEnable by remember { mutableStateOf<CypherPostHop.Mode?>(null) }

    fun enablePostHop(hop: CypherPostHop.Mode) {
        val changed = when (hop) {
            CypherPostHop.Mode.PSIPHON -> mainViewModel.setPostPsiphon(true)
            CypherPostHop.Mode.TOR -> mainViewModel.setPostTor(true)
            CypherPostHop.Mode.USER_EXIT -> mainViewModel.setUserExit(true)
            CypherPostHop.Mode.NONE -> false
        }
        if (changed && connected) {
            onAction(MainAction.RestartService)
        }
    }

    fun requestPostHopEnable(hop: CypherPostHop.Mode) {
        val hidden = if (hop == CypherPostHop.Mode.USER_EXIT) {
            MmkvManager.isCypherUserExitWarningHidden()
        } else {
            MmkvManager.isCypherPostHopWarningHidden()
        }
        if (hidden) enablePostHop(hop) else pendingPostHopEnable = hop
    }

    pendingPostHopEnable?.let { hop ->
        AlertDialog(
            onDismissRequest = { pendingPostHopEnable = null },
            title = { Text(text = stringResource(R.string.cypher_posthop_warning_title)) },
            text = {
                Text(
                    text = stringResource(
                        if (hop == CypherPostHop.Mode.USER_EXIT) {
                            R.string.cypher_user_exit_warning
                        } else {
                            R.string.cypher_posthop_random_exit_warning
                        },
                    ),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingPostHopEnable = null
                        enablePostHop(hop)
                    },
                ) {
                    Text(text = stringResource(R.string.cypher_posthop_warning_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        if (hop == CypherPostHop.Mode.USER_EXIT) {
                            MmkvManager.setCypherUserExitWarningHidden(true)
                        } else {
                            MmkvManager.setCypherPostHopWarningHidden(true)
                        }
                        pendingPostHopEnable = null
                        enablePostHop(hop)
                    },
                ) {
                    Text(text = stringResource(R.string.cypher_posthop_warning_dont_show_again))
                }
            },
        )
    }

    // User exit config paste («کانفیگ خروجی»): validated in the
    // ViewModel, stored only on this device, never shown back.
    if (showUserExitPaste) {
        var pasteText by remember { mutableStateOf("") }
        var pasteInvalid by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showUserExitPaste = false },
            title = { Text(text = stringResource(R.string.cypher_user_exit_paste_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = stringResource(R.string.cypher_user_exit_paste_hint))
                    OutlinedTextField(
                        value = pasteText,
                        onValueChange = {
                            pasteText = it
                            pasteInvalid = false
                        },
                        singleLine = false,
                        maxLines = 4,
                        isError = pasteInvalid,
                        placeholder = { Text(text = "vless://…") },
                    )
                    if (pasteInvalid) {
                        Text(
                            text = stringResource(R.string.cypher_user_exit_invalid),
                            color = colors.danger,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (mainViewModel.saveUserExitConfig(pasteText)) {
                            showUserExitPaste = false
                            if (connected) onAction(MainAction.RestartService)
                        } else {
                            pasteInvalid = true
                        }
                    },
                ) {
                    Text(text = stringResource(R.string.cypher_user_exit_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUserExitPaste = false }) {
                    Text(text = stringResource(R.string.action_cancel))
                }
            },
        )
    }

    LaunchedEffect(Unit) { mainViewModel.ensureCypherReady() }

    // Failover and automatic path fallback: the ViewModel chose the
    // next server or path and announced it; retry the connect onto it.
    LaunchedEffect(uiState.cypherAutoRetrySignal) {
        if (uiState.cypherAutoRetrySignal > 0) onAction(MainAction.RestartService)
    }

    fun onConnectTap() {
        if (!isRunning && !connecting) mainViewModel.prepareConnect()
        onAction(MainAction.ToggleService)
    }

    val attemptPath = uiState.cypherAttemptPath ?: mode
    val statusText = when {
        uiState.cypherKillSwitchBlocked ->
            stringResource(R.string.cypher_kill_switch_blocked)
        !uiState.cypherReady && uiState.cypherPrepareFailed ->
            stringResource(R.string.cypher_prepare_failed)
        !uiState.cypherReady && uiState.cypherFetchingKeys ->
            stringResource(R.string.cypher_fetching_keys)
        !uiState.cypherReady -> stringResource(R.string.cypher_preparing)
        connected -> stringResource(
            if (attemptPath == CypherHomeMode.SERVERS) {
                R.string.cypher_connected_via_servers
            } else {
                R.string.cypher_connected_via_aether
            },
        )
        connecting && automatic -> stringResource(
            if (attemptPath == CypherHomeMode.SERVERS) {
                R.string.cypher_trying_servers
            } else {
                R.string.cypher_trying_aether
            },
        )
        connecting -> (uiState.status as MainStatus.Connecting).message
        uiState.cypherAutoBothFailed ->
            stringResource(R.string.cypher_auto_both_failed)
        noServerSelected && !automatic ->
            stringResource(R.string.cypher_select_server_first)
        else -> stringResource(R.string.cypher_tap_to_connect)
    }
    val statusColor = when {
        uiState.cypherKillSwitchBlocked -> colors.danger
        connected -> colors.statusConnected
        connecting -> colors.statusConnecting
        uiState.cypherAutoBothFailed -> colors.danger
        else -> colors.statusIdle
    }

    CypherBackground(colors = colors) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                            color = colors.title,
                        )
                        Text(
                            text = stringResource(R.string.cypher_home_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.subtitle,
                        )
                    }
                },
                actions = {
                    CypherThemeButton(colors = colors)
                    IconButton(
                        onClick = onAdvanced,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_settings_24dp),
                            contentDescription = stringResource(R.string.title_settings),
                            tint = colors.title,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.background,
                ),
            )

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val wide = maxWidth >= 600.dp
                val globeSize = when {
                    maxWidth < 360.dp -> 200.dp
                    wide -> 280.dp
                    else -> 240.dp
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .widthIn(max = 600.dp)
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = if (wide) 24.dp else 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // خودکار / دستی: the connection selection.
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SegmentedButton(
                                selected = automatic,
                                onClick = {
                                    mainViewModel.setConnectSelection(
                                        CypherConnectMode.Selection.AUTO,
                                    )
                                },
                                enabled = !connecting,
                                shape = SegmentedButtonDefaults.itemShape(0, 2),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = colors.modeAetherContainer,
                                    activeContentColor = colors.title,
                                    inactiveContainerColor = colors.card,
                                    inactiveContentColor = colors.subtitle,
                                    activeBorderColor = colors.modeAether,
                                    inactiveBorderColor = colors.cardBorder,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.cypher_connect_auto),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                    ),
                                )
                            }
                            SegmentedButton(
                                selected = !automatic,
                                onClick = {
                                    mainViewModel.setConnectSelection(
                                        CypherConnectMode.Selection.MANUAL,
                                    )
                                },
                                enabled = !connecting,
                                shape = SegmentedButtonDefaults.itemShape(1, 2),
                                colors = SegmentedButtonDefaults.colors(
                                    activeContainerColor = colors.modeServersContainer,
                                    activeContentColor = colors.title,
                                    inactiveContainerColor = colors.card,
                                    inactiveContentColor = colors.subtitle,
                                    activeBorderColor = colors.modeServers,
                                    inactiveBorderColor = colors.cardBorder,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.cypher_connect_manual),
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontWeight = FontWeight.Bold,
                                    ),
                                )
                            }
                        }
                        Text(
                            text = stringResource(
                                if (automatic) {
                                    R.string.cypher_connect_auto_hint
                                } else {
                                    R.string.cypher_connect_manual_hint
                                },
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.subtitle,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (automatic) {
                            // اول Aether / اول سرورهای ارسالی.
                            Text(
                                text = stringResource(R.string.cypher_auto_priority),
                                style = MaterialTheme.typography.labelLarge,
                                color = colors.subtitle,
                            )
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                SegmentedButton(
                                    selected = uiState.cypherAutoPriority ==
                                        CypherConnectMode.Priority.AETHER_FIRST,
                                    onClick = {
                                        mainViewModel.setAutoPriority(
                                            CypherConnectMode.Priority.AETHER_FIRST,
                                        )
                                    },
                                    enabled = !connecting,
                                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                                    colors = SegmentedButtonDefaults.colors(
                                        activeContainerColor = colors.modeAetherContainer,
                                        activeContentColor = colors.modeAether,
                                        inactiveContainerColor = colors.card,
                                        inactiveContentColor = colors.subtitle,
                                        activeBorderColor = colors.modeAether,
                                        inactiveBorderColor = colors.cardBorder,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.cypher_priority_aether_first,
                                        ),
                                    )
                                }
                                SegmentedButton(
                                    selected = uiState.cypherAutoPriority ==
                                        CypherConnectMode.Priority.SERVERS_FIRST,
                                    onClick = {
                                        mainViewModel.setAutoPriority(
                                            CypherConnectMode.Priority.SERVERS_FIRST,
                                        )
                                    },
                                    enabled = !connecting,
                                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                                    colors = SegmentedButtonDefaults.colors(
                                        activeContainerColor = colors.modeServersContainer,
                                        activeContentColor = colors.modeServers,
                                        inactiveContainerColor = colors.card,
                                        inactiveContentColor = colors.subtitle,
                                        activeBorderColor = colors.modeServers,
                                        inactiveBorderColor = colors.cardBorder,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.cypher_priority_servers_first,
                                        ),
                                    )
                                }
                            }
                        } else {
                            // دستی: the two-state path switch.
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                SegmentedButton(
                                    selected = mode == CypherHomeMode.AETHER,
                                    onClick = {
                                        if (mainViewModel.setCypherMode(
                                                CypherHomeMode.AETHER,
                                            ) && connected
                                        ) {
                                            onAction(MainAction.RestartService)
                                        }
                                    },
                                    enabled = !connecting,
                                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                                    colors = SegmentedButtonDefaults.colors(
                                        activeContainerColor = colors.modeAetherContainer,
                                        activeContentColor = colors.modeAether,
                                        inactiveContainerColor = colors.card,
                                        inactiveContentColor = colors.subtitle,
                                        activeBorderColor = colors.modeAether,
                                        inactiveBorderColor = colors.cardBorder,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp),
                                ) {
                                    Text(text = stringResource(R.string.cypher_mode_aether))
                                }
                                SegmentedButton(
                                    selected = mode == CypherHomeMode.SERVERS,
                                    onClick = {
                                        if (mainViewModel.setCypherMode(
                                                CypherHomeMode.SERVERS,
                                            ) && connected
                                        ) {
                                            onAction(MainAction.RestartService)
                                        }
                                    },
                                    enabled = !connecting,
                                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                                    colors = SegmentedButtonDefaults.colors(
                                        activeContainerColor = colors.modeServersContainer,
                                        activeContentColor = colors.modeServers,
                                        inactiveContainerColor = colors.card,
                                        inactiveContentColor = colors.subtitle,
                                        activeBorderColor = colors.modeServers,
                                        inactiveBorderColor = colors.cardBorder,
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp),
                                ) {
                                    Text(text = stringResource(R.string.cypher_owner_configs))
                                }
                            }
                            Text(
                                text = stringResource(
                                    if (serversMode) {
                                        R.string.cypher_mode_hint_servers
                                    } else {
                                        R.string.cypher_mode_hint_aether
                                    },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = modeColor,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }

                    // The globe: the one focal point. Tapping it does
                    // the same as the connect button below.
                    val connectLabel = stringResource(
                        when {
                            uiState.cypherKillSwitchBlocked -> R.string.cypher_reconnect
                            connected -> R.string.cypher_disconnect
                            connecting -> R.string.cypher_connecting
                            else -> R.string.cypher_connect
                        },
                    )
                    CypherGlobe(
                        colors = colors,
                        connected = connected,
                        connecting = connecting,
                        failed = uiState.cypherConnectFailed ||
                            uiState.cypherKillSwitchBlocked,
                        enabled = uiState.cypherReady &&
                            !(noServerSelected && !automatic && !connected),
                        verifiedExitCountry = if (connected) {
                            uiState.cypherVerifiedExitCountry
                        } else {
                            null
                        },
                        modeColor = modeColor,
                        globeSize = globeSize,
                        onClick = { onConnectTap() },
                        modifier = Modifier.semantics {
                            contentDescription = connectLabel
                        },
                    )

                    // Status in words, with its colour dot.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .background(statusColor, CircleShape),
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.title,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Button(
                        onClick = { onConnectTap() },
                        enabled = uiState.cypherReady &&
                            !(noServerSelected && !automatic && !connected),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (connected) {
                                colors.danger
                            } else {
                                modeSolid
                            },
                            contentColor = colors.onButton,
                            disabledContainerColor = colors.cardBorder,
                            disabledContentColor = colors.subtitle,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp),
                    ) {
                        if (connecting) {
                            CircularProgressIndicator(
                                color = colors.onButton,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(
                            text = connectLabel,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                            ),
                        )
                    }

                    // Real stats: down/up rate, session totals, tunnel
                    // ping. Zero and a dash before connecting, never
                    // invented numbers.
                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.outlinedCardColors(containerColor = colors.card),
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        CompositionLocalProvider(
                            LocalLayoutDirection provides LayoutDirection.Ltr,
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column {
                                    Text(
                                        text = "↓ " +
                                            uiState.cypherTraffic.downBps.toSpeedString(),
                                        color = if (connected) {
                                            colors.verified
                                        } else {
                                            colors.subtitle
                                        },
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "↑ " +
                                            uiState.cypherTraffic.upBps.toSpeedString(),
                                        color = if (connected) {
                                            colors.modeServers
                                        } else {
                                            colors.subtitle
                                        },
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = stringResource(
                                            R.string.cypher_traffic_session,
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.subtitle,
                                    )
                                    Text(
                                        text = "↓ " +
                                            uiState.cypherTraffic.sessionDownBytes
                                                .toTrafficString() +
                                            "  ↑ " +
                                            uiState.cypherTraffic.sessionUpBytes
                                                .toTrafficString(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.title,
                                    )
                                }
                                Column(
                                    horizontalAlignment = Alignment.End,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clickable(enabled = connected) {
                                            mainViewModel.measureCypherPing()
                                        }
                                        .padding(horizontal = 4.dp),
                                    verticalArrangement = Arrangement.Center,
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
                    }

                    // Aether surface: the SNI choice row. Servers
                    // surface: the refresh row. In automatic mode the
                    // priority path's surface shows, which is the path
                    // the next connect starts from.
                    if (!serversMode) {
                        OutlinedCard(
                            onClick = onOpenSniPicker,
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.outlinedCardColors(containerColor = colors.card),
                            border = BorderStroke(1.dp, colors.cardBorder),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.cypher_sni_choice),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.title,
                                    )
                                    Text(
                                        text = MmkvManager.getCypherSniChoice()
                                            ?: stringResource(R.string.cypher_sni_auto),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.modeAether,
                                    )
                                }
                                Icon(
                                    painter = painterResource(
                                        R.drawable.ic_expand_more_24dp,
                                    ),
                                    contentDescription = stringResource(
                                        R.string.cypher_sni_choice,
                                    ),
                                    tint = colors.modeAether,
                                )
                            }
                        }
                    } else {
                        OutlinedCard(
                            onClick = { mainViewModel.refreshServersManually() },
                            enabled = !uiState.cypherOwnerLoading,
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.outlinedCardColors(containerColor = colors.card),
                            border = BorderStroke(1.dp, colors.cardBorder),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(
                                            R.string.cypher_refresh_servers_row,
                                        ),
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = colors.title,
                                    )
                                    uiState.cypherOwnerRefreshResult?.let { result ->
                                        Text(
                                            text = stringResource(
                                                when (result) {
                                                    CypherRefreshResult.UPDATED ->
                                                        R.string.cypher_refresh_updated
                                                    CypherRefreshResult.CURRENT ->
                                                        R.string.cypher_refresh_current
                                                    CypherRefreshResult.FAILED ->
                                                        R.string.cypher_refresh_failed
                                                },
                                            ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (
                                                result == CypherRefreshResult.FAILED
                                            ) {
                                                colors.danger
                                            } else {
                                                colors.verified
                                            },
                                        )
                                    }
                                }
                                if (uiState.cypherOwnerLoading) {
                                    CircularProgressIndicator(
                                        color = colors.modeServers,
                                        modifier = Modifier.size(22.dp),
                                    )
                                } else {
                                    Icon(
                                        painter = painterResource(
                                            R.drawable.ic_refresh_24dp,
                                        ),
                                        contentDescription = stringResource(
                                            R.string.cypher_refresh_servers_row,
                                        ),
                                        tint = colors.modeServers,
                                    )
                                }
                            }
                        }
                    }

                    // Verified session facts, only once the exit
                    // check has passed.
                    if (connected) {
                        val sessionRows = buildList {
                            uiState.cypherExitIp?.let { exitIp ->
                                add(
                                    stringResource(R.string.cypher_label_exit_ip) to
                                        exitIp,
                                )
                            }
                            uiState.cypherVerifiedExitCountry?.let { country ->
                                val hop = when {
                                    uiState.postPsiphon -> " · Psiphon"
                                    uiState.tor -> " · Tor"
                                    uiState.userExit -> " · " +
                                        stringResource(R.string.cypher_user_exit)
                                    else -> ""
                                }
                                add(
                                    stringResource(
                                        R.string.cypher_label_exit_country,
                                    ) to countryDisplayName(country) + hop,
                                )
                            }
                            add(
                                stringResource(R.string.cypher_label_protocol) to
                                    uiState.cypherProtocolLabel,
                            )
                            uiState.cypherSni?.let { sni ->
                                add(stringResource(R.string.cypher_label_sni) to sni)
                            }
                        }
                        OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.outlinedCardColors(containerColor = colors.card),
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                            Column(
                                modifier = Modifier.padding(
                                    horizontal = 16.dp, vertical = 12.dp,
                                ),
                            ) {
                                sessionRows.forEachIndexed { index, (label, value) ->
                                    if (index > 0) {
                                        HorizontalDivider(
                                            color = colors.cardBorder,
                                            modifier = Modifier.padding(vertical = 8.dp),
                                        )
                                    }
                                    CypherInfoRow(label, value, colors)
                                }
                            }
                        }
                    }

                    if (!serversMode) {
                        CypherExitCountryCard(
                            uiState = uiState,
                            connecting = connecting,
                            colors = colors,
                            openSignal = exitMenuOpenSignal,
                            onSelect = { selection ->
                                if (mainViewModel.selectExitCountry(selection) &&
                                    connected
                                ) {
                                    onAction(MainAction.RestartService)
                                }
                            },
                        )
                    } else {
                        OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.outlinedCardColors(containerColor = colors.card),
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                            Column(
                                modifier = Modifier.padding(
                                    horizontal = 16.dp, vertical = 12.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CypherSwitchRow(
                                    title = stringResource(R.string.cypher_server_auto),
                                    subtitle = stringResource(
                                        R.string.cypher_server_auto_hint,
                                    ),
                                    checked = uiState.cypherServerAuto,
                                    enabled = !connecting,
                                    accent = colors.modeServers,
                                    colors = colors,
                                    onCheckedChange = { auto ->
                                        mainViewModel.setServerAuto(auto)
                                        if (auto && connected) {
                                            onAction(MainAction.RestartService)
                                        }
                                    },
                                )
                                uiState.cypherAutoFailoverTo?.let { next ->
                                    Text(
                                        text = stringResource(
                                            R.string.cypher_auto_failover, next,
                                        ),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                        ),
                                        color = colors.modeServers,
                                    )
                                }
                                Button(
                                    onClick = {
                                        mainViewModel.probeOwnerServerPings()
                                    },
                                    enabled = !uiState.cypherPingTesting &&
                                        !connected && !connecting,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.modeServersSolid,
                                        contentColor = colors.onButton,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                ) {
                                    if (uiState.cypherPingTesting) {
                                        CircularProgressIndicator(
                                            color = colors.onButton,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = stringResource(
                                                R.string.cypher_ping_testing,
                                            ),
                                        )
                                    } else {
                                        Text(
                                            text = stringResource(
                                                R.string.cypher_ping_test,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                        CypherServerList(
                            uiState = uiState,
                            colors = colors,
                            onSelect = { name ->
                                mainViewModel.selectOwnerConfig(name)
                                if (connected) onAction(MainAction.RestartService)
                            },
                        )
                    }

                    // The clear escape when the chosen country failed:
                    // one tap back to خودکار and a fresh connect.
                    if (!serversMode && CypherExitCountry.showAutoFallback(
                            selection = uiState.cypherExitCountry,
                            failedSelection = uiState.cypherFailedExitCountry,
                            ownerSelected = uiState.cypherOwnerSelectedName != null,
                            connected = connected,
                            connecting = connecting,
                            connectFailed = uiState.cypherConnectFailed,
                            killSwitchBlocked = uiState.cypherKillSwitchBlocked,
                        )
                    ) {
                        OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.outlinedCardColors(containerColor = colors.card),
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                            Column(
                                modifier = Modifier.padding(
                                    horizontal = 16.dp, vertical = 12.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.cypher_exit_country_failed,
                                        uiState.cypherExitCountry.code
                                            ?.let { countryDisplayName(it) }.orEmpty(),
                                    ),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.title,
                                )
                                Button(
                                    onClick = {
                                        if (mainViewModel.selectExitCountry(
                                                CypherExitCountry.AUTO,
                                            )
                                        ) {
                                            onConnectTap()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.modeAetherSolid,
                                        contentColor = colors.onButton,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            R.string.cypher_connect_with_auto,
                                        ),
                                    )
                                }
                            }
                        }
                    }

                    // Failure guidance: what to change, with buttons
                    // straight to the pickers. Both automatic paths
                    // failing gets its own clear error.
                    if (uiState.cypherConnectFailed && !connecting && !connected) {
                        OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.outlinedCardColors(containerColor = colors.card),
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                            Column(
                                modifier = Modifier.padding(
                                    horizontal = 16.dp, vertical = 12.dp,
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        when {
                                            uiState.cypherAutoBothFailed ->
                                                R.string.cypher_auto_both_failed_guidance
                                            uiState.userExit ->
                                                R.string.cypher_connect_failed_guidance_exit
                                            serversMode ->
                                                R.string.cypher_connect_failed_guidance_servers
                                            else ->
                                                R.string.cypher_connect_failed_guidance
                                        },
                                    ),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = FontWeight.SemiBold,
                                    ),
                                    color = colors.title,
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    when {
                                        uiState.userExit -> {
                                            Button(
                                                onClick = { showUserExitPaste = true },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = modeSolid,
                                                    contentColor = colors.onButton,
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.cypher_user_exit_replace,
                                                    ),
                                                )
                                            }
                                            Button(
                                                onClick = {
                                                    if (mainViewModel.setUserExit(false)) {
                                                        onConnectTap()
                                                    }
                                                },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = modeSolid,
                                                    contentColor = colors.onButton,
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.cypher_user_exit,
                                                    ),
                                                )
                                            }
                                        }
                                        serversMode -> {
                                            Button(
                                                onClick = {
                                                    mainViewModel.refreshServersManually()
                                                },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = colors.modeServersSolid,
                                                    contentColor = colors.onButton,
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.cypher_refresh_servers_row,
                                                    ),
                                                )
                                            }
                                            Button(
                                                onClick = {
                                                    mainViewModel.probeOwnerServerPings()
                                                },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = colors.modeServersSolid,
                                                    contentColor = colors.onButton,
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.cypher_change_server,
                                                    ),
                                                )
                                            }
                                        }
                                        else -> {
                                            Button(
                                                onClick = onOpenSniPicker,
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = colors.modeAetherSolid,
                                                    contentColor = colors.onButton,
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.cypher_change_sni,
                                                    ),
                                                )
                                            }
                                            Button(
                                                onClick = { exitMenuOpenSignal++ },
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = colors.modeAetherSolid,
                                                    contentColor = colors.onButton,
                                                ),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        R.string.cypher_change_exit_country,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Exit layer and kill switch, in both selections.
                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.outlinedCardColors(containerColor = colors.card),
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Column(
                            modifier = Modifier.padding(
                                horizontal = 16.dp, vertical = 4.dp,
                            ),
                        ) {
                            CypherSwitchRow(
                                title = stringResource(R.string.cypher_psiphon),
                                subtitle = null,
                                checked = uiState.postPsiphon,
                                enabled = CypherPostHop.homeSwitchEnabled(
                                    connecting, uiState.postPsiphonApplying,
                                ),
                                accent = modeColor,
                                colors = colors,
                                onCheckedChange = { enabled ->
                                    if (enabled) {
                                        requestPostHopEnable(CypherPostHop.Mode.PSIPHON)
                                    } else if (
                                        mainViewModel.setPostPsiphon(false) && connected
                                    ) {
                                        onAction(MainAction.RestartService)
                                    }
                                },
                            )
                            HorizontalDivider(color = colors.cardBorder)
                            CypherSwitchRow(
                                title = stringResource(R.string.cypher_tor),
                                subtitle = null,
                                checked = uiState.tor,
                                enabled = CypherPostHop.homeSwitchEnabled(
                                    connecting, uiState.torApplying,
                                ),
                                accent = modeColor,
                                colors = colors,
                                onCheckedChange = { enabled ->
                                    if (enabled) {
                                        requestPostHopEnable(CypherPostHop.Mode.TOR)
                                    } else if (
                                        mainViewModel.setPostTor(false) && connected
                                    ) {
                                        onAction(MainAction.RestartService)
                                    }
                                },
                            )
                            HorizontalDivider(color = colors.cardBorder)
                            CypherSwitchRow(
                                title = stringResource(R.string.cypher_kill_switch),
                                subtitle = null,
                                checked = uiState.cypherKillSwitch,
                                enabled = true,
                                accent = modeColor,
                                colors = colors,
                                onCheckedChange = { enabled ->
                                    mainViewModel.setKillSwitch(enabled)
                                },
                            )
                        }
                    }

                    // User exit config («کانفیگ خروجی»): name and
                    // protocol only; the URI is never shown back.
                    OutlinedCard(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.outlinedCardColors(containerColor = colors.card),
                        border = BorderStroke(1.dp, colors.cardBorder),
                    ) {
                        Column(
                            modifier = Modifier.padding(
                                horizontal = 16.dp, vertical = 12.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CypherSwitchRow(
                                title = stringResource(R.string.cypher_user_exit),
                                subtitle = uiState.cypherUserExitName?.let { name ->
                                    name + (uiState.cypherUserExitProtocol
                                        ?.let { " · $it" } ?: "")
                                } ?: stringResource(R.string.cypher_user_exit_none),
                                checked = uiState.userExit,
                                enabled = CypherPostHop.homeSwitchEnabled(
                                    connecting, uiState.userExitApplying,
                                ),
                                accent = modeColor,
                                colors = colors,
                                onCheckedChange = { enabled ->
                                    when {
                                        enabled &&
                                            uiState.cypherUserExitName == null ->
                                            showUserExitPaste = true
                                        enabled -> requestPostHopEnable(
                                            CypherPostHop.Mode.USER_EXIT,
                                        )
                                        mainViewModel.setUserExit(false) &&
                                            connected ->
                                            onAction(MainAction.RestartService)
                                    }
                                },
                            )
                            Text(
                                text = stringResource(R.string.cypher_user_exit_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.subtitle,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = { showUserExitPaste = true },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                ) {
                                    Text(
                                        text = stringResource(
                                            if (uiState.cypherUserExitName == null) {
                                                R.string.cypher_user_exit_paste_title
                                            } else {
                                                R.string.cypher_user_exit_replace
                                            },
                                        ),
                                        color = modeColor,
                                    )
                                }
                                if (uiState.cypherUserExitName != null) {
                                    TextButton(
                                        onClick = {
                                            if (mainViewModel.removeUserExitConfig() &&
                                                connected
                                            ) {
                                                onAction(MainAction.RestartService)
                                            }
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    ) {
                                        Text(
                                            text = stringResource(
                                                R.string.cypher_user_exit_remove,
                                            ),
                                            color = colors.danger,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val applyingHint = when {
                        uiState.cypherKillSwitchBlocked ->
                            stringResource(R.string.cypher_kill_switch_blocked_hint)
                        uiState.postPsiphonApplying ->
                            stringResource(R.string.cypher_psiphon_applying)
                        uiState.torApplying ->
                            stringResource(R.string.cypher_tor_applying)
                        uiState.userExitApplying ->
                            stringResource(R.string.cypher_user_exit)
                        else -> null
                    }
                    applyingHint?.let { hint ->
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.subtitle,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    if (!uiState.cypherReady && uiState.cypherPrepareFailed) {
                        Button(
                            onClick = { mainViewModel.ensureCypherReady() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.modeAetherSolid,
                                contentColor = colors.onButton,
                            ),
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) {
                            Text(text = stringResource(R.string.cypher_retry))
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

/**
 * The sun/moon button at the top of home: cycles automatic, day,
 * night. The current choice is named beside the icon, and the same
 * stored setting the settings row edits, so both always agree.
 */
@Composable
private fun CypherThemeButton(colors: CypherColors) {
    val mode by ThemeManager.themeMode.collectAsState()
    val (iconRes, labelRes) = when (mode) {
        ThemeManager.MODE_DAY -> R.drawable.ic_cypher_theme_day_24dp to
            R.string.cypher_theme_day
        ThemeManager.MODE_NIGHT -> R.drawable.ic_cypher_theme_night_24dp to
            R.string.cypher_theme_night
        else -> R.drawable.ic_cypher_theme_auto_24dp to R.string.cypher_theme_auto
    }
    val label = stringResource(labelRes)
    val themeCycleDescription = stringResource(R.string.cypher_theme_cycle, label)
    TextButton(
        onClick = { ThemeManager.cycleThemeMode() },
        modifier = Modifier
            .heightIn(min = 48.dp)
            .semantics {
                contentDescription = themeCycleDescription
            },
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = colors.title,
            modifier = Modifier.size(22.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = colors.title,
        )
    }
}

/** One native switch row: title, optional subtitle, 48dp target. */
@Composable
private fun CypherSwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    enabled: Boolean,
    accent: Color,
    colors: CypherColors,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, role = Role.Switch) {
                onCheckedChange(!checked)
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (enabled) colors.title else colors.subtitle,
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.subtitle,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = accent,
                checkedThumbColor = colors.card,
                uncheckedTrackColor = colors.cardBorder,
                uncheckedThumbColor = colors.subtitle,
            ),
        )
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
            style = MaterialTheme.typography.bodyMedium.copy(
                fontWeight = FontWeight.Medium,
            ),
            color = colors.title,
            textAlign = TextAlign.End,
        )
    }
}

/** A country code as flag + localized name with the code. */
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

/** The chosen exit country as the card names it. */
@Composable
internal fun exitCountrySelectionText(selection: CypherExitCountry.Selection): String =
    if (selection.isAuto) {
        "🌐 " + stringResource(R.string.cypher_exit_country_auto)
    } else {
        countryDisplayName(selection.code.orEmpty()) + " · " +
            selection.kind.name.lowercase()
    }

/**
 * The exit-country menu: خودکار, the h2 countries and the h3
 * countries from the real Psiphon list. No country is invented or
 * promised to connect.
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
        uiState.cypherExitCountryApplying ->
            stringResource(R.string.cypher_exit_country_applying)
        uiState.cypherOwnerSelectedName != null ->
            stringResource(R.string.cypher_exit_country_owner_hint)
        selection.kind == CypherExitCountry.Kind.H2 ->
            stringResource(R.string.cypher_exit_country_h2_hint)
        selection.kind == CypherExitCountry.Kind.H3 ->
            stringResource(R.string.cypher_exit_country_h3_hint)
        else -> stringResource(R.string.cypher_exit_country_auto_hint)
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedCard(
            onClick = { expanded = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.outlinedCardColors(containerColor = colors.card),
                            border = BorderStroke(1.dp, colors.cardBorder),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.cypher_exit_country),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = colors.title,
                    )
                    Text(
                        text = exitCountrySelectionText(selection),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                        ),
                        color = if (enabled) colors.title else colors.subtitle,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.subtitle,
                    )
                }
                Icon(
                    painter = painterResource(R.drawable.ic_expand_more_24dp),
                    contentDescription = stringResource(R.string.cypher_exit_country),
                    tint = if (enabled) colors.modeAether else colors.subtitle,
                )
            }
        }
        DropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false },
            modifier = Modifier.heightIn(max = 480.dp),
            containerColor = colors.menuSurface,
        ) {
            DropdownMenuItem(
                text = {
                    CountryMenuText(
                        "🌐 " + stringResource(R.string.cypher_exit_country_auto),
                        colors,
                    )
                },
                onClick = {
                    expanded = false
                    onSelect(CypherExitCountry.AUTO)
                },
                trailingIcon = { SelectionCheck(selection.isAuto, colors) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
            HorizontalDivider(color = colors.cardBorder)
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.cypher_exit_country_group_h2),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.modeAether,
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
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
            HorizontalDivider(color = colors.cardBorder)
            DropdownMenuItem(
                text = {
                    Text(
                        text = stringResource(R.string.cypher_exit_country_group_h3),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colors.modeAether,
                    )
                },
                onClick = {},
                enabled = false,
            )
            if (uiState.cypherH3Countries.isEmpty()) {
                DropdownMenuItem(
                    text = {
                        CountryMenuText(
                            stringResource(R.string.cypher_exit_country_h3_empty),
                            colors,
                        )
                    },
                    onClick = {},
                    enabled = false,
                )
            } else {
                uiState.cypherH3Countries.forEach { code ->
                    val item =
                        CypherExitCountry.Selection(CypherExitCountry.Kind.H3, code)
                    DropdownMenuItem(
                        text = { CountryMenuText(countryDisplayName(code), colors) },
                        onClick = {
                            expanded = false
                            onSelect(item)
                        },
                        trailingIcon = { SelectionCheck(selection == item, colors) },
                        modifier = Modifier.heightIn(min = 48.dp),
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
        style = MaterialTheme.typography.bodyLarge,
        color = colors.title,
    )
}

@Composable
private fun SelectionCheck(selected: Boolean, colors: CypherColors) {
    if (selected) {
        Icon(
            painter = painterResource(R.drawable.ic_fab_check),
            contentDescription = null,
            tint = colors.modeAether,
            modifier = Modifier.size(24.dp),
        )
    } else {
        Spacer(modifier = Modifier.size(24.dp))
    }
}

/**
 * The sent-servers list inline: name as delivered (flag included when
 * the bot sends one), real protocol, real measured ping. Name-only:
 * no detail, copy or export anywhere.
 */
@Composable
private fun CypherServerList(
    uiState: MainUiState,
    colors: CypherColors,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when {
            uiState.cypherOwnerLoading && uiState.cypherOwnerNames.isEmpty() -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(vertical = 16.dp),
                ) {
                    CircularProgressIndicator(
                        color = colors.modeServers,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = stringResource(R.string.cypher_owner_configs_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.subtitle,
                    )
                }
            }
            uiState.cypherOwnerNames.isEmpty() -> {
                Text(
                    text = stringResource(R.string.cypher_owner_configs_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.subtitle,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
            else -> uiState.cypherOwnerNames.forEach { name ->
                val selected = uiState.cypherOwnerSelectedName == name
                val ping = uiState.cypherOwnerPingMs[name]
                OutlinedCard(
                    onClick = { onSelect(name) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.outlinedCardColors(
                        containerColor = colors.card,
                    ),
                    border = BorderStroke(
                        if (selected) 2.dp else 1.dp,
                        if (selected) colors.modeServers else colors.cardBorder,
                    ),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = name,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontWeight = if (selected) {
                                        FontWeight.Bold
                                    } else {
                                        FontWeight.Medium
                                    },
                                ),
                                color = colors.title,
                            )
                            uiState.cypherOwnerProtocols[name]?.let { protocol ->
                                Text(
                                    text = protocol,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.subtitle,
                                )
                            }
                        }
                        CompositionLocalProvider(
                            LocalLayoutDirection provides LayoutDirection.Ltr,
                        ) {
                            Text(
                                text = when {
                                    ping == null -> "—"
                                    ping < 0 -> stringResource(
                                        R.string.cypher_ping_no_response,
                                    )
                                    else -> "$ping ms"
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = when {
                                    ping == null -> colors.subtitle
                                    ping < 0 -> colors.danger
                                    else -> colors.modeServers
                                },
                            )
                        }
                        RadioButton(
                            selected = selected,
                            onClick = { onSelect(name) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = colors.modeServers,
                                unselectedColor = colors.subtitle,
                            ),
                        )
                    }
                }
            }
        }
    }
}
