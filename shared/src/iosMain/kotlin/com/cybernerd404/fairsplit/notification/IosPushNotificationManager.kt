package com.cybernerd404.fairsplit.domain.notification

import com.cybernerd404.fairsplit.domain.repository.AuthRepository
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.koin.core.module.Module
import org.koin.dsl.module
import org.koin.mp.KoinPlatformTools
import kotlin.concurrent.Volatile

class IosPushNotificationManager : PushNotificationManager {

    private var cachedToken: String? = null

    fun updateApnsFcmToken(token: String) {
        cachedToken = token
        Napier.i(tag = "FAIRSPLIT_FCM_IOS", message = "Updated iOS FCM token cache")
    }

    override suspend fun getFcmToken(): String? {
        return cachedToken ?: IosFcmSyncHelper.getLatestToken()
    }

    override suspend fun requestNotificationPermission(): Boolean {
        Napier.d(tag = "FAIRSPLIT_FCM_IOS", message = "Requesting iOS UNUserNotificationCenter permissions")
        return true
    }

    override fun initialize() {
        Napier.d(tag = "FAIRSPLIT_FCM_IOS", message = "IosPushNotificationManager initialized")
    }
}

object IosFcmSyncHelper {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var latestToken: String? = null

    fun getLatestToken(): String? = latestToken

    fun uploadTokenIfAuthenticated(token: String) {
        val cleanToken = token.trim()
        if (cleanToken.isBlank()) return
        latestToken = cleanToken

        scope.launch {
            try {
                var koin = KoinPlatformTools.defaultContext().getOrNull()
                if (koin == null) {
                    delay(500)
                    koin = KoinPlatformTools.defaultContext().getOrNull()
                }
                val pushManager = koin?.getOrNull<PushNotificationManager>() as? IosPushNotificationManager
                pushManager?.updateApnsFcmToken(cleanToken)

                val authRepo = koin?.getOrNull<AuthRepository>() ?: return@launch
                if (authRepo.hasActiveSession()) {
                    authRepo.registerFcmToken(cleanToken).collect { }
                }
            } catch (e: Exception) {
                Napier.w(tag = "FAIRSPLIT_FCM_IOS", message = "Skipping iOS FCM token upload: ${e.message}")
            }
        }
    }
}

actual val notificationModule: Module = module {
    single<PushNotificationManager> { IosPushNotificationManager() }
}
