package com.cybernerd404.fairsplit.presentation.epics

import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import com.cybernerd404.fairsplit.data.local.LocalDatabase
import com.cybernerd404.fairsplit.data.local.MockDataProvider
import com.cybernerd404.fairsplit.data.sync.OutboxSyncManager
import com.cybernerd404.fairsplit.data.sync.OutboxSyncUiState
import com.cybernerd404.fairsplit.data.utils.DataResource
import com.cybernerd404.fairsplit.presentation.components.SyncVisualState
import com.cybernerd404.fairsplit.domain.model.Epic
import com.cybernerd404.fairsplit.domain.model.EpicStatus
import com.cybernerd404.fairsplit.domain.repository.EpicRepository
import com.cybernerd404.fairsplit.domain.usecase.GetEpicsUseCase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class EpicsViewModel(
    private val getEpicsUseCase: GetEpicsUseCase,
    private val epicRepository: EpicRepository? = null,
    private val outboxSyncManager: OutboxSyncManager? = null
) : ScreenModel {

    private val _epicsState = MutableStateFlow<DataResource<List<Epic>>>(DataResource.loading())
    val epicsState = _epicsState.asStateFlow()

    private val _selectedStatus = MutableStateFlow(EpicStatus.ACTIVE)
    val selectedStatus = _selectedStatus.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing = _isRefreshing.asStateFlow()

    val syncState: StateFlow<OutboxSyncUiState> =
        outboxSyncManager?.syncState ?: MutableStateFlow(OutboxSyncUiState())

    val cardSyncStates: StateFlow<Map<String, SyncVisualState>> =
        outboxSyncManager?.cardSyncStates ?: MutableStateFlow(emptyMap())

    init {
        observeLocalEpics()
        loadEpics()
    }

    fun retrySyncNow() {
        outboxSyncManager?.syncNow()
    }

    private fun observeLocalEpics() {
        val repo = epicRepository ?: return
        screenModelScope.launch {
            _selectedStatus
                .flatMapLatest { status -> repo.observeEpics(status) }
                .collect { localList ->
                    if (localList.isNotEmpty() || _epicsState.value.data != null) {
                        _epicsState.value = DataResource.success(localList)
                    }
                }
        }
    }

    fun refresh() {
        screenModelScope.launch {
            _isRefreshing.value = true
            outboxSyncManager?.triggerSync(bypassBackoff = true)
            val result = getEpicsUseCase(_selectedStatus.value)
            if (result.isSuccess() || _epicsState.value.data == null) {
                _epicsState.value = result
            }
            _isRefreshing.value = false
        }
    }

    fun setStatus(status: EpicStatus) {
        _selectedStatus.value = status
        loadEpics()
    }

    fun loadEpics() {
        screenModelScope.launch {
            if (_epicsState.value.data == null) {
                val cached = MockDataProvider.allEpics.filter { it.status == _selectedStatus.value }
                if (cached.isNotEmpty() || LocalDatabase.isDatabaseInitialized()) {
                    _epicsState.value = DataResource.success(cached)
                } else {
                    _epicsState.value = DataResource.loading()
                }
            }
            val result = getEpicsUseCase(_selectedStatus.value)
            if (result.isSuccess() || _epicsState.value.data == null) {
                _epicsState.value = result
            }
        }
    }
}
