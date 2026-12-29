package com.cybernerd404.fairsplit.domain.ai

import com.cybernerd404.fairsplit.data.utils.DataResource
import com.cybernerd404.fairsplit.domain.model.*
import com.cybernerd404.fairsplit.domain.repository.ExpenseRepository
import com.cybernerd404.fairsplit.domain.usecase.ParseExpenseWithAiUseCase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ParseExpenseWithAiUseCaseTest {

    private class FakeExpenseRepository(
        private val cloudHandler: suspend (String?, String, String?) -> DataResource<AiExpenseParseResult>
    ) : ExpenseRepository {
        override suspend fun getExpensesForEpic(epicId: String) = throw NotImplementedError()
        override suspend fun getRecentExpenses(limit: Int) = throw NotImplementedError()
        override suspend fun getExpenseById(id: String) = throw NotImplementedError()
        override suspend fun addExpense(
            epicId: String, title: String, amount: Double, payerId: String,
            participantIds: List<String>, category: ExpenseCategory, note: String?, receiptUrl: String?
        ) = throw NotImplementedError()
        override suspend fun editExpense(
            expenseId: String, title: String, amount: Double, payerId: String,
            participantIds: List<String>, category: ExpenseCategory, note: String?, receiptUrl: String?
        ) = throw NotImplementedError()
        override suspend fun deleteExpense(expenseId: String) = throw NotImplementedError()
        override suspend fun recordSettlement(
            epicId: String, payerId: String, receiverId: String, amount: Double, note: String?, receiptUrl: String?
        ) = throw NotImplementedError()

        override suspend fun parseExpenseWithAi(
            rawText: String?,
            sourceType: String,
            promptText: String?,
            imageBase64: String?,
            mimeType: String?,
            memberNames: List<String>
        ): DataResource<AiExpenseParseResult> = cloudHandler(rawText, sourceType, promptText)
    }

    private class FakeLocalExpenseLlmEngine(
        initialState: LocalModelState,
        private val rawResponseProvider: (String, String, List<String>) -> String
    ) : LocalExpenseLlmEngine {
        var invokedCount = 0
        private val json = Json { ignoreUnknownKeys = true; isLenient = true }
        private val _modelState = MutableStateFlow(initialState)
        override val modelState: StateFlow<LocalModelState> = _modelState

        override suspend fun downloadModel() = Unit
        override suspend fun deleteModel() = Unit

        override suspend fun parseExpenseOffline(
            rawText: String,
            sourceType: String,
            memberNames: List<String>
        ): Result<AiExpenseParseResult> {
            invokedCount++
            val raw = rawResponseProvider(rawText, sourceType, memberNames)
            val sanitized = LlmJsonSanitizer.extractJson(raw)
                ?: return Result.failure(IllegalStateException("Invalid JSON"))
            val parsed = json.decodeFromString<com.cybernerd404.fairsplit.data.remote.dto.AiParseExpenseResponse>(sanitized)
            return Result.success(parsed.toDomain().copy(isOfflineFallback = true))
        }
    }

    @Test
    fun aiPaiseConservation_adjustsSlightlyMismatchedSplitsToMatchTotalExact() = runTest {
        val mismatchedCloud = AiExpenseParseResult(
            description = "Coffee",
            totalAmount = 100.0,
            totalAmountPaise = 10_000L,
            paidByName = "Yash",
            splits = listOf(
                AiExpenseSplit("Yash", 33.33),
                AiExpenseSplit("Rahul", 33.33),
                AiExpenseSplit("Aman", 33.33)
            ),
            isOfflineFallback = false
        )
        val useCase = ParseExpenseWithAiUseCase(
            expenseRepository = FakeExpenseRepository { _, _, _ -> DataResource.success(mismatchedCloud) },
            localExpenseLlmEngine = null
        )

        val result = useCase(
            rawText = "Coffee 100",
            sourceType = "VOICE",
            memberNames = listOf("Yash", "Rahul", "Aman")
        )

        assertTrue(result.isSuccess())
        val data = result.data!!
        assertEquals(10_000L, data.totalAmountPaise)
        assertEquals(10_000L, data.splits.sumOf { Money.toPaise(it.amount) })
        assertEquals(33.34, data.splits[0].amount)
    }

    @Test
    fun tier1_onlineCloudAiSuccess_parsesComplexExcludeSplitAndReturnsCloudResult() = runTest {
        // "Paid 1850 for dinner, exclude Rahul from drinks worth 600" among Yash, Rahul, Aman:
        // Food = 1250 -> 416.67, 416.67, 416.66; Drinks = 600 -> 300 each for Yash & Aman (Rahul = 416.66)
        val cloudJson = """
            {
              "description": "Dinner & Drinks",
              "totalAmountPaise": 185000,
              "paidByName": "Yash",
              "splits": [
                {"memberName": "Yash", "amountPaise": 71667},
                {"memberName": "Aman", "amountPaise": 71667},
                {"memberName": "Rahul", "amountPaise": 41666}
              ]
            }
        """.trimIndent()
        val dto = Json.decodeFromString<com.cybernerd404.fairsplit.data.remote.dto.AiParseExpenseResponse>(cloudJson)

        val fakeLlm = FakeLocalExpenseLlmEngine(LocalModelState.Ready) { _, _, _ -> "{}" }
        val useCase = ParseExpenseWithAiUseCase(
            expenseRepository = FakeExpenseRepository { _, _, _ ->
                DataResource.success(dto.toDomain().copy(isOfflineFallback = false))
            },
            localExpenseLlmEngine = fakeLlm
        )

        val res = useCase(
            rawText = "Paid 1850 for dinner, exclude Rahul from drinks worth 600",
            sourceType = "VOICE",
            promptText = "Paid 1850 for dinner, exclude Rahul from drinks worth 600",
            memberNames = listOf("Yash", "Rahul", "Aman")
        )

        assertTrue(res.isSuccess())
        val data = res.data!!
        assertFalse(data.isOfflineFallback)
        assertEquals(0, fakeLlm.invokedCount, "Tier 2 LLM must NOT be invoked when Tier 1 Cloud succeeds")
        assertEquals(185_000L, data.totalAmountPaise)
        assertEquals(185_000L, data.splits.sumOf { Money.toPaise(it.amount) })
        assertEquals("Yash", data.paidByName)
    }

    @Test
    fun tier2_offlineWithReadyLocalLlm_sanitizesMarkdownFencedJson() = runTest {
        val fencedResponse = """
            Sure, here is the JSON:
            ```json
            {
              "description": "Haldiram's Snacks",
              "totalAmountPaise": 37100,
              "paidByName": "Yash",
              "splits": [
                {"memberName": "Yash", "amountPaise": 18550},
                {"memberName": "Rahul", "amountPaise": 18550}
              ]
            }
            ```
        """.trimIndent()

        val fakeLlm = FakeLocalExpenseLlmEngine(LocalModelState.Ready) { _, _, _ -> fencedResponse }
        val useCase = ParseExpenseWithAiUseCase(
            expenseRepository = FakeExpenseRepository { _, _, _ ->
                DataResource.error(Exception("java.net.ConnectException: Failed to connect"))
            },
            localExpenseLlmEngine = fakeLlm
        )

        val res = useCase(
            rawText = "Haldiram's Bill Total (rounded) 371.00",
            sourceType = "RECEIPT",
            memberNames = listOf("Yash", "Rahul")
        )

        assertTrue(res.isSuccess())
        val data = res.data!!
        assertEquals(1, fakeLlm.invokedCount)
        assertTrue(data.isOfflineFallback)
        assertEquals("Haldiram's Snacks", data.description)
        assertEquals(37_100L, data.totalAmountPaise)
        assertEquals(37_100L, data.splits.sumOf { Money.toPaise(it.amount) })
    }

    @Test
    fun tier3_offlineWithModelNotDownloaded_fallsBackToHeuristicParser() = runTest {
        val fakeLlm = FakeLocalExpenseLlmEngine(LocalModelState.NotDownloaded) { _, _, _ -> "{}" }
        val useCase = ParseExpenseWithAiUseCase(
            expenseRepository = FakeExpenseRepository { _, _, _ ->
                DataResource.error(Exception("Network unreachable"))
            },
            localExpenseLlmEngine = fakeLlm
        )

        val res = useCase(
            rawText = "Uber 350.50 paid by Rahul",
            sourceType = "VOICE",
            promptText = "Uber 350.50 paid by Rahul",
            memberNames = listOf("Yash", "Rahul")
        )

        assertTrue(res.isSuccess())
        val data = res.data!!
        assertEquals(0, fakeLlm.invokedCount, "LLM must not be invoked when model is NotDownloaded")
        assertTrue(data.isOfflineFallback)
        assertEquals("Uber", data.description)
        assertEquals(35_050L, data.totalAmountPaise)
        assertEquals("Rahul", data.paidByName)
        assertEquals(35_050L, data.splits.sumOf { Money.toPaise(it.amount) })
    }

    @Test
    fun tier2_cloudRequestTimeoutCancellationException_fallsBackToLocalLlmAndEmitsStatus() = runTest {
        val offlineResponse = """
            {
              "description": "Cafe Coffee Day",
              "totalAmountPaise": 45000,
              "paidByName": "Yash",
              "splits": [
                {"memberName": "Yash", "amountPaise": 22500},
                {"memberName": "Rahul", "amountPaise": 22500}
              ]
            }
        """.trimIndent()
        val statusUpdates = mutableListOf<String>()
        val fakeLlm = FakeLocalExpenseLlmEngine(LocalModelState.Ready) { _, _, _ -> offlineResponse }
        val useCase = ParseExpenseWithAiUseCase(
            expenseRepository = FakeExpenseRepository { _, _, _ ->
                // Simulate Ktor throwing request-timeout CancellationException directly
                throw kotlinx.coroutines.CancellationException("Request timeout has expired [request_timeout=18000 ms]")
            },
            localExpenseLlmEngine = fakeLlm
        )

        val res = useCase(
            rawText = "Cafe Coffee Day Total 450.00",
            sourceType = "RECEIPT",
            memberNames = listOf("Yash", "Rahul"),
            onStatusUpdate = { statusUpdates.add(it) }
        )

        assertTrue(res.isSuccess())
        val data = res.data!!
        assertEquals(1, fakeLlm.invokedCount)
        assertTrue(data.isOfflineFallback)
        assertEquals("Cafe Coffee Day", data.description)
        assertEquals(45_000L, data.totalAmountPaise)
        assertTrue(statusUpdates.any { it.contains("Server slow", ignoreCase = true) })
    }
}
