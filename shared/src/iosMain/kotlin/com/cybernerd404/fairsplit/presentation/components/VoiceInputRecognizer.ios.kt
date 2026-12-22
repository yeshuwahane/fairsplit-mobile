package com.cybernerd404.fairsplit.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
actual fun rememberVoiceInputRecognizer(): VoiceInputRecognizerState {
    return remember {
        object : VoiceInputRecognizerState {
            override val isListening: Boolean = false
            override val partialText: String = ""

            override fun startListening(onResult: (String) -> Unit, onError: ((String) -> Unit)?) {
                onError?.invoke("Voice recognition on iOS will be enabled in an upcoming release.")
            }

            override fun stopListening() {}
        }
    }
}
