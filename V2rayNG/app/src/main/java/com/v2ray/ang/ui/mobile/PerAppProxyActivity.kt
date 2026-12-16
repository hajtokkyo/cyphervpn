package com.v2ray.ang.ui.mobile

import android.os.Bundle
import androidx.activity.viewModels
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.v2ray.ang.dto.AppInfo
import com.v2ray.ang.ui.mobile.base.BaseComponentActivity
import com.v2ray.ang.ui.mobile.compose.AppListItem
import com.v2ray.ang.ui.mobile.main.component.CypherBackground
import com.v2ray.ang.ui.mobile.main.component.CypherColors
import com.v2ray.ang.ui.mobile.main.component.cypherColors
import com.v2ray.ang.vm.PerAppProxyViewModel

/**
 * Cypher: per-app settings (split tunneling, owner order 2026-12-12),
 * in the same indigo design as home and settings. The user picks
 * which apps use the VPN (allowlist) or which bypass it (blocklist),
 * with search and a clear on/off. It runs on the real VpnService
 * per-app mechanism; Android reads the app lists only when the tunnel
 * is established, so changes apply when the user returns home (the
 * service restarts there if it was running) or at the next connect.
 * No bulk auto-select, import or export — closed entry stands.
 */
class PerAppProxyActivity : BaseComponentActivity() {

    private val viewModel: PerAppProxyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.loadApps()
    }

    @Composable
    override fun ScreenContent() {
        val apps by viewModel.displayedApps.collectAsStateWithLifecycle()
        val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
        val selected by viewModel.blacklist.collectAsStateWithLifecycle()
        val perAppProxyEnabled by viewModel.perAppProxyEnabled.collectAsStateWithLifecycle()
        val bypassApps by viewModel.bypassApps.collectAsStateWithLifecycle()
        val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()

        PerAppProxyScreen(
            apps = apps,
            isLoading = isLoading,
            selected = selected,
            perAppProxyEnabled = perAppProxyEnabled,
            bypassApps = bypassApps,
            searchQuery = searchQuery,
            onBackClick = { finish() },
            onPerAppProxyChanged = { viewModel.setPerAppProxyEnabled(it) },
            onBypassAppsChanged = { viewModel.setBypassAppsEnabled(it) },
            onToggleApp = { viewModel.toggle(it) },
            onSearch = { viewModel.filterApps(it) },
        )
    }
}

@Composable
fun PerAppProxyScreen(
    apps: List<AppInfo>,
    isLoading: Boolean,
    selected: Set<String>,
    perAppProxyEnabled: Boolean,
    bypassApps: Boolean,
    searchQuery: String,
    onBackClick: () -> Unit,
    onPerAppProxyChanged: (Boolean) -> Unit,
    onBypassAppsChanged: (Boolean) -> Unit,
    onToggleApp: (String) -> Unit,
    onSearch: (String) -> Unit,
) {
    val colors = cypherColors()

    CypherBackground(colors = colors) {
        Column(
            modifier = Modifier
                .fillMaxSize()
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
                    text = stringResource(R.string.per_app_proxy_settings),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.title,
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            // On/off, with what it means in words.
            PerAppCard(colors = colors) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.per_app_proxy_settings_enable),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.title,
                    )
                    Text(
                        text = stringResource(R.string.cypher_per_app_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.subtitle,
                    )
                }
                Switch(
                    checked = perAppProxyEnabled,
                    onCheckedChange = onPerAppProxyChanged,
                    colors = SwitchDefaults.colors(
                        checkedTrackColor = colors.accent,
                        checkedThumbColor = colors.onButton,
                        uncheckedTrackColor = colors.cardBorder,
                        uncheckedThumbColor = colors.subtitle,
                    ),
                )
            }
            Spacer(modifier = Modifier.height(8.dp))

            // The two modes, named by what they do — no cryptic
            // "bypass mode" switch.
            PerAppCard(colors = colors) {
                Column(modifier = Modifier.weight(1f)) {
                    PerAppModeRow(
                        title = stringResource(R.string.cypher_per_app_mode_allow),
                        selected = !bypassApps,
                        colors = colors,
                        onClick = { onBypassAppsChanged(false) },
                    )
                    PerAppModeRow(
                        title = stringResource(R.string.cypher_per_app_mode_bypass),
                        selected = bypassApps,
                        colors = colors,
                        onClick = { onBypassAppsChanged(true) },
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))

            // Enabled allowlist with nothing selected routes
            // everything (Android has no "allow none" list) — say so
            // instead of letting it look like nothing is proxied.
            if (perAppProxyEnabled && !bypassApps && selected.isEmpty()) {
                Text(
                    text = stringResource(R.string.cypher_per_app_empty_warning),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.statusConnecting,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
            Text(
                text = stringResource(R.string.cypher_per_app_reconnect_hint),
                style = MaterialTheme.typography.bodySmall,
                color = colors.subtitle,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearch,
                placeholder = { Text(text = stringResource(R.string.menu_item_search)) },
                leadingIcon = {
                    Icon(
                        painter = painterResource(R.drawable.ic_search_24dp),
                        contentDescription = stringResource(R.string.acc_search),
                        tint = colors.subtitle,
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(20.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.accent,
                    unfocusedBorderColor = colors.cardBorder,
                    focusedTextColor = colors.title,
                    unfocusedTextColor = colors.title,
                    cursorColor = colors.accent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(modifier = Modifier.height(8.dp))

            if (isLoading && apps.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(vertical = 16.dp),
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = stringResource(R.string.cypher_per_app_loading),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.subtitle,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.card)
                        .border(1.dp, colors.cardBorder, RoundedCornerShape(20.dp)),
                ) {
                    items(items = apps, key = { it.packageName }) { app ->
                        AppListItem(
                            appName = app.appName,
                            packageName = app.packageName,
                            icon = null,
                            checked = app.packageName in selected,
                            onCheckedChange = { onToggleApp(app.packageName) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PerAppCard(
    colors: CypherColors,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier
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
private fun PerAppModeRow(
    title: String,
    selected: Boolean,
    colors: CypherColors,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 4.dp),
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick,
            colors = RadioButtonDefaults.colors(
                selectedColor = colors.accent,
                unselectedColor = colors.subtitle,
            ),
        )
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = colors.title,
        )
    }
}
