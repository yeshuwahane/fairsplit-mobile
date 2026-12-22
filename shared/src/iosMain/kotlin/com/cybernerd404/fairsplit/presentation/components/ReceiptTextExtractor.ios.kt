package com.cybernerd404.fairsplit.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
actual fun rememberReceiptTextExtractor(): ReceiptTextExtractor {
    return remember {
        object : ReceiptTextExtractor {
            override suspend fun extractText(imageUriOrPath: String): String {
                return ""
            }
        }
    }
}
