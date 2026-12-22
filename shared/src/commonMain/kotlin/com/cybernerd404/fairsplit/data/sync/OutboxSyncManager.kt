package com.cybernerd404.fairsplit.data.sync

import com.cybernerd404.fairsplit.data.local.LocalDatabase
import com.cybernerd404.fairsplit.data.local.LocalImageStorage
import com.cybernerd404.fairsplit.data.local.MockDataProvider
import com.cybernerd404.fairsplit.data.local.OutboxAction
import com.cybernerd404.fairsplit.data.local.SyncOutboxItem
import com.cybernerd404.fairsplit.data.local.isLocalImagePathOrUri
import com.cybernerd404.fairsplit.data.local.isRemoteHttpUrl
import com.cybernerd404.fairsplit.data.remote.datasource.RemoteSyncDataSource
import com.cybernerd404.fairsplit.data.remote.dto.ActivityDto
import com.cybernerd404.fairsplit.data.remote.dto.EpicDto
import com.cybernerd404.fairsplit.data.remote.dto.ExpenseDto
import com.cybernerd404.fairsplit.data.remote.dto.TransactionDto
import com.cybernerd404.fairsplit.data.remote.dto.toDto
import com.cybernerd404.fairsplit.data.utils.currentTimeMillis
import com.cybernerd404.fairsplit.data.utils.isValidUuid
import com.cybernerd404.fairsplit.domain.model.SyncStatus
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class OutboxSyncManager(
    private val syncDataSource: RemoteSyncDataSource,
    private val localImageBase64Reader: suspend (String) -> String? = { LocalImageStorage.readImageAsBase64(it) },
    private val localImageCleaner: (String?) -> Unit = { LocalImageStorage.deletePendingFileIfOwned(it) }
) {
    private val syncMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var consecutiveFailures = 0
    private var nextBackgroundRetryAtMs = 0L
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    /**
     * Non-blocking trigger to flush the outbox in the background with exponential backoff
     * when the server is unreachable or cold-starting.
     */
    fun triggerSync() {
        val now = currentTimeMillis()
        if (now < nextBackgroundRetryAtMs) {
            Napier.d(tag = "FAIRSPLIT_SYNC", message = "Skipping background triggerSync during backoff window")
            return
        }
        scope.launch {
            flushOutbox()
        }
    }

    /**
     * Processes outbox items in strict FIFO order guarded by a Mutex.
     * Re-reads the queue head on every iteration so ID remappings from CREATE_EPIC / CREATE_EXPENSE
     * are immediately reflected in subsequent dependent outbox items.
     */
    suspend fun flushOutbox() {
        syncMutex.withLock {
            val initialItems = LocalDatabase.getOutboxItems()
            if (initialItems.isEmpty()) {
                consecutiveFailures = 0
                nextBackgroundRetryAtMs = 0L
                return@withLock
            }

            Napier.d(tag = "FAIRSPLIT_SYNC", message = "Flushing outbox: ${initialItems.size} pending operations")

            val comparator = compareBy<SyncOutboxItem> { it.timestamp }
                .thenBy { actionPriority(it.action) }

            while (true) {
                val currentItems = LocalDatabase.getOutboxItems()
                val nextItem = currentItems.minWithOrNull(comparator)
                if (nextItem == null) {
                    consecutiveFailures = 0
                    nextBackgroundRetryAtMs = 0L
                    break
                }

                val success = processItem(nextItem)
                if (success) {
                    LocalDatabase.removeOutboxItem(nextItem.id)
                    consecutiveFailures = 0
                    nextBackgroundRetryAtMs = 0L
                    Napier.d(tag = "FAIRSPLIT_SYNC", message = "Synced outbox item: ${nextItem.action} for ${nextItem.targetId}")
                } else {
                    consecutiveFailures++
                    val backoffMs = (5_000L shl (consecutiveFailures - 1).coerceAtMost(3)).coerceAtMost(30_000L)
                    nextBackgroundRetryAtMs = currentTimeMillis() + backoffMs
                    // Stop processing subsequent items to preserve FIFO dependencies
                    Napier.w(tag = "FAIRSPLIT_SYNC", message = "Outbox paused at ${nextItem.id}; backoff=${backoffMs}ms")
                    break
                }
            }
        }
    }

    private fun actionPriority(action: OutboxAction): Int = when (action) {
        OutboxAction.CREATE_EPIC -> 0
        OutboxAction.UPDATE_EPIC -> 1
        OutboxAction.CREATE_EXPENSE -> 2
        OutboxAction.UPDATE_EXPENSE -> 3
        OutboxAction.CREATE_TRANSACTION -> 4
        OutboxAction.ADD_ACTIVITY -> 5
        OutboxAction.DELETE_EXPENSE -> 6
        OutboxAction.DELETE_EPIC -> 7
    }

    private suspend fun processItem(item: SyncOutboxItem): Boolean {
        return try {
            when (item.action) {
                OutboxAction.CREATE_EPIC -> {
                    val dto = json.decodeFromString<EpicDto>(item.payloadJson)
                    val response = syncDataSource.saveEpic(dto)
                    if (response.id.isNotBlank()) {
                        markEpicSynced(item.targetId, response)
                        true
                    } else {
                        false
                    }
                }

                OutboxAction.UPDATE_EPIC -> {
                    val rawEpicId = item.epicId ?: item.targetId
                    val resolvedEpicId = ensureServerEpicUuid(rawEpicId)
                        ?: return true // Epic no longer exists locally & was never synced
                    val dto = json.decodeFromString<EpicDto>(item.payloadJson).copy(id = resolvedEpicId)
                    val response = syncDataSource.updateEpic(dto)
                    markEpicSynced(resolvedEpicId, response)
                    true
                }

                OutboxAction.DELETE_EPIC -> {
                    val resolvedId = MockDataProvider.resolveEpicId(item.targetId)
                    if (!isValidUuid(resolvedId)) {
                        // Never existed on server; nothing to delete remotely
                        return true
                    }
                    syncDataSource.deleteEpic(resolvedId)
                }

                OutboxAction.CREATE_EXPENSE -> {
                    val rawDto = json.decodeFromString<ExpenseDto>(item.payloadJson)
                    val rawEpicId = item.epicId ?: rawDto.epicId
                    val resolvedEpicId = ensureServerEpicUuid(rawEpicId)
                        ?: run {
                            Napier.w(tag = "FAIRSPLIT_SYNC", message = "Dropping orphaned expense ${item.targetId} for missing non-UUID epic $rawEpicId")
                            return true
                        }
                    val localReceiptPath = rawDto.receiptUrl
                    val syncedReceiptUrl = resolveAndUploadReceiptUrl(localReceiptPath, "receipt_${item.targetId}")
                    var dto = if (rawDto.epicId == resolvedEpicId) rawDto else rawDto.copy(epicId = resolvedEpicId)
                    if (syncedReceiptUrl != rawDto.receiptUrl) {
                        dto = dto.copy(receiptUrl = syncedReceiptUrl)
                        updateLocalExpenseReceiptUrl(resolvedEpicId, item.targetId, syncedReceiptUrl, dto)
                    }
                    val response = syncDataSource.addExpense(dto)
                    if (response.id.isNotBlank()) {
                        markExpenseSynced(resolvedEpicId, item.targetId, response.id, response.receiptUrl ?: syncedReceiptUrl)
                        if (syncedReceiptUrl != localReceiptPath) {
                            localImageCleaner(localReceiptPath)
                        }
                        true
                    } else {
                        false
                    }
                }

                OutboxAction.UPDATE_EXPENSE -> {
                    val rawDto = json.decodeFromString<ExpenseDto>(item.payloadJson)
                    val rawEpicId = item.epicId ?: rawDto.epicId
                    val resolvedEpicId = ensureServerEpicUuid(rawEpicId) ?: return true
                    val resolvedExpenseId = MockDataProvider.resolveExpenseId(item.targetId)
                    val localReceiptPath = rawDto.receiptUrl
                    val syncedReceiptUrl = resolveAndUploadReceiptUrl(localReceiptPath, "receipt_${resolvedExpenseId}")
                    var dto = rawDto.copy(id = resolvedExpenseId, epicId = resolvedEpicId)
                    if (syncedReceiptUrl != rawDto.receiptUrl) {
                        dto = dto.copy(receiptUrl = syncedReceiptUrl)
                        updateLocalExpenseReceiptUrl(resolvedEpicId, resolvedExpenseId, syncedReceiptUrl, dto)
                    }
                    val response = syncDataSource.addExpense(dto)
                    if (response.id.isNotBlank()) {
                        markExpenseSynced(resolvedEpicId, resolvedExpenseId, response.id, response.receiptUrl ?: syncedReceiptUrl)
                        if (syncedReceiptUrl != localReceiptPath) {
                            localImageCleaner(localReceiptPath)
                        }
                        true
                    } else {
                        false
                    }
                }

                OutboxAction.DELETE_EXPENSE -> {
                    val rawEpicId = item.epicId ?: ""
                    val resolvedEpicId = MockDataProvider.resolveEpicId(rawEpicId)
                    val resolvedExpenseId = MockDataProvider.resolveExpenseId(item.targetId)
                    if (!isValidUuid(resolvedEpicId) || !isValidUuid(resolvedExpenseId)) {
                        // Never existed on server; local deletion is sufficient
                        return true
                    }
                    syncDataSource.deleteExpense(resolvedEpicId, resolvedExpenseId)
                }

                OutboxAction.CREATE_TRANSACTION -> {
                    val rawDto = json.decodeFromString<TransactionDto>(item.payloadJson)
                    val rawEpicId = item.epicId ?: rawDto.epicId
                    val resolvedEpicId = ensureServerEpicUuid(rawEpicId) ?: return true
                    val dto = if (rawDto.epicId == resolvedEpicId) rawDto else rawDto.copy(epicId = resolvedEpicId)
                    syncDataSource.addTransaction(dto)
                    true
                }

                OutboxAction.ADD_ACTIVITY -> {
                    val rawDto = json.decodeFromString<ActivityDto>(item.payloadJson)
                    val rawEpicId = item.epicId ?: rawDto.epicId
                    val resolvedEpicId = ensureServerEpicUuid(rawEpicId) ?: return true
                    val resolvedExpId = rawDto.expenseId?.let { MockDataProvider.resolveExpenseId(it) }
                    val dto = rawDto.copy(epicId = resolvedEpicId, expenseId = resolvedExpId)
                    syncDataSource.addActivity(dto)
                    true
                }
            }
        } catch (e: Exception) {
            Napier.w(tag = "FAIRSPLIT_SYNC", message = "Failed to process outbox item ${item.action}: ${e.message}")
            false
        }
    }

    /**
     * Self-heals orphaned non-UUID epic IDs (e.g. legacy "epic_shop_4362") by looking up or
     * creating the epic on the server via its invite code / local snapshot and remapping everywhere.
     */
    private suspend fun ensureServerEpicUuid(rawEpicId: String): String? {
        val currentResolved = MockDataProvider.resolveEpicId(rawEpicId)
        if (isValidUuid(currentResolved)) {
            if (currentResolved != rawEpicId) {
                remapEpicIdEverywhere(rawEpicId, currentResolved)
            }
            return currentResolved
        }

        val localEpic = MockDataProvider.allEpics.firstOrNull { it.id == rawEpicId || it.id == currentResolved }
            ?: return null

        val remoteEpic = if (localEpic.inviteCode.isNotBlank()) {
            syncDataSource.getEpicByInviteCode(localEpic.inviteCode)
                ?: syncDataSource.saveEpic(localEpic.toDto())
        } else {
            syncDataSource.saveEpic(localEpic.toDto())
        }

        if (!isValidUuid(remoteEpic.id)) {
            return null
        }

        remapEpicIdEverywhere(rawEpicId, remoteEpic.id, remoteEpic)
        return remoteEpic.id
    }

    private fun markEpicSynced(oldEpicId: String, remoteEpic: EpicDto) {
        val newEpicId = remoteEpic.id.takeIf { it.isNotBlank() } ?: oldEpicId
        if (newEpicId != oldEpicId) {
            remapEpicIdEverywhere(oldEpicId, newEpicId, remoteEpic)
        } else {
            LocalDatabase.updateEpicSyncStatus(newEpicId, SyncStatus.SYNCED)
            val idx = MockDataProvider.allEpics.indexOfFirst { it.id == newEpicId }
            if (idx >= 0) {
                MockDataProvider.allEpics[idx] = MockDataProvider.allEpics[idx].copy(
                    syncStatus = SyncStatus.SYNCED,
                    inviteCode = if (remoteEpic.inviteCode.isNotBlank()) remoteEpic.inviteCode else MockDataProvider.allEpics[idx].inviteCode
                )
                MockDataProvider.persistToLocalDatabase()
            }
        }
    }

    private fun remapEpicIdEverywhere(oldEpicId: String, newEpicId: String, remoteEpic: EpicDto? = null) {
        if (oldEpicId == newEpicId) return

        MockDataProvider.remappedEpicIds[oldEpicId] = newEpicId

        // 1. Update or merge epic in MockDataProvider.allEpics
        val oldIdx = MockDataProvider.allEpics.indexOfFirst { it.id == oldEpicId }
        val existingNewIdx = MockDataProvider.allEpics.indexOfFirst { it.id == newEpicId }

        if (oldIdx >= 0) {
            val oldEpic = MockDataProvider.allEpics[oldIdx]
            val newInviteCode = remoteEpic?.inviteCode?.takeIf { it.isNotBlank() } ?: oldEpic.inviteCode
            val updatedEpic = oldEpic.copy(
                id = newEpicId,
                syncStatus = SyncStatus.SYNCED,
                inviteCode = newInviteCode
            )
            if (existingNewIdx >= 0) {
                // Keep synced server entry updated & drop duplicate old entry
                MockDataProvider.allEpics[existingNewIdx] = updatedEpic
                MockDataProvider.allEpics.removeAt(oldIdx)
            } else {
                MockDataProvider.allEpics[oldIdx] = updatedEpic
            }
        } else if (existingNewIdx >= 0) {
            MockDataProvider.allEpics[existingNewIdx] = MockDataProvider.allEpics[existingNewIdx].copy(syncStatus = SyncStatus.SYNCED)
        }

        // 2. Move expenses from oldEpicId to newEpicId
        val oldExpenses = MockDataProvider.expensesByEpicId.remove(oldEpicId)
        if (!oldExpenses.isNullOrEmpty()) {
            val targetList = MockDataProvider.expensesByEpicId.getOrPut(newEpicId) { mutableListOf() }
            oldExpenses.forEach { exp ->
                val updatedExp = exp.copy(epicId = newEpicId)
                val idx = targetList.indexOfFirst { it.id == updatedExp.id }
                if (idx >= 0) {
                    if (targetList[idx].syncStatus == SyncStatus.SYNCED) {
                        targetList[idx] = updatedExp
                    }
                } else {
                    targetList.add(updatedExp)
                }
            }
        } else {
            MockDataProvider.expensesByEpicId.getOrPut(newEpicId) { mutableListOf() }
        }
        LocalDatabase.deleteExpensesForEpic(oldEpicId)

        // 3. Update activities & transactions
        MockDataProvider.allActivities.forEachIndexed { idx, act ->
            if (act.epicId == oldEpicId) {
                MockDataProvider.allActivities[idx] = act.copy(epicId = newEpicId)
            }
        }
        MockDataProvider.allTransactions.forEachIndexed { idx, tx ->
            if (tx.epicId == oldEpicId) {
                MockDataProvider.allTransactions[idx] = tx.copy(epicId = newEpicId)
            }
        }

        MockDataProvider.recalculateEpicById(newEpicId)
        MockDataProvider.persistToLocalDatabase()

        // 4. Rewrite queued outbox items referencing oldEpicId
        LocalDatabase.updateOutboxItems { item ->
            val touchesEpic = item.epicId == oldEpicId || item.targetId == oldEpicId
            if (!touchesEpic) return@updateOutboxItems item

            val newTargetId = if (item.targetId == oldEpicId) newEpicId else item.targetId
            val newItemEpicId = if (item.epicId == oldEpicId) newEpicId else item.epicId
            val newPayload = when (item.action) {
                OutboxAction.CREATE_EPIC, OutboxAction.UPDATE_EPIC -> {
                    try {
                        val dto = json.decodeFromString<EpicDto>(item.payloadJson)
                        json.encodeToString(dto.copy(id = newEpicId))
                    } catch (_: Exception) {
                        item.payloadJson
                    }
                }
                OutboxAction.DELETE_EPIC -> newEpicId
                OutboxAction.CREATE_EXPENSE, OutboxAction.UPDATE_EXPENSE -> {
                    try {
                        val dto = json.decodeFromString<ExpenseDto>(item.payloadJson)
                        json.encodeToString(dto.copy(epicId = newEpicId))
                    } catch (_: Exception) {
                        item.payloadJson
                    }
                }
                OutboxAction.CREATE_TRANSACTION -> {
                    try {
                        val dto = json.decodeFromString<TransactionDto>(item.payloadJson)
                        json.encodeToString(dto.copy(epicId = newEpicId))
                    } catch (_: Exception) {
                        item.payloadJson
                    }
                }
                OutboxAction.ADD_ACTIVITY -> {
                    try {
                        val dto = json.decodeFromString<ActivityDto>(item.payloadJson)
                        json.encodeToString(dto.copy(epicId = newEpicId))
                    } catch (_: Exception) {
                        item.payloadJson
                    }
                }
                OutboxAction.DELETE_EXPENSE -> item.payloadJson
            }

            item.copy(
                targetId = newTargetId,
                epicId = newItemEpicId,
                payloadJson = newPayload
            )
        }

        Napier.i(tag = "FAIRSPLIT_SYNC", message = "Remapped local epic ID $oldEpicId -> $newEpicId across store and outbox")
    }

    private suspend fun resolveAndUploadReceiptUrl(rawReceiptUrl: String?, fallbackPrefix: String): String? {
        if (rawReceiptUrl.isNullOrBlank() || isRemoteHttpUrl(rawReceiptUrl)) {
            return rawReceiptUrl
        }
        if (!isLocalImagePathOrUri(rawReceiptUrl)) {
            return rawReceiptUrl
        }

        val base64 = localImageBase64Reader(rawReceiptUrl)
        if (base64.isNullOrBlank()) {
            Napier.w(
                tag = "FAIRSPLIT_SYNC",
                message = "Local receipt file missing ($rawReceiptUrl); stripping broken local path before backend sync"
            )
            return null
        }

        val fileName = rawReceiptUrl.substringAfterLast('/')
            .substringBefore('?')
            .takeIf { it.isNotBlank() && it.contains('.') }
            ?: "${fallbackPrefix}_${currentTimeMillis()}.jpg"

        return syncDataSource.uploadImageOrThrow(
            fileName = fileName,
            base64Data = base64,
            mimeType = "image/jpeg",
            folder = "receipts"
        )
    }

    private fun updateLocalExpenseReceiptUrl(
        epicId: String,
        expenseId: String,
        remoteUrl: String?,
        updatedDto: ExpenseDto
    ) {
        val list = MockDataProvider.expensesByEpicId[epicId]
        val idx = list?.indexOfFirst { it.id == expenseId } ?: -1
        if (list != null && idx >= 0) {
            list[idx] = list[idx].copy(receiptUrl = remoteUrl)
            MockDataProvider.persistToLocalDatabase()
        }
        LocalDatabase.updateOutboxItems { outbox ->
            if (outbox.targetId == expenseId &&
                (outbox.action == OutboxAction.CREATE_EXPENSE || outbox.action == OutboxAction.UPDATE_EXPENSE)
            ) {
                outbox.copy(epicId = epicId, payloadJson = json.encodeToString(updatedDto))
            } else {
                outbox
            }
        }
    }

    private fun markExpenseSynced(
        epicId: String,
        oldExpenseId: String,
        remoteExpenseId: String,
        syncedReceiptUrl: String? = null
    ) {
        val newExpenseId = remoteExpenseId.takeIf { it.isNotBlank() } ?: oldExpenseId
        if (newExpenseId != oldExpenseId) {
            MockDataProvider.remappedExpenseIds[oldExpenseId] = newExpenseId
        }

        val list = MockDataProvider.expensesByEpicId[epicId]
        val idx = list?.indexOfFirst { it.id == oldExpenseId } ?: -1
        if (list != null && idx >= 0) {
            val updated = list[idx].copy(
                id = newExpenseId,
                receiptUrl = syncedReceiptUrl ?: list[idx].receiptUrl,
                syncStatus = SyncStatus.SYNCED
            )
            val dupIdx = list.indexOfFirst { it.id == newExpenseId && it != list[idx] }
            if (dupIdx >= 0) {
                list[dupIdx] = updated
                list.removeAt(idx)
            } else {
                list[idx] = updated
            }
        }

        if (newExpenseId != oldExpenseId) {
            MockDataProvider.allActivities.forEachIndexed { actIdx, act ->
                if (act.expenseId == oldExpenseId) {
                    MockDataProvider.allActivities[actIdx] = act.copy(expenseId = newExpenseId)
                }
            }
            LocalDatabase.updateOutboxItems { item ->
                if (item.targetId == oldExpenseId) {
                    val newPayload = when (item.action) {
                        OutboxAction.CREATE_EXPENSE, OutboxAction.UPDATE_EXPENSE -> {
                            try {
                                val dto = json.decodeFromString<ExpenseDto>(item.payloadJson)
                                json.encodeToString(dto.copy(id = newExpenseId, epicId = epicId))
                            } catch (_: Exception) {
                                item.payloadJson
                            }
                        }
                        OutboxAction.DELETE_EXPENSE -> newExpenseId
                        else -> item.payloadJson
                    }
                    item.copy(targetId = newExpenseId, epicId = epicId, payloadJson = newPayload)
                } else {
                    item
                }
            }
        } else {
            LocalDatabase.updateExpenseSyncStatus(epicId, newExpenseId, SyncStatus.SYNCED)
        }

        MockDataProvider.persistToLocalDatabase()
    }
}
