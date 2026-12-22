package com.cybernerd404.fairsplit.domain.ai

import androidx.compose.runtime.Composable
import com.cybernerd404.fairsplit.domain.model.AiExpenseParseResult
import kotlinx.coroutines.flow.StateFlow

sealed interface LocalModelState {
    data object NotDownloaded : LocalModelState
    data class Downloading(val progress: Float) : LocalModelState
    data object Ready : LocalModelState
    data class Error(val message: String) : LocalModelState
    data object NotSupported : LocalModelState
}

interface LocalExpenseLlmEngine {
    val modelState: StateFlow<LocalModelState>

    suspend fun downloadModel()
    suspend fun deleteModel()
    suspend fun parseExpenseOffline(
        rawText: String,
        sourceType: String = "RECEIPT",
        memberNames: List<String> = emptyList()
    ): Result<AiExpenseParseResult>
}

@Composable
expect fun rememberLocalExpenseLlmEngine(): LocalExpenseLlmEngine
