package com.cybernerd404.fairsplit

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import androidx.core.content.ContextCompat
import android.util.Log
import com.cybernerd404.fairsplit.domain.deeplink.DeepLinkManager
import com.cybernerd404.fairsplit.domain.notification.AndroidFcmSyncHelper
import com.google.firebase.messaging.FirebaseMessaging

class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            Log.i("FAIRSPLIT_NOTIF", "POST_NOTIFICATIONS permission granted")
            syncFcmTokenIfLoggedIn()
        } else {
            Log.w("FAIRSPLIT_NOTIF", "POST_NOTIFICATIONS permission denied")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        AppContextHolder.init(this)

        handleIntent(intent)
        requestNotificationPermissionIfNeeded()

        setContent {
            App()
        }

        syncFcmTokenIfLoggedIn()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        val uri = intent?.data ?: return
        DeepLinkManager.setPendingInviteCode(uri.toString())
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun syncFcmTokenIfLoggedIn() {
        try {
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val token = task.result
                    if (!token.isNullOrBlank()) {
                        AndroidFcmSyncHelper.uploadTokenIfAuthenticated(token)
                    }
                } else {
                    Log.w("FAIRSPLIT_FCM", "Failed to fetch FCM token: ${task.exception?.message}")
                }
            }
        } catch (e: Exception) {
            Log.w("FAIRSPLIT_FCM", "Skipping FCM token sync: ${e.message}")
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}