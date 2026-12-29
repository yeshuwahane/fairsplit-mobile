package com.cybernerd404.fairsplit.domain.usecase

import com.cybernerd404.fairsplit.data.utils.DataResource
import com.cybernerd404.fairsplit.domain.model.Expense
import com.cybernerd404.fairsplit.domain.model.ExpenseCategory
import com.cybernerd404.fairsplit.domain.repository.ExpenseRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class GetExpensesForEpicUseCase(private val expenseRepository: ExpenseRepository) {
    suspend operator fun invoke(epicId: String): DataResource<List<Expense>> {
        return expenseRepository.getExpensesForEpic(epicId)
    }
}

class GetExpenseDetailUseCase(private val expenseRepository: ExpenseRepository) {
    suspend operator fun invoke(expenseId: String): DataResource<Expense> {
        return expenseRepository.getExpenseById(expenseId)
    }
}

class AddExpenseUseCase(private val expenseRepository: ExpenseRepository) {
    suspend operator fun invoke(
        epicId: String,
        title: String,
        amount: Double,
        payerId: String,
        participantIds: List<String>,
        category: ExpenseCategory,
        note: String?,
        receiptUrl: String?
    ): DataResource<Expense> {
        return expenseRepository.addExpense(
            epicId = epicId,
            title = title,
            amount = amount,
            payerId = payerId,
            participantIds = participantIds,
            category = category,
            note = note,
            receiptUrl = receiptUrl
        )
    }
}

class EditExpenseUseCase(private val expenseRepository: ExpenseRepository) {
    suspend operator fun invoke(
        expenseId: String,
        title: String,
        amount: Double,
        payerId: String,
        participantIds: List<String>,
        category: ExpenseCategory,
        note: String?,
        receiptUrl: String?
    ): DataResource<Expense> {
        return expenseRepository.editExpense(
            expenseId = expenseId,
            title = title,
            amount = amount,
            payerId = payerId,
            participantIds = participantIds,
            category = category,
            note = note,
            receiptUrl = receiptUrl
        )
    }
}

class DeleteExpenseUseCase(private val expenseRepository: ExpenseRepository) {
    suspend operator fun invoke(expenseId: String): DataResource<Boolean> {
        return expenseRepository.deleteExpense(expenseId)
    }
}

class ParseExpenseWithAiUseCase(
    private val expenseRepository: ExpenseRepository,
    private val localExpenseLlmEngine: com.cybernerd404.fairsplit.domain.ai.LocalExpenseLlmEngine? = null
) {
    suspend operator fun invoke(
        rawText: String? = null,
        sourceType: String = "RECEIPT",
        promptText: String? = null,
        imageBase64: String? = null,
        mimeType: String? = null,
        memberNames: List<String> = emptyList(),
        onStatusUpdate: ((String) -> Unit)? = null
    ): DataResource<com.cybernerd404.fairsplit.domain.model.AiExpenseParseResult> {
        onStatusUpdate?.invoke(if (sourceType.equals("VOICE", ignoreCase = true)) "Analyzing voice with AI..." else "Scanning bill with AI...")

        // 1. Try Cloud AI first; catch request-timeout CancellationException when caller scope is still active
        val cloudResult = try {
            expenseRepository.parseExpenseWithAi(
                rawText = rawText,
                sourceType = sourceType,
                promptText = promptText,
                imageBase64 = imageBase64,
                mimeType = mimeType,
                memberNames = memberNames
            )
        } catch (e: CancellationException) {
            currentCoroutineContext().ensureActive()
            DataResource.error(e)
        }
        // Propagate genuine parent coroutine cancellation (e.g. user left screen), not HTTP timeout CancellationException
        currentCoroutineContext().ensureActive()

        if (cloudResult.isSuccess() && cloudResult.data != null) {
            val verified = enforcePaiseSumConservation(cloudResult.data!!, memberNames)
            return DataResource.success(verified)
        }

        // 2. If Cloud AI fails, times out, or is offline, fall back to on-device LLM (Qwen 0.5B via MediaPipe)
        val fallbackText = rawText ?: promptText
        if (!fallbackText.isNullOrBlank()) {
            var localLlmFailure: Throwable? = null
            if (localExpenseLlmEngine?.modelState?.value is com.cybernerd404.fairsplit.domain.ai.LocalModelState.Ready) {
                onStatusUpdate?.invoke("Server slow — scanning with offline AI...")
                val llmResult = try {
                    localExpenseLlmEngine.parseExpenseOffline(
                        rawText = fallbackText,
                        sourceType = sourceType,
                        memberNames = memberNames
                    )
                } catch (e: CancellationException) {
                    currentCoroutineContext().ensureActive()
                    Result.failure(e)
                } catch (t: Throwable) {
                    Result.failure(t)
                }
                if (llmResult.isSuccess) {
                    val verified = enforcePaiseSumConservation(llmResult.getOrThrow(), memberNames)
                    return DataResource.success(verified)
                } else {
                    localLlmFailure = llmResult.exceptionOrNull()
                }
            }

            // 3. Fallback to lightweight regex heuristic parser when no offline LLM succeeded
            onStatusUpdate?.invoke("Finishing offline scan...")
            val offlineResult = com.cybernerd404.fairsplit.domain.ai.OfflineReceiptHeuristicParser.parse(
                rawText = fallbackText,
                sourceType = sourceType,
                memberNames = memberNames
            )
            if (offlineResult.totalAmountPaise > 0L) {
                val verified = enforcePaiseSumConservation(offlineResult, memberNames)
                return DataResource.success(verified)
            }
            if (localLlmFailure != null) {
                return DataResource.error(localLlmFailure)
            }
        }

        return cloudResult
    }

    private fun enforcePaiseSumConservation(
        result: com.cybernerd404.fairsplit.domain.model.AiExpenseParseResult,
        memberNames: List<String>
    ): com.cybernerd404.fairsplit.domain.model.AiExpenseParseResult {
        if (result.splits.isEmpty()) {
            if (memberNames.isNotEmpty() && result.totalAmountPaise > 0L) {
                val splits = com.cybernerd404.fairsplit.domain.ai.OfflineReceiptHeuristicParser.distributePaiseEqually(
                    result.totalAmountPaise,
                    memberNames
                )
                return result.copy(splits = splits)
            }
            return result
        }

        // Ensure sum of splits equals totalAmountPaise exactly
        val totalPaise = result.totalAmountPaise
        val currentSum = result.splits.sumOf { kotlin.math.round((it.amount * 100.0)).toLong() }
        val diff = totalPaise - currentSum

        if (diff != 0L && result.splits.isNotEmpty()) {
            val updatedSplits = result.splits.toMutableList()
            val first = updatedSplits[0]
            val adjustedPaise = kotlin.math.round((first.amount * 100.0)).toLong() + diff
            updatedSplits[0] = first.copy(amount = adjustedPaise / 100.0)
            return result.copy(splits = updatedSplits)
        }

        return result
    }
}
