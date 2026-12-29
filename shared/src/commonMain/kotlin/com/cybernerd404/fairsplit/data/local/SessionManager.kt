package com.cybernerd404.fairsplit.data.local

import io.github.aakira.napier.Napier
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class UnauthorizedException(
    message: String = "Session expired. Please log in again."
) : Exception(message)

/**
 * Coordinates global auth session invalidation when any authenticated API returns 401 Unauthorized.
 * Clears stored JWTs and cached local data, then emits a navigation signal to redirect to Login.
 */
object SessionManager {
    private val _sessionExpired = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sessionExpired = _sessionExpired.asSharedFlow()

    // In-memory session flag: suppressed for current session on Cancel, resets on cold launch or new login
    var upiPromptShownThisSession: Boolean = false

    fun handleUnauthorized(tokenStorage: TokenStorage? = null) {
        Napier.w(tag = "FAIRSPLIT_AUTH", message = "401 Unauthorized detected — clearing JWT & local session and redirecting to Login")
        upiPromptShownThisSession = false
        try {
            tokenStorage?.clearTokens()
        } catch (_: Exception) {}
        try {
            LocalDatabase.logout()
            MockDataProvider.resetAllData()
        } catch (_: Exception) {}
        _sessionExpired.tryEmit(Unit)
    }
}
