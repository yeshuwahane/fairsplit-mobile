package com.cybernerd404.fairsplit.data.repository

import com.cybernerd404.fairsplit.data.local.LocalDatabase
import com.cybernerd404.fairsplit.data.local.MockDataProvider
import com.cybernerd404.fairsplit.data.local.OutboxAction
import com.cybernerd404.fairsplit.data.local.SyncOutboxItem
import com.cybernerd404.fairsplit.data.remote.datasource.RemoteSyncDataSource
import com.cybernerd404.fairsplit.data.remote.dto.toDto
import com.cybernerd404.fairsplit.data.sync.OutboxSyncManager
import com.cybernerd404.fairsplit.data.utils.DataResource
import com.cybernerd404.fairsplit.data.utils.currentTimeMillis
import com.cybernerd404.fairsplit.data.utils.generateUuidV4
import com.cybernerd404.fairsplit.data.utils.getCurrentFormattedDate
import com.cybernerd404.fairsplit.data.utils.getCurrentFormattedTime
import com.cybernerd404.fairsplit.data.utils.getCurrentTimestamp
import com.cybernerd404.fairsplit.data.utils.isValidUuid
import com.cybernerd404.fairsplit.data.utils.safeApiCall
import com.cybernerd404.fairsplit.domain.engine.ExpenseCalculationEngine
import com.cybernerd404.fairsplit.domain.model.*
import com.cybernerd404.fairsplit.domain.repository.ExpenseRepository
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ExpenseRepositoryImpl(
    private val syncDataSource: RemoteSyncDataSource? = null,
    private val outboxSyncManager: OutboxSyncManager? = null
) : ExpenseRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    override suspend fun getExpensesForEpic(epicId: String): DataResource<List<Expense>> = safeApiCall {
        try {
            // First flush pending outbox items if network is available
            outboxSyncManager?.flushOutbox()

            val resolvedId = MockDataProvider.resolveEpicId(epicId)
            val remoteList = if (isValidUuid(resolvedId)) syncDataSource?.getExpenses(resolvedId) else null
            if (remoteList != null) {
                val serverList = remoteList.map { it.toDomain() }

                // Non-destructive upsert: Preserve local pending expenses FIRST
                val localList = (MockDataProvider.expensesByEpicId[resolvedId] ?: emptyList()).toList()
                val pendingList = localList.filter { it.syncStatus != SyncStatus.SYNCED }

                val mergedMap = linkedMapOf<String, Expense>()
                pendingList.forEach { mergedMap[it.id] = it }
                serverList.forEach { if (!mergedMap.containsKey(it.id)) mergedMap[it.id] = it }

                MockDataProvider.expensesByEpicId[resolvedId] = mergedMap.values.toMutableList()
                MockDataProvider.recalculateEpicById(resolvedId)
                MockDataProvider.persistToLocalDatabase()
            }
        } catch (e: com.cybernerd404.fairsplit.data.local.UnauthorizedException) {
            throw e
        } catch (_: Exception) {}

        val finalId = MockDataProvider.resolveEpicId(epicId)
        MockDataProvider.expensesByEpicId[finalId] ?: emptyList()
    }

    override suspend fun getRecentExpenses(limit: Int): DataResource<List<Expense>> = safeApiCall {
        MockDataProvider.expensesByEpicId.values.flatten().take(limit)
    }

    override suspend fun getExpenseById(id: String): DataResource<Expense> = safeApiCall {
        MockDataProvider.expensesByEpicId.values.flatten().firstOrNull { it.id == id }
            ?: throw Exception("Expense with id $id not found")
    }

    override suspend fun addExpense(
        epicId: String,
        title: String,
        amount: Double,
        payerId: String,
        participantIds: List<String>,
        category: ExpenseCategory,
        note: String?,
        receiptUrl: String?
    ): DataResource<Expense> = safeApiCall {
        val resolvedEpicId = MockDataProvider.resolveEpicId(epicId)
        val epic = MockDataProvider.allEpics.firstOrNull { it.id == resolvedEpicId }
            ?: throw Exception("Epic with id $epicId not found")

        val payer = epic.members.firstOrNull { it.id == payerId }
            ?: epic.members.firstOrNull { it.isCurrentUser }
            ?: epic.members.first()

        val participants = epic.members.filter { participantIds.contains(it.id) }.ifEmpty { epic.members }
        val calculatedShares = ExpenseCalculationEngine.calculateEqualShares(amount, participants)

        val yourShare = calculatedShares.firstOrNull { it.member.isCurrentUser }?.shareAmount ?: 0.0
        val yourImpact = if (payer.isCurrentUser) (amount - yourShare) else -yourShare
        val currentUserMember = epic.members.firstOrNull { it.isCurrentUser }
            ?: Member(id = MockDataProvider.currentUserProfile.id, name = MockDataProvider.currentUserProfile.name, isCurrentUser = true)

        val newExpenseId = generateUuidV4()
        val newExpense = Expense(
            id = newExpenseId,
            epicId = resolvedEpicId,
            epicName = epic.name,
            title = title,
            amount = amount,
            paidBy = payer,
            participants = participants,
            date = getCurrentFormattedDate(),
            category = category,
            note = note,
            receiptUrl = receiptUrl,
            shares = calculatedShares,
            yourShare = yourShare,
            yourBalanceImpact = yourImpact,
            createdBy = currentUserMember,
            createdAtTime = getCurrentFormattedTime(),
            syncStatus = SyncStatus.PENDING_CREATE
        )

        // 1. Write to local in-memory store & enqueue persistent Outbox BEFORE emitting Flow
        val list = MockDataProvider.expensesByEpicId.getOrPut(resolvedEpicId) { mutableListOf() }
        list.add(0, newExpense)

        val expenseOutboxItem = SyncOutboxItem(
            id = "outbox_exp_${newExpense.id}_${currentTimeMillis()}",
            action = OutboxAction.CREATE_EXPENSE,
            targetId = newExpense.id,
            epicId = resolvedEpicId,
            payloadJson = json.encodeToString(newExpense.toDto()),
            timestamp = currentTimeMillis()
        )
        LocalDatabase.enqueueOutboxItem(expenseOutboxItem)

        // Automatically recalculate Epic totals, persist to disk & emit reactive flows
        MockDataProvider.recalculateEpicById(resolvedEpicId)

        val actEntry = MockDataProvider.logActivity(
            epicId = resolvedEpicId,
            epicName = epic.name,
            type = ActivityType.EXPENSE_ADDED,
            title = "Expense Added",
            description = "${currentUserMember.name} added '$title' (₹${amount.toInt()}) split with ${participants.size} members",
            amount = amount,
            actor = currentUserMember,
            receiptUrl = receiptUrl,
            expenseId = newExpenseId
        )

        val actOutboxItem = SyncOutboxItem(
            id = "outbox_act_${actEntry.id}_${currentTimeMillis()}",
            action = OutboxAction.ADD_ACTIVITY,
            targetId = actEntry.id,
            epicId = resolvedEpicId,
            payloadJson = json.encodeToString(actEntry.toDto()),
            timestamp = currentTimeMillis() + 1
        )
        LocalDatabase.enqueueOutboxItem(actOutboxItem)

        // 2. Persist final snapshot and emit updated flows
        MockDataProvider.persistToLocalDatabase()

        // 3. Trigger asynchronous background sync
        outboxSyncManager?.triggerSync(bypassBackoff = true)

        // 4. Return immediately so the UI is responsive offline!
        newExpense
    }

    override suspend fun editExpense(
        expenseId: String,
        title: String,
        amount: Double,
        payerId: String,
        participantIds: List<String>,
        category: ExpenseCategory,
        note: String?,
        receiptUrl: String?
    ): DataResource<Expense> = safeApiCall {
        // Find which epic this expense belongs to
        var targetEpicId: String? = null
        var targetIndex = -1

        for ((epicId, list) in MockDataProvider.expensesByEpicId) {
            val idx = list.indexOfFirst { it.id == expenseId }
            if (idx >= 0) {
                targetEpicId = epicId
                targetIndex = idx
                break
            }
        }

        if (targetEpicId == null || targetIndex < 0) {
            throw Exception("Expense not found")
        }

        val epic = MockDataProvider.allEpics.firstOrNull { it.id == targetEpicId }
            ?: throw Exception("Epic not found")

        val payer = epic.members.firstOrNull { it.id == payerId }
            ?: epic.members.firstOrNull { it.isCurrentUser }
            ?: epic.members.first()

        val participants = epic.members.filter { participantIds.contains(it.id) }.ifEmpty { epic.members }
        val calculatedShares = ExpenseCalculationEngine.calculateEqualShares(amount, participants)

        val yourShare = calculatedShares.firstOrNull { it.member.isCurrentUser }?.shareAmount ?: 0.0
        val yourImpact = if (payer.isCurrentUser) (amount - yourShare) else -yourShare

        val oldExpense = MockDataProvider.expensesByEpicId[targetEpicId]!![targetIndex]
        val updatedExpense = oldExpense.copy(
            title = title,
            amount = amount,
            paidBy = payer,
            participants = participants,
            category = category,
            note = note,
            receiptUrl = receiptUrl ?: oldExpense.receiptUrl,
            shares = calculatedShares,
            yourShare = yourShare,
            yourBalanceImpact = yourImpact,
            syncStatus = if (oldExpense.syncStatus == SyncStatus.PENDING_CREATE) SyncStatus.PENDING_CREATE else SyncStatus.PENDING_UPDATE
        )

        MockDataProvider.expensesByEpicId[targetEpicId]!![targetIndex] = updatedExpense

        // Recalculate
        MockDataProvider.recalculateEpicById(targetEpicId)

        val currentUserMember = epic.members.firstOrNull { it.isCurrentUser }
            ?: Member(id = MockDataProvider.currentUserProfile.id, name = MockDataProvider.currentUserProfile.name, isCurrentUser = true)

        // Audit Trail Activity
        val actEntry = MockDataProvider.logActivity(
            epicId = targetEpicId,
            epicName = epic.name,
            type = ActivityType.EXPENSE_UPDATED,
            title = "Expense Updated",
            description = "${currentUserMember.name} updated '$title' to ₹${amount.toInt()}",
            amount = amount,
            actor = currentUserMember,
            receiptUrl = receiptUrl ?: oldExpense.receiptUrl,
            expenseId = expenseId
        )

        MockDataProvider.persistToLocalDatabase()

        // Enqueue into persistent outbox
        val expenseOutboxItem = SyncOutboxItem(
            id = "outbox_exp_upd_${updatedExpense.id}_${currentTimeMillis()}",
            action = OutboxAction.UPDATE_EXPENSE,
            targetId = updatedExpense.id,
            epicId = targetEpicId,
            payloadJson = json.encodeToString(updatedExpense.toDto()),
            timestamp = currentTimeMillis()
        )
        LocalDatabase.enqueueOutboxItem(expenseOutboxItem)

        val actOutboxItem = SyncOutboxItem(
            id = "outbox_act_${actEntry.id}_${currentTimeMillis()}",
            action = OutboxAction.ADD_ACTIVITY,
            targetId = actEntry.id,
            epicId = targetEpicId,
            payloadJson = json.encodeToString(actEntry.toDto()),
            timestamp = currentTimeMillis() + 1
        )
        LocalDatabase.enqueueOutboxItem(actOutboxItem)

        outboxSyncManager?.triggerSync(bypassBackoff = true)

        updatedExpense
    }

    override suspend fun deleteExpense(expenseId: String): DataResource<Boolean> = safeApiCall {
        var targetEpicId: String? = null
        var deletedExpense: Expense? = null

        for ((epicId, list) in MockDataProvider.expensesByEpicId) {
            val found = list.firstOrNull { it.id == expenseId }
            if (found != null) {
                deletedExpense = found
                list.remove(found)
                targetEpicId = epicId
                break
            }
        }

        if (targetEpicId != null && deletedExpense != null) {
            val epic = MockDataProvider.allEpics.firstOrNull { it.id == targetEpicId }
            val actor = epic?.members?.firstOrNull { it.isCurrentUser }
                ?: Member(id = MockDataProvider.currentUserProfile.id, name = MockDataProvider.currentUserProfile.name, isCurrentUser = true)
            val isSettle = deletedExpense.isSettlement

            val actEntry = MockDataProvider.logActivity(
                epicId = targetEpicId,
                epicName = epic?.name ?: "Epic",
                type = if (isSettle) ActivityType.SETTLEMENT_DELETED else ActivityType.EXPENSE_DELETED,
                title = if (isSettle) "Settlement Removed" else "Expense Deleted",
                description = "${actor.name} deleted ${if (isSettle) "settlement" else "expense"} '${deletedExpense.title}' (₹${deletedExpense.amount.toInt()})",
                amount = deletedExpense.amount,
                actor = actor
            )

            MockDataProvider.recalculateEpicById(targetEpicId)
            MockDataProvider.persistToLocalDatabase()

            val delOutboxItem = SyncOutboxItem(
                id = "outbox_del_exp_${expenseId}_${currentTimeMillis()}",
                action = OutboxAction.DELETE_EXPENSE,
                targetId = expenseId,
                epicId = targetEpicId,
                payloadJson = expenseId,
                timestamp = currentTimeMillis()
            )
            LocalDatabase.enqueueOutboxItem(delOutboxItem)

            val actOutboxItem = SyncOutboxItem(
                id = "outbox_act_${actEntry.id}_${currentTimeMillis()}",
                action = OutboxAction.ADD_ACTIVITY,
                targetId = actEntry.id,
                epicId = targetEpicId,
                payloadJson = json.encodeToString(actEntry.toDto()),
                timestamp = currentTimeMillis() + 1
            )
            LocalDatabase.enqueueOutboxItem(actOutboxItem)

            outboxSyncManager?.triggerSync(bypassBackoff = true)
        }

        true
    }

    override suspend fun recordSettlement(
        epicId: String,
        payerId: String,
        receiverId: String,
        amount: Double,
        note: String?,
        receiptUrl: String?
    ): DataResource<Transaction> = safeApiCall {
        val resolvedEpicId = MockDataProvider.resolveEpicId(epicId)
        val epic = MockDataProvider.allEpics.firstOrNull { it.id == resolvedEpicId }
            ?: throw Exception("Epic with id $epicId not found")

        val payer = epic.members.firstOrNull { it.id == payerId }
            ?: throw Exception("Payer not found in epic")

        val receiver = epic.members.firstOrNull { it.id == receiverId }
            ?: throw Exception("Receiver not found in epic")

        val currentUserMember = epic.members.firstOrNull { it.isCurrentUser }
            ?: Member(id = MockDataProvider.currentUserProfile.id, name = MockDataProvider.currentUserProfile.name, isCurrentUser = true)

        // 1. Create a settlement expense where payer paid and receiver is the sole recipient
        val settlementExpenseId = "exp_settle_${(1000..9999).random()}"
        val share = MemberShare(member = receiver, shareAmount = amount)
        val yourShare = if (receiver.isCurrentUser) amount else 0.0
        val yourImpact = when {
            payer.isCurrentUser -> amount
            receiver.isCurrentUser -> -amount
            else -> 0.0
        }

        val settlementExpense = Expense(
            id = settlementExpenseId,
            epicId = resolvedEpicId,
            epicName = epic.name,
            title = "Settlement: ${payer.name} → ${receiver.name}",
            amount = amount,
            paidBy = payer,
            participants = listOf(receiver),
            date = getCurrentFormattedDate(),
            category = ExpenseCategory.OTHER,
            note = note ?: "Debt settlement payment",
            receiptUrl = receiptUrl,
            shares = listOf(share),
            yourShare = yourShare,
            yourBalanceImpact = yourImpact,
            createdBy = currentUserMember,
            createdAtTime = getCurrentFormattedTime(),
            syncStatus = SyncStatus.PENDING_CREATE
        )

        val list = MockDataProvider.expensesByEpicId.getOrPut(resolvedEpicId) { mutableListOf() }
        list.add(0, settlementExpense)

        // 2. Log a completed transaction in transaction history
        val txId = "tx_settle_${(1000..9999).random()}"
        val transactionTitle = if (payer.isCurrentUser) "You paid ${receiver.name}"
            else if (receiver.isCurrentUser) "${payer.name} paid You"
            else "${payer.name} paid ${receiver.name}"

        val transaction = Transaction(
            id = txId,
            title = transactionTitle,
            subtitle = note ?: "Settlement for ${epic.name}",
            amount = amount,
            epicName = epic.name,
            date = getCurrentFormattedDate(),
            time = getCurrentFormattedTime(),
            status = TransactionStatus.COMPLETED,
            fromMember = payer,
            toMember = receiver,
            epicId = resolvedEpicId
        )
        MockDataProvider.allTransactions.add(0, transaction)

        // 3. Recalculate balances, settlements, and persist to LocalDatabase
        val updatedEpic = MockDataProvider.recalculateEpicById(resolvedEpicId)

        // 4. Audit Trail Activity
        val actEntry = MockDataProvider.logActivity(
            epicId = resolvedEpicId,
            epicName = epic.name,
            type = ActivityType.SETTLEMENT_RECORDED,
            title = "Debt Settled",
            description = "${currentUserMember.name} recorded settlement: ${payer.name} paid ${receiver.name} (₹${amount.toInt()})",
            amount = amount,
            actor = currentUserMember,
            receiptUrl = receiptUrl,
            expenseId = null
        )

        val settlementOutboxItem = SyncOutboxItem(
            id = "outbox_tx_${transaction.id}_${currentTimeMillis()}",
            action = OutboxAction.CREATE_TRANSACTION,
            targetId = transaction.id,
            epicId = resolvedEpicId,
            payloadJson = json.encodeToString(transaction.toDto()),
            timestamp = currentTimeMillis()
        )
        LocalDatabase.enqueueOutboxItem(settlementOutboxItem)

        val actOutboxItem = SyncOutboxItem(
            id = "outbox_act_${actEntry.id}_${currentTimeMillis()}",
            action = OutboxAction.ADD_ACTIVITY,
            targetId = actEntry.id,
            epicId = resolvedEpicId,
            payloadJson = json.encodeToString(actEntry.toDto()),
            timestamp = currentTimeMillis() + 1
        )
        LocalDatabase.enqueueOutboxItem(actOutboxItem)

        outboxSyncManager?.triggerSync(bypassBackoff = true)

        transaction
    }

    override suspend fun parseExpenseWithAi(
        rawText: String?,
        sourceType: String,
        promptText: String?,
        imageBase64: String?,
        mimeType: String?,
        memberNames: List<String>
    ): DataResource<AiExpenseParseResult> = safeApiCall {
        val dataSource = syncDataSource ?: throw IllegalStateException("Network sync data source unavailable")
        val req = com.cybernerd404.fairsplit.data.remote.dto.AiParseExpenseRequest(
            rawText = rawText,
            sourceType = sourceType,
            promptText = promptText,
            imageBase64 = imageBase64,
            mimeType = mimeType,
            memberNames = memberNames
        )
        val response = dataSource.parseExpenseWithAi(req)
        response.toDomain()
    }
}
