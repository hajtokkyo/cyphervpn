package com.v2ray.ang.ui.mobile.main.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.v2ray.ang.R
import com.v2ray.ang.ui.mobile.main.CypherRefreshResult
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.vm.MainViewModel

/**
 * Cypher: the owner-config picker — one tap from home. It shows ONLY names:
 * "Cypher WARP" (the built-in default) and the owner-published config names
 * from this version's encrypted blob. Selecting a name builds that profile
 * in memory and connects through it; selecting WARP goes back to the
 * built-in profile. There is no detail view, no copy, no share, no export,
 * no duplicate, and no way to add a config — closed entry stands. A tap
 * selects and returns home; if the service is running it restarts onto the
 * new selection. The header refresh button (owner order 2026-12-12)
 * refetches the list immediately, bypassing every automatic-refresh
 * gate, and reports updated / already current / failed under the header.
 */
@Composable
fun CypherOwnerConfigScreen(
    mainViewModel: MainViewModel,
    onAction: (MainAction) -> Unit,
    onBackClick: () -> Unit,
) {
    val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
    val colors = cypherColors()

    // Refresh the list each time the picker opens.
    LaunchedEffect(Unit) { mainViewModel.refreshOwnerConfigs() }

    val selectedName = uiState.cypherOwnerSelectedName
    // The WARP row names the stored exit country, so picker and home agree;
    // owner rows stay name-only, and the country never claims to apply to them.
    val warpSubtitle = stringResource(R.string.cypher_exit_country) + ": " +
        exitCountrySelectionText(uiState.cypherExitCountry)

    fun select(name: String?) {
        if (name == null) {
            mainViewModel.selectWarp()
        } else {
            mainViewModel.selectOwnerConfig(name)
        }
        if (uiState.isRunning) onAction(MainAction.RestartService)
        onBackClick()
    }

    CypherBackground(colors = colors) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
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
                    text = stringResource(R.string.cypher_owner_configs),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.title,
                )
                Spacer(modifier = Modifier.weight(1f))
                // Manual refresh: refetches now, bypassing the automatic
                // gates. While a refresh runs the button shows progress
                // and cannot be tapped again.
                IconButton(
                    onClick = { mainViewModel.refreshServersManually() },
                    enabled = !uiState.cypherOwnerLoading,
                ) {
                    if (uiState.cypherOwnerLoading) {
                        CircularProgressIndicator(
                            color = colors.accent,
                            modifier = Modifier.size(22.dp),
                        )
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh_24dp),
                            contentDescription = stringResource(R.string.cypher_refresh_servers),
                            tint = colors.accent,
                        )
                    }
                }
            }
            // The manual-refresh result, until the next attempt.
            uiState.cypherOwnerRefreshResult?.let { result ->
                Text(
                    text = stringResource(
                        when (result) {
                            CypherRefreshResult.UPDATED -> R.string.cypher_refresh_updated
                            CypherRefreshResult.CURRENT -> R.string.cypher_refresh_current
                            CypherRefreshResult.FAILED -> R.string.cypher_refresh_failed
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (result == CypherRefreshResult.FAILED) {
                        colors.statusConnecting
                    } else {
                        colors.accent
                    },
                    modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Section 1: Aether — Cypher WARP + exit-country selector.
                item {
                    Text(
                        text = stringResource(R.string.cypher_section_aether),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = colors.accent,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
                item {
                    OwnerConfigRow(
                        name = null,
                        subtitle = warpSubtitle,
                        selected = selectedName == null,
                        onClick = ::select,
                    )
                }
                item {
                    CypherExitCountryCard(
                        uiState = uiState,
                        connecting = uiState.status is com.v2ray.ang.ui.mobile.main.MainStatus.Connecting,
                        colors = colors,
                        onSelect = { selection ->
                            if (mainViewModel.selectExitCountry(selection) && uiState.isRunning) {
                                onAction(MainAction.RestartService)
                            }
                        },
                    )
                }
                // Section 2: sent servers — owner names only + refresh.
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.cypher_section_sent_servers),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = colors.accent,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { mainViewModel.refreshServersManually() },
                            enabled = !uiState.cypherOwnerLoading,
                        ) {
                            if (uiState.cypherOwnerLoading) {
                                CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(20.dp))
                            } else {
                                Icon(
                                    painter = painterResource(R.drawable.ic_refresh_24dp),
                                    contentDescription = stringResource(R.string.cypher_refresh_servers),
                                    tint = colors.accent,
                                )
                            }
                        }
                    }
                }
                if (uiState.cypherOwnerLoading && uiState.cypherOwnerNames.isEmpty() &&
                    uiState.cypherOwnerRefreshResult == null
                ) {
                    item {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(vertical = 16.dp),
                        ) {
                            CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(24.dp))
                            Text(
                                text = stringResource(R.string.cypher_owner_configs_loading),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.subtitle,
                            )
                        }
                    }
                } else if (uiState.cypherOwnerNames.isEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.cypher_owner_configs_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.subtitle,
                            modifier = Modifier.padding(vertical = 16.dp),
                        )
                    }
                } else {
                    items(uiState.cypherOwnerNames, key = { it }) { name ->
                        OwnerConfigRow(
                            name = name,
                            subtitle = null,
                            selected = selectedName == name,
                            onClick = ::select,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OwnerConfigRow(
    name: String?,
    subtitle: String? = null,
    selected: Boolean,
    onClick: (String?) -> Unit,
) {
    val colors = cypherColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.card)
            .border(if (selected) 2.dp else 1.dp, if (selected) colors.neonCyan else colors.cardBorder, RoundedCornerShape(20.dp))
            .clickable { onClick(name) }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = name ?: stringResource(R.string.cypher_warp_name),
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = colors.title,
            )
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.title,
                )
            }
        }
        RadioButton(
            selected = selected,
            onClick = { onClick(name) },
            colors = RadioButtonDefaults.colors(
                selectedColor = colors.accent,
                unselectedColor = colors.subtitle,
            ),
        )
    }
}
