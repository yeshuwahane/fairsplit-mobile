package com.cybernerd404.fairsplit.presentation.components

import androidx.compose.runtime.Composable
import kotlin.math.roundToLong

sealed class UpiLaunchResult {
    data object Launched : UpiLaunchResult()
    data object NoAppFound : UpiLaunchResult()
    data class Failed(val message: String) : UpiLaunchResult()
}

interface UpiPaymentLauncher {
    fun launchUpiPayment(
        upiId: String,
        payeeName: String,
        amount: Double,
        transactionNote: String = "FairSplit settlement"
    ): UpiLaunchResult
}

@Composable
expect fun rememberUpiPaymentLauncher(
    onReturnedFromUpiApp: () -> Unit = {}
): UpiPaymentLauncher

/**
 * Formats an amount in INR with exact 2 decimal places (e.g. 1200.0 -> "1200.00", 350.5 -> "350.50")
 * without locale-specific commas.
 */
internal fun formatUpiAmount(amount: Double): String {
    val paise = (amount * 100.0).roundToLong().coerceAtLeast(1L)
    val whole = paise / 100L
    val frac = (paise % 100L).toString().padStart(2, '0')
    return "$whole.$frac"
}

/**
 * Builds a standards-compliant NPCI UPI deep-link URI:
 * upi://pay?pa={upiId}&pn={name}&am={amount}&cu=INR&tn=FairSplit%20settlement
 */
internal fun buildUpiPaymentUriString(
    upiId: String,
    payeeName: String,
    amount: Double,
    transactionNote: String = "FairSplit settlement"
): String {
    val cleanPa = upiId.trim()
    val cleanPn = payeeName.trim().ifBlank { "FairSplit Friend" }
    val cleanAm = formatUpiAmount(amount)
    val cleanTn = transactionNote.trim().ifBlank { "FairSplit settlement" }
    return buildString {
        append("upi://pay?pa=").append(percentEncodeQueryValue(cleanPa))
        append("&pn=").append(percentEncodeQueryValue(cleanPn))
        append("&am=").append(cleanAm)
        append("&cu=INR")
        append("&tn=").append(percentEncodeQueryValue(cleanTn))
    }
}

private fun percentEncodeQueryValue(value: String): String {
    val hex = "0123456789ABCDEF"
    val bytes = value.encodeToByteArray()
    val sb = StringBuilder(bytes.size)
    for (b in bytes) {
        val code = b.toInt() and 0xFF
        val isUnreserved = (code in 'A'.code..'Z'.code) ||
            (code in 'a'.code..'z'.code) ||
            (code in '0'.code..'9'.code) ||
            code == '-'.code || code == '_'.code || code == '.'.code || code == '~'.code || code == '@'.code
        if (isUnreserved) {
            sb.append(code.toChar())
        } else {
            sb.append('%')
            sb.append(hex[(code ushr 4) and 0x0F])
            sb.append(hex[code and 0x0F])
        }
    }
    return sb.toString()
}
