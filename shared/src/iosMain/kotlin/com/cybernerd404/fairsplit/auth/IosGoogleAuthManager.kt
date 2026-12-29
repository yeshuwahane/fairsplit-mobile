package com.cybernerd404.fairsplit.domain.auth

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.aakira.napier.Napier
import kotlinx.coroutines.suspendCancellableCoroutine
import org.koin.core.module.Module
import org.koin.dsl.module
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import kotlin.coroutines.resume

/**
 * Bridge registered by the iOS Swift host app at startup to invoke native GIDSignIn.
 */
object IosGoogleSignInBridge {
    /**
     * Swift registers this closure at launch. Calling it launches the Google Sign-In flow
     * and invokes the completion handler with (idToken, email, displayName, photoUrl, error).
     */
    var onSignInRequested: (((String?, String?, String?, String?, String?) -> Unit) -> Unit)? = null

    /**
     * Optional Swift closure to invoke GIDSignIn.sharedInstance.signOut().
     */
    var onSignOutRequested: (() -> Unit)? = null
}

class IosGoogleAuthManager : GoogleAuthManager {

    override suspend fun signIn(): GoogleSignInResult = suspendCancellableCoroutine { continuation ->
        val handler = IosGoogleSignInBridge.onSignInRequested
        if (handler == null) {
            continuation.resume(GoogleSignInResult.Error("Google Sign-In bridge is not configured in iOSApp."))
            return@suspendCancellableCoroutine
        }
        dispatch_async(dispatch_get_main_queue()) {
            handler { idToken, email, displayName, photoUrl, error ->
                if (!continuation.isActive) return@handler
                when {
                    !error.isNullOrBlank() && error.contains("cancel", ignoreCase = true) -> {
                        continuation.resume(GoogleSignInResult.Cancelled)
                    }
                    !error.isNullOrBlank() -> {
                        continuation.resume(GoogleSignInResult.Error(error))
                    }
                    !idToken.isNullOrBlank() -> {
                        continuation.resume(
                            GoogleSignInResult.Success(
                                GoogleUserCredentials(
                                    idToken = idToken,
                                    email = email,
                                    displayName = displayName,
                                    photoUrl = photoUrl
                                )
                            )
                        )
                    }
                    else -> {
                        continuation.resume(GoogleSignInResult.Error("Google Sign-In did not return an ID token."))
                    }
                }
            }
        }
    }

    override suspend fun signOut() {
        dispatch_async(dispatch_get_main_queue()) {
            IosGoogleSignInBridge.onSignOutRequested?.invoke()
        }
        Napier.i(tag = "FAIRSPLIT_GOOGLE_AUTH_IOS", message = "Google Sign-Out executed on iOS")
    }
}

@Composable
actual fun rememberGoogleAuthLauncher(
    onResult: (GoogleUserCredentials?, String?) -> Unit
): GoogleAuthLauncher {
    return remember(onResult) {
        object : GoogleAuthLauncher {
            override fun launch() {
                val handler = IosGoogleSignInBridge.onSignInRequested
                if (handler == null) {
                    Napier.w(
                        tag = "FAIRSPLIT_GOOGLE_AUTH_IOS",
                        message = "IosGoogleSignInBridge.onSignInRequested is not registered"
                    )
                    onResult(null, "Google Sign-In is not configured in iOSApp.")
                    return
                }

                Napier.i(tag = "FAIRSPLIT_GOOGLE_AUTH_IOS", message = "Launching native Google Sign-In on iOS...")
                dispatch_async(dispatch_get_main_queue()) {
                    handler { idToken, email, displayName, photoUrl, error ->
                        dispatch_async(dispatch_get_main_queue()) {
                            if (!error.isNullOrBlank()) {
                                Napier.w(tag = "FAIRSPLIT_GOOGLE_AUTH_IOS", message = "iOS Google Sign-In failed: $error")
                                onResult(null, error)
                            } else if (!idToken.isNullOrBlank()) {
                                Napier.i(tag = "FAIRSPLIT_GOOGLE_AUTH_IOS", message = "iOS Google Sign-In succeeded")
                                onResult(
                                    GoogleUserCredentials(
                                        idToken = idToken,
                                        email = email,
                                        displayName = displayName,
                                        photoUrl = photoUrl
                                    ),
                                    null
                                )
                            } else {
                                onResult(null, "Google Sign-In failed: missing ID token.")
                            }
                        }
                    }
                }
            }
        }
    }
}

actual val googleAuthModule: Module = module {
    single<GoogleAuthManager> { IosGoogleAuthManager() }
}
