package com.cybernerd404.fairsplit.data.local

import com.cybernerd404.fairsplit.data.utils.getCurrentFormattedDate
import com.cybernerd404.fairsplit.data.utils.getCurrentFormattedTime
import com.cybernerd404.fairsplit.data.utils.getCurrentTimestamp
import com.cybernerd404.fairsplit.domain.engine.ExpenseCalculationEngine
import com.cybernerd404.fairsplit.domain.model.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

object MockDataProvider {

    private val LEGACY_MOCK_IDS = setOf("epic_goa_trip", "epic_mumbai_flat", "epic_turf")

    // Color palette for member avatars
    val avatarColors = listOf(0xFF10B981, 0xFF6366F1, 0xFFF59E0B, 0xFFEC4899, 0xFF8B5CF6, 0xFF06B6D4, 0xFFF97316)

    // Current User Profile (Loaded from session/database or blank guest)
    var currentUserProfile: UserProfile = LocalDatabase.getOrCreateUserProfile()

    var currentUserPreferences = UserPreferences(
        currencySymbol = "₹",
        defaultSplitPreference = "Equally",
        notificationsEnabled = true,
        isDarkMode = true
    )

    // Live in-memory expenses map keyed by Epic ID
    val expensesByEpicId = mutableMapOf<String, MutableList<Expense>>()

    // Live in-memory Epics list
    val allEpics = mutableListOf<Epic>()

    // Reactive StateFlow for Epics
    private val _epicsFlow = MutableStateFlow<List<Epic>>(emptyList())
    val epicsFlow = _epicsFlow.asStateFlow()

    // Reactive StateFlow for Expenses mapped by Epic ID
    private val _expensesByEpicFlow = MutableStateFlow<Map<String, List<Expense>>>(emptyMap())
    val expensesByEpicFlow = _expensesByEpicFlow.asStateFlow()

    private fun snapshotExpensesMap(): Map<String, List<Expense>> =
        expensesByEpicId.mapValues { it.value.toList() }

    // Live transactions list
    val allTransactions = mutableListOf<Transaction>()

    // Live Audit Activities History list
    val allActivities = mutableListOf<ActivityEntry>()

    // ID redirect maps when temporary/local IDs are remapped to server-assigned UUIDs
    val remappedEpicIds = mutableMapOf<String, String>()
    val remappedExpenseIds = mutableMapOf<String, String>()

    fun resolveEpicId(epicId: String): String {
        var current = epicId
        val visited = mutableSetOf<String>()
        while (remappedEpicIds.containsKey(current) && visited.add(current)) {
            current = remappedEpicIds[current]!!
        }
        return current
    }

    fun resolveExpenseId(expenseId: String): String {
        var current = expenseId
        val visited = mutableSetOf<String>()
        while (remappedExpenseIds.containsKey(current) && visited.add(current)) {
            current = remappedExpenseIds[current]!!
        }
        return current
    }

    init {
        initializeData()
    }

    fun emitReactiveFlows() {
        _epicsFlow.value = allEpics.toList()
        _expensesByEpicFlow.value = snapshotExpensesMap()
    }

    fun persistNewEpicToDisk(epicId: String) {
        try {
            val epicsSnapshot = allEpics.toList()
            val epicExpenses = expensesByEpicId[epicId]?.toList() ?: emptyList()
            LocalDatabase.saveEpics(epicsSnapshot)
            LocalDatabase.saveExpensesForEpic(epicId, epicExpenses)
            LocalDatabase.saveUserProfile(currentUserProfile)
            LocalDatabase.markDatabaseInitialized()
        } catch (e: Exception) {
            io.github.aakira.napier.Napier.w("Persist epic error: ${e.message}")
        }
    }

    fun persistToLocalDatabase() {
        try {
            val epicsSnapshot = allEpics.toList()
            val expensesSnapshot = snapshotExpensesMap()
            val transactionsSnapshot = allTransactions.toList()
            val activitiesSnapshot = allActivities.toList()
            _epicsFlow.value = epicsSnapshot
            _expensesByEpicFlow.value = expensesSnapshot
            LocalDatabase.saveEpics(epicsSnapshot)
            LocalDatabase.saveAllExpenses(expensesSnapshot)
            LocalDatabase.saveTransactions(transactionsSnapshot)
            LocalDatabase.saveActivities(activitiesSnapshot)
            LocalDatabase.saveUserProfile(currentUserProfile)
            LocalDatabase.saveUserPreferences(currentUserPreferences)
            LocalDatabase.markDatabaseInitialized()
        } catch (e: Exception) {
            io.github.aakira.napier.Napier.w("Persist state error: ${e.message}")
        }
    }

    fun updateCurrentUser(profile: UserProfile) {
        currentUserProfile = profile
        val name = profile.name.ifBlank { "You" }
        val initials = if (profile.avatarInitials.isNotBlank()) profile.avatarInitials else name.take(2).uppercase().ifEmpty { "ME" }
        val avatarUrl = profile.avatarUrl
        val upiId = profile.upiId.ifBlank { null }

        // Update all occurrences of current user member across epics, expenses, transactions
        allEpics.forEachIndexed { epicIndex, epic ->
            val updatedMembers = epic.members.map { m ->
                if (m.isCurrentUser || m.id == profile.id || m.id == "m1") {
                    m.copy(id = profile.id.ifBlank { m.id }, name = name, avatarInitials = initials, avatarUrl = avatarUrl, upiId = upiId)
                } else m
            }
            allEpics[epicIndex] = epic.copy(members = updatedMembers)
        }

        expensesByEpicId.forEach { (epicId, expenses) ->
            expenses.forEachIndexed { expIndex, exp ->
                val updatedPaidBy = if (exp.paidBy.isCurrentUser || exp.paidBy.id == profile.id || exp.paidBy.id == "m1") {
                    exp.paidBy.copy(id = profile.id.ifBlank { exp.paidBy.id }, name = name, avatarInitials = initials, avatarUrl = avatarUrl, upiId = upiId)
                } else exp.paidBy
                val updatedParticipants = exp.participants.map { p ->
                    if (p.isCurrentUser || p.id == profile.id || p.id == "m1") {
                        p.copy(id = profile.id.ifBlank { p.id }, name = name, avatarInitials = initials, avatarUrl = avatarUrl, upiId = upiId)
                    } else p
                }
                expenses[expIndex] = exp.copy(paidBy = updatedPaidBy, participants = updatedParticipants)
            }
        }

        allTransactions.forEachIndexed { txIndex, tx ->
            val updatedFrom = if (tx.fromMember.isCurrentUser || tx.fromMember.id == profile.id || tx.fromMember.id == "m1") {
                tx.fromMember.copy(id = profile.id.ifBlank { tx.fromMember.id }, name = name, avatarInitials = initials, avatarUrl = avatarUrl, upiId = upiId)
            } else tx.fromMember
            val updatedTo = if (tx.toMember.isCurrentUser || tx.toMember.id == profile.id || tx.toMember.id == "m1") {
                tx.toMember.copy(id = profile.id.ifBlank { tx.toMember.id }, name = name, avatarInitials = initials, avatarUrl = avatarUrl, upiId = upiId)
            } else tx.toMember
            allTransactions[txIndex] = tx.copy(fromMember = updatedFrom, toMember = updatedTo)
        }

        allActivities.forEachIndexed { actIndex, act ->
            val updatedActor = if (act.actor.isCurrentUser || act.actor.id == profile.id || act.actor.id == "m1") {
                act.actor.copy(id = profile.id.ifBlank { act.actor.id }, name = name, avatarInitials = initials, avatarUrl = avatarUrl, upiId = upiId)
            } else act.actor
            allActivities[actIndex] = act.copy(actor = updatedActor)
        }

        persistToLocalDatabase()
    }

    fun initializeData() {
        allEpics.clear()
        expensesByEpicId.clear()
        allTransactions.clear()
        allActivities.clear()

        val savedProfile = LocalDatabase.getUserProfile()
        if (savedProfile != null) {
            currentUserProfile = savedProfile
        } else {
            currentUserProfile = UserProfile(
                id = "",
                name = "",
                email = "",
                phone = "",
                upiId = "",
                avatarInitials = "ME",
                profileCompleted = false
            )
        }

        val savedPrefs = LocalDatabase.getUserPreferences()
        if (savedPrefs != null) {
            currentUserPreferences = savedPrefs
        }

        val savedEpics = LocalDatabase.getEpics()
        val savedExpenses = LocalDatabase.getAllExpenses()
        val savedTransactions = LocalDatabase.getTransactions()
        val savedActivities = LocalDatabase.getActivities()

        // Clean out any legacy mock epics and deduplicate historical epics
        if (!savedEpics.isNullOrEmpty()) {
            val userEpics = savedEpics.filter { it.id !in LEGACY_MOCK_IDS }
            val uniqueEpics = userEpics.distinctBy {
                if (it.inviteCode.isNotBlank()) it.inviteCode.lowercase() else it.id
            }
            allEpics.clear()
            allEpics.addAll(uniqueEpics)
        }
        if (savedExpenses.isNotEmpty()) {
            val userExpenses = savedExpenses.filterKeys { it !in LEGACY_MOCK_IDS }
            expensesByEpicId.clear()
            expensesByEpicId.putAll(userExpenses.mapValues { it.value.toMutableList() })
        }
        if (savedTransactions != null) {
            val userTxs = savedTransactions.filter { it.epicId !in LEGACY_MOCK_IDS }
            allTransactions.clear()
            allTransactions.addAll(userTxs)
        }
        if (savedActivities != null) {
            val userActs = savedActivities.filter { it.epicId !in LEGACY_MOCK_IDS }
            allActivities.clear()
            allActivities.addAll(userActs)
        }

        recalculateGlobalSummary()
        _epicsFlow.value = allEpics.toList()
        _expensesByEpicFlow.value = snapshotExpensesMap()
        LocalDatabase.getOutboxItems()
    }

    fun logActivity(
        epicId: String,
        epicName: String,
        type: ActivityType,
        title: String,
        description: String,
        amount: Double? = null,
        actor: Member,
        receiptUrl: String? = null,
        expenseId: String? = null
    ): ActivityEntry {
        val entry = ActivityEntry(
            id = "act_${(1000..9999).random()}",
            epicId = epicId,
            epicName = epicName,
            type = type,
            title = title,
            description = description,
            amount = amount,
            actor = actor,
            timestamp = getCurrentTimestamp(),
            date = getCurrentFormattedDate(),
            receiptUrl = receiptUrl,
            expenseId = expenseId
        )
        allActivities.add(0, entry)
        persistToLocalDatabase()
        return entry
    }

    /**
     * Recomputes user profile summary across all active epics.
     */
    fun recalculateGlobalSummary() {
        currentUserProfile = ExpenseCalculationEngine.calculateUserSummary(allEpics, currentUserProfile)
    }

    /**
     * Recalculates an Epic by its ID and refreshes global user balance.
     */
    fun recalculateEpicById(epicId: String): Epic? {
        val epicIndex = allEpics.indexOfFirst { it.id == epicId }
        if (epicIndex < 0) return null

        val currentEpic = allEpics[epicIndex]
        val expenses = expensesByEpicId[epicId] ?: mutableListOf()
        val updatedEpic = ExpenseCalculationEngine.recalculateEpic(currentEpic, expenses)

        allEpics[epicIndex] = updatedEpic
        recalculateGlobalSummary()
        persistToLocalDatabase()
        return updatedEpic
    }

    /**
     * Wipes all in-memory epics, expenses, transactions, and activities and clears local storage.
     */
    fun resetAllData() {
        allEpics.clear()
        expensesByEpicId.clear()
        allTransactions.clear()
        allActivities.clear()
        currentUserProfile = UserProfile(
            id = "",
            name = "",
            email = "",
            phone = "",
            upiId = "",
            avatarInitials = "ME",
            profileCompleted = false
        )
        LocalDatabase.clearAllData()
        _epicsFlow.value = emptyList()
        _expensesByEpicFlow.value = emptyMap()
    }
}
