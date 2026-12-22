package com.cybernerd404.fairsplit.presentation.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun rememberUpiPaymentLauncher(
    onReturnedFromUpiApp: () -> Unit
): UpiPaymentLauncher {
    val context = LocalContext.current
    val currentOnReturn by rememberUpdatedState(onReturnedFromUpiApp)
    var awaitingReturn by remember { mutableStateOf(false) }

    val activityResultLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        if (awaitingReturn) {
            awaitingReturn = false
            currentOnReturn()
        }
    }

    return remember(context, activityResultLauncher) {
        object : UpiPaymentLauncher {
            override fun launchUpiPayment(
                upiId: String,
                payeeName: String,
                amount: Double,
                transactionNote: String
            ): UpiLaunchResult {
                val cleanUpi = upiId.trim()
                if (cleanUpi.isBlank()) {
                    return UpiLaunchResult.Failed("Recipient UPI ID is empty")
                }
                if (amount <= 0.0) {
                    return UpiLaunchResult.Failed("Enter a valid amount greater than ₹0")
                }

                val uriString = buildUpiPaymentUriString(
                    upiId = cleanUpi,
                    payeeName = payeeName,
                    amount = amount,
                    transactionNote = transactionNote
                )
                val upiIntent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString))

                val handlers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.packageManager.queryIntentActivities(
                        upiIntent,
                        PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())
                    )
                } else {
                    @Suppress("DEPRECATION")
                    context.packageManager.queryIntentActivities(upiIntent, PackageManager.MATCH_DEFAULT_ONLY)
                }

                if (handlers.isEmpty()) {
                    Toast.makeText(
                        context,
                        "No UPI app found. Tap Copy UPI ID to pay manually.",
                        Toast.LENGTH_LONG
                    ).show()
                    return UpiLaunchResult.NoAppFound
                }

                return try {
                    val chooser = Intent.createChooser(upiIntent, "Pay with UPI")
                    awaitingReturn = true
                    activityResultLauncher.launch(chooser)
                    UpiLaunchResult.Launched
                } catch (_: ActivityNotFoundException) {
                    awaitingReturn = false
                    Toast.makeText(
                        context,
                        "No UPI app found. Tap Copy UPI ID to pay manually.",
                        Toast.LENGTH_LONG
                    ).show()
                    UpiLaunchResult.NoAppFound
                } catch (e: Exception) {
                    awaitingReturn = false
                    val msg = e.message ?: "Unable to open UPI app"
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    UpiLaunchResult.Failed(msg)
                }
            }
        }
    }
}
