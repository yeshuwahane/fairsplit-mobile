package com.cybernerd404.fairsplit.domain.ai

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.cybernerd404.fairsplit.domain.model.AiExpenseParseResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Composable
actual fun rememberLocalExpenseLlmEngine(): LocalExpenseLlmEngine {
    return remember { IosLocalExpenseLlmEngine() }
}

class IosLocalExpenseLlmEngine : LocalExpenseLlmEngine {
    private val _modelState = MutableStateFlow<LocalModelState>(LocalModelState.NotSupported)
    override val modelState: StateFlow<LocalModelState> = _modelState.asStateFlow()

    override suspend fun downloadModel() {}
    override suspend fun deleteModel() {}

    override suspend fun parseExpenseOffline(
        rawText: String,
        sourceType: String,
        memberNames: List<String>
    ): Result<AiExpenseParseResult> {
        return Result.failure(UnsupportedOperationException("On-device LLM inference is currently Android only"))
    }
}

actual val aiModule: org.koin.core.module.Module = org.koin.dsl.module {
    single<LocalExpenseLlmEngine> {
        IosLocalExpenseLlmEngine()
    }
}
