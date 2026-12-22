package com.cybernerd404.fairsplit.data.local

import com.cybernerd404.fairsplit.domain.model.UserProfile
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionManagerTest {

    private lateinit var settings: InMemorySettings
    private lateinit var tokenStorage: SettingsTokenStorage

    @BeforeTest
    fun setup() {
        settings = InMemorySettings()
        LocalDatabase.overrideSettingsForTest(settings)
        MockDataProvider.resetAllData()
        tokenStorage = SettingsTokenStorage(settings)
    }

    @Test
    fun handleUnauthorized_clearsJwtAndLocalCacheAndEmitsSessionExpired() = runTest {
        tokenStorage.setAccessToken("stale_or_invalid_jwt")
        tokenStorage.setRefreshToken("stale_refresh")
        LocalDatabase.setLoggedIn(true)
        LocalDatabase.saveUserProfile(
            UserProfile(
                id = "usr_1",
                name = "Yash",
                email = "yash@example.com",
                phone = "+919999999999",
                profileCompleted = true
            )
        )
        assertTrue(tokenStorage.hasValidSession())
        assertTrue(LocalDatabase.isLoggedIn())

        val eventDeferred = async { SessionManager.sessionExpired.first() }
        testScheduler.advanceUntilIdle()

        SessionManager.handleUnauthorized(tokenStorage)
        eventDeferred.await()

        assertNull(tokenStorage.getAccessToken())
        assertNull(tokenStorage.getRefreshToken())
        assertFalse(tokenStorage.hasValidSession())
        assertFalse(LocalDatabase.isLoggedIn())
        assertNull(LocalDatabase.getUserProfile())
        assertTrue(MockDataProvider.allEpics.isEmpty())
    }
}
