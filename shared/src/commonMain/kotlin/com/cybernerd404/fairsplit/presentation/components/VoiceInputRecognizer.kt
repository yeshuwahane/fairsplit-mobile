package com.cybernerd404.fairsplit.presentation.components

import androidx.compose.runtime.Composable

interface VoiceInputRecognizerState {
    val isListening: Boolean
    val partialText: String
    fun startListening(onResult: (String) -> Unit, onError: ((String) -> Unit)? = null)
    fun stopListening()
}

@Composable
expect fun rememberVoiceInputRecognizer(): VoiceInputRecognizerState
