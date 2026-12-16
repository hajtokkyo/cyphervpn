package com.v2ray.ang.vm

import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.BuildConfig
import com.v2ray.ang.core.AetherIdentityManager
import com.v2ray.ang.core.CypherAppConfig
import com.v2ray.ang.core.CypherExitCountry
import com.v2ray.ang.core.CypherLog
import com.v2ray.ang.core.CypherPostHop
import com.v2ray.ang.core.CypherProvisioner
import com.v2ray.ang.core.CypherServerRefresh
import com.v2ray.ang.core.CypherSharedConfigs
import com.v2ray.ang.core.LauncherManager
import com.v2ray.ang.core.PsiphonServerList
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.fmt.AetherFmt
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.dto.ConnectionTestResult
import com.v2ray.ang.dto.GroupMapItem
import com.v2ray.ang.dto.LocateTarget
import com.v2ray.ang.dto.RealPingResult
import com.v2ray.ang.dto.TestServiceMessage
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServerAffiliationInfo
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.extension.delay
import com.v2ray.ang.extension.isComplexType
import com.v2ray.ang.extension.matchesPattern
import com.v2ray.ang.extension.moveItem
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.ui.mobile.main.CypherRefreshResult
import com.v2ray.ang.ui.mobile.main.MainAction
import com.v2ray.ang.ui.mobile.main.MainServiceEvent
import com.v2ray.ang.ui.mobile.main.MainStatus
import com.v2ray.ang.ui.mobile.main.MainTestRequests
import com.v2ray.ang.ui.mobile.main.MainUiState
import com.v2ray.ang.ui.mobile.main.component.ServerGroupUiState
import com.v2ray.ang.ui.mobile.main.component.ServerRowUiModel
import com.v2ray.ang.ui.mobile.main.component.aetherProtocolLabels
import com.v2ray.ang.ui.mobile.main.component.buildServerRowUiModel
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.regex.PatternSyntaxException

internal fun locateProfileGroupId(subscriptionId: String, groups: List<GroupMapItem>): String? {
    // A blank ID in an imported profile means Default; a blank UI group ID means All.
    val groupId = subscriptionId.ifEmpty { AppConfig.DEFAULT_SUBSCRIPTION_ID }
    return groupId.takeIf { id -> groups.any { it.id == id } }
}

private fun applyTestDelayResults(
    servers: List<ServersCache>,
    updates: Map<String, Long>,
): List<ServersCache> = servers.map { server ->
    val delayMillis = updates[server.guid]
    if (delayMillis == null || delayMillis == server.testDelayMillis) {
        server
    } else {
        server.copy(testDelayMillis = delayMillis)
    }
}

private fun applyTestDelayResultsToRows(
    rows: List<ServerRowUiModel>,
    updates: Map<String, Long>,
): List<ServerRowUiModel> = rows.map { row ->
    val delayMillis = updates[row.guid]
    if (delayMillis == null || delayMillis == row.testDelayMillis) {
        row
    } else {
        row.copy(testDelayMillis = delayMillis)
    }
}

class MainViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle,
    // Cypher: the storage and the services, see MainDataSource, which a test replaces.
    private val dataSource: MainDataSource = MainRepository(application as AngApplication),
) : BaseViewModel(application) {

    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default
    private val preloadDispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    // ---------- UI state ----------
    private val _uiState = MutableStateFlow(
        MainUiState(
            selectedGroupId = getSelectedSubscriptionId(),
            selectedGuid = getSelectServer(),
            confirmRemove = getConfirmRemove(),
            doubleColumnDisplay = getDoubleColumnDisplay(),
            searchQuery = savedStateHandle[SEARCH_QUERY_KEY] ?: ""
        )
    )
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    // ---------- Keyword filtering ----------
    private var filterJob: Job? = null

    // ---------- Groups & cache ----------
    private val cacheMutex = Mutex()
    private val groupDataCache = mutableMapOf<String, List<ServersCache>>()
    private val groupUiFlows = ConcurrentHashMap<String, MutableStateFlow<ServerGroupUiState>>()
    private val groupServerFlows = ConcurrentHashMap<String, StateFlow<List<ServersCache>>>()
    private val groupLoadMutexes = ConcurrentHashMap<String, Mutex>()
    private val serverOrderPersistenceJobs = mutableMapOf<String, Job>()

    /**
     * Cypher: per group, the moves asked for and not stored yet, and the groups one of whose moves the storage refused,
     * see [moveServer]. Concurrent, as a move's job may end on the thread its store ended on, as under an unconfined
     * dispatcher.
     */
    private val unstoredMoves = ConcurrentHashMap<String, Int>()
    private val refusedMoveGroups: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Cypher: the number the last refusal of a move to be told got, see [MainUiState.moveRefusal]. */
    private val moveRefusals = AtomicInteger()

    /**
     * Cypher: per group, the moves shown, and those settled, stored or refused, see [storeMove]. A reading of a group
     * taken before every move shown was settled is held back, see [updateGroupUi], and the group is shown anew once its
     * moves are, see [moveServer]; [groupsReadEarly] names the groups waiting for that. A move is shown, and a reading
     * shown or held back, under [groupShowLock], one at a time.
     */
    private val shownMoves = ConcurrentHashMap<String, Int>()
    private val settledMoves = ConcurrentHashMap<String, Int>()
    private val groupsReadEarly: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val groupShowLock = Any()

    /**
     * Cypher: per group, the number the last reading got, in the order the readings were taken, which the cached list,
     * written with it, is too, and the number of the reading shown last: a reading older than the one shown is not
     * shown over it, see [updateGroupUi].
     */
    private val readingNumbers = ConcurrentHashMap<String, Int>()
    private val shownReadings = ConcurrentHashMap<String, Int>()

    private var setupGroupJob: Job? = null
    private var preloadJob: Job? = null
    private var selectedGroupLoadJob: Job? = null
    private var reloadJob: Job? = null
    private var testResultFlushJob: Job? = null
    private val pendingTestResults = linkedMapOf<String, Long>()

    private val testRequests = MainTestRequests()
    private var bulkTestJob: Job? = null

    private val initialPageReady = CompletableDeferred<Unit>()

    /**
     * Cypher: the names the Aether editor gives the WARP protocols, which the rows of Aether profiles show. Declared
     * before init, whose work off the main thread reads it: a delegate declared after it may not be there yet.
     */
    private val aetherProtocolLabel by lazy {
        aetherProtocolLabels(
            getStringArray(R.array.aether_protocol_entries),
            getStringArray(R.array.aether_protocol_values),
        )
    }

    internal suspend fun awaitInitialProfilePage() = initialPageReady.await()

    // ---------- Service events ----------
    init {
        collectServiceEvents()
        setupGroupTab()
        // Cypher: the picker must show the stored owner selection even
        // before the first automatic server refresh lands (or while it
        // is backing off offline). The key literal matches
        // cypherOwnerNameKey below, which is not initialized yet here.
        MmkvManager.decodeSettingsString("CYPHER_OWNER_NAME")?.let { storedName ->
            _uiState.update { it.copy(cypherOwnerSelectedName = storedName) }
        }
    }

    private fun collectServiceEvents() {
        viewModelScope.launch {
            dataSource.mainServiceEvent.collect { event ->
                handleServiceEvent(event)
            }
        }
    }

    private fun handleServiceEvent(event: MainServiceEvent) {
        when (event) {
            MainServiceEvent.StateRunning -> updateRunningState(true, clearTestingText = false)
            MainServiceEvent.StateNotRunning -> {
                updateRunningState(false, clearTestingText = false)
                // Cypher kill switch: nobody answered, so no daemon is holding the
                // tunnel up — a blocked flag left by a killed daemon is stale.
                MmkvManager.setCypherKillSwitchBlocked(false)
                _uiState.update { it.copy(cypherKillSwitchBlocked = false) }
            }
            MainServiceEvent.StateStartSuccess -> {
                toastSuccess(R.string.toast_services_success)
                updateRunningState(true)
                _uiState.update {
                    it.copy(
                        cypherKillSwitchBlocked = false,
                        cypherConnectFailed = false,
                        cypherFailedExitCountry = null,
                    )
                }
                refreshCypherSessionInfo()
                measureCypherPing()
            }

            is MainServiceEvent.StateStartFailure -> {
                // The daemon attaches a reason only when it is a localized resource string, e.g.
                // the Aether core stopping or missing on this ABI; the generic text is the fallback.
                if (!event.message.isNullOrBlank()) {
                    toastError(event.message)
                } else {
                    toastError(R.string.toast_services_failure)
                }
                updateRunningState(false)
                // Cypher: remember the failure so a still-chosen post hop
                // (Psiphon/Tor) can be switched off from the home screen
                // instead of failing every reconnect the same way. The
                // failed exit country is snapshotted with it, so the
                // «اتصال با خودکار» escape names the choice that failed;
                // an owner config's failure never blames the stored country.
                _uiState.update {
                    it.copy(
                        cypherConnectFailed = true,
                        cypherFailedExitCountry = failedExitCountrySnapshot(it),
                    )
                }
            }

            is MainServiceEvent.StateConnecting -> {
                if (uiState.value.isRunning) {
                    _uiState.update {
                        it.copy(
                            status = MainStatus.Connecting(event.message),
                            cypherFailedExitCountry = null,
                        )
                    }
                }
            }

            MainServiceEvent.StateStopSuccess -> {
                updateRunningState(false)
                _uiState.update {
                    it.copy(cypherKillSwitchBlocked = false, cypherFailedExitCountry = null)
                }
            }

            MainServiceEvent.KillSwitchBlocked -> {
                val frozen = uiState.value.cypherTraffic.copy(downBps = 0, upBps = 0)
                updateRunningState(false)
                _uiState.update { it.copy(cypherTraffic = frozen) }
                _uiState.update {
                    it.copy(
                        cypherKillSwitch = true,
                        cypherKillSwitchBlocked = true,
                        cypherFailedExitCountry = failedExitCountrySnapshot(it),
                    )
                }
            }
            is MainServiceEvent.TrafficStats -> {
                if (uiState.value.isRunning) {
                    _uiState.update { it.copy(cypherTraffic = event.stats) }
                }
            }

            is MainServiceEvent.MeasureDelayResult -> {
                // Cypher tunnel ping: routed to its own field, never MainStatus
                // (the legacy test status would visually disconnect the home).
                if (event.requestId == cypherPingRequestId) {
                    cypherPingRequestId = null
                    val ms = event.result.delayMillis
                    _uiState.update { it.copy(cypherPingMs = ms.takeIf { d -> d >= 0 }) }
                    return
                }
                // Cypher: the delay, then the IP lookup, of this request only; a late reply to an older one changes nothing.
                if (!uiState.value.isRunning || !testRequests.answerCurrent(event.requestId)) return
                _uiState.update { it.copy(isTesting = testRequests.isTesting, status = MainStatus.ConnectionTest(event.result)) }
            }

            is MainServiceEvent.MeasureConfigSuccess -> {
                val request = testRequests.bulk?.takeIf { it.id == event.requestId } ?: return
                queueTestResult(event.result, request)
            }

            is MainServiceEvent.MeasureConfigNotify -> {
                if (event.requestId == testRequests.bulk?.id) {
                    _uiState.update { it.copy(status = MainStatus.TestProgress(event.progress)) }
                }
            }

            is MainServiceEvent.MeasureConfigFinish -> {
                val request = testRequests.bulk?.takeIf { it.id == event.requestId } ?: return
                val scheduledFlush = testResultFlushJob
                testResultFlushJob = viewModelScope.launch {
                    scheduledFlush?.cancelAndJoin()
                    if (testRequests.bulk?.id != request.id) return@launch
                    flushPendingTestResults(request)
                    onTestsFinished(request.id)
                }
            }

            is MainServiceEvent.MeasureDelayCancelled -> {
                if (event.requestId == cypherPingRequestId) {
                    cypherPingRequestId = null
                    _uiState.update { it.copy(cypherPingMs = null) }
                    return
                }
                // Cypher: a test cancelled before its delay came in ends; a cancelled IP lookup leaves the delay shown.
                if (testRequests.completeCurrent(event.requestId)) resetTestStatus()
            }

            is MainServiceEvent.MeasureConfigCancelled -> {
                if (testRequests.completeBulk(event.requestId) != null) {
                    cancelPendingTestResults()
                    resetTestStatus()
                }
            }

            MainServiceEvent.ServersChanged -> setupGroupTab(forceRefresh = true)
            MainServiceEvent.SubUpdateFinish -> {
                setupGroupTab(forceRefresh = true)
            }
        }
    }

    private fun queueTestResult(result: RealPingResult, request: MainTestRequests.Bulk) {
        pendingTestResults[result.guid] = result.delayMillis
        if (testResultFlushJob?.isActive == true) return

        testResultFlushJob = viewModelScope.launch {
            while (pendingTestResults.isNotEmpty()) {
                delay(TEST_RESULT_FLUSH_INTERVAL_MS)
                flushPendingTestResults(request)
            }
        }
    }

    private suspend fun flushPendingTestResults(request: MainTestRequests.Bulk) {
        if (pendingTestResults.isEmpty()) return
        if (testRequests.bulk?.id != request.id) return

        val updates = cacheMutex.withLock {
            val drained = pendingTestResults.toMap()
            pendingTestResults.clear()
            groupDataCache[request.groupId]?.let { cached ->
                groupDataCache[request.groupId] = applyTestDelayResults(cached, drained)
            }
            drained
        }
        if (updates.isEmpty()) return
        if (testRequests.bulk?.id != request.id) return
        mutableServerGroupState(request.groupId).update { current ->
            current.copy(
                servers = applyTestDelayResults(current.servers, updates),
                rows = applyTestDelayResultsToRows(current.rows, updates),
            )
        }
    }

    internal fun formatStatus(status: MainStatus): String = when (status) {
        MainStatus.Disconnected -> getString(R.string.connection_not_connected)
        MainStatus.Connected -> getString(R.string.connection_connected)
        is MainStatus.Connecting -> status.message
        MainStatus.Testing -> getString(R.string.connection_test_testing)
        is MainStatus.TestProgress -> getString(
            R.string.connection_running_task_left,
            status.progress
        )

        is MainStatus.ConnectionTest -> formatConnectionTestResult(status.result)
    }

    private fun formatConnectionTestResult(result: ConnectionTestResult): String {
        val status = if (result.delayMillis >= 0) {
            val delay = getString(R.string.server_test_delay_value, result.delayMillis)
            getString(R.string.connection_test_available, delay)
        } else {
            val detail = result.errorMessage.ifBlank {
                getString(R.string.connection_test_empty_message)
            }
            getString(R.string.connection_test_error, detail)
        }

        if (result.delayMillis < 0 || (result.country == null && result.ipAddress == null)) {
            return status
        }

        val unknown = getString(R.string.value_unknown)
        return "$status\n(${result.country ?: unknown}) ${result.ipAddress ?: unknown}"
    }

    // ---------- Public state accessors ----------
    fun serversForGroup(groupId: String): StateFlow<List<ServersCache>> =
        groupServerFlows.computeIfAbsent(groupId) {
            val groupState = mutableServerGroupState(groupId)
            groupState
                .map { it.servers }
                .stateIn(
                    scope = viewModelScope,
                    started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000),
                    initialValue = groupState.value.servers,
                )
        }

    internal fun serverGroupState(groupId: String): StateFlow<ServerGroupUiState> =
        mutableServerGroupState(groupId).asStateFlow()

    private fun mutableServerGroupState(groupId: String): MutableStateFlow<ServerGroupUiState> =
        groupUiFlows.computeIfAbsent(groupId) { MutableStateFlow(ServerGroupUiState()) }

    private fun currentServers(): List<ServersCache> =
        mutableServerGroupState(uiState.value.selectedGroupId).value.servers

    // ---------- Action handler ----------
    fun onAction(action: MainAction) {
        when (action) {
            MainAction.Initialize -> initialize()
            MainAction.RefreshServiceState -> queryServiceState()
            MainAction.RefreshGroups -> setupGroupTab(forceRefresh = true)
            MainAction.TestAllServers -> testAllRealPing(true)
            MainAction.TestRealAllServers -> testAllRealPing()
            MainAction.RemoveAllServers -> removeAllServerAsync()
            MainAction.RemoveDuplicateServers -> removeDuplicateServerAsync()
            MainAction.RemoveInvalidServers -> removeInvalidServerAsync()
            MainAction.SortByTestResults -> sortByTestResultsAsync()
            MainAction.UpdateSubscriptions -> updateSubscriptionsOnly(uiState.value.selectedGroupId.ifEmpty { null })
            MainAction.ExportAll -> exportAllAsync()
            is MainAction.SelectGroup -> subscriptionIdChanged(action.groupId)
            is MainAction.SelectServer -> updateSelectedGuid(action.guid)
            is MainAction.RemoveServer -> removeServerAndRefresh(action.guid)
            is MainAction.MoveServer -> moveServer(action.groupId, action.fromGuid, action.toGuid)
            is MainAction.Search -> filterConfig(action.query)
            is MainAction.ShareClipboard -> {
                AngConfigManager.share2Clipboard(app, action.guid)
            }

            is MainAction.ShareFullContent -> shareFullContentAsync(action.guid)
            is MainAction.LocateHandled -> consumeLocateTarget(action.target)
            is MainAction.MoveRefusalShown -> _uiState.update {
                if (it.moveRefusal == action.refusal) it.copy(moveRefusal = null) else it
            }
            is MainAction.ShareQRCode -> {
                val bitmap = share2QRCode(action.guid)
                _uiState.update { it.copy(shareQRCodeBitmap = bitmap) }
            }

            MainAction.DismissQRCodeDialog -> {
                _uiState.update { it.copy(shareQRCodeBitmap = null) }
            }

            MainAction.Exit,
            MainAction.ToggleService,
            MainAction.TestCurrentServer,
            MainAction.RestartService,
            MainAction.LocateSelectedServer,
            is MainAction.EditServer -> {
                // Handled by Activity via its onAction lambda
            }
        }
    }

    // ---------- Initialization ----------
    fun initialize() {
        refreshCypherKillSwitch()
        refreshCypherExitCountry()
        loadCypherH3Countries()
        viewModelScope.launch(preloadDispatcher) {
            try {
                initialPageReady.await()
                delay(32)
                initAssets()
                syncSubscriptions()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Main background initialization failed", error)
            }
        }
    }

    fun refreshUiSettings() {
        _uiState.update {
            it.copy(
                confirmRemove = getConfirmRemove(),
                doubleColumnDisplay = getDoubleColumnDisplay()
            )
        }
    }

    // ---------- Group & server loading ----------
    private suspend fun buildServersCache(guids: List<String>): List<ServersCache> =
        guids.mapNotNull { guid ->
            currentCoroutineContext().ensureActive()
            val profile = decodeServerConfig(guid) ?: return@mapNotNull null
            val affiliation = decodeAffiliationInfo(guid)
            ServersCache(
                guid = guid,
                profile = profile.copy(),
                testDelayMillis = affiliation?.testDelayMillis ?: 0L
            )
        }

    /**
     * Cypher: the servers of a group as read, with how many of its moves were settled then, and the number of the reading,
     * see [updateGroupUi].
     */
    private class GroupReading(val servers: List<ServersCache>, val settledMoves: Int, val number: Int)

    private suspend fun loadGroup(
        groupId: String,
        forceRefresh: Boolean = false
    ): GroupReading {
        val loadMutex = groupLoadMutexes.computeIfAbsent(groupId) { Mutex() }
        return loadMutex.withLock {
            if (!forceRefresh) {
                cacheMutex.withLock { groupDataCache[groupId]?.let { return@withLock it } }
            }
            val servers = buildServersCache(getServerGuidList(groupId))
            currentCoroutineContext().ensureActive()
            // Cypher: under the group's load lock, which a move is stored under too, see [storeMove], and numbered in turn.
            cacheMutex.withLock {
                groupDataCache[groupId] = servers
                val number = readingNumbers.merge(groupId, 1, Int::plus)!!
                GroupReading(servers, settledMoves.getOrDefault(groupId, 0), number)
            }
        }
    }

    private fun applyKeywordFilter(servers: List<ServersCache>, filter: String): List<ServersCache> {
        val keyword = filter.trim()
        if (keyword.isEmpty()) return servers
        val regex = try {
            Regex(keyword, RegexOption.IGNORE_CASE)
        } catch (_: PatternSyntaxException) {
            return servers
        }
        return servers.filter { cache ->
            val profile = cache.profile
            profile.remarks.matchesPattern(regex, keyword) ||
                    profile.description.orEmpty().matchesPattern(regex, keyword) ||
                    profile.server.orEmpty().matchesPattern(regex, keyword) ||
                    profile.configType.name.matchesPattern(regex, keyword)
        }
    }

    /**
     * Shows [reading] of the group [groupId]. Cypher: as [readingFate] decides: not over a newer reading shown, and not
     * when a move of the group was shown that was not settled when the group was read, which the reading would undo on
     * the screen; the group is then shown anew once its moves are settled, see [moveServer], or at once when they are
     * by now. Nor when the search changed while it was filtered: the group is then read and filtered anew.
     */
    private fun updateGroupUi(groupId: String, reading: GroupReading) {
        val filter = uiState.value.searchQuery
        val filteredServers = applyKeywordFilter(reading.servers, filter)
        val state = ServerGroupUiState(
            servers = filteredServers,
            rows = buildServerRows(groupId, filteredServers),
            isFiltered = filter.trim().isNotEmpty()
        )
        val readAgain = synchronized(groupShowLock) {
            val fate = readingFate(
                number = reading.number,
                lastShown = shownReadings.getOrDefault(groupId, 0),
                settledWhenRead = reading.settledMoves,
                shownMoves = shownMoves.getOrDefault(groupId, 0),
                unsettledMoves = unstoredMoves.getOrDefault(groupId, 0),
                filteredAsSearched = filter == uiState.value.searchQuery,
            )
            when (fate) {
                ReadingFate.SHOW -> {
                    shownReadings[groupId] = reading.number
                    mutableServerGroupState(groupId).value = state
                }
                ReadingFate.HOLD_UNTIL_SETTLED -> groupsReadEarly += groupId
                ReadingFate.OVERTAKEN, ReadingFate.READ_AGAIN -> Unit
            }
            fate == ReadingFate.READ_AGAIN
        }
        if (readAgain) viewModelScope.launch { showGroupAnew(groupId) }
    }

    /** Cypher: reads the group [groupId] anew and shows it, see [updateGroupUi]. */
    private suspend fun showGroupAnew(groupId: String) {
        val reading = withContext(ioDispatcher) { loadGroup(groupId) }
        withContext(defaultDispatcher) { updateGroupUi(groupId, reading) }
    }

    private fun buildServerRows(groupId: String, servers: List<ServersCache>): List<ServerRowUiModel> {
        val subscriptionRemarks = if (groupId.isEmpty()) {
            servers.asSequence()
                .map { it.profile.subscriptionId }
                .filter { it.isNotEmpty() }
                .distinct()
                .associateWith { subscriptionId ->
                    decodeSubscription(subscriptionId)?.remarks.orEmpty()
                }
        } else {
            emptyMap()
        }
        return servers.map { server ->
            buildServerRowUiModel(
                server = server,
                subscriptionRemarks = subscriptionRemarks[server.profile.subscriptionId].orEmpty(),
                aetherProtocolLabel = aetherProtocolLabel,
            )
        }
    }

    private fun resolveSelectedGroup(groups: List<GroupMapItem>): String {
        val current = uiState.value.selectedGroupId
        val resolved = when {
            groups.isEmpty() -> ""
            groups.any { it.id == current } -> current
            else -> groups.first().id
        }
        if (resolved != current) {
            setSelectedSubscriptionId(resolved)
        }
        return resolved
    }

    private fun radialPreloadOrder(groups: List<GroupMapItem>, selectedIndex: Int): List<String> {
        if (groups.isEmpty()) return emptyList()
        val result = ArrayList<String>((groups.size - 1).coerceAtLeast(0))
        for (distance in 1 until groups.size) {
            val right = selectedIndex + distance
            val left = selectedIndex - distance
            if (right in groups.indices) result += groups[right].id
            if (left in groups.indices) result += groups[left].id
        }
        return result
    }

    fun setupGroupTab(forceRefresh: Boolean = false): Job {
        setupGroupJob?.cancel()
        preloadJob?.cancel()
        selectedGroupLoadJob?.cancel()

        return viewModelScope.launch(ioDispatcher) {
            try {
                if (forceRefresh) {
                    cacheMutex.withLock { groupDataCache.clear() }
                }
                val groups = getSubscriptions().map {
                    GroupMapItem(
                        id = it.guid,
                        remarks = it.subscription.remarks,
                    )
                }
                val selectedGroup = resolveSelectedGroup(groups)
                val validIds = groups.mapTo(HashSet()) { it.id }
                groupUiFlows.keys.removeAll { it !in validIds }
                groupServerFlows.keys.removeAll { it !in validIds }
                groupLoadMutexes.keys.removeAll { it !in validIds }

                _uiState.update {
                    it.copy(
                        groups = groups,
                        selectedGroupId = selectedGroup,
                        selectedGuid = getSelectServer(),
                    )
                }
                groups.forEach { mutableServerGroupState(it.id) }

                if (groups.isEmpty()) {
                    cacheMutex.withLock { groupDataCache.clear() }
                    return@launch
                }

                val selectedServers = loadGroup(selectedGroup, forceRefresh)
                updateGroupUi(selectedGroup, selectedServers)

                if (!initialPageReady.isCompleted) {
                    initialPageReady.complete(Unit)
                }

                val selectedIndex =
                    groups.indexOfFirst { it.id == selectedGroup }.coerceAtLeast(0)
                val preloadOrder = radialPreloadOrder(groups, selectedIndex)
                preloadJob = viewModelScope.launch(preloadDispatcher) {
                    preloadOrder.forEach { groupId ->
                        ensureActive()
                        delay(32)
                        val servers = loadGroup(groupId, forceRefresh)
                        updateGroupUi(groupId, servers)
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to set up group tabs", error)
            } finally {
                if (!initialPageReady.isCompleted) {
                    initialPageReady.complete(Unit)
                }
            }
        }.also { setupGroupJob = it }
    }

    // ---------- Business actions (coroutine-based) ----------
    private fun shareFullContentAsync(guid: String) {
        launchLoading {
            val result = withContext(ioDispatcher) {
                AngConfigManager.shareFullContent2Clipboard(app, guid)
            }
            if (result == 0) toastSuccess(R.string.toast_success)
            else toastError(R.string.toast_failure)
        }
    }

    fun updateSubscriptionsOnly(subId: String? = null) {
        SubscriptionUpdateViewModel(app).updateSubscriptionsOnly(
            subId = subId,
            onLoadingStateChanged = { loading -> setLoading(loading) },
            onUpdated = {
                onAction(MainAction.RefreshGroups)
                refreshSelectedGuid()
            }
        )
    }

    private fun exportAllAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val groupId = uiState.value.selectedGroupId
                    val list = if (groupId.isEmpty() && uiState.value.searchQuery.isEmpty()) {
                        getServerGuidList("")
                    } else {
                        currentServers().map { it.guid }
                    }
                    val ret = shareNonCustomConfigsToClipboard(list)
                    if (ret > 0) {
                        toast(getString(R.string.title_export_config_count, ret))
                    } else {
                        toastError(R.string.toast_failure)
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Export failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeAllServerAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val count =
                        if (uiState.value.selectedGroupId.isEmpty() && uiState.value.searchQuery.isEmpty()) {
                            removeAllServer()
                        } else {
                            // Cypher: what the storage removed, a profile it refused to remove staying.
                            currentServers().count { removeServer(it.guid) }
                        }
                    viewModelScope.launch(ioDispatcher) {
                        cacheMutex.withLock { groupDataCache.clear() }
                    }
                    setupGroupTab(forceRefresh = true)
                    toast(getString(R.string.title_del_config_count, count))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete all failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeDuplicateServerAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val seen = HashSet<ProfileItem>()
                    val duplicates = ArrayList<String>()
                    currentServers().forEach { server ->
                        val profile = server.profile
                        if (!profile.configType.isComplexType()) {
                            val identity = profile.duplicateIdentity()
                            if (!seen.add(identity)) duplicates += server.guid
                        }
                    }
                    // Cypher: what the storage removed, a profile it refused to remove staying.
                    val removed = duplicates.count { removeServer(it) }
                    setupGroupTab(forceRefresh = true)
                    toast(getString(R.string.title_del_duplicate_config_count, removed))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete duplicate failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeInvalidServerAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    val count = removeInvalidServerInternal()
                    viewModelScope.launch(ioDispatcher) {
                        cacheMutex.withLock { groupDataCache.clear() }
                        setupGroupTab(forceRefresh = true)
                    }
                    toast(getString(R.string.title_del_config_count, count))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Delete invalid failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun removeInvalidServerInternal(): Int {
        val visibleServersOnly =
            uiState.value.selectedGroupId.isNotEmpty() || uiState.value.searchQuery.isNotBlank()
        return if (visibleServersOnly) {
            currentServers().sumOf { server ->
                removeInvalidServer(server.guid)
            }
        } else {
            removeInvalidServersInGroup("")
        }
    }

    private fun sortByTestResultsAsync() {
        launchLoading {
            withContext(ioDispatcher) {
                try {
                    sortByTestResultsInternal()
                    cacheMutex.withLock { groupDataCache.clear() }
                    setupGroupTab(forceRefresh = true).join()
                    val selectedGroup = uiState.value.selectedGroupId
                    // Cypher: a GroupReading, only looked at here and not shown, see updateGroupUi
                    val firstServer = loadGroup(selectedGroup).servers.firstOrNull()?.guid
                    if (firstServer != null) {
                        val target = LocateTarget(selectedGroup, firstServer)
                        _uiState.update { it.copy(locateTarget = target) }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (e: Exception) {
                    LogUtil.e(AppConfig.TAG, "Sort by test results failed", e)
                    toastError(R.string.toast_failure)
                }
            }
        }
    }

    private fun sortByTestResultsInternal() {
        val subs = if (uiState.value.selectedGroupId.isEmpty()) {
            getSubsList()
        } else {
            listOf(uiState.value.selectedGroupId)
        }
        subs.forEach { sortByTestResultsForSub(it) }
    }

    fun subscriptionIdChanged(id: String) {
        if (_uiState.value.groups.none { it.id == id }) return
        mutableServerGroupState(id)
        if (uiState.value.selectedGroupId != id) {
            setSelectedSubscriptionId(id)
            _uiState.update { it.copy(selectedGroupId = id) }
        }
        selectedGroupLoadJob?.cancel()
        selectedGroupLoadJob = viewModelScope.launch(ioDispatcher) {
            try {
                updateGroupUi(id, loadGroup(id))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to load selected group: $id", error)
            }
        }
    }

    fun reloadAllGroups(groupIds: List<String>) {
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch(preloadDispatcher) {
            val selected = uiState.value.selectedGroupId
            val order = buildList {
                if (selected in groupIds) add(selected)
                addAll(groupIds.filter { it != selected })
            }
            order.forEachIndexed { index, groupId ->
                ensureActive()
                if (index > 0) delay(32)
                updateGroupUi(groupId, loadGroup(groupId, forceRefresh = true))
            }
        }
    }

    fun filterConfig(keyword: String) {
        if (keyword == uiState.value.searchQuery) return
        savedStateHandle[SEARCH_QUERY_KEY] = keyword
        _uiState.update { it.copy(searchQuery = keyword) }
        filterJob?.cancel()
        filterJob = viewModelScope.launch(defaultDispatcher) {
            delay(300)
            // Cypher: with how many of each group's moves were settled when it was cached, and the number of the reading it
            // is, see [updateGroupUi].
            val snapshot = cacheMutex.withLock {
                groupDataCache.mapValues { (groupId, servers) ->
                    GroupReading(servers, settledMoves.getOrDefault(groupId, 0), readingNumbers.getOrDefault(groupId, 0))
                }
            }
            ensureActive()
            snapshot.forEach { (groupId, reading) ->
                ensureActive()
                updateGroupUi(groupId, reading)
            }
        }
    }

    fun updateSelectedGuid(guid: String) {
        setSelectServer(guid)
        _uiState.update { it.copy(selectedGuid = guid) }
    }

    fun refreshSelectedGuid() {
        _uiState.update { it.copy(selectedGuid = getSelectServer()) }
    }

    fun removeServerAndRefresh(guid: String) {
        if (guid == uiState.value.selectedGuid) {
            toast(R.string.toast_action_not_allowed)
            return
        }
        viewModelScope.launch(ioDispatcher) {
            // Cypher: a removal the storage refused is told; the list, shown anew, keeps the profile.
            if (!removeServer(guid)) toastError(R.string.toast_failure)
            cacheMutex.withLock { groupDataCache.clear() }
            setupGroupTab(forceRefresh = true).join()
        }
    }

    /**
     * Shows the profile [fromGuid] names where the one [toGuid] names stands, and stores it there; the job storing it,
     * null when nothing moved. Cypher: by the two guids, see [storeMove], even when the screen closes right after. A
     * move the storage refused is told, see [MainUiState.moveRefusal], once, when the group's last move asked for is
     * stored, and the groups are shown anew, as stored, so that the reading comes after every move queued behind the
     * refused one. Not in the list of every group, [groupId] empty, which is no stored list.
     */
    fun moveServer(groupId: String, fromGuid: String, toGuid: String): Job? {
        if (groupId.isEmpty()) return null
        synchronized(groupShowLock) {
            val groupState = mutableServerGroupState(groupId).value
            val servers = groupState.servers.toMutableList()
            val fromPosition = servers.indexOfFirst { it.guid == fromGuid }
            val toPosition = servers.indexOfFirst { it.guid == toGuid }
            if (!servers.moveItem(fromPosition, toPosition)) return null
            val rows = groupState.rows.toMutableList()
            rows.moveItem(fromPosition, toPosition)
            mutableServerGroupState(groupId).value = groupState.copy(servers = servers, rows = rows)
            shownMoves.merge(groupId, 1, Int::plus)
            unstoredMoves.merge(groupId, 1, Int::plus)
        }
        // A drag emits several moves; each is stored once the one before it is, in the order they were made.
        val previousPersistenceJob = serverOrderPersistenceJobs[groupId]
        // Cypher: begun at once, on the main thread the move comes on, and the store kept from cancellation, so that a
        // screen closing right after neither stops it nor keeps it from starting.
        return viewModelScope.launch {
            val moved = withContext(NonCancellable + ioDispatcher) {
                previousPersistenceJob?.join()
                storeMove(groupId, fromGuid, toGuid)
            }
            if (!moved) refusedMoveGroups += groupId
            // Cypher: once the group's last move asked for is settled: a refusal among them told, and the groups read anew;
            // or else a reading held back for them taken anew, see [updateGroupUi].
            val (refused, readEarly) = synchronized(groupShowLock) {
                if (unstoredMoves.merge(groupId, -1, Int::plus) != 0) {
                    false to false
                } else {
                    refusedMoveGroups.remove(groupId) to groupsReadEarly.remove(groupId)
                }
            }
            if (refused) {
                val refusal = moveRefusals.incrementAndGet()
                _uiState.update { it.copy(moveRefusal = refusal) }
                setupGroupTab(forceRefresh = true)
            } else if (readEarly) {
                showGroupAnew(groupId)
            }
        }.also { serverOrderPersistenceJobs[groupId] = it }
    }

    /**
     * Cypher: stores the move of the profile [fromGuid] names to where the one [toGuid] names stands, in the list of
     * [groupId] as stored then, see [moveServerInGroup], so that a profile an update stored, or a removal took
     * away, meanwhile is not undone, and makes it in the group's cached list too, under the group's load lock, see
     * [loadGroup]: a reading of the group comes before the move is stored or after it is cached, so the cached list stays
     * the stored one; and counts it settled, see [settledMoves]. Whether the storage took it.
     */
    private suspend fun storeMove(groupId: String, fromGuid: String, toGuid: String): Boolean =
        groupLoadMutexes.computeIfAbsent(groupId) { Mutex() }.withLock {
            val moved = moveServerInGroup(groupId, fromGuid, toGuid)
            cacheMutex.withLock {
                if (moved) {
                    groupDataCache[groupId]?.toMutableList()?.let { cached ->
                        if (cached.moveItem(cached.indexOfFirst { it.guid == fromGuid }, cached.indexOfFirst { it.guid == toGuid })) {
                            groupDataCache[groupId] = cached
                        }
                    }
                }
                // Cypher: settled, stored or refused: a reading from now on has it as stored, see [updateGroupUi].
                settledMoves.merge(groupId, 1, Int::plus)
            }
            moved
        }

    // ---------- Testing ----------
    fun cancelAllPing() {
        bulkTestJob?.cancel()
        bulkTestJob = null
        testRequests.cancelBulk()
        testRequests.invalidateCurrent()
        cancelPendingTestResults()
        resetTestStatus()
        cancelAllPingService()
    }

    private fun resetTestStatus() {
        _uiState.update {
            it.copy(
                isTesting = testRequests.isTesting,
                status = if (testRequests.isTesting) MainStatus.Testing
                else if (it.isRunning) MainStatus.Connected else MainStatus.Disconnected
            )
        }
    }

    fun testAllRealPing(onlyTcp: Boolean = false) {
        cancelAllPing()
        val groupId = uiState.value.selectedGroupId
        val servers = currentServers()
        if (servers.isEmpty()) {
            return
        }
        val serverGuids = servers.map { it.guid }
        mutableServerGroupState(groupId).update { current ->
            current.copy(
                servers = current.servers.map { server ->
                    if (server.testDelayMillis == 0L) server
                    else server.copy(testDelayMillis = 0L)
                },
                rows = current.rows.map { row ->
                    if (row.testDelayMillis == 0L) row
                    else row.copy(testDelayMillis = 0L)
                }
            )
        }
        val request = testRequests.beginBulk(groupId)
        val message = TestServiceMessage(
            key = AppConfig.MSG_MEASURE_CONFIG_START,
            subscriptionId = groupId,
            serverGuids = if (uiState.value.searchQuery.isNotEmpty()) serverGuids else emptyList(),
            onlyTcp = onlyTcp
        )
        _uiState.update {
            it.copy(
                isTesting = true,
                status = MainStatus.Testing
            )
        }
        bulkTestJob = viewModelScope.launch {
            withContext(ioDispatcher) {
                clearAllTestDelayResults(serverGuids)
                val resetGuids = serverGuids.toHashSet()
                cacheMutex.withLock {
                    groupDataCache[groupId]?.let { cached ->
                        groupDataCache[groupId] = cached.map { server ->
                            if (server.guid !in resetGuids || server.testDelayMillis == 0L) server
                            else server.copy(testDelayMillis = 0L)
                        }
                    }
                }
            }
            sendMsg2TestService(message, request.id)
        }
    }

    private fun cancelPendingTestResults() {
        testResultFlushJob?.cancel()
        testResultFlushJob = null
        pendingTestResults.clear()
    }

    /** Cypher: tunnel ping request in flight, separate from legacy tests. */
    private var cypherPingRequestId: String? = null

    /** Real latency through the tunnel (daemon measureDelay, HTTPS generate_204). Tap to remeasure. */
    fun measureCypherPing() {
        if (!uiState.value.isRunning || cypherPingRequestId != null) return
        val requestId = java.util.UUID.randomUUID().toString()
        cypherPingRequestId = requestId
        testCurrentServerRealPingService(requestId)
    }

    fun testCurrentServerRealPing() {
        if (!uiState.value.isRunning) return
        val requestId = testRequests.beginCurrent()
        _uiState.update { it.copy(isTesting = true, status = MainStatus.Testing) }
        testCurrentServerRealPingService(requestId)
    }

    private fun onTestsFinished(requestId: String) {
        if (testRequests.completeBulk(requestId) == null) return
        resetTestStatus()
        viewModelScope.launch(ioDispatcher) {
            cacheMutex.withLock { groupDataCache.clear() }
            reloadAllGroups(_uiState.value.groups.map { it.id })
        }
    }

    fun triggerLocateSelectedServer() {
        viewModelScope.launch(ioDispatcher) {
            val selected = getSelectServer() ?: return@launch
            val profile = decodeServerConfig(selected) ?: return@launch
            val groupId = locateProfileGroupId(profile.subscriptionId, uiState.value.groups) ?: return@launch
            updateGroupUi(groupId, loadGroup(groupId))
            if (_uiState.value.selectedGroupId != groupId) {
                setSelectedSubscriptionId(groupId)
            }
            val target = LocateTarget(groupId, selected)
            _uiState.update {
                it.copy(selectedGroupId = groupId, locateTarget = target)
            }
        }
    }

    private fun consumeLocateTarget(target: LocateTarget) {
        _uiState.update { state ->
            if (state.locateTarget == target) state.copy(locateTarget = null) else state
        }
    }

    // ---------- Running state ----------
    private fun updateRunningState(running: Boolean, clearTestingText: Boolean = true) {
        val wasRunning = uiState.value.isRunning
        if (!running || clearTestingText) testRequests.invalidateCurrent()
        _uiState.update { state ->
            state.copy(
                isRunning = running,
                isTesting = testRequests.isTesting,
                status = runningStatus(state.status, state.isRunning, running, clearTestingText),
                // Cypher: a stopped service has no verified session to show.
                cypherExitIp = if (running) state.cypherExitIp else null,
                cypherSni = if (running) state.cypherSni else null,
                cypherVerifiedExitCountry = if (running) state.cypherVerifiedExitCountry else null,
                cypherExitCountryApplying = if (running) state.cypherExitCountryApplying else false,
                postPsiphonApplying = if (running) state.postPsiphonApplying else false,
                torApplying = if (running) state.torApplying else false,
                cypherTraffic = if (running) state.cypherTraffic else com.v2ray.ang.dto.CypherTrafficStats.ZERO,
                cypherPingMs = if (running) state.cypherPingMs else null,
            )
        }
        // Cypher automatic server updates: a selection change that a
        // refresh found while the tunnel was running (the selected
        // server was removed or rotated by the owner) is applied only
        // now, on disconnect — a live tunnel is never yanked for a
        // server-list change.
        if (wasRunning && !running) applyPendingOwnerSelection()
    }

    // ---------- Cypher one-click home ----------
    private var cypherProvisionJob: Job? = null

    /**
     * Cypher: runs the first-entry setup (WARP keys first, then the built-in profile) once.
     * Safe to call on every composition; later calls are no-ops.
     */
    fun ensureCypherReady() {
        if (uiState.value.cypherReady || cypherProvisionJob?.isActive == true) return
        cypherProvisionJob = viewModelScope.launch {
            _uiState.update { it.copy(cypherProvisioning = true, cypherPrepareFailed = false) }
            val result = CypherProvisioner.ensureReady(app) { progress ->
                _uiState.update {
                    it.copy(cypherFetchingKeys = progress is CypherProvisioner.Progress.FetchingKeys)
                }
            }
            when (result) {
                CypherProvisioner.Result.Ready -> {
                    refreshCypherExitCountry()
                    loadCypherH3Countries()
                    refreshCypherPostPsiphon()
                    refreshCypherTor()
                    // The provisioner selected the built-in profile in storage after this
                    // screen was created with no server selected. The connect gate reads
                    // uiState.selectedGuid, so refresh it here: without this, the first
                    // connect tap after provisioning toasts "select a config".
                    _uiState.update {
                        it.copy(
                            cypherReady = true,
                            cypherProvisioning = false,
                            cypherFetchingKeys = false,
                            selectedGuid = getSelectServer(),
                        )
                    }
                    // The provisioner refreshed the app config; sync the forced-update
                    // flag from the cached copy and fetch this version's owner configs.
                    syncUpdateRequiredFromCache()
                    maybeRefreshServers(CypherServerRefresh.Trigger.ENTRY)
                }

                is CypherProvisioner.Result.Failed -> {
                    _uiState.update {
                        it.copy(cypherProvisioning = false, cypherFetchingKeys = false, cypherPrepareFailed = true)
                    }
                }
            }
        }
    }

    /**
     * Cypher: forced update — syncs the flag from the cached app config
     * (synchronous, so the connect gate can read it; the cached minimum is
     * enforced even offline once known). Re-fetching the config is the
     * provisioner's job on entry and [refreshAppConfig]'s on retry.
     */
    fun syncUpdateRequiredFromCache() {
        val cached = CypherAppConfig.cached()
        _uiState.update {
            it.copy(
                cypherUpdateRequired = CypherAppConfig.isUpdateRequired(BuildConfig.VERSION_CODE, cached),
                cypherMinVersionName = cached?.minVersionName,
            )
        }
    }

    /**
     * Cypher: re-fetches the bot-published app config and syncs the
     * forced-update flag. This is the forced-update screen's retry — an
     * explicit user tap, so it clears the automatic refresh's dedupe
     * and failure backoff before firing.
     */
    fun refreshAppConfig() {
        serverRefreshState = CypherServerRefresh.State()
        maybeRefreshServers(CypherServerRefresh.Trigger.ENTRY)
    }

    /** Cypher: the owner-config selection keys (MMKV settings). The guid points at the encoded profile; the name is what the picker shows. */
    private val cypherOwnerGuidKey = "CYPHER_OWNER_GUID"
    private val cypherOwnerNameKey = "CYPHER_OWNER_NAME"

    // ---------- Cypher automatic server updates ----------
    // Owner order 2026-12-12 09:11: the server list refreshes by
    // itself — on entry, when the picker opens, before every connect,
    // and periodically while foregrounded (MainActivity's tick). The
    // when/dedupe/backoff policy is CypherServerRefresh (pure, tested);
    // this is the fetch half. One refresh fetches BOTH bot-published
    // files (cypher-config.json + this version's encrypted owner list)
    // in parallel, each with its existing 5s timeout and failure
    // swallowed, so a refresh never blocks longer than one timeout.
    private var serverRefreshState = CypherServerRefresh.State()

    /**
     * A selection change a refresh found while the tunnel was running,
     * to apply on disconnect (see [CypherServerRefresh.SelectionAction]).
     * Null when nothing is pending.
     */
    private var pendingOwnerAction: CypherServerRefresh.SelectionAction? = null

    /** Cypher: asks the policy whether [trigger] may refresh now, and refreshes if so. */
    fun maybeRefreshServers(trigger: CypherServerRefresh.Trigger) {
        viewModelScope.launch { refreshServersNow(trigger) }
    }

    /** Cypher: the picker opened — refresh the server list (deduped/backed-off by policy). */
    fun refreshOwnerConfigs() = maybeRefreshServers(CypherServerRefresh.Trigger.PICKER)

    /**
     * Cypher: the picker's refresh button (owner order 2026-12-12) —
     * an explicit tap refetches the server list now, bypassing the
     * dedupe window, the failure backoff and every staleness gate
     * (policy: [CypherServerRefresh.Trigger.MANUAL]). When an automatic
     * refresh is already in flight the tap waits for it and then
     * refetches anyway, so the button always does what it says; the
     * loading state and the result line report progress and outcome.
     */
    fun refreshServersManually() {
        _uiState.update { it.copy(cypherOwnerLoading = true, cypherOwnerRefreshResult = null) }
        viewModelScope.launch {
            while (serverRefreshState.inFlight) delay(100L)
            refreshServersNow(CypherServerRefresh.Trigger.MANUAL)
        }
    }

    /**
     * Cypher: before-connect refresh. Suspends until the refresh the
     * policy allows has finished (or returns at once when the list is
     * still fresh, a refresh is already running, or failures are
     * backing off), so the connect that follows uses the owner's
     * current list and the current forced-update minimum. Failures are
     * swallowed: connecting with the last known list beats not
     * connecting.
     */
    suspend fun refreshServersBeforeConnect() {
        refreshServersNow(CypherServerRefresh.Trigger.BEFORE_CONNECT)
    }

    private suspend fun refreshServersNow(trigger: CypherServerRefresh.Trigger) {
        val nowMs = SystemClock.elapsedRealtime()
        if (!CypherServerRefresh.shouldRefresh(trigger, serverRefreshState, nowMs)) return
        serverRefreshState = serverRefreshState.copy(inFlight = true, lastAttemptMs = nowMs)
        val manual = trigger == CypherServerRefresh.Trigger.MANUAL
        // What the picker showed before this refresh, details included
        // (addedTime excluded: a re-parse stamps a new one), so the
        // manual result can tell UPDATED from CURRENT truthfully.
        val entriesBefore = CypherSharedConfigs.entries.map {
            it.name to it.profile.copy(addedTime = 0L)
        }
        if (trigger == CypherServerRefresh.Trigger.PICKER || manual) {
            _uiState.update {
                it.copy(
                    cypherOwnerLoading = true,
                    cypherOwnerRefreshResult = if (manual) null else it.cypherOwnerRefreshResult,
                )
            }
        }
        try {
            val (config, outcome) = coroutineScope {
                val configDeferred = async(ioDispatcher) { CypherAppConfig.refresh() }
                val sharedOutcome = CypherSharedConfigs.refresh(app)
                configDeferred.await() to sharedOutcome
            }
            val effectiveConfig = config ?: CypherAppConfig.cached()
            when (outcome) {
                is CypherSharedConfigs.RefreshOutcome.Updated -> {
                    // Only a list that actually came from the server may
                    // remove a selection; UNAVAILABLE is the offline
                    // cached list and never unselects anything.
                    val listIsFresh =
                        outcome.status != CypherSharedConfigs.Status.UNAVAILABLE
                    val storedName = MmkvManager.decodeSettingsString(cypherOwnerNameKey)
                    val action = CypherServerRefresh.selectionAction(
                        selectedName = storedName,
                        freshNames = outcome.names,
                        listIsFresh = listIsFresh,
                        isRunning = uiState.value.isRunning,
                    )
                    when (action) {
                        CypherServerRefresh.SelectionAction.FALLBACK_TO_WARP_NOW -> {
                            pendingOwnerAction = null
                            selectWarp()
                        }
                        CypherServerRefresh.SelectionAction.FALLBACK_TO_WARP_ON_DISCONNECT,
                        CypherServerRefresh.SelectionAction.REAPPLY_ON_DISCONNECT ->
                            pendingOwnerAction = action
                        CypherServerRefresh.SelectionAction.KEEP -> {
                            pendingOwnerAction = null
                            // Still listed and not running: re-apply the
                            // fresh details at once, so an owner-side
                            // rotation of the same name takes effect on
                            // the next connect with no user action.
                            if (listIsFresh && storedName != null &&
                                storedName in outcome.names && !uiState.value.isRunning
                            ) {
                                selectOwnerConfig(storedName)
                            }
                        }
                    }
                    serverRefreshState = if (listIsFresh) {
                        serverRefreshState.copy(
                            lastSuccessMs = SystemClock.elapsedRealtime(),
                            consecutiveFailures = 0,
                        )
                    } else {
                        serverRefreshState.copy(
                            consecutiveFailures = serverRefreshState.consecutiveFailures + 1,
                        )
                    }
                    val selectedName = when {
                        action == CypherServerRefresh.SelectionAction.FALLBACK_TO_WARP_NOW -> null
                        storedName != null &&
                            (storedName in outcome.names || !listIsFresh ||
                                pendingOwnerAction != null) -> storedName
                        else -> null
                    }
                    val manualResult = if (manual) {
                        val entriesAfter = CypherSharedConfigs.entries.map {
                            it.name to it.profile.copy(addedTime = 0L)
                        }
                        when (
                            CypherServerRefresh.manualResult(
                                listIsFresh = listIsFresh,
                                changed = entriesAfter != entriesBefore,
                            )
                        ) {
                            CypherServerRefresh.ManualResult.UPDATED -> CypherRefreshResult.UPDATED
                            CypherServerRefresh.ManualResult.CURRENT -> CypherRefreshResult.CURRENT
                            CypherServerRefresh.ManualResult.FAILED -> CypherRefreshResult.FAILED
                        }
                    } else {
                        null
                    }
                    _uiState.update {
                        it.copy(
                            cypherOwnerNames = outcome.names,
                            cypherOwnerSelectedName = selectedName,
                            selectedGuid = getSelectServer(),
                            cypherOwnerLoading = false,
                            cypherOwnerRefreshResult = manualResult ?: it.cypherOwnerRefreshResult,
                            cypherUpdateRequired =
                                CypherAppConfig.isUpdateRequired(
                                    BuildConfig.VERSION_CODE, effectiveConfig,
                                ) || outcome.status ==
                                    CypherSharedConfigs.Status.UPDATE_REQUIRED,
                            cypherMinVersionName = effectiveConfig?.minVersionName,
                        )
                    }
                    refreshCypherProtocolLabel()
                }
                CypherSharedConfigs.RefreshOutcome.Failed -> {
                    serverRefreshState = serverRefreshState.copy(
                        consecutiveFailures = serverRefreshState.consecutiveFailures + 1,
                    )
                    _uiState.update {
                        it.copy(
                            cypherOwnerLoading = false,
                            cypherOwnerRefreshResult = if (manual) {
                                CypherRefreshResult.FAILED
                            } else {
                                it.cypherOwnerRefreshResult
                            },
                            cypherUpdateRequired = CypherAppConfig.isUpdateRequired(
                                BuildConfig.VERSION_CODE, effectiveConfig,
                            ),
                            cypherMinVersionName = effectiveConfig?.minVersionName,
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Failure swallowed by design: the last known list stands,
            // and the backoff keeps the next automatic trigger from
            // hammering. A manual tap is told it failed.
            serverRefreshState = serverRefreshState.copy(
                consecutiveFailures = serverRefreshState.consecutiveFailures + 1,
            )
            _uiState.update {
                it.copy(
                    cypherOwnerLoading = false,
                    cypherOwnerRefreshResult = if (manual) {
                        CypherRefreshResult.FAILED
                    } else {
                        it.cypherOwnerRefreshResult
                    },
                )
            }
        } finally {
            serverRefreshState = serverRefreshState.copy(inFlight = false)
        }
    }

    /**
     * Cypher: applies a selection change that a server refresh found
     * while the tunnel was running, now that it has disconnected: fall
     * back to Cypher WARP when the selected server was removed, or
     * re-apply its fresh details when the owner rotated it. A manual
     * selection in the meantime clears the pending change instead.
     */
    private fun applyPendingOwnerSelection() {
        val action = pendingOwnerAction ?: return
        pendingOwnerAction = null
        when (action) {
            CypherServerRefresh.SelectionAction.FALLBACK_TO_WARP_ON_DISCONNECT -> selectWarp()
            CypherServerRefresh.SelectionAction.REAPPLY_ON_DISCONNECT -> {
                val storedName = MmkvManager.decodeSettingsString(cypherOwnerNameKey)
                if (storedName != null &&
                    CypherSharedConfigs.entries.any { it.name == storedName }
                ) {
                    selectOwnerConfig(storedName)
                } else {
                    selectWarp()
                }
            }
            else -> Unit
        }
    }

    /**
     * Cypher: selects an owner config by name. The in-memory profile is
     * encoded under one stable owner guid so the core can connect to it;
     * the previous owner profile is replaced, never kept alongside. The
     * name (never the address or key) is all the picker ever showed.
     * Honest limit: the encoded profile holds the config's URI in MMKV
     * while selected, like every other profile the core runs — it is
     * removed by [selectWarp] or by selecting another config, and it is
     * never displayed, copied, shared or exported.
     */
    fun selectOwnerConfig(name: String) {
        val entry = CypherSharedConfigs.entries.firstOrNull { it.name == name } ?: return
        pendingOwnerAction = null
        val storedGuid = MmkvManager.decodeSettingsString(cypherOwnerGuidKey)
        val guid = storedGuid ?: MmkvManager.encodeServerConfig("", entry.profile)
        if (storedGuid != null) MmkvManager.encodeServerConfig(storedGuid, entry.profile)
        MmkvManager.encodeSettings(cypherOwnerGuidKey, guid)
        MmkvManager.encodeSettings(cypherOwnerNameKey, name)
        setSelectServer(guid)
        // The stored exit country stays stored for WARP; it does not apply
        // to this config, and no WARP failure escape belongs on its screen.
        _uiState.update {
            it.copy(
                selectedGuid = guid,
                cypherOwnerSelectedName = name,
                cypherFailedExitCountry = null,
            )
        }
        refreshCypherPostPsiphon()
        refreshCypherTor()
    }

    /**
     * Cypher: back to the built-in Cypher WARP: removes the encoded owner
     * profile, rewrites WARP with the stored exit country and post hop, and
     * reselects it, so the stored country is active again.
     */
    fun selectWarp() {
        pendingOwnerAction = null
        selectWarpInternal()
        _uiState.update {
            it.copy(
                cypherOwnerSelectedName = null,
                selectedGuid = getSelectServer(),
                cypherFailedExitCountry = null,
            )
        }
        refreshCypherPostPsiphon()
        refreshCypherTor()
    }

    private fun selectWarpInternal() {
        MmkvManager.decodeSettingsString(cypherOwnerGuidKey)?.let { MmkvManager.removeServer(it) }
        MmkvManager.removeSettings(cypherOwnerGuidKey)
        MmkvManager.removeSettings(cypherOwnerNameKey)
        rewriteWarpProfile()
        val warpGuid = warpGuid()
        if (warpGuid != null) setSelectServer(warpGuid)
    }

    /** The built-in WARP profile's guid, or null before provisioning. */
    private fun warpGuid(): String? = MmkvManager.decodeAllServerList().firstOrNull { guid ->
        MmkvManager.decodeServerConfig(guid)?.configType == EConfigType.AETHER
    }

    /** The stored exit-country choice; absent or unrecognised reads as خودکار. */
    private fun storedExitCountrySelection(): CypherExitCountry.Selection =
        CypherExitCountry.fromStored(MmkvManager.getCypherExitCountrySelection())

    /** Cypher: reads the stored exit-country choice into the home-screen state. */
    private fun refreshCypherExitCountry() {
        _uiState.update { it.copy(cypherExitCountry = storedExitCountrySelection()) }
    }

    /**
     * The choice a failure or blocked drop is blamed on: the selected
     * country, only while Cypher WARP is the selected config. An owner
     * config's failure never shows the WARP country escape.
     */
    private fun failedExitCountrySnapshot(state: MainUiState): CypherExitCountry.Selection? =
        state.cypherExitCountry.takeIf {
            !it.isAuto && state.cypherOwnerSelectedName == null
        }

    private var cypherH3CountriesJob: Job? = null

    /**
     * Cypher: the h3 menu countries, from the real Psiphon egress regions:
     * the bundled server list plus the regions Psiphon last reported. No
     * country is invented, and none is presented as guaranteed to connect.
     */
    private fun loadCypherH3Countries() {
        if (cypherH3CountriesJob?.isActive == true) return
        cypherH3CountriesJob = viewModelScope.launch(ioDispatcher) {
            val entries = PsiphonServerList.entriesFile(
                File(Utils.userAssetPath(app)),
                AetherIdentityManager.workDir(app),
            ) { problem ->
                LogUtil.w(
                    AppConfig.TAG,
                    "CypherExitCountry: ${AppConfig.PSIPHON_SERVERS_DAT} is not a usable Psiphon list",
                    problem,
                )
            }
            val listed = entries?.let { file ->
                runCatching { PsiphonServerList.regions(file.readText()) }.getOrDefault(emptySet())
            }.orEmpty()
            val countries = CypherExitCountry.h3Countries(listed + PsiphonServerList.remembered())
            _uiState.update { it.copy(cypherH3Countries = countries) }
        }
    }

    /**
     * Cypher: writes [selection] and [mode] onto the built-in WARP profile
     * together, so changing one never erases the other. The SNI candidate
     * list, fingerprint and scan mode are left as the provisioner set them.
     */
    private fun rewriteWarpProfile(
        selection: CypherExitCountry.Selection = storedExitCountrySelection(),
        mode: CypherPostHop.Mode = cypherPostHopMode(),
    ) {
        val guid = warpGuid() ?: return
        MmkvManager.decodeServerConfig(guid)?.let { warp ->
            CypherExitCountry.applyToWarp(warp, selection)
            CypherPostHop.applyToWarp(warp, mode)
            AetherFmt.normalize(warp)
            MmkvManager.encodeServerConfig(guid, warp)
        }
    }

    /**
     * Cypher: chooses the exit country for Cypher WARP. The choice persists,
     * is written onto the WARP profile with the current post hop, and
     * activates WARP, so the user is never stuck on an owner config while
     * the menu names a WARP country. Selectable before connecting and while
     * connected; flipped while connected, the caller restarts the service
     * into the change. While disconnected or kill-switch blocked it only
     * stores and activates: nothing auto-connects. Returns false when
     * nothing changed, so the caller does not restart for a no-op.
     */
    fun selectExitCountry(selection: CypherExitCountry.Selection): Boolean {
        if (!CypherExitCountry.isValidSelection(selection)) return false
        val state = uiState.value
        if (selection == state.cypherExitCountry && state.cypherOwnerSelectedName == null) {
            return false
        }
        pendingOwnerAction = null
        MmkvManager.setCypherExitCountrySelection(selection.stored)
        rewriteWarpProfile(selection, cypherPostHopMode())
        selectWarpInternal()
        CypherLog.append(
            app,
            app.getString(
                R.string.cypher_log_exit_country,
                selection.code ?: app.getString(R.string.cypher_exit_country_auto),
                selection.kind.name.lowercase(),
            ),
        )
        _uiState.update {
            it.copy(
                cypherExitCountry = selection,
                cypherOwnerSelectedName = null,
                selectedGuid = getSelectServer(),
                cypherFailedExitCountry = null,
                cypherConnectFailed = false,
                cypherExitCountryApplying = it.isRunning && it.status == MainStatus.Connected,
            )
        }
        refreshCypherProtocolLabel()
        return true
    }

    /** Cypher: reads the verified session the service stored into the home-screen state. */
    private fun refreshCypherSessionInfo() {
        val info = MmkvManager.getCypherSessionInfo()
        refreshCypherPostPsiphon()
        refreshCypherTor()
        // The SNI belongs to the MASQUE tunnel only; an owner config
        // has none, and a stale one must never be shown for it.
        val selected = getSelectServer()?.let { decodeServerConfig(it) }
        val sni = if (selected?.configType == EConfigType.AETHER) info.sni else null
        // The verified country is the final exit's: WARP's own, or the post
        // hop's when one is on. An owner config with no hop never verified
        // one here, so a stale country is not shown for it.
        val exitCountry = if (
            selected?.configType == EConfigType.AETHER ||
            cypherPostHopMode() != CypherPostHop.Mode.NONE
        ) {
            info.exitCountry
        } else {
            null
        }
        _uiState.update {
            it.copy(
                cypherExitIp = info.exitIp,
                cypherSni = sni,
                cypherVerifiedExitCountry = exitCountry,
                cypherExitCountryApplying = false,
                postPsiphonApplying = false,
                torApplying = false,
            )
        }
    }

    /**
     * Cypher: the app-wide post-hop mode (see [CypherPostHop]). Before
     * it was stored app-wide it lived only as the WARP profile's CHAIN
     * flags; that choice migrates here (and in the provisioner),
     * whichever runs first.
     */
    private fun cypherPostHopMode(): CypherPostHop.Mode {
        CypherPostHop.Mode.fromStored(MmkvManager.getCypherPostHopMode())?.let { return it }
        val warp = MmkvManager.decodeAllServerList().firstNotNullOfOrNull { guid ->
            MmkvManager.decodeServerConfig(guid)?.takeIf { it.configType == EConfigType.AETHER }
        }
        val migrated = CypherPostHop.modeOf(warp)
        MmkvManager.setCypherPostHopMode(migrated.name)
        return migrated
    }

    /** Cypher: reads the app-wide post-Psiphon choice into the home-screen state. */
    private fun refreshCypherPostPsiphon() {
        val psiphon = cypherPostHopMode() == CypherPostHop.Mode.PSIPHON
        _uiState.update { it.copy(postPsiphon = psiphon) }
        refreshCypherProtocolLabel()
    }

    /** Cypher: reads the app-wide Tor choice into the home-screen state. */
    private fun refreshCypherTor() {
        val tor = cypherPostHopMode() == CypherPostHop.Mode.TOR
        _uiState.update { it.copy(tor = tor) }
        refreshCypherProtocolLabel()
    }

    /**
     * Cypher: the truthful protocol line of the selected config —
     * WARP reads MASQUE, an owner config reads its real protocol,
     * plus the post hop when one is on (see [CypherPostHop]).
     */
    private fun refreshCypherProtocolLabel() {
        val selected = getSelectServer()?.let { decodeServerConfig(it) }
        val label = CypherPostHop.protocolLabel(selected, cypherPostHopMode())
        _uiState.update { it.copy(cypherProtocolLabel = label) }
    }

    /**
     * Cypher: stores [mode] as the app-wide post-hop choice and writes
     * it onto the built-in WARP profile as CHAIN, so WARP connects
     * with the same choice an owner config was toggled under (the
     * config builder wraps owner configs from the stored mode).
     */
    private fun storeCypherPostHopMode(mode: CypherPostHop.Mode) {
        MmkvManager.setCypherPostHopMode(mode.name)
        // Written together with the stored exit country, so flipping the
        // hop never erases the chosen country beneath it.
        rewriteWarpProfile(mode = mode)
    }

    /** Cypher kill switch: reads the switch and the blocked state into the home-screen state. */
    private fun refreshCypherKillSwitch() {
        _uiState.update {
            it.copy(
                cypherKillSwitch = MmkvManager.isCypherKillSwitchEnabled(),
                cypherKillSwitchBlocked = MmkvManager.isCypherKillSwitchBlocked(),
            )
        }
    }

    /**
     * Cypher kill switch: turns the switch on or off (off by default). Turning it
     * off while the daemon is blocking traffic stops the service for real, which
     * restores direct internet; the stop is sent only after the flag is cleared,
     * so the daemon lets it through instead of blocking again.
     */
    fun setKillSwitch(enabled: Boolean) {
        MmkvManager.setCypherKillSwitchEnabled(enabled)
        _uiState.update { it.copy(cypherKillSwitch = enabled) }
        CypherLog.append(
            app,
            app.getString(
                R.string.cypher_log_kill_switch,
                app.getString(if (enabled) R.string.cypher_log_on else R.string.cypher_log_off),
            ),
        )
        if (!enabled && uiState.value.cypherKillSwitchBlocked) {
            LauncherManager.stopService(app)
            _uiState.update { it.copy(cypherKillSwitchBlocked = false) }
        }
    }

    /**
     * Cypher: turns post-Psiphon on or off — the one app-wide choice,
     * for the built-in WARP and owner configs alike (see
     * [CypherPostHop]). Selectable before connecting (owner order
     * 2026-12-13): stored while disconnected, the next connection is
     * built with it from the start. Flipped while connected, the
     * caller restarts the service afterwards: the toggle needs a
     * core restart, there is no live switch.
     * Turning it on clears Tor: the two cannot run together (both
     * would be the inner hop). Turning it off clears the choice only
     * when Psiphon was the chosen hop.
     */
    fun setPostPsiphon(enabled: Boolean): Boolean {
        val mode = when {
            enabled -> CypherPostHop.Mode.PSIPHON
            cypherPostHopMode() == CypherPostHop.Mode.PSIPHON -> CypherPostHop.Mode.NONE
            else -> cypherPostHopMode()
        }
        storeCypherPostHopMode(mode)
        // Cypher: the toggle state goes into the diagnostic log with the attempt it applies to.
        CypherLog.append(
            app,
            app.getString(
                R.string.cypher_log_psiphon,
                app.getString(if (enabled) R.string.cypher_log_on else R.string.cypher_log_off),
            ),
        )
        _uiState.update {
            it.copy(
                postPsiphon = enabled,
                // Applying only while a connected service restarts into
                // the change (the caller restarts only then). Chosen
                // before connecting (owner order 2026-12-13) or flipped
                // in the failed/blocked state, it just stores the choice
                // the next connect is built with — nothing to apply yet,
                // and no applying flag to stick while the kill switch
                // holds the interface up.
                postPsiphonApplying = it.isRunning && it.status == MainStatus.Connected,
                tor = if (enabled) false else it.tor,
                cypherConnectFailed = if (enabled) it.cypherConnectFailed else false,
                cypherFailedExitCountry = if (enabled) it.cypherFailedExitCountry else null,
            )
        }
        refreshCypherProtocolLabel()
        return true
    }

    /**
     * Cypher: turns Tor on or off — the same app-wide choice. On WARP
     * the tunnel carries Tor, which leaves through WARP; on an owner
     * config Tor leaves through the owner server; either way the
     * network never sees Tor. Off by default, selectable before
     * connecting like Psiphon; flipped while connected, the caller
     * restarts the service afterwards. Turning it on clears
     * post-Psiphon. On an owner config bridges are NEVER (the owner
     * server's exit is abroad, plain Tor works from there); on WARP
     * they stay AUTO. No bridge lines of the user's own exist to
     * enter, per the closed-entry rules.
     */
    fun setPostTor(enabled: Boolean): Boolean {
        val mode = when {
            enabled -> CypherPostHop.Mode.TOR
            cypherPostHopMode() == CypherPostHop.Mode.TOR -> CypherPostHop.Mode.NONE
            else -> cypherPostHopMode()
        }
        storeCypherPostHopMode(mode)
        CypherLog.append(
            app,
            app.getString(
                R.string.cypher_log_tor,
                app.getString(if (enabled) R.string.cypher_log_on else R.string.cypher_log_off),
            ),
        )
        _uiState.update {
            it.copy(
                tor = enabled,
                torApplying = it.isRunning && it.status == MainStatus.Connected,
                postPsiphon = if (enabled) false else it.postPsiphon,
                cypherConnectFailed = if (enabled) it.cypherConnectFailed else false,
                cypherFailedExitCountry = if (enabled) it.cypherFailedExitCountry else null,
            )
        }
        refreshCypherProtocolLabel()
        return true
    }

    override fun onCleared() {
        setupGroupJob?.cancel()
        preloadJob?.cancel()
        selectedGroupLoadJob?.cancel()
        reloadJob?.cancel()
        filterJob?.cancel()
        cancelAllPing()
        dataSource.close()
        super.onCleared()
    }

    // ---------- Encapsulated Storage Helpers ----------
    // Cypher: through [dataSource], which a test replaces, see MainViewModelServersChangedTest.
    private fun getSelectedSubscriptionId(): String =
        dataSource.getSelectedSubscriptionId()

    private fun setSelectedSubscriptionId(id: String) {
        dataSource.setSelectedSubscriptionId(id)
    }

    private fun getSelectServer(): String? =
        dataSource.getSelectServer()

    private fun setSelectServer(guid: String) {
        dataSource.setSelectServer(guid)
    }

    private fun getConfirmRemove(): Boolean =
        dataSource.getConfirmRemove()

    private fun getDoubleColumnDisplay(): Boolean =
        dataSource.getDoubleColumnDisplay()

    private fun decodeServerConfig(guid: String): ProfileItem? =
        dataSource.decodeServerConfig(guid)

    private fun decodeAffiliationInfo(guid: String): ServerAffiliationInfo? =
        dataSource.decodeAffiliationInfo(guid)

    private fun decodeSubscription(id: String) =
        dataSource.getSubscriptionItem(id)

    /** Cypher: false when the storage refused it, which leaves the profile as it was. */
    private fun removeServer(guid: String): Boolean =
        dataSource.removeServer(guid)

    private fun removeAllServer(): Int =
        dataSource.removeAllServer()

    private fun removeInvalidServer(guid: String): Int =
        dataSource.removeInvalidServerByGuid(guid)

    /**
     * Cypher: moves the profile [fromGuid] names to where the one [toGuid] names stands in the stored list of [groupId];
     * false when the storage refused it, which leaves the list as it was.
     */
    private fun moveServerInGroup(groupId: String, fromGuid: String, toGuid: String): Boolean =
        dataSource.moveServer(groupId, fromGuid, toGuid)

    private fun clearAllTestDelayResults(guids: List<String>) =
        dataSource.clearAllTestDelayResults(guids)

    private fun getSubsList(): List<String> =
        dataSource.getSubsList()

    private fun initAssets() {
        dataSource.initAssets()
    }

    private fun syncSubscriptions() {
        dataSource.syncSubscriptions()
    }

    private fun getSubscriptions(): List<SubscriptionCache> =
        dataSource.getSubscriptions()

    private fun getServerGuidList(groupId: String): List<String> =
        dataSource.getServerGuidList(groupId)

    private fun removeInvalidServersInGroup(groupId: String): Int =
        dataSource.removeInvalidServersInGroup(groupId)

    private fun sortByTestResultsForSub(subId: String) {
        dataSource.sortByTestResultsForSub(subId)
    }

    private fun shareNonCustomConfigsToClipboard(guids: List<String>): Int =
        dataSource.shareNonCustomConfigsToClipboard(guids)

    private fun share2QRCode(guid: String): Bitmap? =
        dataSource.share2QRCode(guid)

    private fun sendMsg2TestService(msg: TestServiceMessage, requestId: String? = null) {
        dataSource.sendMsg2TestService(msg, requestId)
    }

    private fun cancelAllPingService() {
        dataSource.cancelAllPing()
    }

    /** Cypher: the items of the string array [resId], as the app's language has them. */
    private fun getStringArray(resId: Int): List<String> =
        dataSource.getStringArray(resId)

    /** Cypher: asks the service for its state, see [MainDataSource.queryServiceState]. */
    private fun queryServiceState() {
        dataSource.queryServiceState()
    }

    /** Cypher: a test nobody took is told as cancelled, and as a service that is not running, see MainRepository. */
    private fun testCurrentServerRealPingService(requestId: String) {
        dataSource.testCurrentServerRealPing(requestId)
    }

    // ---------- Factory ----------
    class Factory(private val application: Application) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
            if (modelClass.isAssignableFrom(MainViewModel::class.java)) {
                return MainViewModel(application, extras.createSavedStateHandle()) as T
            }
            throw IllegalArgumentException("Unknown ViewModel class")
        }
    }

    /** Cypher: what becomes of a reading of a group, see [readingFate]. */
    internal enum class ReadingFate { SHOW, OVERTAKEN, HOLD_UNTIL_SETTLED, READ_AGAIN }

    companion object {
        private const val SEARCH_QUERY_KEY = "main_search_query"
        private const val TEST_RESULT_FLUSH_INTERVAL_MS = 500L

        /**
         * Cypher: what becomes of a reading of a group numbered [number] when the one shown last is [lastShown], taken
         * when [settledWhenRead] of the group's moves were settled, now that [shownMoves] were shown and [unsettledMoves]
         * of them are not settled yet, and filtered as the search stands now or not, [filteredAsSearched]: one older than
         * the one shown is not shown over it; one that a move shown since it was taken overtook waits until the group's
         * moves are settled, or, when they are by now, is taken anew, as one filtered for a search changed since is;
         * else it is shown.
         */
        internal fun readingFate(
            number: Int,
            lastShown: Int,
            settledWhenRead: Int,
            shownMoves: Int,
            unsettledMoves: Int,
            filteredAsSearched: Boolean,
        ): ReadingFate =
            when {
                number < lastShown -> ReadingFate.OVERTAKEN
                settledWhenRead < shownMoves && unsettledMoves > 0 -> ReadingFate.HOLD_UNTIL_SETTLED
                settledWhenRead < shownMoves || !filteredAsSearched -> ReadingFate.READ_AGAIN
                else -> ReadingFate.SHOW
            }

        /**
         * The status after a running or stopped signal. A test text survives a repeated signal
         * that changes nothing, but a connecting status does not: the daemon repeats the
         * connecting signal right after a running one whenever the tunnel is still on its way.
         */
        internal fun runningStatus(
            current: MainStatus,
            wasRunning: Boolean,
            running: Boolean,
            clearTestingText: Boolean,
        ): MainStatus =
            if (!clearTestingText && wasRunning == running && current !is MainStatus.Connecting) current
            else if (running) MainStatus.Connected else MainStatus.Disconnected
    }
}
