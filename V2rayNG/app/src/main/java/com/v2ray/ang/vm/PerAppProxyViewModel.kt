package com.v2ray.ang.vm

import android.app.Application
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.AppInfo
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.util.AppManagerUtil
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.text.Collator

/**
 * Cypher: ViewModel for the per-app settings screen (split tunneling,
 * owner order 2026-12-12). The selection and mode persist in MMKV and
 * take effect through the real VpnService per-app mechanism
 * (CoreVpnService.configurePerAppProxy): allowlist mode routes only
 * the selected apps through the VPN, bypass mode routes everything
 * except the selected apps. Android reads the app lists only when the
 * tunnel is established, so every change flags a service restart,
 * which MainActivity performs when the user returns home (a no-op
 * when nothing is running; the change then applies at next connect).
 * No bulk auto-select, import or export: closed entry stands.
 */
class PerAppProxyViewModel(application: Application) : BaseViewModel(application) {

    // Blacklist (apps to be proxied or bypassed)
    private val _blacklist = MutableStateFlow(loadBlacklist())
    val blacklist: StateFlow<Set<String>> = _blacklist.asStateFlow()

    // UI states
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _displayedApps = MutableStateFlow<List<AppInfo>>(emptyList())
    val displayedApps: StateFlow<List<AppInfo>> = _displayedApps.asStateFlow()

    private val _perAppProxyEnabled = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_PER_APP_PROXY, false)
    )
    val perAppProxyEnabled: StateFlow<Boolean> = _perAppProxyEnabled.asStateFlow()

    private val _bypassApps = MutableStateFlow(
        MmkvManager.decodeSettingsBool(AppConfig.PREF_BYPASS_APPS, false)
    )
    val bypassApps: StateFlow<Boolean> = _bypassApps.asStateFlow()

    // Cached full list for filtering
    private var appsAll: List<AppInfo>? = null
    private var currentQuery = ""
    private var isAppListLoading = false

    /**
     * Selects or unselects one app. Selecting an app turns per-app
     * mode on with it — a selection that silently did nothing until a
     * separate switch was found would be a fake control. Cypher's own
     * package is never selectable: the builder always excludes it.
     */
    fun toggle(packageName: String) {
        if (packageName == AppConfig.ANG_PACKAGE) return
        val currentSelection = _blacklist.value
        val newSelection = if (packageName in currentSelection) {
            currentSelection - packageName
        } else {
            currentSelection + packageName
        }
        replaceBlacklist(newSelection)
        if (packageName in newSelection) setPerAppProxyEnabled(true)
        SettingsChangeManager.makeRestartService()
    }

    private fun loadBlacklist(): Set<String> {
        return MmkvManager.decodeSettingsStringSet(AppConfig.PREF_PER_APP_PROXY_SET)?.toSet() ?: emptySet()
    }

    private fun replaceBlacklist(newBlacklist: Set<String>) {
        if (newBlacklist == _blacklist.value) return

        _blacklist.value = newBlacklist
        MmkvManager.encodeSettings(AppConfig.PREF_PER_APP_PROXY_SET, newBlacklist.toMutableSet())
    }

    // Per-app switches. Both flag a restart on change: flipping only
    // a switch while connected must apply on return home, not wait
    // for a manual reconnect.
    fun setPerAppProxyEnabled(enabled: Boolean) =
        saveRoutingSwitch(_perAppProxyEnabled, AppConfig.PREF_PER_APP_PROXY, enabled)

    fun setBypassAppsEnabled(enabled: Boolean) =
        saveRoutingSwitch(_bypassApps, AppConfig.PREF_BYPASS_APPS, enabled)

    /** Save first; only a stored change moves the switch and flags the restart. */
    private fun saveRoutingSwitch(state: MutableStateFlow<Boolean>, key: String, enabled: Boolean) {
        if (state.value == enabled) return
        if (!MmkvManager.encodeSettings(key, enabled)) {
            toastError(R.string.toast_failure)
            return
        }
        state.value = enabled
        SettingsChangeManager.makeRestartService()
    }

    // Load and filter apps
    fun loadApps() {
        if (appsAll != null || isAppListLoading) return

        isAppListLoading = true
        launchLoading {
            try {
                val apps = withContext(Dispatchers.IO) {
                    val list = AppManagerUtil.loadNetworkAppList(app)
                    sortApps(list)
                }
                appsAll = apps
                _displayedApps.value = applyFilter(currentQuery)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LogUtil.e(AppConfig.ANG_PACKAGE, "Error loading apps", e)
            } finally {
                isAppListLoading = false
            }
        }
    }

    fun filterApps(query: String) {
        _searchQuery.value = query
        currentQuery = query
        _displayedApps.value = applyFilter(query)
    }

    private fun applyFilter(query: String): List<AppInfo> {
        // Cypher itself is never listed: its traffic never enters its
        // own tunnel, whatever the mode.
        val apps = appsAll?.filter { it.packageName != AppConfig.ANG_PACKAGE } ?: return emptyList()
        if (query.isEmpty()) return apps

        return apps.filter {
            it.appName.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
        }
    }

    private fun sortApps(apps: List<AppInfo>): List<AppInfo> {
        val collator = Collator.getInstance()
        val selectedPackages = _blacklist.value
        return apps.sortedWith { p1, p2 ->
            val s1 = p1.packageName in selectedPackages
            val s2 = p2.packageName in selectedPackages
            when {
                s1 && !s2 -> -1
                !s1 && s2 -> 1
                p1.isSystemApp && !p2.isSystemApp -> 1
                !p1.isSystemApp && p2.isSystemApp -> -1
                else -> collator.compare(p1.appName, p2.appName)
            }
        }
    }

}
