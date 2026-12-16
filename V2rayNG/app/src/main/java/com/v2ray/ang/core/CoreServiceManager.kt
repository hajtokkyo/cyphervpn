package com.v2ray.ang.core

import android.app.Activity
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import androidx.core.content.ContextCompat
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.contracts.IDialerService
import com.v2ray.ang.contracts.ServiceControl
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.OutboundTrafficStat
import com.v2ray.ang.dto.SubscriptionUpdateMessage
import com.v2ray.ang.dto.TestServiceMessage
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.BrowserDialerMode
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.delay
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.NotificationManager
import com.v2ray.ang.handler.SettingsManager
import com.v2ray.ang.handler.SpeedtestManager
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.service.DialerNativeService
import com.v2ray.ang.service.DialerWebviewService
import com.v2ray.ang.service.NetworkMonitor
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.ProcessFinder
import java.io.File
import java.lang.ref.SoftReference
import java.net.InetSocketAddress

object CoreServiceManager {

    private const val AETHER_WARM_UP_MS = 30_000L

    /**
     * Cypher: bound for one h3 exit-country warm-up. Aether 2.5.0 gives the
     * handshake-via startup a 300s budget (Psiphon helper, bootstrap,
     * handshake, migration); past that plus a margin the core is retrying
     * without serving, so fail clearly and offer خودکار instead of leaving
     * the UI at connecting indefinitely. Other paths keep their old wait.
     */
    private const val AETHER_H3_WARM_UP_TIMEOUT_MS = 330_000L

    /**
     * Cypher: how long a retry waits for the restarted core's process to spawn
     * before probing the port. The old core's `end()` waits up to 2s for its
     * process and then kills it and waits again, so 10s covers the worst case
     * before the new core's `open()` runs on the same executor.
     */
    private const val AETHER_CORE_SPAWN_WAIT_MS = 10_000L

    private val coreController: CoreController = CoreNativeManager.newCoreController(CoreCallback())
    private val mMsgReceive = ReceiveMessageHandler()
    private var currentConfig: ProfileItem? = null

    /** The Aether core the running configuration depends on, null when it has no Aether outbound. */
    private var currentAether: AetherCore? = null
    private var processFinder: XrayProcessFinder? = null
    private var browserDialer: IDialerService? = null

    /**
     * Written by the starts and stops of the service and read by the reload thread, which tells a stop by it. The
     * root service starts off the main thread, and stops off it too after a setup that outlived its wait.
     */
    @Volatile
    private var networkMonitor: NetworkMonitor? = null

    /**
     * Cypher: the starts of the core under way, guarded by [startLock]. A root start runs off the main thread, and
     * has no monitor until it is over; [releaseAfterStoppedReload] leaves the cores alone meanwhile.
     */
    private val startLock = Any()
    private var startsUnderWay = 0

    private val connectionTestScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Owns the Aether warm-up wait; cancelled on every start and stop so a stale wait cannot report. */
    private val aetherScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var aetherWarmUpJob: Job? = null

    /** Set once an Aether exit has stopped the service, so a second report of the same exit is a no-op. */
    @Volatile
    private var aetherExitHandled = false

    /** Cypher: the core said two h3 handshake tries through the chosen region came to nothing. */
    @Volatile
    private var handoffFailureHintSeen = false

    /**
     * Cypher kill switch: whether the daemon's command receiver is registered. The
     * blocked state keeps the receiver registered (the UI must still reach the
     * daemon to stop it or restart it), so registration is guarded: a start
     * while blocked must not register the same receiver twice, which Android
     * refuses, and a stop must not unregister one that is not registered.
     */
    private var msgReceiverRegistered = false

    @Volatile
    private var isReloading = false

    /** Tun descriptor the core was started with, null in the proxy only and root run modes. */
    private var currentVpnInterface: ParcelFileDescriptor? = null

    var serviceControl: SoftReference<ServiceControl>? = null
        set(value) {
            field = value
            val service = value?.get()?.getService()
            CoreNativeManager.initCoreEnv(service)
            if (service != null && processFinder == null) {
                processFinder = XrayProcessFinder(service)
                coreController.registerProcessFinder(processFinder)
            }
        }

    /**
     * Checks if the V2Ray service is running.
     * @return True if the service is running, false otherwise.
     */
    fun isRunning() = coreController.isRunning

    /**
     * Whether the service is up; see [ReloadOutcome.serviceRuns]. [isRunning] is Xray alone, which a
     * reload has stopped for a moment. What answers a state query, or decides between a start and a
     * stop, goes by this one.
     */
    fun isServiceRunning() = ReloadOutcome.serviceRuns(
        coreRunning = isRunning(),
        reloading = isReloading,
        stoppedMeanwhile = networkMonitor == null,
    )

    /**
     * Gets the name of the currently running server.
     * @return The name of the running server.
     */
    fun getRunningServerName() = currentConfig?.remarks.orEmpty()

    /**
     * Refer to the official documentation for [registerReceiver](https://developer.android.com/reference/androidx/core/content/ContextCompat#registerReceiver(android.content.Context,android.content.BroadcastReceiver,android.content.IntentFilter,int):
     * `registerReceiver(Context, BroadcastReceiver, IntentFilter, int)`.
     * Starts the V2Ray core service.
     */
    fun startCoreLoop(vpnInterface: ParcelFileDescriptor?): Boolean {
        synchronized(startLock) { startsUnderWay++ }
        try {
            return startCoreLoopCounted(vpnInterface)
        } finally {
            synchronized(startLock) { startsUnderWay-- }
        }
    }

    /** Cypher: [startCoreLoop], counted in [startsUnderWay] while it runs. */
    private fun startCoreLoopCounted(vpnInterface: ParcelFileDescriptor?): Boolean {
        if (isRunning()) {
            LogUtil.w(AppConfig.TAG, "StartCore-Manager: Core already running")
            return false
        }

        val service = getService()
        if (service == null) {
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: Service is null")
            return false
        }

        try {
            doStartCoreLoop(service, vpnInterface)
            return true
        } catch (e: Exception) {
            val message = e.message?.takeUnless { it.isBlank() } ?: e.javaClass.simpleName
            LogUtil.e(AppConfig.TAG, "StartCore-Manager: $message", e)
            CypherLog.append(service, service.getString(R.string.cypher_log_start_failed, message))
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, userFacingReason(e))
            NotificationManager.cancelNotification()
            return false
        }
    }

    /**
     * A start or reload failure whose message is a localized resource string, meant for the main
     * screen. Every other failure reaches the UI without a reason: its message is technical and
     * belongs in the log, and the UI shows only resource text.
     */
    private class StartFailure(message: String) : RuntimeException(message)

    private fun userFacingReason(e: Exception): String = if (e is StartFailure) e.message.orEmpty() else ""

    @Throws(Exception::class)
    private fun doStartCoreLoop(service: Service, vpnInterface: ParcelFileDescriptor?) {
        val mFilter = IntentFilter(AppConfig.BROADCAST_ACTION_SERVICE)
        mFilter.addAction(Intent.ACTION_SCREEN_ON)
        mFilter.addAction(Intent.ACTION_SCREEN_OFF)
        mFilter.addAction(Intent.ACTION_USER_PRESENT)
        // Cypher kill switch: the receiver stays registered in the blocked state, so
        // a start from blocked must not register it a second time.
        if (!msgReceiverRegistered) {
            ContextCompat.registerReceiver(service, mMsgReceive, mFilter, Utils.receiverFlags())
            msgReceiverRegistered = true
        }

        currentVpnInterface = vpnInterface
        launchCore(service, vpnInterface)
        startNetworkMonitor(service)
    }

    /**
     * Builds the configuration and starts Xray and the Aether core on it. A reload passes [goesOn], which says
     * whether it still goes on; it is asked once the configuration is built and again once the ports of its
     * Aether session were checked, the two steps that can take seconds.
     *
     * @return false when [goesOn] said no; nothing of this attempt was started then.
     */
    @Throws(Exception::class)
    private fun launchCore(
        service: Service,
        vpnInterface: ParcelFileDescriptor?,
        isReload: Boolean = false,
        goesOn: () -> Boolean = { true },
    ): Boolean {
        val guid = MmkvManager.getSelectServer() ?: error("No server selected")
        val config = MmkvManager.decodeServerConfig(guid) ?: error("Failed to decode server config")

        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Starting core loop for ${config.remarks}")
        val result = CoreConfigManager.getV2rayConfig(service, guid)
        LogUtil.d(AppConfig.TAG, result.content)
        if (!result.status) {
            if (result.localizedError) throw StartFailure(result.errorMessage)
            error(result.errorMessage.ifBlank { "Failed to get V2Ray config" })
        }
        // The build can take seconds, resolving server names: a stop, or a stop and a new start, that came
        // meanwhile owns the cores, which a reload must leave alone from here on.
        if (!goesOn()) return false

        cancelAetherWarmUp()
        // Starting a configuration ends the config tests, whatever the configuration: that is what a start
        // means to the user, and the tests spawn Aether cores of their own, which a session's core must not
        // come up beside, on the same key or with Psiphon on the same datastore. The same goes for the test
        // phase of subscription updates, whose downloads go on. A reload keeps the session's place and
        // leaves the tests alone.
        if (!isReload) {
            MessageHelper.sendMsg2TestService(service, TestServiceMessage(key = AppConfig.MSG_MEASURE_CONFIG_CANCEL))
            MessageHelper.sendMsg2SubscriptionService(
                service,
                SubscriptionUpdateMessage(AppConfig.MSG_SUB_UPDATE_CANCEL_TEST, forcedUpdate = false)
            )
        }
        // One core serves every Aether outbound of the configuration: the selected profile itself, a hop
        // of its chain, a routing target, a policy-group member, or the SOCKS outbounds of a custom
        // configuration that asks for it with aetherCommand. It listens on the port its arguments name.
        val aether = result.aetherCore
        if (aether != null) {
            if (!AetherCoreManager.isSupported(service)) {
                throw StartFailure(service.getString(R.string.aether_unsupported_abi))
            }
            // A command the core could not run as told, or a port Xray would take first: see refusalOf, which
            // checks them in the editor's order.
            AetherCoreManager.refusalOf(aether, result.content)?.let { refusal ->
                refuseAether(service, guid, isReload, refusal.reason) { service.getString(refusal.message, refusal.argument) }
            }
        }
        // A reload still has the previous session's core; it ends before Xray starts again. The new core,
        // if any, starts once Xray listens, see launchNativeCore.
        AetherCoreManager.stop()
        if (aether != null) {
            checkAetherPorts(service, guid, aether, result.content, isReload)
            // The check can take seconds. A reload starts Xray again only while the monitor that asked for it is
            // still the service's (the handover rule of NetworkMonitor): a stop that came meanwhile owns what follows.
            if (!goesOn()) return false
        }

        try {
            launchNativeCore(service, guid, config, aether, result.content, vpnInterface, isReload)
        } catch (e: Exception) {
            // Setup failed after this attempt spawned the Aether process; release it with the rest.
            AetherCoreManager.stop()
            throw e
        }
        return true
    }

    /**
     * Refuses the session, for [reason] in the log and with [message] on the main screen. A reload still has the
     * previous session's core, which without Xray serves nothing; it ends too.
     */
    private fun refuseAether(service: Service, guid: String, isReload: Boolean, reason: String, message: () -> String): Nothing {
        LogUtil.w(
            AppConfig.TAG,
            "StartCore-Manager: ${service.javaClass.simpleName} ${if (isReload) "reload" else "start"} refused, $reason, guid=$guid"
        )
        AetherCoreManager.stop()
        throw StartFailure(message())
    }

    /**
     * Refuses the session when something else holds a loopback port it takes; see
     * AetherCoreManager.checkSessionPorts. Nothing of the session runs yet, and a reload has stopped Xray
     * and the previous core already, so a refusal leaves nothing running.
     */
    @Throws(Exception::class)
    private fun checkAetherPorts(service: Service, guid: String, aether: AetherCore, content: String, isReload: Boolean) {
        val attempt = "${service.javaClass.simpleName} ${if (isReload) "reload" else "start"}"
        val ports = AetherCoreManager.sessionPorts(aether, content)
        // Leak prevention: Xray's Aether outbounds dial the core's port as soon as Xray starts, before the core
        // binds it, so a program listening there would take that traffic. The ports are therefore checked before
        // Xray starts, and the start waits for the check, on the main thread of onStartCommand as well outside the
        // root mode, at most PORT_CHECK_WAIT_MS: the check runs on the core's executor, behind the stop of the
        // previous core.
        val check = AetherCoreManager.checkSessionPorts(
            service,
            aether,
            ports,
            afterProbes = !isReload,
            timeoutMs = AetherCoreManager.PORT_CHECK_WAIT_MS,
        )
        when (check) {
            AetherCoreManager.PortCheck.Free -> Unit
            is AetherCoreManager.PortCheck.Taken -> {
                LogUtil.w(AppConfig.TAG, "StartCore-Manager: $attempt refused, port ${check.port} of the Aether session is taken, guid=$guid")
                throw StartFailure(service.getString(AetherCoreManager.takenMessage(check), check.port))
            }

            is AetherCoreManager.PortCheck.Unchecked -> {
                val refused = "StartCore-Manager: $attempt refused, the ports of the Aether session could not be checked"
                val cause = check.cause
                if (cause != null) {
                    LogUtil.w(AppConfig.TAG, "$refused, guid=$guid", cause)
                } else {
                    LogUtil.w(AppConfig.TAG, "$refused within ${AetherCoreManager.PORT_CHECK_WAIT_MS} ms, guid=$guid")
                }
                throw IllegalStateException("The ports of the Aether session could not be checked", cause)
            }
        }
    }

    @Throws(Exception::class)
    private fun launchNativeCore(
        service: Service,
        guid: String,
        config: ProfileItem,
        aether: AetherCore?,
        content: String,
        vpnInterface: ParcelFileDescriptor?,
        isReload: Boolean,
    ) {
        currentConfig = config
        currentAether = aether
        var tunFd = vpnInterface?.fd ?: 0
        val dialerMode = BrowserDialerMode.from(config.browserDialerMode)
        val dialerAddr = if (dialerMode != null) {
            "127.0.0.1:${Utils.findRandomFreePort()}"
        } else {
            ""
        }
        if (SettingsManager.isUsingHevTun()) {
            tunFd = 0
        }

        NotificationManager.showNotification(currentConfig)
        if (dialerAddr.isNotNullEmpty()) {
            CoreNativeManager.reconcileBrowserDialer(dialerAddr)
        }
        coreController.startLoop(content, tunFd)

        if (!isRunning()) {
            error("Core failed to start")
        }

        // The Aether core dials out through an inbound of Xray, which listens once the start returns, so
        // the core starts after it rather than spending its first dials on a port nobody listens on yet.
        if (aether != null) {
            // The tests were told to stop as this start began; the session's core waits for their cores to be gone.
            aetherExitHandled = false
            AetherCoreManager.start(service, aether, afterProbes = !isReload) { onAetherExit(guid) }
            attachAetherLogSink(service)
        }

        if (browserDialer != null) {
            browserDialer!!.stop()
            browserDialer = null
        }
        when (dialerMode) {
            BrowserDialerMode.OKHTTP -> {
                browserDialer = DialerNativeService()
                browserDialer!!.start(service, dialerAddr)
            }

            BrowserDialerMode.WEBVIEW -> {
                browserDialer = DialerWebviewService()
                browserDialer!!.start(service, dialerAddr)
            }

            else -> {}
        }

        if (aether != null) {
            announceAetherWarmUp(service, guid, isReload)
        } else if (!isReload) {
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_SUCCESS, "")
        }
        NotificationManager.startSpeedNotification()
        LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core started successfully")
    }

    /**
     * Cypher: the session core's own lines go into the Cypher log as well as
     * logcat, filtered to the ones that say what happened to the session (the
     * scan it ran, the gateway it chose, the tunnel coming up or ending), so a
     * failed connect can be diagnosed from the log the user can send. The sink
     * ends with the session: [AetherCoreManager.stop] clears it, and a retry
     * re-attaches it after restarting the core.
     */
    private fun attachAetherLogSink(service: Service) {
        AetherCoreManager.sessionLogSink = { line ->
            if (AetherCoreManager.isHandoffFailureHint(line)) handoffFailureHintSeen = true
            CypherLog.append(service, service.getString(R.string.cypher_log_aether_line, line))
        }
    }

    /**
     * Xray is up as soon as it starts, but an Aether profile carries no traffic until the Aether
     * process has scanned and connected, which can take minutes. Clients are told the service is
     * running right away, the main screen and the notification show the connecting state, and the
     * start-success signal follows once the Aether SOCKS listener accepts connections.
     */
    private fun announceAetherWarmUp(service: Service, guid: String, isReload: Boolean) {
        val connecting = service.getString(R.string.aether_core_connecting)
        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_RUNNING, "")
        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_CONNECTING, connecting)
        NotificationManager.setStatusLine(connecting)
        // Cypher: the attempt goes into the diagnostic log with what it is made of, so a
        // failed connect can be told apart from a failed setup afterwards. The hop
        // state is the app-wide mode (see CypherPostHop): on an owner config the
        // selected profile carries no CHAIN flags, the synthetic hop does. The
        // protocol/SNI line is written only when the core really runs MASQUE: a
        // Psiphon-only/Tor-only hop in front of an owner config has no SNI, and
        // the log must not claim one. The SNI named is the first candidate of
        // the list handed to the core; the name it actually adopts is read
        // from its last-connection file once the session verifies.
        val selectedProfile = MmkvManager.decodeServerConfig(guid)
        val isWarp = selectedProfile?.configType == EConfigType.AETHER &&
            selectedProfile.remarks == CypherProvisioner.PROFILE_NAME
        val exitSelection = if (isWarp) {
            CypherExitCountry.selectionOf(selectedProfile)
        } else {
            CypherExitCountry.AUTO
        }
        val postHopMode = CypherPostHop.Mode.fromStored(MmkvManager.getCypherPostHopMode())
            ?: CypherPostHop.modeOf(selectedProfile)
        val psiphonOn = postHopMode == CypherPostHop.Mode.PSIPHON
        val psiphonText = service.getString(if (psiphonOn) R.string.cypher_log_on else R.string.cypher_log_off)
        val firstSni = CypherSni.first(sniOf(currentAether?.arguments))
        if (firstSni != null) {
            val protocolLabel = CypherPostHop.protocolLabel(selectedProfile, CypherPostHop.Mode.NONE)
            CypherLog.append(
                service,
                service.getString(R.string.cypher_log_connect_start, protocolLabel, firstSni, psiphonText),
            )
        } else {
            CypherLog.append(service, service.getString(R.string.cypher_log_psiphon, psiphonText))
        }
        if (!exitSelection.isAuto) {
            CypherLog.append(
                service,
                service.getString(
                    R.string.cypher_log_exit_country,
                    exitSelection.code.orEmpty(),
                    exitSelection.kind.name.lowercase(),
                ),
            )
        }
        // Cypher Tor: the attempt's Tor state goes in its own line, so a slow Tor
        // bootstrap can be told apart from a failed connect afterwards.
        val torOn = postHopMode == CypherPostHop.Mode.TOR
        CypherLog.append(
            service,
            service.getString(
                R.string.cypher_log_tor,
                service.getString(if (torOn) R.string.cypher_log_on else R.string.cypher_log_off),
            ),
        )
        handoffFailureHintSeen = false
        aetherWarmUpJob = aetherScope.launch {
            var attempt = CypherConnectLadder.first()
            while (isActive) {
                var listening = false
                val warmUpDeadline = if (exitSelection.kind == CypherExitCountry.Kind.H3) {
                    System.currentTimeMillis() + AETHER_H3_WARM_UP_TIMEOUT_MS
                } else {
                    Long.MAX_VALUE
                }
                while (isActive && !listening && AetherCoreManager.isRunning &&
                    System.currentTimeMillis() < warmUpDeadline && !handoffFailureHintSeen
                ) {
                    val remaining = warmUpDeadline - System.currentTimeMillis()
                    val chunk = if (exitSelection.kind == CypherExitCountry.Kind.H3) {
                        minOf(5_000L, remaining)
                    } else {
                        minOf(AETHER_WARM_UP_MS, remaining)
                    }
                    listening = AetherCoreManager.awaitListening(chunk)
                }
                val timedOut = !listening &&
                    (System.currentTimeMillis() >= warmUpDeadline || handoffFailureHintSeen)
                when (
                    AetherCoreManager.warmUpOutcome(
                        listening,
                        isActive,
                        isRunning(),
                        timedOut = timedOut,
                        coreRunning = AetherCoreManager.isRunning,
                    )
                ) {
                    AetherCoreManager.WarmUpOutcome.ABANDONED -> {
                        CypherLog.append(service, service.getString(R.string.cypher_log_warmup_abandoned))
                        return@launch
                    }
                    // The core's exit callback reports it as well; the service stops on whichever comes first.
                    AetherCoreManager.WarmUpOutcome.CORE_EXITED -> {
                        onAetherExit(guid)
                        return@launch
                    }
                    AetherCoreManager.WarmUpOutcome.TIMED_OUT -> {
                        val failureMessage = service.getString(
                            R.string.cypher_exit_country_failed,
                            exitSelection.code.orEmpty(),
                        )
                        LogUtil.e(
                            AppConfig.TAG,
                            "StartCore-Manager: h3 exit-country warm-up timed out, " +
                                "stopping ${service.javaClass.simpleName}, guid=$guid",
                        )
                        CypherLog.append(service, failureMessage)
                        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, failureMessage)
                        serviceControl?.get()?.let { stopOrBlock(it) }
                        return@launch
                    }
                    AetherCoreManager.WarmUpOutcome.LISTENING -> {
                        CypherLog.append(service, service.getString(R.string.cypher_log_tunnel_listening))
                        // Cypher: "connected" only after real traffic flows, and, when a
                        // country was chosen with no Psiphon/Tor hop as the final exit,
                        // only after the trace confirms that country. With a hop on, the
                        // trace through the hop proves the final exit and the core's
                        // --exit-loc holds the WARP path beneath it to the chosen country.
                        // A SOCKS greeting alone never counts.
                        val port = currentAether?.port ?: AetherCoreManager.socksPort
                        val requiredCountry = exitSelection.code?.takeIf {
                            isWarp && postHopMode == CypherPostHop.Mode.NONE
                        }
                        val outcome = CypherExitIpCheck.verifyDetailed(port, requiredCountry)
                        outcome.endpoints.forEach { endpoint ->
                            CypherLog.append(
                                service,
                                service.getString(
                                    R.string.cypher_log_exit_ip_endpoint,
                                    endpoint.endpoint,
                                    endpoint.detail,
                                ),
                            )
                        }
                        val exitIp = outcome.exitIp
                        if (outcome.verdict == CypherExitIpCheck.Verdict.VERIFIED && exitIp != null) {
                            val sni = actualSni(service, currentAether?.arguments)
                            MmkvManager.setCypherSessionInfo(exitIp, sni, outcome.exitCountry)
                            if (isWarp) {
                                MmkvManager.setCypherLastVerifiedExitCountry(exitSelection.stored)
                            }
                            CypherLog.append(service, service.getString(R.string.cypher_log_exit_ip_ok, exitIp))
                            outcome.exitCountry?.let { country ->
                                CypherLog.append(
                                    service,
                                    service.getString(R.string.cypher_log_exit_country_verified, country),
                                )
                            }
                            NotificationManager.setStatusLine(null)
                            val ready = if (isReload) AppConfig.MSG_STATE_RUNNING else AppConfig.MSG_STATE_START_SUCCESS
                            MessageHelper.sendMsg2UI(service, ready, "")
                            return@launch
                        }
                        // The tunnel is up but did not verify: no traffic, the wrong
                        // country, or a chosen country no trace could confirm. Escalate
                        // the scan (see CypherConnectLadder) instead of stopping at
                        // once, but only for the built-in Cypher profile, whose scan
                        // mode and SNI list the app owns; any other profile stops here.
                        // A wrong-country exit is never shown as connected.
                        val next = CypherConnectLadder.next(attempt.number)
                        val profile = MmkvManager.decodeServerConfig(guid)
                        if (next == null || profile == null || !isWarp) {
                            LogUtil.e(
                                AppConfig.TAG,
                                "StartCore-Manager: exit check failed (${outcome.verdict}), " +
                                    "stopping ${service.javaClass.simpleName}, guid=$guid",
                            )
                            val failureMessage = when (outcome.verdict) {
                                CypherExitIpCheck.Verdict.COUNTRY_MISMATCH -> service.getString(
                                    R.string.cypher_exit_country_mismatch,
                                    requiredCountry.orEmpty(),
                                    outcome.exitCountry.orEmpty(),
                                )

                                CypherExitIpCheck.Verdict.COUNTRY_UNVERIFIED -> service.getString(
                                    R.string.cypher_exit_country_unverified,
                                    requiredCountry.orEmpty(),
                                )

                                else -> service.getString(R.string.cypher_exit_ip_failed)
                            }
                            CypherLog.append(service, failureMessage)
                            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, failureMessage)
                            // Cypher kill switch: a failed exit check is a dropped tunnel, not a
                            // clean disconnect: block instead of stopping when the switch is on.
                            serviceControl?.get()?.let { stopOrBlock(it) }
                            return@launch
                        }
                        if (!isActive) return@launch
                        // The new attempt re-scans from scratch: the scan mode goes into
                        // the stored profile, so the rebuilt core runs it, and the last
                        // attempt also rotates the SNI candidate list so another name
                        // leads it. The provisioner resets the scan mode to Balanced
                        // and re-rotates the list on the next app entry.
                        profile.aetherScanMode = next.scanMode.type
                        if (next.rotatedSni) {
                            profile.aetherMasqueSni = CypherSni.rotateExisting(profile.aetherMasqueSni)
                        }
                        val firstSni = CypherSni.first(profile.aetherMasqueSni)
                            ?: CypherSni.first(sniOf(currentAether?.arguments))
                            ?: AppConfig.AETHER_MASQUE_SNI
                        MmkvManager.encodeServerConfig(guid, profile)
                        currentConfig = profile
                        CypherLog.append(
                            service,
                            service.getString(
                                R.string.cypher_log_connect_retry,
                                next.number,
                                CypherConnectLadder.MAX_ATTEMPTS,
                                next.scanMode.type,
                                firstSni,
                            ),
                        )
                        val connectingAttempt = service.getString(
                            R.string.cypher_connecting_attempt,
                            next.number,
                            CypherConnectLadder.MAX_ATTEMPTS,
                        )
                        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_CONNECTING, connectingAttempt)
                        NotificationManager.setStatusLine(connectingAttempt)
                        // Only the Aether core restarts: Xray and the VPN interface stay
                        // up, and the new core takes the same loopback port the app dials.
                        // A quick reconnect would re-verify the dead gateway with the
                        // datagram check it already passes, so it is off: the new core
                        // runs a fresh scan.
                        val newCore = AetherCore.of(
                            profile,
                            listenPort = currentAether?.port ?: AetherCoreManager.socksPort,
                            quickReconnect = next.quickReconnect,
                        )
                        currentAether = newCore
                        handoffFailureHintSeen = false
                        AetherCoreManager.start(service, newCore, afterProbes = !isReload) { onAetherExit(guid) }
                        attachAetherLogSink(service)
                        // The new core's process only spawns once the old one is gone (the
                        // single lifecycle executor runs open() after end()); wait for it
                        // before probing the port, or the probe would answer the dying
                        // core's listener and judge the new attempt by the old gateway.
                        var spawned = false
                        val spawnDeadline = System.currentTimeMillis() + AETHER_CORE_SPAWN_WAIT_MS
                        while (isActive && !spawned && System.currentTimeMillis() < spawnDeadline) {
                            spawned = AetherCoreManager.sessionProcessStarted
                            if (!spawned) delay(100L)
                        }
                        if (!spawned) {
                            onAetherExit(guid)
                            return@launch
                        }
                        attempt = next
                    }
                }
            }
        }
    }

    /** The `--masque-sni` value of the running Aether arguments, null when it names none. */
    private fun sniOf(arguments: List<String>?): String? {
        if (arguments == null) return null
        val index = arguments.indexOf("--masque-sni")
        return if (index >= 0) arguments.getOrNull(index + 1) else null
    }

    /**
     * The SNI the core actually adopted for this session, from the
     * last-connection file it writes beside its identity (`aether-lastconn.toml`,
     * where it records the working name next to the gateway). Null when the file
     * names none of this session's candidates: a stale name from another list is
     * never shown as this session's SNI, and the candidate order is never guessed.
     */
    private fun actualSni(service: Service, arguments: List<String>?): String? {
        val candidates = CypherSni.sanitized(sniOf(arguments).orEmpty().split(','))
        if (candidates.isEmpty()) return null
        val file = File(AetherIdentityManager.workDir(service), "aether-lastconn.toml")
        val text = runCatching { file.readText() }.getOrNull() ?: return null
        return CypherSni.parseLastConnSni(text, candidates)
    }

    private fun isAetherWarmingUp(): Boolean = aetherWarmUpJob?.isActive == true

    private fun cancelAetherWarmUp() {
        aetherWarmUpJob?.cancel()
        aetherWarmUpJob = null
        NotificationManager.setStatusLine(null)
    }

    /**
     * Stops the service once the Aether core is gone while Xray still runs. Reached from the
     * core's exit callback and from the warm-up wait, so the stop happens once per session.
     */
    private fun onAetherExit(guid: String) {
        val control = serviceControl?.get() ?: return
        val service = control.getService()
        ContextCompat.getMainExecutor(service).execute {
            if (aetherExitHandled || AetherCoreManager.isRunning || !isRunning() || serviceControl?.get() !== control) return@execute
            aetherExitHandled = true
            LogUtil.e(
                AppConfig.TAG,
                "StartCore-Manager: Aether core exited while running, stopping ${service.javaClass.simpleName}, guid=$guid"
            )
            val stoppedMessage = AetherCoreManager.stoppedMessage(service)
            CypherLog.append(service, service.getString(R.string.cypher_log_core_exited, stoppedMessage))
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, stoppedMessage)
            // Cypher kill switch: the core exiting mid-session is a dropped tunnel.
            stopOrBlock(control)
        }
    }

    /**
     * Stops the V2Ray core service.
     * Unregisters broadcast receivers, stops notifications, and shuts down plugins.
     * @return True if the core was stopped successfully, false otherwise.
     */
    fun stopCoreLoop(): Boolean {
        connectionTestScope.coroutineContext.cancelChildren()
        val service = getService() ?: return false

        networkMonitor?.unregister()
        networkMonitor = null
        currentVpnInterface = null
        // First, so that nothing further down posts the notification again: the proxy-only and the
        // root service tear down in onDestroy, out of the foreground already, where a post outlives them.
        NotificationManager.cancelNotification()
        cancelAetherWarmUp()
        AetherCoreManager.stop()

        if (isRunning()) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    coreController.stopLoop()
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to stop V2Ray loop", e)
                }
            }
        }

        // Close existing browser dialer
        CoreNativeManager.reconcileBrowserDialer("")
        if (browserDialer != null) {
            browserDialer!!.stop()
            browserDialer = null
        }

        // Cypher: forget the last verified session, so a stale exit IP is never shown.
        MmkvManager.clearCypherSessionInfo()
        // Cypher kill switch: a real stop ends a blocked session too.
        MmkvManager.setCypherKillSwitchBlocked(false)

        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_STOP_SUCCESS, "")
        CypherLog.append(service, service.getString(R.string.cypher_log_stopped))

        // Cypher kill switch: the blocked state keeps the receiver registered, so
        // the real stop that ends a blocked session unregisters it here; guard
        // the unregister all the same, since a second one would throw.
        if (msgReceiverRegistered) {
            try {
                service.unregisterReceiver(mMsgReceive)
                msgReceiverRegistered = false
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to unregister receiver", e)
            }
        }

        return true
    }

    /**
     * Cypher kill switch: stops the cores but keeps the service alive. Unlike
     * [stopCoreLoop] this does NOT cancel the foreground notification, does NOT
     * unregister the command receiver (the UI must still reach the daemon to
     * reconnect or to stop it for real), and does NOT send STOP_SUCCESS — it
     * sends MSG_STATE_KILL_SWITCH_BLOCKED instead, so the home screen shows
     * the blocked state rather than "disconnected". The VPN service keeps its
     * TUN interface up with tun2socks stopped (see CoreVpnService.blockTraffic),
     * so packets routed into the tunnel are dropped. The blocked flag in MMKV
     * is the cross-process record; a real stop clears it in [stopCoreLoop].
     * Only the VPN service calls this, through ServiceControl.blockTraffic.
     */
    fun stopCoreKeepTunnel(): Boolean {
        connectionTestScope.coroutineContext.cancelChildren()
        val service = getService() ?: return false

        networkMonitor?.unregister()
        networkMonitor = null
        currentVpnInterface = null
        cancelAetherWarmUp()
        AetherCoreManager.stop()

        if (isRunning()) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    coreController.stopLoop()
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to stop V2Ray loop", e)
                }
            }
        }

        CoreNativeManager.reconcileBrowserDialer("")
        if (browserDialer != null) {
            browserDialer!!.stop()
            browserDialer = null
        }

        // Cypher: forget the last verified session, so a stale exit IP is never shown.
        MmkvManager.clearCypherSessionInfo()
        MmkvManager.setCypherKillSwitchBlocked(true)

        NotificationManager.setStatusLine(service.getString(R.string.cypher_kill_switch_blocked))
        MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_KILL_SWITCH_BLOCKED, "")
        CypherLog.append(service, service.getString(R.string.cypher_log_kill_switch_blocked))
        LogUtil.e(
            AppConfig.TAG,
            "StartCore-Manager: kill switch blocked traffic, guid=${MmkvManager.getSelectServer()}"
        )
        return true
    }

    /**
     * Cypher kill switch: a stop the tunnel asked for — an unexpected drop or a
     * user tap on disconnect — blocks traffic instead of stopping when the
     * switch is on. A restart bypasses this (it stops and starts again) and a
     * stop with the switch off stops for real. Proxy-only and root mode have
     * no interface to hold up, so their blockTraffic falls back to a stop.
     */
    fun stopOrBlock(control: ServiceControl, userRequested: Boolean = false) {
        val enabled = MmkvManager.isCypherKillSwitchEnabled()
        val block = if (userRequested) {
            CypherKillSwitch.shouldBlockOnUserStop(enabled)
        } else {
            CypherKillSwitch.shouldBlockOnUnexpectedDrop(enabled)
        }
        if (block) control.blockTraffic() else control.stopService()
    }

    /**
     * Subscribes to upstream network changes for whichever run mode is active.
     * All three services share this manager, so the tunnel recovers from a handover in proxy only
     * and root mode as well, not just behind the VPN interface.
     */
    private fun startNetworkMonitor(service: Service) {
        if (networkMonitor != null) return

        val connectivity = service.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        // Cypher: the name alone, so that a monitor left registered does not keep the service alive.
        val runMode = service.javaClass.simpleName
        networkMonitor = NetworkMonitor(
            connectivity = connectivity,
            onUnderlyingNetworksChanged = { networks -> serviceControl?.get()?.setUnderlyingNetworks(networks) },
            claimHandover = { monitor -> claimReload(askedBy = monitor) },
            onHandover = { monitor -> reloadCore(askedBy = monitor) },
            describe = { "$runMode, guid=${MmkvManager.getSelectServer()}" },
        ).also { it.register() }
    }

    /**
     * Claims the reload a handover seen by [askedBy] asks for, and marks it under way, so that a second
     * handover does not begin one as well: only while [askedBy] is the service's monitor still, Xray runs
     * and no reload is under way. The handover rule of NetworkMonitor: it calls this under the gate its
     * unregister() closes first, so no reload is claimed once that has returned, and it has to be short. A
     * stop unregisters and clears the monitor and a new start brings its own, so a handover of an earlier
     * monitor reloads nothing; a stop that comes during the reload is told by goesOn and afterwards.
     */
    private fun claimReload(askedBy: NetworkMonitor): Boolean =
        ReloadOutcome.handoverReloads(askedBy, current = networkMonitor, coreRunning = isRunning(), reloading = isReloading)
            .also { if (it) isReloading = true }

    /**
     * Restarts the core in place after the upstream network changed: the service, the notification
     * and the VPN interface all stay up, so nothing of this is visible. Cypher: it runs once
     * [claimReload] has claimed the reload, and ends it.
     *
     * The config is rebuilt on purpose, outbound server domains are resolved while building it and
     * an address resolved on a network that is gone can be unusable on the new one.
     *
     * @return True if the core is running again.
     */
    private fun reloadCore(askedBy: NetworkMonitor): Boolean {
        val service = getService() ?: run {
            isReloading = false
            return false
        }

        try {
            val tunFd = currentVpnInterface

            connectionTestScope.coroutineContext.cancelChildren()
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core reload start...")

            coreController.stopLoop()
            if (launchCore(service, tunFd, isReload = true, goesOn = { ReloadOutcome.goesOn(askedBy = askedBy, current = networkMonitor) })) {
                LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core reload finished")
            } else {
                LogUtil.i(AppConfig.TAG, "StartCore-Manager: Core reload given up, the service was stopped while the configuration was built or the Aether ports were checked")
            }
        } catch (e: Exception) {
            val message = e.message?.takeUnless { it.isBlank() } ?: e.javaClass.simpleName
            LogUtil.e(
                AppConfig.TAG,
                "StartCore-Manager: ${service.javaClass.simpleName} reload failed: $message, guid=${MmkvManager.getSelectServer()}",
                e
            )
            // After a stop the screen has been told of it, and after a new start its state is that start's to report.
            if (networkMonitor === askedBy) {
                MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_START_FAILURE, userFacingReason(e))
            }
        } finally {
            isReloading = false
        }

        // No monitor at all means stopped and not started again; a new one belongs to a new start, which owns the cores.
        return when (ReloadOutcome.of(coreRunning = isRunning(), stoppedMeanwhile = networkMonitor == null)) {
            ReloadOutcome.KEEP_RUNNING -> true
            ReloadOutcome.STOP_SERVICE -> {
                stopServiceAfterFailedReload(askedBy)
                false
            }

            ReloadOutcome.RELEASE_CORES -> {
                releaseAfterStoppedReload(service)
                false
            }
        }
    }

    /**
     * Stops the service once a reload has left Xray stopped; see [ReloadOutcome.STOP_SERVICE]. The
     * reload runs on a background thread, the stop goes through the service on the main thread.
     */
    private fun stopServiceAfterFailedReload(monitor: NetworkMonitor) {
        val control = serviceControl?.get() ?: return
        val service = control.getService()
        ContextCompat.getMainExecutor(service).execute {
            // A stop or a new start that arrived meanwhile has taken over.
            if (isRunning() || networkMonitor !== monitor || serviceControl?.get() !== control) return@execute
            LogUtil.e(
                AppConfig.TAG,
                "StartCore-Manager: reload left no core running, stopping ${service.javaClass.simpleName}, guid=${MmkvManager.getSelectServer()}"
            )
            // Cypher kill switch: a reload that left no core running is a dropped tunnel.
            stopOrBlock(control)
        }
    }

    /**
     * Releases what a reload started for a service that was stopped while it ran; see
     * [ReloadOutcome.RELEASE_CORES]. The teardown of that service has done the rest already.
     *
     * A start that followed the stop, such as the second half of a restart, has either not begun,
     * and then finds nothing left running, or is under way or over, and then what runs is left to
     * it. The release holds [startLock], so that no start begins while it runs: the VPN and
     * proxy-only services start on the main thread, where the release runs as well, the root
     * service off it. Xray is stopped in place here rather than in the background: a start that
     * begins next must not meet the core of the reload.
     */
    private fun releaseAfterStoppedReload(service: Service) {
        ContextCompat.getMainExecutor(service).execute {
            synchronized(startLock) {
                if (networkMonitor != null || startsUnderWay > 0) return@execute
                LogUtil.w(
                    AppConfig.TAG,
                    "StartCore-Manager: ${service.javaClass.simpleName} was stopped during a reload, releasing the cores the reload started, " +
                        "guid=${MmkvManager.getSelectServer()}"
                )
                NotificationManager.cancelNotification()
                cancelAetherWarmUp()
                AetherCoreManager.stop()
                try {
                    coreController.stopLoop()
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to stop the core a stopped reload started", e)
                }
                CoreNativeManager.reconcileBrowserDialer("")
                browserDialer?.stop()
                browserDialer = null
                // The reload may have announced a running or connecting service after the stop was reported.
                MessageHelper.sendMsg2UI(service, AppConfig.MSG_STATE_STOP_SUCCESS, "")
            }
        }
    }

    /**
     * Queries and resets all outbound traffic counters in one core call.
     * Go side format: tag,direction,value;tag,direction,value;
     */
    fun queryAllOutboundTrafficStats(): List<OutboundTrafficStat> {
        // The stats manager is gone once the core stops, querying it then reaches into freed state.
        if (!isRunning()) return emptyList()

        val payload = coreController.queryAllOutboundTrafficStats()

        val result = ArrayList<OutboundTrafficStat>()

        payload.split(';').forEach { entry ->
            if (entry.isBlank()) return@forEach

            val parts = entry.split(',', limit = 3)
            if (parts.size != 3) return@forEach

            val value = parts[2].toLongOrNull() ?: return@forEach

            result.add(
                OutboundTrafficStat(
                    tag = parts[0],
                    direction = parts[1],
                    value = value,
                )
            )
        }
//        LogUtil.d(AppConfig.TAG, "Queried outbound traffic stats: $result")
        return result
    }

    /**
     * Measures the connection delay for the current V2Ray configuration.
     * Tests with primary URL first, then falls back to alternative URL if needed.
     * Also fetches remote IP information if the delay test was successful.
     */
    private fun measureV2rayDelay(requestId: String) {
        val service = getService() ?: return
        if (!isRunning() || isReloading) {
            MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
            return
        }

        connectionTestScope.coroutineContext.cancelChildren()
        connectionTestScope.launch {
            // The same budget every other profile's probe gets; a tunnel still scanning past it is reported, not waited for.
            if (currentAether != null && !AetherCoreManager.awaitListening(AetherDelayTester.TEST_BUDGET_MS)) {
                val reason = if (AetherCoreManager.isRunning) R.string.aether_core_connecting else R.string.aether_core_stopped
                val stalled = ConnectionTestResult(delayMillis = -1L, errorMessage = service.getString(reason))
                withContext(Dispatchers.Main.immediate) {
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_RESULT, stalled, requestId)
                }
                return@launch
            }

            var time = -1L
            var errorStr = ""

            try {
                time = coreController.measureDelay(SettingsManager.getDelayTestUrl())
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to measure delay", e)
                errorStr = e.message?.substringAfter("\":").orEmpty()
            }
            if (time == -1L) {
                ensureActive()
                try {
                    time = coreController.measureDelay(SettingsManager.getDelayTestUrl(true))
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "StartCore-Manager: Failed to measure delay", e)
                    errorStr = e.message?.substringAfter("\":").orEmpty()
                }
            }

            ensureActive()
            val initialResult = ConnectionTestResult(
                delayMillis = time,
                errorMessage = errorStr,
                country = null,
                ipAddress = null,
            )
            // Cypher: a core that stopped meanwhile gets no IP lookup either; return@withContext alone went on to it.
            val delivered = withContext(Dispatchers.Main.immediate) {
                if (isRunning()) {
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_RESULT, initialResult, requestId)
                    true
                } else {
                    MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
                    false
                }
            }
            if (!delivered) return@launch

            if (time >= 0) {
                val endpoint = SpeedtestManager.getRemoteIPInfo()
                if (endpoint != null && (endpoint.country != null || endpoint.ipAddress != null)) {
                    ensureActive()
                    val fullResult = ConnectionTestResult(
                        delayMillis = time,
                        errorMessage = errorStr,
                        country = endpoint.country,
                        ipAddress = endpoint.ipAddress,
                    )
                    withContext(Dispatchers.Main.immediate) {
                        if (isRunning()) {
                            MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_RESULT, fullResult, requestId)
                        }
                    }
                }
            }
        }.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                MessageHelper.sendMsg2UI(service, AppConfig.MSG_MEASURE_DELAY_CANCEL, "", requestId)
            }
        }
    }

    /**
     * Gets the current service instance.
     * @return The current service instance, or null if not available.
     */
    private fun getService(): Service? {
        return serviceControl?.get()?.getService()
    }

    /**
     * Core callback handler implementation for handling V2Ray core events.
     * Handles startup, shutdown, socket protection, and status emission.
     */
    private class CoreCallback : CoreCallbackHandler {
        /**
         * Called when V2Ray core starts up.
         * @return 0 for success, any other value for failure.
         */
        override fun startup(): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback startup")
            return 0
        }

        /**
         * Called when V2Ray core shuts down.
         * @return 0 for success, any other value for failure.
         */
        override fun shutdown(): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback shutdown")
            return 0
        }

        /**
         * Called when V2Ray core emits status information.
         * @param l Status code.
         * @param s Status message.
         * @return Always returns 0.
         */
        override fun onEmitStatus(l: Long, s: String?): Long {
            LogUtil.i(AppConfig.TAG, "StartCore-Manager: CoreCallback onEmitStatus $s")
            return 0
        }
    }

    /**
     * Process finder implementation for Xray core.
     * Uses ConnectivityManager to find the owning UID of a connection based on network parameters.
     */
    private class XrayProcessFinder(context: Context) : ProcessFinder {
        private val cm: ConnectivityManager? = context.getSystemService(ConnectivityManager::class.java)

        override fun findProcessByConnection(network: String, srcIP: String, srcPort: Long, destIP: String, destPort: Long): Long {
            if (cm == null) return -1L
            val proto = when (network) {
                "tcp" -> OsConstants.IPPROTO_TCP
                "udp" -> OsConstants.IPPROTO_UDP
                else -> return -1L
            }

            if (destIP.isBlank() || destPort == 0L) {
                LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to :$destPort, (no dest)")
                return -1L
            }

            return try {
                val uid = cm.getConnectionOwnerUid(
                    proto,
                    InetSocketAddress(srcIP, srcPort.toInt()),
                    InetSocketAddress(destIP, destPort.toInt())
                ).toLong()
                LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to $destIP:$destPort, uid=$uid")
                //LogUtil.d(AppConfig.TAG, "ProcessFinder: Find $network connection from $srcIP:$srcPort to $destIP:$destPort, uid=$uid,${PackageUidResolver.uidToPackageName(uid.toString())}")

                uid
            } catch (_: Exception) {
                -1L
            }
        }
    }

    /**
     * Broadcast receiver for handling messages sent to the service.
     * Handles registration, service control, and screen events.
     */
    private class ReceiveMessageHandler : BroadcastReceiver() {
        /**
         * Handles received broadcast messages.
         * Processes service control messages and screen state changes.
         * @param ctx The context in which the receiver is running.
         * @param intent The intent being received.
         */
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val serviceControl = serviceControl?.get() ?: return
            when (intent?.getIntExtra("key", 0)) {
                AppConfig.MSG_REGISTER_CLIENT -> {
                    // A client that gets no acknowledgement takes the service for gone: the daemon
                    // cannot report its own death, so silence is the only sign of it.
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_OK
                    if (MmkvManager.isCypherKillSwitchBlocked()) {
                        // Cypher kill switch: the daemon is up and blocking, but no core
                        // runs, so isServiceRunning() would answer NOT_RUNNING and the
                        // screen would show a plain disconnect instead of the block.
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_KILL_SWITCH_BLOCKED, "")
                    } else if (isServiceRunning()) {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_RUNNING, "")
                        if (isAetherWarmingUp()) {
                            val service = serviceControl.getService()
                            MessageHelper.sendMsg2UI(
                                service,
                                AppConfig.MSG_STATE_CONNECTING,
                                service.getString(R.string.aether_core_connecting)
                            )
                        }
                    } else {
                        MessageHelper.sendMsg2UI(serviceControl.getService(), AppConfig.MSG_STATE_NOT_RUNNING, "")
                    }
                }

                AppConfig.MSG_UNREGISTER_CLIENT -> {
                    // nothing to do
                }

                AppConfig.MSG_STATE_START -> {
                    // nothing to do
                }

                AppConfig.MSG_STATE_STOP -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Stop service")
                    // Cypher kill switch: a user stop blocks instead of stopping when the
                    // switch is on; turning the switch off first lets this stop for real.
                    stopOrBlock(serviceControl, userRequested = true)
                }

                AppConfig.MSG_STATE_RESTART -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Restart service")
                    // The UI and daemon run in separate processes, so acknowledge the active
                    // daemon before stopping it instead of relying on possibly stale UI state.
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_OK

                    val pendingResult = goAsync()
                    CoroutineScope(Dispatchers.Default).launch {
                        try {
                            serviceControl.stopService()
                            delay(500L)
                            LauncherManager.startService(serviceControl.getService())
                        } finally {
                            pendingResult.finish()
                        }
                    }
                }

                AppConfig.MSG_MEASURE_DELAY -> {
                    if (isOrderedBroadcast) resultCode = Activity.RESULT_OK
                    measureV2rayDelay(intent.getStringExtra("content").orEmpty())
                }
            }

            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    // Cypher: the single traffic sampler keeps running so
                    // session totals stay honest; it is one 1s query.
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen off")
                }

                Intent.ACTION_SCREEN_ON -> {
                    LogUtil.i(AppConfig.TAG, "StartCore-Manager: Screen on")
                    NotificationManager.startSpeedNotification()
                }
            }
        }
    }
}
