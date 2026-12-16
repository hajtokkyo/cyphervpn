package com.v2ray.ang.ui.mobile.main

import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.v2ray.ang.AppConfig
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.R
import com.v2ray.ang.core.CypherAppConfig
import com.v2ray.ang.core.CypherLog
import com.v2ray.ang.core.CypherServerRefresh
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.PermissionType
import com.v2ray.ang.extension.toast
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.CypherManualUpdate
import com.v2ray.ang.ui.mobile.AboutActivity
import com.v2ray.ang.ui.mobile.CypherLogActivity
import com.v2ray.ang.ui.mobile.SettingsActivity
import com.v2ray.ang.ui.mobile.base.HelperBaseComponentActivity
import com.v2ray.ang.ui.mobile.main.component.CypherForcedUpdateScreen
import com.v2ray.ang.ui.mobile.main.component.CypherHomeScreen
import com.v2ray.ang.ui.mobile.main.component.CypherOwnerConfigScreen
import com.v2ray.ang.ui.mobile.main.component.MainDestination
import com.v2ray.ang.ui.mobile.main.component.MainScreen
import com.v2ray.ang.ui.mobile.server.ProfileEditorResult
import com.v2ray.ang.ui.mobile.server.ServerAetherActivity
import com.v2ray.ang.ui.mobile.server.ServerCustomConfigActivity
import com.v2ray.ang.ui.mobile.server.ServerGroupActivity
import com.v2ray.ang.ui.mobile.server.ServerHttpActivity
import com.v2ray.ang.ui.mobile.server.ServerHysteria2Activity
import com.v2ray.ang.ui.mobile.server.ServerMasqueActivity
import com.v2ray.ang.ui.mobile.server.ServerProxyChainActivity
import com.v2ray.ang.ui.mobile.server.ServerShadowsocksActivity
import com.v2ray.ang.ui.mobile.server.ServerSocksActivity
import com.v2ray.ang.ui.mobile.server.ServerTrojanActivity
import com.v2ray.ang.ui.mobile.server.ServerVlessActivity
import com.v2ray.ang.ui.mobile.server.ServerVmessActivity
import com.v2ray.ang.ui.mobile.server.ServerWireguardActivity
import com.v2ray.ang.ui.tv.main.TvMainActivity
import com.v2ray.ang.vm.MainViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

open class MainActivity : HelperBaseComponentActivity() {

    companion object {
        /** Cypher: a second connect tap within this long of the first is a double tap and is ignored. */
        private const val CONNECT_TAP_DEBOUNCE_MS = 3_000L
    }

    /** Cypher: whether this screen hands over to the TV screen, see [televisionDestination]. */
    private var forwardingToTv = false

    /**
     * Cypher: the TV screen, when the phone's main screen opens on a TV, as from the notification
     * (upstream opens it from the TV launcher alone), with the intent's extras; null on other
     * devices, and for [TvMainActivity].
     */
    private fun televisionDestination(): Intent? {
        if (this is TvMainActivity) return null
        val isTelevision = resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK == Configuration.UI_MODE_TYPE_TELEVISION
        return if (isTelevision) Intent(this, TvMainActivity::class.java).putExtras(intent) else null
    }

    protected val mainViewModel: MainViewModel by viewModels {
        MainViewModel.Factory(application)
    }

    /**
     * Cypher: when the last connect tap landed, in elapsed-realtime millis. A
     * second tap while the connect is still starting is ignored for
     * [CONNECT_TAP_DEBOUNCE_MS] — the owner's log shows two taps 2s apart, and
     * a second start while connecting is not idempotent: it runs setup against
     * a service already starting. A later tap while connecting cancels the
     * connect instead, which is the button's documented behaviour ("connect,
     * cancel a connect in progress, or disconnect").
     */
    private var lastConnectTapElapsedMs = 0L

    private val requestVpnPermission =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == RESULT_OK) startV2Ray()
        }

    private val profileEditorLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != RESULT_OK) return@registerForActivityResult
            val data = result.data ?: return@registerForActivityResult
            val action = data.getStringExtra(ProfileEditorResult.EXTRA_ACTION)
                ?: return@registerForActivityResult
            if (action != ProfileEditorResult.ACTION_SAVED &&
                action != ProfileEditorResult.ACTION_DELETED
            ) return@registerForActivityResult
            val restartService = data.getBooleanExtra(
                ProfileEditorResult.EXTRA_RESTART_SERVICE, false
            )
            val selectedProfileSaved = action == ProfileEditorResult.ACTION_SAVED &&
                    data.getStringExtra(ProfileEditorResult.EXTRA_GUID) == mainViewModel.uiState.value.selectedGuid
            mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService || selectedProfileSaved) LauncherManager.restartService(this)
        }

    private val settingsActivityLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            val restartService = SettingsChangeManager.consumeRestartService()
            val refreshGroups = SettingsChangeManager.consumeSetupGroupTab()
            mainViewModel.refreshUiSettings()
            if (refreshGroups) mainViewModel.onAction(MainAction.RefreshGroups)
            if (restartService) LauncherManager.restartService(this)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val destination = televisionDestination()
        forwardingToTv = destination != null
        super.onCreate(savedInstanceState)
        if (destination != null) {
            startActivity(destination)
            finish()
            return
        }
        mainViewModel.onAction(MainAction.Initialize)
        startCypherServerRefreshLoop()

        checkAndRequestPermission(PermissionType.POST_NOTIFICATIONS) {}
    }

    /** Cypher: Play builds update through Play, never by direct download. */
    private fun openPlayStoreListing() {
        val market = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("market://details?id=${BuildConfig.APPLICATION_ID}"),
        )
        try {
            startActivity(market)
        } catch (_: Exception) {
            startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"),
                ),
            )
        }
    }

    /** Forced update: manifest check, then open the ABI direct APK (Play listing on Play). Retry stays. */
    private fun openForcedUpdate() {
        if (BuildConfig.CYPHER_PLAY_BUILD) {
            openPlayStoreListing()
            return
        }
        lifecycleScope.launch {
            try {
                val result = CypherManualUpdate.check()
                if (!CypherManualUpdate.openUpdate(this@MainActivity, result)) {
                    toast(R.string.cypher_update_check_failed)
                }
            } catch (_: Exception) {
                toast(R.string.cypher_update_check_failed)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // The service can have gone away while the screen was not shown, without a word if its process died.
        mainViewModel.onAction(MainAction.RefreshServiceState)
        // Cypher automatic server updates: coming to the foreground
        // refreshes the owner's server list (the policy dedupes and
        // backs off, so this never hammers the server).
        mainViewModel.maybeRefreshServers(CypherServerRefresh.Trigger.ENTRY)
    }

    /**
     * Cypher automatic server updates: while foregrounded, ask the
     * refresh policy once a minute whether the periodic refresh is
     * due (every 10 minutes, failures backing off — see
     * [CypherServerRefresh]). repeatOnLifecycle cancels the loop in
     * the background, so a backgrounded app never polls.
     */
    private fun startCypherServerRefreshLoop() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    delay(CypherServerRefresh.PERIODIC_TICK_MS)
                    mainViewModel.maybeRefreshServers(CypherServerRefresh.Trigger.PERIODIC)
                }
            }
        }
    }

    /** Cypher: a before-connect server refresh is running; connect taps wait for it. */
    private var cypherConnectRefreshInFlight = false

    /**
     * Cypher automatic server updates: refresh the server list first
     * (only when the policy says it is stale — a fresh list, an
     * in-flight refresh or failure backoff all skip the wait), then
     * run [connect]. The refresh is bounded by its 5s timeouts and
     * swallows failures, so this can delay a connect by at most one
     * timeout and can never block it outright.
     */
    private fun refreshServersThen(connect: () -> Unit) {
        if (cypherConnectRefreshInFlight) return
        cypherConnectRefreshInFlight = true
        lifecycleScope.launch {
            try {
                mainViewModel.refreshServersBeforeConnect()
            } finally {
                cypherConnectRefreshInFlight = false
            }
            connect()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    @Composable
    override fun ScreenContent() {
        if (forwardingToTv) return
        // Cypher: the one-click home screen is the home; Servers and
        // Settings sit at its top, and back returns home from the picker.
        // Logs lives only in Settings. A forced update replaces the home
        // screen entirely until the user updates or the minimum drops.
        var showServers by remember { mutableStateOf(false) }
        val uiState by mainViewModel.uiState.collectAsStateWithLifecycle()
        BackHandler {
            when {
                showServers -> showServers = false
                else -> moveTaskToBack(false)
            }
        }
        when {
            uiState.cypherUpdateRequired -> CypherForcedUpdateScreen(
                minVersionName = uiState.cypherMinVersionName,
                onUpdate = { openForcedUpdate() },
                onRetry = { mainViewModel.refreshAppConfig() },
            )

            showServers -> CypherOwnerConfigScreen(
                mainViewModel = mainViewModel,
                onAction = ::handleMainAction,
                onBackClick = { showServers = false },
            )

            else -> CypherHomeScreen(
                mainViewModel = mainViewModel,
                onAction = ::handleMainAction,
                onAdvanced = {
                    settingsActivityLauncher.launch(Intent(this, SettingsActivity::class.java))
                },
                onServers = { showServers = true },
                onOpenSniPicker = {
                    settingsActivityLauncher.launch(
                        Intent(this, SettingsActivity::class.java)
                            .putExtra(SettingsActivity.EXTRA_OPEN_SNI_PICKER, true),
                    )
                },
            )
        }

    }

    @Composable
    protected open fun MainContent(
        mainViewModel: MainViewModel,
        onAction: (MainAction) -> Unit,
        onNavigate: (MainDestination) -> Unit
    ) {
        MainScreen(mainViewModel, onAction, onNavigate)
    }

    private fun handleMainAction(action: MainAction) {
        when (action) {
            MainAction.ToggleService -> handleFabAction()
            MainAction.TestCurrentServer -> handleLayoutTestClick()
            MainAction.RestartService -> LauncherManager.restartServiceOrStart(this, ::requestServiceStart)
            MainAction.LocateSelectedServer -> mainViewModel.triggerLocateSelectedServer()
            MainAction.Exit -> {
                LauncherManager.stopService(this)
                finishAndRemoveTask()
            }

            is MainAction.SelectServer -> setSelectServer(action.guid)
            is MainAction.EditServer -> editServer(action.guid, action.profile)
            else -> mainViewModel.onAction(action)
        }
    }

    private fun navigateTo(destination: MainDestination) {
        val intent = when (destination) {
            MainDestination.Settings -> Intent(this, SettingsActivity::class.java)
            MainDestination.Logcat -> Intent(this, CypherLogActivity::class.java)
            MainDestination.CheckUpdate -> Intent(this, SettingsActivity::class.java)
            MainDestination.About -> Intent(this, AboutActivity::class.java)
        }
        settingsActivityLauncher.launch(intent)
    }

    private fun handleFabAction() {
        if (mainViewModel.uiState.value.cypherKillSwitchBlocked) {
            // Cypher kill switch: the daemon is up and blocking with the TUN held.
            // A plain start would run setup against that live service; a restart
            // tears it down and starts it again, which is the reconnect.
            CypherLog.append(this, getString(R.string.cypher_log_connect_tap))
            refreshServersThen {
                LauncherManager.restartService(this)
                mainViewModel.onAction(MainAction.RefreshServiceState)
            }
        } else if (mainViewModel.uiState.value.isRunning) {
            // Cypher: the tap brackets the disconnect in the diagnostic log.
            CypherLog.append(this, getString(R.string.cypher_log_disconnect_tap))
            LauncherManager.stopService(this)
            // A service whose process died takes no stop and answers nothing; asking for its state right
            // after lets that silence show the screen as stopped instead of leaving it connected.
            mainViewModel.onAction(MainAction.RefreshServiceState)
        } else if (mainViewModel.uiState.value.status is MainStatus.Connecting) {
            // Cypher: a tap while connecting is a double tap within the debounce
            // window, or a deliberate cancel after it. The second start a double
            // tap would run is not idempotent, so it is ignored; a later tap
            // stops the service, which is the cancel the button promises.
            if (SystemClock.elapsedRealtime() - lastConnectTapElapsedMs < CONNECT_TAP_DEBOUNCE_MS) return
            CypherLog.append(this, getString(R.string.cypher_log_disconnect_tap))
            LauncherManager.stopService(this)
            mainViewModel.onAction(MainAction.RefreshServiceState)
        } else {
            // Cypher: the tap brackets the connection attempt in the diagnostic log.
            CypherLog.append(this, getString(R.string.cypher_log_connect_tap))
            lastConnectTapElapsedMs = SystemClock.elapsedRealtime()
            requestServiceStart()
        }
    }

    private fun requestServiceStart() {
        if (!SettingsManager.isVpnMode()) {
            startV2Ray()
            return
        }
        val intent = VpnService.prepare(this)
        if (intent == null) startV2Ray() else requestVpnPermission.launch(intent)
    }

    private fun handleLayoutTestClick() {
        if (mainViewModel.uiState.value.isRunning) {
            mainViewModel.testCurrentServerRealPing()
        }
    }

    private fun startV2Ray() {
        // Cypher automatic server updates: the owner's current list
        // (and the current forced-update minimum) is fetched before
        // the connect whenever the last refresh is stale.
        refreshServersThen { startV2RayAfterRefresh() }
    }

    private fun startV2RayAfterRefresh() {
        // Cypher: forced update — before EVERY connect, the installed
        // versionCode is checked against the cached minimum. Below it, no
        // connect starts; the update-required screen shows instead. The
        // cached minimum is enforced even offline once known.
        if (CypherAppConfig.isUpdateRequired(BuildConfig.VERSION_CODE, CypherAppConfig.cached())) {
            mainViewModel.syncUpdateRequiredFromCache()
            return
        }
        // Cypher: the built-in profile is selected in storage by the provisioner after this
        // screen was created, so re-read the selection before gating on it. Without this,
        // a stale empty selection shows "select a config" on the first connect tap.
        mainViewModel.refreshSelectedGuid()
        if (mainViewModel.uiState.value.selectedGuid.isNullOrEmpty()) {
            toast(R.string.title_file_chooser)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN
        ) {
            checkAndRequestPermission(PermissionType.ACCESS_LOCAL_NETWORK) {}
        }
        LauncherManager.startService(this)
    }

    private fun editServer(guid: String, profile: ProfileItem) {
        val activityClass = when (profile.configType) {
            EConfigType.CUSTOM, EConfigType.CUSTOM_OUTBOUND -> ServerCustomConfigActivity::class.java
            EConfigType.POLICYGROUP -> ServerGroupActivity::class.java
            EConfigType.PROXYCHAIN -> ServerProxyChainActivity::class.java
            EConfigType.VMESS -> ServerVmessActivity::class.java
            EConfigType.VLESS -> ServerVlessActivity::class.java
            EConfigType.SHADOWSOCKS -> ServerShadowsocksActivity::class.java
            EConfigType.SOCKS -> ServerSocksActivity::class.java
            EConfigType.HTTP -> ServerHttpActivity::class.java
            EConfigType.TROJAN -> ServerTrojanActivity::class.java
            EConfigType.WIREGUARD -> ServerWireguardActivity::class.java
            EConfigType.HYSTERIA2 -> ServerHysteria2Activity::class.java
            EConfigType.MASQUE -> ServerMasqueActivity::class.java
            EConfigType.AETHER -> ServerAetherActivity::class.java
            else -> ServerHttpActivity::class.java
        }
        val intent = Intent(this, activityClass).apply {
            putExtra("guid", guid)
            putExtra("isRunning", mainViewModel.uiState.value.isRunning)
            putExtra("createConfigType", profile.configType.value)
            putExtra("subscriptionId", mainViewModel.uiState.value.selectedGroupId)
        }
        profileEditorLauncher.launch(intent)
    }

    private fun setSelectServer(guid: String) {
        val selected = mainViewModel.uiState.value.selectedGuid
        if (guid != selected) {
            mainViewModel.updateSelectedGuid(guid)
            LauncherManager.restartService(this)
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BUTTON_B) {
            moveTaskToBack(false)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}
