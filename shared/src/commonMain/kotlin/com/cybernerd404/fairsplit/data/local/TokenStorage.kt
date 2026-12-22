package com.cybernerd404.fairsplit.data.local

import com.cybernerd404.fairsplit.data.utils.currentTimeMillis
import com.russhwolf.settings.Settings
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Clean abstraction for storing and retrieving JWT authentication tokens.
 * Backed by Multiplatform Settings (Encrypted/Platform Preferences).
 */
interface TokenStorage {
    fun getAccessToken(): String?
    fun setAccessToken(token: String?)
    fun getRefreshToken(): String?
    fun setRefreshToken(token: String?)
    fun clearTokens()
    fun hasValidSession(): Boolean
}

class SettingsTokenStorage(
    private val settings: Settings = Settings()
) : TokenStorage {

    companion object {
        private const val KEY_ACCESS_TOKEN = "jwt_access_token"
        private const val KEY_REFRESH_TOKEN = "jwt_refresh_token"

        @OptIn(ExperimentalEncodingApi::class)
        fun isJwtTokenExpired(token: String): Boolean {
            return try {
                val parts = token.split(".")
                if (parts.size < 2) return false
                val payloadBase64 = parts[1]
                val padded = when (payloadBase64.length % 4) {
                    2 -> "$payloadBase64=="
                    3 -> "$payloadBase64="
                    else -> payloadBase64
                }
                val decodedBytes = Base64.UrlSafe.decode(padded)
                val jsonString = decodedBytes.decodeToString()
                val expMatch = Regex("\"exp\"\\s*:\\s*(\\d+)").find(jsonString) ?: return false
                val expSeconds = expMatch.groupValues[1].toLongOrNull() ?: return false
                val currentSeconds = currentTimeMillis() / 1000L
                currentSeconds >= expSeconds
            } catch (_: Exception) {
                false
            }
        }
    }

    override fun getAccessToken(): String? {
        val token = settings.getStringOrNull(KEY_ACCESS_TOKEN) ?: return null
        if (isJwtTokenExpired(token)) {
            clearTokens()
            return null
        }
        return token
    }

    override fun setAccessToken(token: String?) {
        if (token != null) {
            settings.putString(KEY_ACCESS_TOKEN, token)
        } else {
            settings.remove(KEY_ACCESS_TOKEN)
        }
    }

    override fun getRefreshToken(): String? = settings.getStringOrNull(KEY_REFRESH_TOKEN)

    override fun setRefreshToken(token: String?) {
        if (token != null) {
            settings.putString(KEY_REFRESH_TOKEN, token)
        } else {
            settings.remove(KEY_REFRESH_TOKEN)
        }
    }

    override fun clearTokens() {
        settings.remove(KEY_ACCESS_TOKEN)
        settings.remove(KEY_REFRESH_TOKEN)
    }

    override fun hasValidSession(): Boolean = !getAccessToken().isNullOrBlank()
}
