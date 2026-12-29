package com.cybernerd404.fairsplit.presentation.expense.add

import cafe.adriel.voyager.core.model.ScreenModel
import cafe.adriel.voyager.core.model.screenModelScope
import com.cybernerd404.fairsplit.data.local.MockDataProvider
import com.cybernerd404.fairsplit.data.utils.DataResource
import com.cybernerd404.fairsplit.domain.model.*
import com.cybernerd404.fairsplit.domain.usecase.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AddExpenseViewModel(
    private val initialEpicId: String?,
    private val existingExpenseId: String?,
    private val getEpicsUseCase: GetEpicsUseCase,
    private val getEpicDetailUseCase: GetEpicDetailUseCase,
    private val getExpenseDetailUseCase: GetExpenseDetailUseCase,
    private val addExpenseUseCase: AddExpenseUseCase,
    private val editExpenseUseCase: EditExpenseUseCase,
    private val parseExpenseWithAiUseCase: ParseExpenseWithAiUseCase,
    private val localExpenseLlmEngine: com.cybernerd404.fairsplit.domain.ai.LocalExpenseLlmEngine? = null
) : ScreenModel {

    val isEditMode = existingExpenseId != null

    val localModelState = localExpenseLlmEngine?.modelState

    fun downloadOfflineAiModel() {
        screenModelScope.launch {
            localExpenseLlmEngine?.downloadModel()
        }
    }

    fun deleteOfflineAiModel() {
        screenModelScope.launch {
            localExpenseLlmEngine?.deleteModel()
        }
    }

    private val _aiParseState = MutableStateFlow<DataResource<AiExpenseParseResult>>(DataResource.initial())
    val aiParseState = _aiParseState.asStateFlow()

    private val _aiStatusText = MutableStateFlow<String?>(null)
    val aiStatusText = _aiStatusText.asStateFlow()

    private val _epics = MutableStateFlow<List<Epic>>(emptyList())
    val epics = _epics.asStateFlow()

    private val _selectedEpic = MutableStateFlow<Epic?>(null)
    val selectedEpic = _selectedEpic.asStateFlow()

    private val _amountText = MutableStateFlow("")
    val amountText = _amountText.asStateFlow()

    private val _expenseName = MutableStateFlow("")
    val expenseName = _expenseName.asStateFlow()

    private val _selectedPayer = MutableStateFlow<Member?>(null)
    val selectedPayer = _selectedPayer.asStateFlow()

    private val _selectedParticipantIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedParticipantIds = _selectedParticipantIds.asStateFlow()

    private val _selectedCategory = MutableStateFlow(ExpenseCategory.FOOD)
    val selectedCategory = _selectedCategory.asStateFlow()

    private val _receiptUrl = MutableStateFlow<String?>(null)
    val receiptUrl = _receiptUrl.asStateFlow()

    private val _hasReceipt = MutableStateFlow(false)
    val hasReceipt = _hasReceipt.asStateFlow()

    private val _note = MutableStateFlow("")
    val note = _note.asStateFlow()

    private val _saveState = MutableStateFlow<DataResource<Expense>>(DataResource.initial())
    val saveState = _saveState.asStateFlow()

    init {
        loadData()
    }

    private fun loadData() {
        // Seed synchronously from local cache first so scan/voice member lists are ready immediately
        if (!isEditMode) {
            val cachedEpics = MockDataProvider.allEpics.toList()
            if (cachedEpics.isNotEmpty()) {
                _epics.value = cachedEpics
                val initial = if (initialEpicId != null) {
                    val resolved = MockDataProvider.resolveEpicId(initialEpicId)
                    cachedEpics.firstOrNull { it.id == resolved || it.id == initialEpicId } ?: cachedEpics.firstOrNull()
                } else {
                    cachedEpics.firstOrNull()
                }
                if (initial != null && _selectedEpic.value == null) {
                    _selectedEpic.value = initial
                    _selectedPayer.value = initial.members.firstOrNull { it.isCurrentUser } ?: initial.members.firstOrNull()
                    _selectedParticipantIds.value = initial.members.map { it.id }.toSet()
                }
            }
        }

        screenModelScope.launch {
            val epicsResult = getEpicsUseCase()
            val list = epicsResult.data ?: emptyList()
            _epics.value = list

            if (isEditMode && existingExpenseId != null) {
                // Load existing expense to populate form
                val expResult = getExpenseDetailUseCase(existingExpenseId)
                val expense = expResult.data
                if (expense != null) {
                    val epic = list.firstOrNull { it.id == expense.epicId } ?: list.firstOrNull()
                    _selectedEpic.value = epic
                    _amountText.value = if (expense.amount % 1.0 == 0.0) expense.amount.toInt().toString() else expense.amount.toString()
                    _expenseName.value = expense.title
                    _selectedPayer.value = expense.paidBy
                    _selectedParticipantIds.value = expense.participants.map { it.id }.toSet()
                    _selectedCategory.value = expense.category
                    _receiptUrl.value = expense.receiptUrl
                    _hasReceipt.value = expense.receiptUrl != null
                    _note.value = expense.note ?: ""
                    return@launch
                }
            }

            // Normal Add Mode
            var defaultEpic = if (initialEpicId != null) {
                list.firstOrNull { it.id == initialEpicId } ?: list.firstOrNull()
            } else {
                list.firstOrNull()
            }

            val targetId = defaultEpic?.id ?: initialEpicId
            if (targetId != null) {
                val freshEpicRes = getEpicDetailUseCase(targetId)
                if (freshEpicRes.isSuccess() && freshEpicRes.data != null) {
                    defaultEpic = freshEpicRes.data
                }
            }

            _selectedEpic.value = defaultEpic

            if (defaultEpic != null) {
                _selectedPayer.value = defaultEpic.members.firstOrNull { it.isCurrentUser } ?: defaultEpic.members.firstOrNull()
                _selectedParticipantIds.value = defaultEpic.members.map { it.id }.toSet()
            }
        }
    }

    fun onEpicSelected(epic: Epic) {
        _selectedEpic.value = epic
        _selectedPayer.value = epic.members.firstOrNull { it.isCurrentUser } ?: epic.members.firstOrNull()
        _selectedParticipantIds.value = epic.members.map { it.id }.toSet()
        screenModelScope.launch {
            val freshRes = getEpicDetailUseCase(epic.id)
            if (freshRes.isSuccess() && freshRes.data != null) {
                val fresh = freshRes.data!!
                _selectedEpic.value = fresh
                if (_selectedPayer.value == null || fresh.members.none { it.id == _selectedPayer.value?.id }) {
                    _selectedPayer.value = fresh.members.firstOrNull { it.isCurrentUser } ?: fresh.members.firstOrNull()
                }
                _selectedParticipantIds.value = fresh.members.map { it.id }.toSet()
            }
        }
    }

    fun onAmountChanged(amount: String) {
        _amountText.value = amount.filter { it.isDigit() || it == '.' }
    }

    fun onExpenseNameChanged(name: String) {
        _expenseName.value = name
    }

    fun onPayerSelected(member: Member) {
        _selectedPayer.value = member
    }

    fun toggleParticipant(memberId: String) {
        val current = _selectedParticipantIds.value.toMutableSet()
        if (current.contains(memberId)) {
            if (current.size > 1) { // must keep at least 1 participant
                current.remove(memberId)
            }
        } else {
            current.add(memberId)
        }
        _selectedParticipantIds.value = current
    }

    fun selectAllParticipants() {
        val epic = _selectedEpic.value ?: return
        _selectedParticipantIds.value = epic.members.map { it.id }.toSet()
    }

    fun onCategorySelected(category: ExpenseCategory) {
        _selectedCategory.value = category
    }

    fun onReceiptSelected(url: String?) {
        _receiptUrl.value = url
        _hasReceipt.value = url != null
    }

    fun toggleReceipt() {
        if (_receiptUrl.value != null) {
            _receiptUrl.value = null
            _hasReceipt.value = false
        } else {
            _receiptUrl.value = "receipt_photo_${(1000..9999).random()}.jpg"
            _hasReceipt.value = true
        }
    }

    fun onNoteChanged(newNote: String) {
        _note.value = newNote
    }

    fun startReceiptUploadFeedback(message: String = "Uploading receipt...") {
        _aiParseState.value = DataResource.loading()
        _aiStatusText.value = message
    }

    fun updateAiStatusText(message: String?) {
        _aiStatusText.value = message
    }

    fun resetAiState() {
        _aiStatusText.value = null
        _aiParseState.value = DataResource.initial()
    }

    fun parseExpenseWithAi(
        rawText: String? = null,
        sourceType: String = "RECEIPT",
        promptText: String? = null,
        imageBase64: String? = null,
        mimeType: String? = null,
        onSuccess: ((com.cybernerd404.fairsplit.domain.model.AiExpenseParseResult) -> Unit)? = null,
        onError: ((String) -> Unit)? = null
    ) {
        val epic = _selectedEpic.value
        val memberNames = epic?.members?.map { it.name } ?: emptyList()

        screenModelScope.launch {
            _aiParseState.value = DataResource.loading()
            _aiStatusText.value = if (sourceType.equals("VOICE", ignoreCase = true)) {
                "Analyzing voice with AI..."
            } else {
                "Scanning bill with AI..."
            }
            try {
                val result = parseExpenseWithAiUseCase(
                    rawText = rawText,
                    sourceType = sourceType,
                    promptText = promptText,
                    imageBase64 = imageBase64,
                    mimeType = mimeType,
                    memberNames = memberNames,
                    onStatusUpdate = { status ->
                        _aiStatusText.value = status
                    }
                )
                _aiParseState.value = result

                if (result.isSuccess() && result.data != null) {
                    val data = result.data!!
                    if (data.description.isNotBlank()) {
                        _expenseName.value = data.description
                    }
                    if (data.totalAmountPaise > 0L) {
                        val whole = data.totalAmountPaise / 100L
                        val paise = data.totalAmountPaise % 100L
                        _amountText.value = if (paise == 0L) {
                            whole.toString()
                        } else {
                            val frac = paise.toString().padStart(2, '0').trimEnd('0')
                            "$whole.$frac"
                        }
                    } else if (data.totalAmount > 0.0) {
                        _amountText.value = if (data.totalAmount % 1.0 == 0.0) {
                            data.totalAmount.toLong().toString()
                        } else {
                            data.totalAmount.toString()
                        }
                    }
                    if (!data.paidByName.isNullOrBlank() && epic != null) {
                        val matchingPayer = epic.members.firstOrNull {
                            it.name.equals(data.paidByName, ignoreCase = true) ||
                            it.name.contains(data.paidByName, ignoreCase = true) ||
                            data.paidByName.contains(it.name, ignoreCase = true)
                        }
                        if (matchingPayer != null) {
                            _selectedPayer.value = matchingPayer
                        }
                    }
                    if (data.splits.isNotEmpty() && epic != null) {
                        val matchedIds = mutableSetOf<String>()
                        data.splits.forEach { split ->
                            val matchingMember = epic.members.firstOrNull {
                                it.name.equals(split.memberName, ignoreCase = true) ||
                                it.name.contains(split.memberName, ignoreCase = true) ||
                                split.memberName.contains(it.name, ignoreCase = true)
                            }
                            if (matchingMember != null) {
                                matchedIds.add(matchingMember.id)
                            }
                        }
                        if (matchedIds.isNotEmpty()) {
                            _selectedParticipantIds.value = matchedIds
                        }
                    }
                    onSuccess?.invoke(data)
                } else if (result.isError()) {
                    onError?.invoke(result.error?.message ?: "AI Parsing failed")
                }
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) {
                    throw e
                }
                _aiParseState.value = DataResource.error(e)
                onError?.invoke(e.message ?: "AI request timed out")
            } catch (t: Throwable) {
                _aiParseState.value = DataResource.error(t)
                onError?.invoke(t.message ?: "AI Parsing failed")
            } finally {
                _aiStatusText.value = null
                if (_aiParseState.value.isLoading()) {
                    _aiParseState.value = DataResource.initial()
                }
            }
        }
    }

    fun getPerPersonAmount(): Double {
        val amount = _amountText.value.toDoubleOrNull() ?: 0.0
        val count = _selectedParticipantIds.value.size
        return if (count > 0) amount / count else 0.0
    }

    fun submitExpense(onSuccess: (Expense) -> Unit) {
        val epic = _selectedEpic.value ?: return
        val payer = _selectedPayer.value ?: return
        val amount = _amountText.value.toDoubleOrNull() ?: return
        val title = _expenseName.value.trim().ifEmpty { "Expense" }

        screenModelScope.launch {
            _saveState.value = DataResource.loading()
            val result = if (isEditMode && existingExpenseId != null) {
                editExpenseUseCase(
                    expenseId = existingExpenseId,
                    title = title,
                    amount = amount,
                    payerId = payer.id,
                    participantIds = _selectedParticipantIds.value.toList(),
                    category = _selectedCategory.value,
                    note = _note.value.ifBlank { null },
                    receiptUrl = _receiptUrl.value
                )
            } else {
                addExpenseUseCase(
                    epicId = epic.id,
                    title = title,
                    amount = amount,
                    payerId = payer.id,
                    participantIds = _selectedParticipantIds.value.toList(),
                    category = _selectedCategory.value,
                    note = _note.value.ifBlank { null },
                    receiptUrl = _receiptUrl.value
                )
            }

            _saveState.value = result
            if (result.isSuccess() && result.data != null) {
                onSuccess(result.data)
            }
        }
    }
}
