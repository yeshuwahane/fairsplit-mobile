package com.cybernerd404.fairsplit.data.local

import kotlinx.serialization.Serializable

@Serializable
enum class OutboxAction {
    CREATE_EPIC,
    UPDATE_EPIC,
    DELETE_EPIC,
    CREATE_EXPENSE,
    UPDATE_EXPENSE,
    DELETE_EXPENSE,
    CREATE_TRANSACTION,
    ADD_ACTIVITY
}

@Serializable
data class SyncOutboxItem(
    val id: String,
    val action: OutboxAction,
    val targetId: String,
    val epicId: String? = null,
    val payloadJson: String,
    val timestamp: Long,
    val retryCount: Int = 0
)
