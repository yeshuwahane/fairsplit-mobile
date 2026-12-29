package com.cybernerd404.fairsplit.presentation.home

import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import com.cybernerd404.fairsplit.data.local.LocalDatabase
import com.cybernerd404.fairsplit.data.local.MockDataProvider
import com.cybernerd404.fairsplit.data.sync.OutboxSyncManager
import com.cybernerd404.fairsplit.data.sync.OutboxSyncUiState
import com.cybernerd404.fairsplit.data.utils.DataResource
import com.cybernerd404.fairsplit.presentation.components.SyncVisualState
import com.cybernerd404.fairsplit.domain.engine.ExpenseCalculationEngine
import com.cybernerd404.fairsplit.domain.model.EpicStatus
import com.cybernerd404.fairsplit.domain.model.SyncStatus
import com.cybernerd404.fairsplit.domain.model.UserProfile
import com.cybernerd404.fairsplit.domain.repository.EpicRepository
import com.cybernerd404.fairsplit.domain.usecase.GetHomeOverviewUseCase
import com.cybernerd404.fairsplit.domain.usecase.HomeOverviewData
import com.cybernerd404.fairsplit.domain.usecase.UpdateUserProfileUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class HomeViewModel(
    private val getHomeOverviewUseCase: GetHomeOverviewUseCase,
    private val updateUserProfileUseCase: UpdateUserProfileUseCase? = null,
    private val epicRepository: EpicRepository? = null,
    private val outboxSyncManager: OutboxSyncManager? = null
) : ScreenModel {

    private val _overviewState = MutableStateFlow<DataResource<HomeOverviewData>>(DataResource.loading())
    val overviewState = _overviewState.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing = _isRefreshing.asStateFlow()

    val isBackgroundSyncing: StateFlow<Boolean> =
        outboxSyncManager?.isSyncing ?: MutableStateFlow(false)

    val syncState: StateFlow<OutboxSyncUiState> =
        outboxSyncManager?.syncState ?: MutableStateFlow(OutboxSyncUiState())

    val cardSyncStates: StateFlow<Map<String, SyncVisualState>> =
        outboxSyncManager?.cardSyncStates ?: MutableStateFlow(emptyMap())

    init {
        seedFromLocalCache()
        observeLocalEpics()
        loadData()
    }

    fun retrySyncNow() {
        outboxSyncManager?.syncNow()
    }

    private fun seedFromLocalCache() {
        val cachedEpics = MockDataProvider.allEpics.toList().filter { it.status == EpicStatus.ACTIVE }
        if (cachedEpics.isNotEmpty()) {
            val distinct = cachedEpics.distinctBy {
                if (it.inviteCode.isNotBlank()) it.inviteCode.lowercase() else it.id
            }
            val baseUser = LocalDatabase.getUserProfile() ?: MockDataProvider.currentUserProfile
            _overviewState.value = DataResource.success(
                HomeOverviewData(
                    userProfile = ExpenseCalculationEngine.calculateUserSummary(distinct, baseUser),
                    activeEpics = distinct,
                    recentExpenses = MockDataProvider.expensesByEpicId.values.map { it.toList() }.flatten().take(5)
                )
            )
        }
    }

    private fun observeLocalEpics() {
        val repo = epicRepository ?: return
        screenModelScope.launch {
            combine(
                repo.observeEpics(EpicStatus.ACTIVE),
                MockDataProvider.expensesByEpicFlow
            ) { activeEpics, expensesMap ->
                activeEpics to expensesMap
            }.collect { (activeEpics, expensesMap) ->
                // Emit immediately whenever cached/local Epics exist (or once overview already loaded)
                if (activeEpics.isEmpty() && _overviewState.value.data == null) {
                    return@collect
                }
                val distinctEpics = activeEpics.distinctBy {
                    if (it.inviteCode.isNotBlank()) it.inviteCode.lowercase() else it.id
                }
                val baseUser = _overviewState.value.data?.userProfile
                    ?: LocalDatabase.getUserProfile()
                    ?: MockDataProvider.currentUserProfile
                val calculatedUser = ExpenseCalculationEngine.calculateUserSummary(distinctEpics, baseUser)
                val recentExpenses = expensesMap.values
                    .flatten()
                    .ifEmpty { MockDataProvider.expensesByEpicId.values.map { it.toList() }.flatten() }
                    .ifEmpty { distinctEpics.flatMap { it.recentExpenses } }
                    .take(5)

                _overviewState.value = DataResource.success(
                    HomeOverviewData(
                        userProfile = calculatedUser,
                        activeEpics = distinctEpics,
                        recentExpenses = recentExpenses
                    )
                )
            }
        }
    }

    fun loadData() {
        screenModelScope.launch {
            if (_overviewState.value.data == null) {
                seedFromLocalCache()
            }
            val hasLocalEpics = MockDataProvider.allEpics.any { it.status == EpicStatus.ACTIVE }
            if (_overviewState.value.data == null && !hasLocalEpics) {
                _overviewState.value = DataResource.loading()
            }
            val result = getHomeOverviewUseCase()
            val hasPendingLocal = MockDataProvider.allEpics.toList().any { it.syncStatus != SyncStatus.SYNCED } ||
                MockDataProvider.expensesByEpicId.values.map { it.toList() }.flatten().any { it.syncStatus != SyncStatus.SYNCED }
            if (!hasPendingLocal) {
                if (result.isSuccess() && result.data != null) {
                    _overviewState.value = result
                } else if (_overviewState.value.data == null && MockDataProvider.allEpics.isEmpty()) {
                    _overviewState.value = result
                }
            }
        }
    }

    fun refresh() {
        screenModelScope.launch {
            _isRefreshing.value = true
            outboxSyncManager?.triggerSync(bypassBackoff = true)
            val result = getHomeOverviewUseCase()
            val hasPendingLocal = MockDataProvider.allEpics.toList().any { it.syncStatus != SyncStatus.SYNCED } ||
                MockDataProvider.expensesByEpicId.values.map { it.toList() }.flatten().any { it.syncStatus != SyncStatus.SYNCED }
            if (!hasPendingLocal) {
                if (result.isSuccess() && result.data != null) {
                    _overviewState.value = result
                } else if (_overviewState.value.data == null && MockDataProvider.allEpics.isEmpty()) {
                    _overviewState.value = result
                }
            }
            _isRefreshing.value = false
        }
    }

    fun updateProfile(
        name: String,
        email: String,
        phone: String,
        upiId: String,
        avatarUrl: String?
    ) {
        val currentData = _overviewState.value.data
        val current = currentData?.userProfile ?: LocalDatabase.getUserProfile() ?: UserProfile(
            id = "usr_me",
            name = name,
            email = email,
            phone = phone,
            upiId = upiId
        )
        val updated = current.copy(
            name = name,
            email = email,
            phone = phone,
            upiId = upiId,
            avatarUrl = avatarUrl,
            avatarInitials = if (current.avatarInitials.isNotBlank()) current.avatarInitials else name.take(2).uppercase().ifEmpty { "ME" }
        )

        screenModelScope.launch {
            val updater = updateUserProfileUseCase ?: return@launch
            val result = updater(updated)
            val savedProfile = result.data ?: updated
            val refreshedData = _overviewState.value.data
            if (refreshedData != null) {
                _overviewState.value = DataResource.success(refreshedData.copy(userProfile = savedProfile))
            }
        }
    }
}
