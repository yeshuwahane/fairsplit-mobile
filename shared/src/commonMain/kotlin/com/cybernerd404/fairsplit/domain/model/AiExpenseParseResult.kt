package com.cybernerd404.fairsplit.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class AiExpenseSplit(
    val memberName: String,
    val amount: Double
)

@Serializable
data class AiExpenseParseResult(
    val description: String,
    val totalAmount: Double,
    val totalAmountPaise: Long,
    val paidByName: String? = null,
    val splits: List<AiExpenseSplit> = emptyList(),
    val isOfflineFallback: Boolean = false
)
