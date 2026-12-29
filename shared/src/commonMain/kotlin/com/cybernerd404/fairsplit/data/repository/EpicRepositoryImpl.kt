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
import com.cybernerd404.fairsplit.data.utils.getCurrentTimestamp
import com.cybernerd404.fairsplit.data.utils.isValidUuid
import com.cybernerd404.fairsplit.data.utils.safeApiCall
import com.cybernerd404.fairsplit.domain.engine.ExpenseCalculationEngine
import com.cybernerd404.fairsplit.domain.model.*
import com.cybernerd404.fairsplit.domain.repository.EpicRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class EpicRepositoryImpl(
    private val syncDataSource: RemoteSyncDataSource? = null,
    private val outboxSyncManager: OutboxSyncManager? = null
) : EpicRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    override fun observeEpics(status: EpicStatus?): Flow<List<Epic>> {
        return MockDataProvider.epicsFlow.map { list ->
            if (status != null) list.filter { it.status == status } else list
        }
    }

    override suspend fun getEpics(status: EpicStatus?): DataResource<List<Epic>> = safeApiCall {
        try {
            // First flush any pending outbox items if network is available
            outboxSyncManager?.flushOutbox()

            val remoteEpics = syncDataSource?.getEpics()
            if (remoteEpics != null) {
                val pendingDeleteIds = LocalDatabase.getOutboxItems()
                    .filter { it.action == OutboxAction.DELETE_EPIC }
                    .flatMap { listOfNotNull(it.targetId, it.epicId, MockDataProvider.resolveEpicId(it.targetId)) }
                    .toSet()

                val rDomainList = remoteEpics
                    .map { it.toDomain() }
                    .filter { it.id !in pendingDeleteIds }

                // Non-destructive upsert:
                // Preserve local pending epics FIRST so newly created groups stay at the top
                val pendingEpics = MockDataProvider.allEpics.toList().filter {
                    it.syncStatus != SyncStatus.SYNCED
                }

                val mergedMap = linkedMapOf<String, Epic>()
                // Pending local items stay pinned at the front
                pendingEpics.forEach { localPending ->
                    val matchingServer = rDomainList.firstOrNull {
                        it.id == localPending.id ||
                            (localPending.inviteCode.isNotBlank() && it.inviteCode.equals(localPending.inviteCode, ignoreCase = true))
                    }
                    if (matchingServer != null) {
                        mergedMap[matchingServer.id] = localPending.copy(id = matchingServer.id)
                    } else {
                        mergedMap[localPending.id] = localPending
                    }
                }
                // Merge synced server items after pending items
                rDomainList.forEach { serverEpic ->
                    if (!mergedMap.containsKey(serverEpic.id)) {
                        mergedMap[serverEpic.id] = serverEpic
                    }
                }

                MockDataProvider.allEpics.clear()
                MockDataProvider.allEpics.addAll(mergedMap.values)

                rDomainList.forEach { rEpic ->
                    if (rEpic.recentExpenses.isNotEmpty()) {
                        val list = MockDataProvider.expensesByEpicId.getOrPut(rEpic.id) { mutableListOf() }
                        rEpic.recentExpenses.forEach { exp ->
                            val existingIdx = list.indexOfFirst { it.id == exp.id }
                            if (existingIdx >= 0) {
                                if (list[existingIdx].syncStatus == SyncStatus.SYNCED) {
                                    list[existingIdx] = exp
                                }
                            } else {
                                list.add(0, exp)
                            }
                        }
                    }
                    MockDataProvider.recalculateEpicById(rEpic.id)
                }

                MockDataProvider.recalculateGlobalSummary()
                MockDataProvider.persistToLocalDatabase()
            }
        } catch (e: com.cybernerd404.fairsplit.data.local.UnauthorizedException) {
            throw e
        } catch (e: Exception) {
            io.github.aakira.napier.Napier.d(tag = "FAIRSPLIT_SYNC", message = "getEpics remote sync skipped/failed: ${e.message}")
        }

        if (status != null) {
            MockDataProvider.allEpics.filter { it.status == status }
        } else {
            MockDataProvider.allEpics
        }
    }

    override suspend fun getEpicById(id: String): DataResource<Epic> = safeApiCall {
        val targetId = MockDataProvider.resolveEpicId(id)
        try {
            val remote = if (isValidUuid(targetId)) syncDataSource?.getEpicById(targetId) else null
            if (remote != null) {
                val rEpic = remote.toDomain()
                val idx = MockDataProvider.allEpics.indexOfFirst {
                    it.id == targetId || (rEpic.inviteCode.isNotBlank() && it.inviteCode.equals(rEpic.inviteCode, ignoreCase = true))
                }
                if (idx >= 0) {
                    if (MockDataProvider.allEpics[idx].syncStatus == SyncStatus.SYNCED) {
                        MockDataProvider.allEpics[idx] = rEpic
                    }
                } else {
                    MockDataProvider.allEpics.add(0, rEpic)
                }
                if (rEpic.recentExpenses.isNotEmpty()) {
                    val list = MockDataProvider.expensesByEpicId.getOrPut(rEpic.id) { mutableListOf() }
                    rEpic.recentExpenses.forEach { exp ->
                        val existingIdx = list.indexOfFirst { it.id == exp.id }
                        if (existingIdx >= 0) {
                            if (list[existingIdx].syncStatus == SyncStatus.SYNCED) {
                                list[existingIdx] = exp
                            }
                        } else {
                            list.add(0, exp)
                        }
                    }
                }
                MockDataProvider.recalculateEpicById(rEpic.id)
                MockDataProvider.persistToLocalDatabase()
                return@safeApiCall MockDataProvider.allEpics.firstOrNull { it.id == rEpic.id } ?: rEpic
            }
        } catch (_: Exception) {}

        val resolvedId = MockDataProvider.resolveEpicId(id)
        MockDataProvider.recalculateEpicById(resolvedId)
            ?: MockDataProvider.allEpics.firstOrNull { it.id == resolvedId }
            ?: throw Exception("Epic with id $id not found")
    }

    override suspend fun createEpic(name: String, memberNames: List<String>): DataResource<Epic> = safeApiCall {
        val colorPalette = MockDataProvider.avatarColors
        val cleanMemberNames = memberNames.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        val currentUserProfile = LocalDatabase.getOrCreateUserProfile()
        val currentUserName = currentUserProfile.name.ifBlank { "You" }
        val currentUserId = currentUserProfile.id

        // Ensure Current User is at index 0
        val finalNames = if (cleanMemberNames.none { it.equals(currentUserName, ignoreCase = true) }) {
            listOf(currentUserName) + cleanMemberNames
        } else {
            cleanMemberNames
        }

        val createdMembers = finalNames.mapIndexed { index, mName ->
            val isUser = mName.equals(currentUserName, ignoreCase = true)
            Member(
                id = if (isUser) currentUserId else "m_${mName.lowercase()}_${index}_${(100..999).random()}",
                name = mName,
                avatarInitials = mName.take(2).uppercase(),
                avatarColorHex = colorPalette[index % colorPalette.size],
                isCurrentUser = isUser
            )
        }

        val tempId = generateUuidV4()
        val cleanCode = "FS-${name.filter { it.isLetter() }.take(4).uppercase().ifEmpty { "EPIC" }}-${(1000..9999).random()}"
        val draftEpic = Epic(
            id = tempId,
            name = name,
            description = "Group for $name",
            totalSpent = 0.0,
            memberCount = createdMembers.size,
            members = createdMembers,
            yourSpent = 0.0,
            yourBalance = 0.0,
            status = EpicStatus.ACTIVE,
            categoryBreakdowns = emptyList(),
            recentExpenses = emptyList(),
            settlements = emptyList(),
            createdAt = "Just now",
            inviteCode = cleanCode,
            syncStatus = SyncStatus.PENDING_CREATE
        )

        // 1. Insert into in-memory store & emit reactive Flow immediately (zero UI delay)
        MockDataProvider.expensesByEpicId[draftEpic.id] = mutableListOf()
        val existingIndex = MockDataProvider.allEpics.indexOfFirst { it.id == draftEpic.id }
        if (existingIndex >= 0) {
            MockDataProvider.allEpics[existingIndex] = draftEpic
        } else {
            MockDataProvider.allEpics.add(0, draftEpic)
        }
        MockDataProvider.recalculateGlobalSummary()
        MockDataProvider.emitReactiveFlows()

        // 2. Persist snapshot + persistent Outbox item off Main thread on Dispatchers.IO
        withContext(Dispatchers.IO) {
            val outboxItem = SyncOutboxItem(
                id = "outbox_epic_${draftEpic.id}_${currentTimeMillis()}",
                action = OutboxAction.CREATE_EPIC,
                targetId = draftEpic.id,
                epicId = draftEpic.id,
                payloadJson = json.encodeToString(draftEpic.toDto()),
                timestamp = currentTimeMillis()
            )
            LocalDatabase.enqueueOutboxItem(outboxItem)
            LocalDatabase.addRecentPeers(draftEpic.members)
            MockDataProvider.persistNewEpicToDisk(draftEpic.id)
        }
        MockDataProvider.emitReactiveFlows()

        // 3. Trigger asynchronous background sync non-blockingly
        outboxSyncManager?.triggerSync(bypassBackoff = true)

        // 4. Return success immediately so the UI pops back to Home without waiting for Render
        draftEpic
    }

    override suspend fun addMemberToEpic(epicId: String, memberName: String): DataResource<Epic> = safeApiCall {
        val epic = MockDataProvider.allEpics.firstOrNull { it.id == epicId }
            ?: throw Exception("Epic not found")

        val cleanName = memberName.trim()
        if (cleanName.isEmpty()) return@safeApiCall epic

        if (epic.members.any { it.name.equals(cleanName, ignoreCase = true) }) {
            return@safeApiCall epic
        }

        val color = MockDataProvider.avatarColors[epic.members.size % MockDataProvider.avatarColors.size]
        val newMember = Member(
            id = "m_${cleanName.lowercase()}_${epic.members.size + 1}",
            name = cleanName,
            avatarInitials = cleanName.take(2).uppercase(),
            avatarColorHex = color,
            isCurrentUser = false
        )

        val updatedMembers = epic.members + newMember
        val updatedEpic = epic.copy(
            members = updatedMembers,
            memberCount = updatedMembers.size
        )

        val index = MockDataProvider.allEpics.indexOfFirst { it.id == epicId }
        if (index >= 0) {
            MockDataProvider.allEpics[index] = updatedEpic
        }

        com.cybernerd404.fairsplit.data.local.LocalDatabase.addRecentPeers(listOf(newMember))
        MockDataProvider.persistToLocalDatabase()
        MockDataProvider.recalculateEpicById(epicId) ?: updatedEpic
    }

    override suspend fun removeMemberFromEpic(epicId: String, memberId: String): DataResource<Epic> = safeApiCall {
        val epic = MockDataProvider.allEpics.firstOrNull { it.id == epicId }
            ?: throw Exception("Epic not found")

        // Cannot remove current user
        val memberToRemove = epic.members.firstOrNull { it.id == memberId }
        if (memberToRemove == null || memberToRemove.isCurrentUser) {
            return@safeApiCall epic
        }

        // Remove member from members list
        val updatedMembers = epic.members.filter { it.id != memberId }

        // Remove member from existing expenses participants/shares
        val expenses = MockDataProvider.expensesByEpicId[epicId] ?: mutableListOf()
        val sanitizedExpenses = expenses.map { expense ->
            if (expense.participants.any { it.id == memberId }) {
                val remainingParticipants = expense.participants.filter { it.id != memberId }.ifEmpty { updatedMembers }
                val newShares = ExpenseCalculationEngine.calculateEqualShares(expense.amount, remainingParticipants)
                expense.copy(participants = remainingParticipants, shares = newShares)
            } else {
                expense
            }
        }.toMutableList()

        MockDataProvider.expensesByEpicId[epicId] = sanitizedExpenses
        val baseEpic = epic.copy(members = updatedMembers, memberCount = updatedMembers.size)
        val index = MockDataProvider.allEpics.indexOfFirst { it.id == epicId }
        if (index >= 0) {
            MockDataProvider.allEpics[index] = baseEpic
        }

        MockDataProvider.recalculateEpicById(epicId) ?: baseEpic
    }

    override suspend fun getEpicByInviteCode(inviteCode: String): DataResource<Epic> = safeApiCall {
        val clean = inviteCode.trim().uppercase()
        try {
            val remote = syncDataSource?.getEpicByInviteCode(clean)
            if (remote != null) {
                val rEpic = remote.toDomain()
                val idx = MockDataProvider.allEpics.indexOfFirst { it.id == rEpic.id || it.inviteCode.equals(clean, ignoreCase = true) }
                if (idx >= 0) {
                    MockDataProvider.allEpics[idx] = rEpic
                } else {
                    MockDataProvider.allEpics.add(0, rEpic)
                }
                if (rEpic.recentExpenses.isNotEmpty()) {
                    val list = MockDataProvider.expensesByEpicId.getOrPut(rEpic.id) { mutableListOf() }
                    rEpic.recentExpenses.forEach { exp ->
                        if (list.none { it.id == exp.id }) list.add(0, exp)
                    }
                }
                MockDataProvider.recalculateEpicById(rEpic.id)
                MockDataProvider.persistToLocalDatabase()
                return@safeApiCall rEpic
            }
        } catch (_: Exception) {}

        val local = MockDataProvider.allEpics.firstOrNull { it.inviteCode.equals(clean, ignoreCase = true) }
        if (local != null) return@safeApiCall local

        throw Exception("No Epic found with invite code '$inviteCode'")
    }

    override suspend fun joinEpicByInviteCode(inviteCode: String): DataResource<Epic> = safeApiCall {
        val clean = inviteCode.trim().uppercase()
        val currentUserProfile = com.cybernerd404.fairsplit.data.local.LocalDatabase.getOrCreateUserProfile()
        val currentUserName = currentUserProfile.name.ifBlank { "You" }
        val currentUserId = currentUserProfile.id

        val newMember = Member(
            id = currentUserId,
            name = currentUserName,
            avatarInitials = if (currentUserProfile.avatarInitials.isNotBlank()) currentUserProfile.avatarInitials else currentUserName.take(2).uppercase(),
            avatarColorHex = 0xFF10B981,
            isCurrentUser = true
        )

        try {
            val joinedRemote = syncDataSource?.joinEpic(clean, newMember.toDto())
            if (joinedRemote != null) {
                val rEpic = joinedRemote.toDomain()
                val idx = MockDataProvider.allEpics.indexOfFirst { it.id == rEpic.id || it.inviteCode.equals(clean, ignoreCase = true) }
                if (idx >= 0) {
                    MockDataProvider.allEpics[idx] = rEpic
                } else {
                    MockDataProvider.allEpics.add(0, rEpic)
                }
                if (rEpic.recentExpenses.isNotEmpty()) {
                    val list = MockDataProvider.expensesByEpicId.getOrPut(rEpic.id) { mutableListOf() }
                    rEpic.recentExpenses.forEach { exp ->
                        if (list.none { it.id == exp.id }) list.add(0, exp)
                    }
                }
                MockDataProvider.recalculateEpicById(rEpic.id)
                MockDataProvider.persistToLocalDatabase()
                com.cybernerd404.fairsplit.data.local.LocalDatabase.addRecentPeers(rEpic.members)
                return@safeApiCall rEpic
            }
        } catch (_: Exception) {}

        // Fallback only if local epic exists
        val localEpic = MockDataProvider.allEpics.firstOrNull { it.inviteCode.equals(clean, ignoreCase = true) }
            ?: throw Exception("Could not join epic with code '$inviteCode'")

        val existingIndex = localEpic.members.indexOfFirst { it.id == currentUserId || it.name.equals(currentUserName, ignoreCase = true) }
        val updatedMembers = if (existingIndex >= 0) {
            localEpic.members.map { if (it.id == currentUserId || it.name.equals(currentUserName, ignoreCase = true)) newMember else it }
        } else {
            localEpic.members + newMember
        }
        val updatedEpic = localEpic.copy(
            members = updatedMembers,
            memberCount = updatedMembers.size
        )
        val idx = MockDataProvider.allEpics.indexOfFirst { it.id == localEpic.id }
        if (idx >= 0) MockDataProvider.allEpics[idx] = updatedEpic else MockDataProvider.allEpics.add(0, updatedEpic)
        MockDataProvider.persistToLocalDatabase()
        updatedEpic
    }

    override suspend fun deleteEpic(epicId: String): DataResource<Boolean> = safeApiCall {
        val resolvedId = MockDataProvider.resolveEpicId(epicId)
        val matchIds = setOf(epicId, resolvedId)

        MockDataProvider.allEpics.removeAll { it.id in matchIds }
        MockDataProvider.expensesByEpicId.remove(epicId)
        MockDataProvider.expensesByEpicId.remove(resolvedId)
        MockDataProvider.allActivities.removeAll { it.epicId in matchIds }
        LocalDatabase.deleteExpensesForEpic(epicId)
        if (resolvedId != epicId) {
            LocalDatabase.deleteExpensesForEpic(resolvedId)
        }
        MockDataProvider.recalculateGlobalSummary()
        MockDataProvider.persistToLocalDatabase()

        val activeIds = outboxSyncManager?.cardSyncStates?.value?.entries
            ?.filter { it.value == com.cybernerd404.fairsplit.presentation.components.SyncVisualState.SYNCING }
            ?.map { it.key }
            ?.toSet()
            .orEmpty()
        val hasUnsyncedCreate = LocalDatabase.getOutboxItems().any {
            it.action == OutboxAction.CREATE_EPIC &&
                (it.targetId in matchIds || it.epicId in matchIds)
        }
        val createIsCurrentlyInFlight = matchIds.any { it in activeIds }

        // Remove stale pending CREATE/UPDATE/EXPENSE/ACTIVITY items for this deleted epic
        LocalDatabase.getOutboxItems()
            .filter { (it.targetId in matchIds || it.epicId in matchIds) && it.action != OutboxAction.DELETE_EPIC }
            .forEach { LocalDatabase.removeOutboxItem(it.id) }

        // Only skip DELETE_EPIC if CREATE_EPIC was still unstarted locally; otherwise enqueue backend delete
        if (!hasUnsyncedCreate || createIsCurrentlyInFlight) {
            val outboxItem = SyncOutboxItem(
                id = "outbox_del_epic_${resolvedId}_${currentTimeMillis()}",
                action = OutboxAction.DELETE_EPIC,
                targetId = resolvedId,
                epicId = resolvedId,
                payloadJson = resolvedId,
                timestamp = currentTimeMillis()
            )
            LocalDatabase.enqueueOutboxItem(outboxItem)
        }
        outboxSyncManager?.triggerSync(bypassBackoff = true)
        true
    }

    override suspend fun updateEpic(epicId: String, name: String, description: String?): DataResource<Epic> = safeApiCall {
        val existing = MockDataProvider.allEpics.firstOrNull { it.id == epicId }
            ?: throw Exception("Epic not found")
        val updated = existing.copy(
            name = name,
            description = description ?: existing.description,
            syncStatus = if (existing.syncStatus == SyncStatus.PENDING_CREATE) SyncStatus.PENDING_CREATE else SyncStatus.PENDING_UPDATE
        )
        val idx = MockDataProvider.allEpics.indexOfFirst { it.id == epicId }
        if (idx >= 0) MockDataProvider.allEpics[idx] = updated
        MockDataProvider.persistToLocalDatabase()

        val outboxItem = SyncOutboxItem(
            id = "outbox_upd_epic_${epicId}_${currentTimeMillis()}",
            action = OutboxAction.UPDATE_EPIC,
            targetId = epicId,
            epicId = epicId,
            payloadJson = json.encodeToString(updated.toDto()),
            timestamp = currentTimeMillis()
        )
        LocalDatabase.enqueueOutboxItem(outboxItem)
        outboxSyncManager?.triggerSync(bypassBackoff = true)
        updated
    }

    override suspend fun getRecentPeers(): List<Member> {
        val allMembers = MockDataProvider.allEpics.flatMap { it.members }
        if (allMembers.isNotEmpty()) {
            com.cybernerd404.fairsplit.data.local.LocalDatabase.addRecentPeers(allMembers)
        }
        return com.cybernerd404.fairsplit.data.local.LocalDatabase.getRecentPeers()
    }
}
