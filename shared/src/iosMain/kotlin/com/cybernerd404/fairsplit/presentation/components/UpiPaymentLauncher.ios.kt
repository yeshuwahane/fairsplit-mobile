package com.cybernerd404.fairsplit.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import platform.Foundation.NSURL
import platform.UIKit.UIApplication

@Composable
actual fun rememberUpiPaymentLauncher(
    onReturnedFromUpiApp: () -> Unit
): UpiPaymentLauncher {
    val currentOnReturn by rememberUpdatedState(onReturnedFromUpiApp)
    return remember {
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
                val nsUrl = NSURL.URLWithString(uriString)
                    ?: return UpiLaunchResult.Failed("Invalid UPI payment link")

                val app = UIApplication.sharedApplication
                if (!app.canOpenURL(nsUrl)) {
                    return UpiLaunchResult.NoAppFound
                }

                return try {
                    app.openURL(
                        url = nsUrl,
                        options = emptyMap<Any?, Any>(),
                        completionHandler = { success ->
                            if (success) {
                                currentOnReturn()
                            }
                        }
                    )
                    UpiLaunchResult.Launched
                } catch (e: Exception) {
                    UpiLaunchResult.Failed(e.message ?: "Unable to open UPI app")
                }
            }
        }
    }
}
