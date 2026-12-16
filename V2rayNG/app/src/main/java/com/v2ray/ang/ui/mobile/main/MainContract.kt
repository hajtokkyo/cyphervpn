package com.v2ray.ang.ui.mobile.main

import android.graphics.Bitmap
import com.v2ray.ang.core.CypherConnectMode
import com.v2ray.ang.core.CypherExitCountry
import com.v2ray.ang.core.CypherHomeMode
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.CypherTrafficStats
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.LocateTarget
import com.v2ray.ang.dto.RealPingResult
import com.v2ray.ang.dto.entities.ProfileItem
import java.util.UUID

/** Locale-neutral state formatted only when it reaches the main UI. */
sealed interface MainStatus {
    data object Disconnected : MainStatus
    data object Connected : MainStatus

    /** Running, but the profile is still bringing its tunnel up; the daemon supplies the text. */
    data class Connecting(val message: String) : MainStatus
    data object Testing : MainStatus
    data class TestProgress(val progress: String) : MainStatus
    data class ConnectionTest(val result: ConnectionTestResult) : MainStatus
}

/**
 * Main UI state
 */
data class MainUiState(
    val groups: List<GroupMapItem> = emptyList(),
    val selectedGroupId: String = "",
    val selectedGuid: String? = null,
    val isRunning: Boolean = false,
    val isTesting: Boolean = false,
    val status: MainStatus = MainStatus.Disconnected,
    val searchQuery: String = "",
    val locateTarget: LocateTarget? = null,
    val confirmRemove: Boolean = false,
    val doubleColumnDisplay: Boolean = false,
    val shareQRCodeBitmap: Bitmap? = null,
    /**
     * Cypher: first-entry setup (WARP keys + built-in profile) finished; setup running;
     * true while the WARP keys are being fetched; setup failed.
     */
    val cypherReady: Boolean = false,
    val cypherProvisioning: Boolean = false,
    val cypherFetchingKeys: Boolean = false,
    val cypherPrepareFailed: Boolean = false,
    /** Cypher: the exit IP and SNI of the last session that passed the exit check. */
    val cypherExitIp: String? = null,
    val cypherSni: String? = null,
    /**
     * Cypher exit country: the stored choice for Cypher WARP (خودکار by
     * default), the h3 countries the real Psiphon list offers, whether a
     * change is waiting for the restarted service, the verified final exit
     * country of the live session, and the choice that last failed or
     * dropped into the kill-switch blocked state (the «اتصال با خودکار»
     * escape names that choice, never a newer one).
     */
    val cypherExitCountry: CypherExitCountry.Selection = CypherExitCountry.AUTO,
    val cypherH3Countries: List<String> = emptyList(),
    val cypherExitCountryApplying: Boolean = false,
    val cypherVerifiedExitCountry: String? = null,
    val cypherFailedExitCountry: CypherExitCountry.Selection? = null,
    /** Cypher: post-Psiphon is on — one app-wide choice, for WARP and owner configs alike. */
    val postPsiphon: Boolean = false,
    /** Cypher: a post-Psiphon change is waiting for the restarted service to come back. */
    val postPsiphonApplying: Boolean = false,
    /** Cypher: Tor is on — the same app-wide choice, mutually exclusive with post-Psiphon. */
    val tor: Boolean = false,
    /**
     * Cypher: the truthful protocol line of the selected config (WARP =
     * MASQUE + h2 · Firefox; an owner config = its real protocol), plus
     * the post hop when one is on. Never a hardcoded MASQUE.
     */
    val cypherProtocolLabel: String = "MASQUE + h2 · Firefox",
    /** Cypher: a Tor change is waiting for the restarted service to come back. */
    val torApplying: Boolean = false,
    /** Cypher kill switch: the switch itself (off by default) and whether the daemon is currently blocking traffic. */
    val cypherKillSwitch: Boolean = false,
    val cypherKillSwitchBlocked: Boolean = false,
    /**
     * Cypher: the last connect attempt failed and the session stopped.
     * With a post hop (Psiphon/Tor) still chosen, the home screen shows
     * its switch in this state so the hop can be turned off instead of
     * being retried on every connect (owner decision 2026-12-12).
     */
    val cypherConnectFailed: Boolean = false,
    /**
     * Cypher: forced update — the installed versionCode is below the
     * bot-published minimum, so connecting is blocked until the user
     * updates; the minimum version's display name, when known.
     */
    val cypherUpdateRequired: Boolean = false,
    val cypherMinVersionName: String? = null,
    /**
     * Cypher: owner configs (names only) from the per-version encrypted
     * blob; the selected name, when one is selected; the picker is loading.
     */
    val cypherOwnerNames: List<String> = emptyList(),
    val cypherOwnerSelectedName: String? = null,
    val cypherOwnerLoading: Boolean = false,
    /**
     * Cypher two-mode home: the active mode (blue Aether / pink
     * servers); each listed server's real protocol label by name; and
     * each server's last measured TCP ping in ms by name (-1 = the
     * probe failed, absent = not measured yet). Names only — the
     * address behind a ping is never shown.
     */
    val cypherMode: CypherHomeMode = CypherHomeMode.AETHER,
    val cypherOwnerProtocols: Map<String, String> = emptyMap(),
    val cypherOwnerPingMs: Map<String, Long> = emptyMap(),
    /**
     * Cypher user exit config («کانفیگ خروجی»): whether it is the
     * chosen exit layer, and the saved config's name/protocol (the URI
     * is never in UI state). Null name = no config saved yet.
     */
    val userExit: Boolean = false,
    val userExitApplying: Boolean = false,
    val cypherUserExitName: String? = null,
    val cypherUserExitProtocol: String? = null,
    /**
     * Cypher servers mode: auto-connect on/off (remembered), a ping
     * measurement in flight, the server auto-connect failed over to
     * (named clearly, never silent), and a signal the home screen
     * turns into the retry connect.
     */
    val cypherServerAuto: Boolean = false,
    val cypherPingTesting: Boolean = false,
    val cypherAutoFailoverTo: String? = null,
    val cypherAutoRetrySignal: Int = 0,
    /**
     * Cypher connection selection: automatic (priority path, then the
     * other on failure) or manual (the picked path only); the stored
     * automatic priority; the path the current or last automatic
     * attempt is on, named in the status line so a fallback is never
     * silent; and whether both automatic paths failed, which gets its
     * own clear error and guidance.
     */
    val cypherConnectSelection: CypherConnectMode.Selection =
        CypherConnectMode.Selection.MANUAL,
    val cypherAutoPriority: CypherConnectMode.Priority =
        CypherConnectMode.Priority.AETHER_FIRST,
    val cypherAttemptPath: CypherHomeMode? = null,
    val cypherAutoBothFailed: Boolean = false,
    /**
     * Cypher: the result of the last manual server refresh (the picker
     * button), shown until the next attempt; null when none ran yet.
     */
    val cypherOwnerRefreshResult: CypherRefreshResult? = null,
    /**
     * Cypher: a move of a profile the storage refused, still to be told, by a number of its own, so that a refusal set
     * again right after the last one was told is told too; null when none, see [MainAction.MoveRefusalShown].
     */
    val moveRefusal: Int? = null,
    /** Cypher: real traffic sample + tunnel ping, separate from MainStatus. Zero/null disconnected. */
    val cypherTraffic: CypherTrafficStats = CypherTrafficStats.ZERO,
    val cypherPingMs: Long? = null
)

/** Cypher: what the manual server-refresh button reports back. */
enum class CypherRefreshResult { UPDATED, CURRENT, FAILED }

/**
 * All possible user interaction intents
 */
sealed interface MainAction {
    data object Initialize : MainAction

    /** The screen became visible: what it shows of the service may be out of date. */
    data object RefreshServiceState : MainAction
    data object RefreshGroups : MainAction
    data object ToggleService : MainAction
    data object TestCurrentServer : MainAction
    data object TestAllServers : MainAction
    data object TestRealAllServers : MainAction
    data object RemoveAllServers : MainAction
    data object RemoveDuplicateServers : MainAction
    data object RemoveInvalidServers : MainAction
    data object SortByTestResults : MainAction
    data object UpdateSubscriptions : MainAction
    data object ExportAll : MainAction

    data object RestartService : MainAction
    data object LocateSelectedServer : MainAction

    data class SelectGroup(val groupId: String) : MainAction
    data class SelectServer(val guid: String) : MainAction
    data class RemoveServer(val guid: String) : MainAction

    /** Cypher: a drag moved the profile [fromGuid] names to where the one [toGuid] names stands in [groupId]. */
    data class MoveServer(val groupId: String, val fromGuid: String, val toGuid: String) : MainAction

    data class EditServer(val guid: String, val profile: ProfileItem) : MainAction
    data class Search(val query: String) : MainAction
    data class ShareQRCode(val guid: String) : MainAction
    data class ShareClipboard(val guid: String) : MainAction
    data class ShareFullContent(val guid: String) : MainAction
    data object DismissQRCodeDialog : MainAction

    data class LocateHandled(val target: LocateTarget) : MainAction
    data object Exit : MainAction

    /** Cypher: the refusal of a move numbered [refusal], see [MainUiState.moveRefusal], was told. */
    data class MoveRefusalShown(val refusal: Int) : MainAction
}

/**
 * Events received from background V2Ray Core and Test services
 */
sealed class MainServiceEvent {
    data object StateRunning : MainServiceEvent()
    data object StateNotRunning : MainServiceEvent()
    data object StateStartSuccess : MainServiceEvent()
    data class StateStartFailure(val message: String? = null) : MainServiceEvent()
    data class StateConnecting(val message: String) : MainServiceEvent()
    data object StateStopSuccess : MainServiceEvent()
    /** Cypher kill switch: the daemon is holding the TUN up with nothing behind it, blocking traffic. */
    data object KillSwitchBlocked : MainServiceEvent()
    data class MeasureDelayResult(val result: ConnectionTestResult, val requestId: String) : MainServiceEvent()
    data class MeasureDelayCancelled(val requestId: String) : MainServiceEvent()
    data class MeasureConfigSuccess(val result: RealPingResult, val requestId: String) : MainServiceEvent()
    data class MeasureConfigNotify(val progress: String, val requestId: String) : MainServiceEvent()
    data class MeasureConfigFinish(val requestId: String) : MainServiceEvent()
    data class MeasureConfigCancelled(val requestId: String) : MainServiceEvent()
    data object SubUpdateFinish : MainServiceEvent()

    /** Servers, subscriptions or test results changed away from this screen. */
    data class TrafficStats(val stats: CypherTrafficStats) : MainServiceEvent()
    data object ServersChanged : MainServiceEvent()

    companion object {

        /**
         * What the outcome of a state query means. A service that [acknowledged] the query reports
         * its state with an event of its own, so nothing is added; a query nobody acknowledged found
         * no service, whatever the screen was told last, and that is the state.
         */
        fun forStateQuery(acknowledged: Boolean): MainServiceEvent? = if (acknowledged) null else StateNotRunning
    }
}

/** Main-thread request ownership; a late reply must not complete a newer test. */
internal class MainTestRequests {
    data class Bulk(val id: String, val groupId: String)

    private var current: String? = null

    // Cypher: the current request whose delay came in while its IP lookup may still answer, see answerCurrent.
    private var answered: String? = null
    var bulk: Bulk? = null
        private set
    val isTesting: Boolean get() = current != null || bulk != null

    fun beginCurrent(): String = UUID.randomUUID().toString().also {
        current = it
        answered = null
    }

    fun completeCurrent(id: String): Boolean {
        if (id != current) return false
        current = null
        return true
    }

    /**
     * Cypher: whether a reply belongs to the current request. The service answers it twice, the delay and then
     * the IP lookup: the first completes the request, the second is taken too, and a reply to any other request
     * is refused.
     */
    fun answerCurrent(id: String): Boolean {
        if (completeCurrent(id)) {
            answered = id
            return true
        }
        return id == answered
    }

    fun invalidateCurrent() {
        current = null
        answered = null
    }

    fun beginBulk(groupId: String): Bulk = Bulk(UUID.randomUUID().toString(), groupId).also { bulk = it }

    fun completeBulk(id: String): Bulk? {
        val request = bulk?.takeIf { it.id == id } ?: return null
        bulk = null
        return request
    }

    fun cancelBulk() {
        bulk = null
    }
}
