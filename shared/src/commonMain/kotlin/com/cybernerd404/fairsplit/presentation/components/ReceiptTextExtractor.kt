package com.cybernerd404.fairsplit.presentation.components

import androidx.compose.runtime.Composable

interface ReceiptTextExtractor {
    suspend fun extractText(imageUriOrPath: String): String
}

@Composable
expect fun rememberReceiptTextExtractor(): ReceiptTextExtractor
