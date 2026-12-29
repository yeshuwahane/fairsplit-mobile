package com.cybernerd404.fairsplit.presentation.epics.detail

import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import com.cybernerd404.fairsplit.data.local.MockDataProvider
import com.cybernerd404.fairsplit.data.sync.OutboxSyncManager
import com.cybernerd404.fairsplit.data.sync.OutboxSyncUiState
import com.cybernerd404.fairsplit.data.utils.DataResource
import com.cybernerd404.fairsplit.presentation.components.SyncVisualState
import com.cybernerd404.fairsplit.data.utils.isValidUuid
import com.cybernerd404.fairsplit.domain.model.Epic
import com.cybernerd404.fairsplit.domain.model.Expense
import com.cybernerd404.fairsplit.domain.model.Member
import com.cybernerd404.fairsplit.domain.model.SyncStatus
import com.cybernerd404.fairsplit.domain.usecase.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

import com.cybernerd404.fairsplit.data.remote.realtime.RealtimeDataSource
import com.cybernerd404.fairsplit.data.remote.realtime.RealtimeEventType

enum class EpicDetailTab(val title: String) {
    OVERVIEW("Overview"),
    EXPENSES("Expenses"),
    BALANCES("Balances"),
    ACTIVITY("Activity")
}

class EpicDetailViewModel(
    private val epicId: String,
    private val getEpicDetailUseCase: GetEpicDetailUseCase,
    private val getExpensesForEpicUseCase: GetExpensesForEpicUseCase,
    private val addMemberToEpicUseCase: AddMemberToEpicUseCase,
    private val removeMemberFromEpicUseCase: RemoveMemberFromEpicUseCase,
    private val recordSettlementUseCase: RecordSettlementUseCase,
    private val getEpicActivitiesUseCase: GetEpicActivitiesUseCase,
    private val getTransactionsUseCase: GetTransactionsUseCase? = null,
    private val realtimeDataSource: RealtimeDataSource? = null,
    private val deleteEpicUseCase: com.cybernerd404.fairsplit.domain.usecase.DeleteEpicUseCase? = null,
    private val outboxSyncManager: OutboxSyncManager? = null
) : ScreenModel {

    private val _epicState = MutableStateFlow<DataResource<Epic>>(DataResource.loading())
    val epicState = _epicState.asStateFlow()

    private val _expensesState = MutableStateFlow<DataResource<List<Expense>>>(DataResource.loading())
    val expensesState = _expensesState.asStateFlow()

    private val _activitiesState = MutableStateFlow<DataResource<List<com.cybernerd404.fairsplit.domain.model.ActivityEntry>>>(DataResource.loading())
    val activitiesState = _activitiesState.asStateFlow()

    private val _selectedTab = MutableStateFlow(EpicDetailTab.OVERVIEW)
    val selectedTab = _selectedTab.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing = _isRefreshing.asStateFlow()

    val syncState: StateFlow<OutboxSyncUiState> =
        outboxSyncManager?.syncState ?: MutableStateFlow(OutboxSyncUiState())

    val cardSyncStates: StateFlow<Map<String, SyncVisualState>> =
        outboxSyncManager?.cardSyncStates ?: MutableStateFlow(emptyMap())

    init {
        seedFromLocalCache()
        observeLocalState()
        loadData()
        startRealtimeSubscription()
    }

    fun retrySyncNow() {
        outboxSyncManager?.syncNow()
    }

    private fun seedFromLocalCache() {
        val currentId = resolvedEpicId()
        val cachedEpic = MockDataProvider.allEpics.firstOrNull { it.id == currentId || it.id == epicId }
        if (cachedEpic != null) {
            _epicState.value = DataResource.success(cachedEpic)
            val cachedExpenses = MockDataProvider.expensesByEpicId[cachedEpic.id] ?: emptyList()
            _expensesState.value = DataResource.success(cachedExpenses)
            val cachedActivities = MockDataProvider.allActivities.filter { it.epicId == cachedEpic.id || it.epicId == epicId }
            if (cachedActivities.isNotEmpty()) {
                _activitiesState.value = DataResource.success(cachedActivities)
            }
        }
    }

    private fun observeLocalState() {
        screenModelScope.launch {
            combine(
                MockDataProvider.epicsFlow,
                MockDataProvider.expensesByEpicFlow
            ) { epics, expensesMap ->
                epics to expensesMap
            }.collect { (epics, expensesMap) ->
                val currentId = resolvedEpicId()
                val foundEpic = epics.firstOrNull { it.id == currentId || it.id == epicId }
                if (foundEpic != null) {
                    _epicState.value = DataResource.success(foundEpic)
                    val list = expensesMap[foundEpic.id] ?: expensesMap[currentId] ?: emptyList()
                    _expensesState.value = DataResource.success(list)
                    val localActs = MockDataProvider.allActivities.filter { it.epicId == foundEpic.id || it.epicId == epicId }
                    if (localActs.isNotEmpty() || _activitiesState.value.data != null) {
                        _activitiesState.value = DataResource.success(localActs)
                    }
                }
            }
        }
    }

    private var pendingRefreshExpenses = false
    private var pendingRefreshEpic = false
    private var pendingRefreshActivities = false
    private var pendingRefreshTransactions = false
    private var debounceJob: kotlinx.coroutines.Job? = null
    private var activeRefreshJob: kotlinx.coroutines.Job? = null
    private var refreshQueuedWhileActive = false
    private var realtimeJob: kotlinx.coroutines.Job? = null

    private fun resolvedEpicId(): String = MockDataProvider.resolveEpicId(epicId)

    fun startRealtimeSubscription() {
        if (realtimeDataSource == null) return
        if (realtimeJob?.isActive == true) return

        realtimeJob = screenModelScope.launch {
            var targetId = resolvedEpicId()
            val localEpic = MockDataProvider.allEpics.firstOrNull { it.id == targetId }
            if (!isValidUuid(targetId) || localEpic?.syncStatus != SyncStatus.SYNCED) {
                // Wait until outbox finishes creating the epic on the server & remaps/syncs its UUID
                val syncedList = MockDataProvider.epicsFlow.first { epics ->
                    val currentId = resolvedEpicId()
                    val found = epics.firstOrNull { it.id == currentId }
                    found != null && found.syncStatus == SyncStatus.SYNCED && isValidUuid(found.id)
                }
                val currentId = resolvedEpicId()
                targetId = syncedList.firstOrNull { it.id == currentId }?.id ?: currentId
            }

            realtimeDataSource.connectToEpic(targetId)
            realtimeDataSource.events.collect { event ->
                val currentId = resolvedEpicId()
                if (event.epicId == currentId || event.epicId == epicId) {
                    io.github.aakira.napier.Napier.d(tag = "FAIRSPLIT_REALTIME", message = "WebSocket EVENT TYPE: ${event.type} for epic ${event.epicId}")
                    when (event.type) {
                        RealtimeEventType.EXPENSE_CREATED,
                        RealtimeEventType.EXPENSE_UPDATED,
                        RealtimeEventType.EXPENSE_DELETED -> {
                            scheduleCoalescedRefresh(expenses = true, epic = true, activities = true)
                        }
                        RealtimeEventType.MEMBER_JOINED,
                        RealtimeEventType.MEMBER_REMOVED,
                        RealtimeEventType.EPIC_UPDATED -> {
                            scheduleCoalescedRefresh(epic = true, activities = true)
                        }
                        RealtimeEventType.SETTLEMENT_CREATED,
                        RealtimeEventType.BALANCE_UPDATED -> {
                            scheduleCoalescedRefresh(epic = true, transactions = true, activities = true, expenses = true)
                        }
                        RealtimeEventType.ACTIVITY_CREATED -> {
                            scheduleCoalescedRefresh(activities = true)
                        }
                        RealtimeEventType.CONNECTED -> {
                            // Upon WebSocket connect or reconnect, do a full authoritative refresh
                            scheduleCoalescedRefresh(epic = true, expenses = true, activities = true, transactions = true)
                        }
                        else -> {
                            scheduleCoalescedRefresh(epic = true, expenses = true, activities = true)
                        }
                    }
                }
            }
        }
    }

    private fun scheduleCoalescedRefresh(
        epic: Boolean = false,
        expenses: Boolean = false,
        activities: Boolean = false,
        transactions: Boolean = false
    ) {
        if (epic) pendingRefreshEpic = true
        if (expenses) pendingRefreshExpenses = true
        if (activities) pendingRefreshActivities = true
        if (transactions) pendingRefreshTransactions = true

        // Cancel only the debounce timer so in-flight HTTP GETs and outbox writes are never aborted mid-request
        debounceJob?.cancel()
        debounceJob = screenModelScope.launch {
            kotlinx.coroutines.delay(100) // coalesce bursts of events occurring within 100ms window
            if (activeRefreshJob?.isActive == true) {
                refreshQueuedWhileActive = true
                return@launch
            }
            launchCoalescedRefreshLoop()
        }
    }

    private fun launchCoalescedRefreshLoop() {
        activeRefreshJob = screenModelScope.launch {
            do {
                refreshQueuedWhileActive = false
                val doEpic = pendingRefreshEpic
                val doExpenses = pendingRefreshExpenses
                val doActivities = pendingRefreshActivities
                val doTransactions = pendingRefreshTransactions

                pendingRefreshEpic = false
                pendingRefreshExpenses = false
                pendingRefreshActivities = false
                pendingRefreshTransactions = false

                if (!doEpic && !doExpenses && !doActivities && !doTransactions) break

                val targetId = resolvedEpicId()
                io.github.aakira.napier.Napier.d(
                    tag = "FAIRSPLIT_REALTIME",
                    message = "REST REFRESH START: epicId=$targetId, doEpic=$doEpic, doExpenses=$doExpenses, doActivities=$doActivities, doTransactions=$doTransactions"
                )

                if (doEpic) {
                    val epicResult = getEpicDetailUseCase(targetId)
                    if (epicResult.isSuccess() && epicResult.data != null) {
                        _epicState.value = epicResult
                        io.github.aakira.napier.Napier.d(
                            tag = "FAIRSPLIT_REALTIME",
                            message = "STATE UPDATED: epic=${epicResult.data?.name}, members=${epicResult.data?.memberCount}"
                        )
                    }
                }
                if (doExpenses) {
                    val expensesResult = getExpensesForEpicUseCase(targetId)
                    if (expensesResult.isSuccess() && expensesResult.data != null) {
                        _expensesState.value = expensesResult
                        io.github.aakira.napier.Napier.d(
                            tag = "FAIRSPLIT_REALTIME",
                            message = "STATE UPDATED: expenses count=${expensesResult.data?.size}"
                        )
                    }
                }
                if (doActivities) {
                    val activitiesResult = getEpicActivitiesUseCase(targetId)
                    if (activitiesResult.isSuccess() && activitiesResult.data != null) {
                        _activitiesState.value = activitiesResult
                        io.github.aakira.napier.Napier.d(
                            tag = "FAIRSPLIT_REALTIME",
                            message = "STATE UPDATED: activities count=${activitiesResult.data?.size}"
                        )
                    }
                }
                if (doTransactions) {
                    getTransactionsUseCase?.invoke()
                }

                io.github.aakira.napier.Napier.d(
                    tag = "FAIRSPLIT_REALTIME",
                    message = "REST REFRESH COMPLETE: epicId=$epicId"
                )
            } while (refreshQueuedWhileActive || pendingRefreshEpic || pendingRefreshExpenses || pendingRefreshActivities || pendingRefreshTransactions)
        }
    }

    override fun onDispose() {
        debounceJob?.cancel()
        debounceJob = null
        activeRefreshJob?.cancel()
        activeRefreshJob = null
        realtimeJob?.cancel()
        realtimeJob = null
        realtimeDataSource?.disconnect()
    }

    fun refresh(id: String = resolvedEpicId()) {
        val targetId = MockDataProvider.resolveEpicId(id)
        screenModelScope.launch {
            _isRefreshing.value = true
            outboxSyncManager?.triggerSync()
            val epicResult = getEpicDetailUseCase(targetId)
            if (epicResult.isSuccess() && epicResult.data != null) {
                _epicState.value = epicResult
            }

            val expensesResult = getExpensesForEpicUseCase(targetId)
            if (expensesResult.isSuccess() && expensesResult.data != null) {
                _expensesState.value = expensesResult
            }

            val activitiesResult = getEpicActivitiesUseCase(targetId)
            if (activitiesResult.isSuccess() && activitiesResult.data != null) {
                _activitiesState.value = activitiesResult
            }
            getTransactionsUseCase?.invoke()
            _isRefreshing.value = false
        }
    }

    fun setSelectedTab(tab: EpicDetailTab) {
        _selectedTab.value = tab
    }

    fun loadData(id: String = resolvedEpicId()) {
        val targetId = MockDataProvider.resolveEpicId(id)
        screenModelScope.launch {
            if (_epicState.value.data == null) _epicState.value = DataResource.loading()
            if (_expensesState.value.data == null) _expensesState.value = DataResource.loading()
            if (_activitiesState.value.data == null) _activitiesState.value = DataResource.loading()

            val epicResult = getEpicDetailUseCase(targetId)
            if (epicResult.isSuccess() || _epicState.value.data == null) {
                _epicState.value = epicResult
            }

            val expensesResult = getExpensesForEpicUseCase(targetId)
            if (expensesResult.isSuccess() || _expensesState.value.data == null) {
                _expensesState.value = expensesResult
            }

            val activitiesResult = getEpicActivitiesUseCase(targetId)
            if (activitiesResult.isSuccess() || _activitiesState.value.data == null) {
                _activitiesState.value = activitiesResult
            }
            getTransactionsUseCase?.invoke()
        }
    }

    fun refreshSilently(id: String = resolvedEpicId()) {
        val targetId = MockDataProvider.resolveEpicId(id)
        screenModelScope.launch {
            val epicResult = getEpicDetailUseCase(targetId)
            if (epicResult.isSuccess() && epicResult.data != null) {
                _epicState.value = epicResult
            }

            val expensesResult = getExpensesForEpicUseCase(targetId)
            if (expensesResult.isSuccess() && expensesResult.data != null) {
                _expensesState.value = expensesResult
            }

            val activitiesResult = getEpicActivitiesUseCase(targetId)
            if (activitiesResult.isSuccess() && activitiesResult.data != null) {
                _activitiesState.value = activitiesResult
            }
            getTransactionsUseCase?.invoke()
        }
    }

    fun addMember(memberName: String) {
        val targetId = resolvedEpicId()
        screenModelScope.launch {
            val result = addMemberToEpicUseCase(targetId, memberName)
            if (result.isSuccess() && result.data != null) {
                _epicState.value = result
                loadData()
            }
        }
    }

    fun removeMember(memberId: String) {
        val targetId = resolvedEpicId()
        screenModelScope.launch {
            val result = removeMemberFromEpicUseCase(targetId, memberId)
            if (result.isSuccess() && result.data != null) {
                _epicState.value = result
                val expResult = getExpensesForEpicUseCase(targetId)
                _expensesState.value = expResult
                loadData()
            }
        }
    }

    fun settleDebt(payer: Member, receiver: Member, amount: Double, note: String?, receiptUrl: String? = null) {
        val targetId = resolvedEpicId()
        screenModelScope.launch {
            val result = recordSettlementUseCase(
                epicId = targetId,
                payerId = payer.id,
                receiverId = receiver.id,
                amount = amount,
                note = note,
                receiptUrl = receiptUrl
            )
            if (result.isSuccess()) {
                getTransactionsUseCase?.invoke()
                refreshSilently()
            }
        }
    }

    fun deleteEpic(onSuccess: () -> Unit) {
        val targetId = resolvedEpicId()
        screenModelScope.launch {
            val result = deleteEpicUseCase?.invoke(targetId)
            if (result?.isSuccess() == true && result.data == true) {
                onSuccess()
            }
        }
    }
}
