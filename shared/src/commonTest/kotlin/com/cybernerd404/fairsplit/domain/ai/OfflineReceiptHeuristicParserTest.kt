package com.cybernerd404.fairsplit.domain.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OfflineReceiptHeuristicParserTest {

    private val haldiramsOcr = """
        Haldiram's
        Gandhi Statue Gondia
        Swastik Agencies
        Gondia
        7507599900
        GSTIN: 27AANFS0625C1ZE
        FSSAI-11521065000040
        Tax Invoice
        Takeaway
        Tax Invoice GSG24/25-219829
        Nov 07 2026 02:28 PM  2 items (10 Qty)
        Name  Qty  Rate  Amount
        Soan Papdi (100 gms)  6  35  210.00
        HSN-21069099
        Discount 5% Off  6  -10.50
        Soan Cake (100 gms)  4  45  180.00
        HSN-21069099
        Discount 5% Off  4  -9.00
        Sub Total  370.50
        Bill Total  370.50
        Bill Total (rounded)  371.00
        Payment Summary
        Cash  371.00
        Balance  0.00
        Tax Summary
        CGST2.5 2.5% on 352.86  8.82
        SGST2.5 2.5% on 352.86  8.82
        Discount Summary
        Discount 5% Off  -19.50
    """.trimIndent()

    @Test
    fun haldiramsReceipt_extractsRoundedBillTotalInsteadOfSubtotalOrHallucination() {
        val result = OfflineReceiptHeuristicParser.parse(
            rawText = haldiramsOcr,
            sourceType = "RECEIPT",
            memberNames = listOf("Yash", "Rahul")
        )

        assertEquals("Haldiram's", result.description)
        assertEquals(37100L, result.totalAmountPaise)
        assertEquals(371.0, result.totalAmount)
        assertEquals(2, result.splits.size)
        assertEquals(37100L, result.splits.sumOf { kotlin.math.round(it.amount * 100.0).toLong() })
    }

    @Test
    fun groundingCheck_rejectsPromptLeakage1200000_acceptsActualTotal() {
        assertFalse(OfflineReceiptHeuristicParser.isAmountGroundedInText(1200000.0, haldiramsOcr))
        assertFalse(OfflineReceiptHeuristicParser.isAmountGroundedInText(120000.0, haldiramsOcr))
        assertTrue(OfflineReceiptHeuristicParser.isAmountGroundedInText(371.0, haldiramsOcr))
        assertTrue(OfflineReceiptHeuristicParser.isAmountGroundedInText(370.50, haldiramsOcr))
    }

    @Test
    fun offlineVoice_extractsAmountPayerAndSplits() {
        val result = OfflineReceiptHeuristicParser.parse(
            rawText = "Uber 350.50 paid by Yash",
            sourceType = "VOICE",
            memberNames = listOf("Yash", "Rahul", "Aman")
        )

        assertEquals("Uber", result.description)
        assertEquals(35050L, result.totalAmountPaise)
        assertEquals("Yash", result.paidByName)
        assertEquals(3, result.splits.size)
        assertEquals(35050L, result.splits.sumOf { kotlin.math.round(it.amount * 100.0).toLong() })
    }

    @Test
    fun parse505Point00_returns505Not50500_forReceiptCommaDecimalAndLlmNormalization() {
        val dotReceipt = OfflineReceiptHeuristicParser.parse(
            rawText = "Urban Cafe\nSub Total 480.00\nGrand Total 505.00",
            sourceType = "RECEIPT",
            memberNames = listOf("Yash", "Rahul")
        )
        assertEquals(505.0, dotReceipt.totalAmount)
        assertEquals(50_500L, dotReceipt.totalAmountPaise)

        val commaOcrReceipt = OfflineReceiptHeuristicParser.parse(
            rawText = "Urban Cafe\nGrand Total 505,00",
            sourceType = "RECEIPT",
            memberNames = listOf("Yash", "Rahul")
        )
        assertEquals(505.0, commaOcrReceipt.totalAmount)
        assertEquals(50_500L, commaOcrReceipt.totalAmountPaise)

        val voiceResult = OfflineReceiptHeuristicParser.parse(
            rawText = "Dinner 505.00",
            sourceType = "VOICE",
            memberNames = listOf("Yash", "Rahul")
        )
        assertEquals(505.0, voiceResult.totalAmount)
        assertEquals(50_500L, voiceResult.totalAmountPaise)

        // If Qwen returned 50500 instead of 505.00, normalizeLlmRupeeAmount scales it back to 505.0
        assertEquals(505.0, OfflineReceiptHeuristicParser.normalizeLlmRupeeAmount(50500.0, "Grand Total 505.00"))
        assertEquals(505.0, OfflineReceiptHeuristicParser.normalizeLlmRupeeAmount(505.0, "Grand Total 505.00"))
    }
}
