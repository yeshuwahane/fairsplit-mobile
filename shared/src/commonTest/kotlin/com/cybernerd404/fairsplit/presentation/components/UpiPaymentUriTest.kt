package com.cybernerd404.fairsplit.presentation.components

import kotlin.test.Test
import kotlin.test.assertEquals

class UpiPaymentUriTest {

    @Test
    fun buildsStandardUpiUriWithEncodedNameAndNote() {
        val uri = buildUpiPaymentUriString(
            upiId = "rahul.sharma@okhdfcbank",
            payeeName = "Rahul Sharma",
            amount = 1250.5,
            transactionNote = "FairSplit settlement"
        )
        assertEquals(
            "upi://pay?pa=rahul.sharma@okhdfcbank&pn=Rahul%20Sharma&am=1250.50&cu=INR&tn=FairSplit%20settlement",
            uri
        )
    }

    @Test
    fun formatsWholeAmountWithTwoDecimalsAndTrimsWhitespace() {
        val uri = buildUpiPaymentUriString(
            upiId = "  yash@upi  ",
            payeeName = "  Yash  ",
            amount = 500.0
        )
        assertEquals(
            "upi://pay?pa=yash@upi&pn=Yash&am=500.00&cu=INR&tn=FairSplit%20settlement",
            uri
        )
    }
}
