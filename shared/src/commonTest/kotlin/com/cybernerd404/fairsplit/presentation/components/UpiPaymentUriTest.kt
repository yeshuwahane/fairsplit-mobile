package com.cybernerd404.fairsplit.presentation.components

import com.cybernerd404.fairsplit.data.local.InMemorySettings
import com.cybernerd404.fairsplit.data.local.LocalDatabase
import com.cybernerd404.fairsplit.data.local.SessionManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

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

    @Test
    fun validatesOptionalUpiIdWithStrictRegex() {
        assertNull(validateOptionalUpiId(null))
        assertNull(validateOptionalUpiId(""))
        assertNull(validateOptionalUpiId("   "))
        assertNull(validateOptionalUpiId("  name.1_2-3@okhdfcbank  "))
        assertNull(validateOptionalUpiId("yash@ybl"))

        assertNotNull(validateOptionalUpiId("invalid_no_at"))
        assertNotNull(validateOptionalUpiId("missinghandle@"))
        assertNotNull(validateOptionalUpiId("@okicici"))
        assertNotNull(validateOptionalUpiId("bad space@okicici"))
        assertNotNull(validateOptionalUpiId("name@bank.com"))
    }

    @Test
    fun dismissUpiPromptPersistsWhileSessionFlagIsInMemory() {
        val settings = InMemorySettings()
        LocalDatabase.overrideSettingsForTest(settings)
        SessionManager.upiPromptShownThisSession = false

        assertFalse(LocalDatabase.getDismissUpiPrompt())
        LocalDatabase.setDismissUpiPrompt(true)
        assertTrue(LocalDatabase.getDismissUpiPrompt())

        SessionManager.upiPromptShownThisSession = true
        SessionManager.handleUnauthorized(null)
        assertFalse(SessionManager.upiPromptShownThisSession)
    }

    @Test
    fun bankHandleChipsAppendAndReplaceSuffixCleanly() {
        assertEquals("yash@okicici", applyBankHandleToUpiInput("yash", "@okicici"))
        assertEquals("yash@okhdfcbank", applyBankHandleToUpiInput("yash@okicici", "@okhdfcbank"))
        assertEquals("yash@ybl", applyBankHandleToUpiInput("  yash@  ", "ybl"))
        assertEquals("@paytm", applyBankHandleToUpiInput("", "@paytm"))
    }

    @Test
    fun extractsClipboardCandidateOnlyWhenValidUpiId() {
        assertEquals("yash@okhdfcbank", extractClipboardUpiCandidate("  yash@okhdfcbank  "))
        assertNull(extractClipboardUpiCandidate(null))
        assertNull(extractClipboardUpiCandidate(""))
        assertNull(extractClipboardUpiCandidate("https://fairplit-backend.onrender.com"))
        assertNull(extractClipboardUpiCandidate("hello world"))
    }
}
