package com.cybernerd404.fairsplit.data.remote.dto

import com.cybernerd404.fairsplit.domain.model.AiExpenseParseResult
import com.cybernerd404.fairsplit.domain.model.AiExpenseSplit
import kotlinx.serialization.Serializable

@Serializable
data class AiParseExpenseRequest(
    val rawText: String? = null,
    val sourceType: String = "RECEIPT", // "RECEIPT" | "VOICE"
    val promptText: String? = null,
    val imageBase64: String? = null,
    val mimeType: String? = null,
    val memberNames: List<String> = emptyList()
)

@Serializable
data class AiSplitItemDto(
    val memberName: String,
    val amountPaise: Long
)

@Serializable
data class AiParseExpenseResponse(
    val description: String,
    val totalAmountPaise: Long,
    val paidByName: String? = null,
    val splits: List<AiSplitItemDto> = emptyList()
) {
    fun toDomain(): AiExpenseParseResult = AiExpenseParseResult(
        description = description,
        totalAmount = totalAmountPaise / 100.0,
        totalAmountPaise = totalAmountPaise,
        paidByName = paidByName,
        splits = splits.map {
            AiExpenseSplit(
                memberName = it.memberName,
                amount = it.amountPaise / 100.0
            )
        }
    )
}
