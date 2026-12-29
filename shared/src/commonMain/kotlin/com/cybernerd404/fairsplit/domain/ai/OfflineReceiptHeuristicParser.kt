package com.cybernerd404.fairsplit.domain.ai

import com.cybernerd404.fairsplit.domain.model.AiExpenseParseResult
import com.cybernerd404.fairsplit.domain.model.AiExpenseSplit
import kotlin.math.abs
import kotlin.math.roundToLong

object OfflineReceiptHeuristicParser {

    private val IGNORE_MERCHANT_KEYWORDS = setOf(
        "tax", "invoice", "receipt", "bill", "cash", "memo", "welcome",
        "gstin", "gst", "tin", "fssai", "cin", "tel", "phone", "order",
        "table", "token", "date", "time", "duplicate", "original", "customer"
    )

    private val IGNORE_AMOUNT_LINE_KEYWORDS = setOf(
        "gstin", "fssai", "hsn", "sac", "cin", "tin", "invoice", "bill no",
        "order no", "phone", "tel", "mob", "upi", "ref", "txn", "date",
        "time", "total qty", "total items", "total item", "total savings",
        "total discount", "total gst", "total tax", "total cgst", "total sgst",
        "you saved"
    )

    // Ordered from highest specificity/priority (final payable total) to lowest (subtotal)
    private val TOTAL_KEYWORDS = listOf(
        "bill total (rounded)",
        "rounded total",
        "grand total",
        "net payable",
        "amount payable",
        "total payable",
        "net amount",
        "final total",
        "bill total",
        "total amount",
        "amount due",
        "total due",
        "balance due",
        "total",
        "subtotal",
        "sub total"
    )

    fun parse(
        rawText: String,
        sourceType: String = "RECEIPT",
        memberNames: List<String> = emptyList()
    ): AiExpenseParseResult {
        val cleanText = rawText.trim()
        if (cleanText.isBlank()) {
            return fallbackEmptyResult(memberNames)
        }

        return if (sourceType.equals("VOICE", ignoreCase = true) || !cleanText.contains("\n")) {
            parseVoicePhrase(cleanText, memberNames)
        } else {
            parseReceiptOcr(cleanText, memberNames)
        }
    }

    private fun parseVoicePhrase(text: String, memberNames: List<String>): AiExpenseParseResult {
        // e.g. "Dinner 1200", "Dinner with Rahul 850.50", "350 for Uber paid by Yash"
        val paidByRegex = Regex("""(?:paid by|by)\s+([A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE)
        val paidByMatch = paidByRegex.find(text)
        val extractedPayer = paidByMatch?.groupValues?.get(1)?.trim()

        val matchedPayer = if (!extractedPayer.isNullOrBlank()) {
            memberNames.firstOrNull { it.equals(extractedPayer, ignoreCase = true) }
                ?: memberNames.firstOrNull { it.contains(extractedPayer, ignoreCase = true) }
        } else null

        // Strip "paid by..." before extracting amount
        val cleanedForAmount = text.replace(paidByRegex, "")

        // Extract amount (supports ₹/rs/inr or bare number)
        val amountRegex = Regex("""(?:₹|rs\.?|inr|\$)?\s*([0-9]+(?:[.,][0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
        val amountMatches = amountRegex.findAll(cleanedForAmount).toList()

        val amountPaise: Long
        val description: String

        if (amountMatches.isNotEmpty()) {
            val lastMatch = amountMatches.last() // Often amount is at the end: "Dinner 1200"
            val numStr = lastMatch.groupValues[1].replace(",", ".")
            val parsedAmount = numStr.toDoubleOrNull() ?: 0.0
            amountPaise = (parsedAmount * 100.0).roundToLong()

            val textWithoutAmount = cleanedForAmount.removeRange(lastMatch.range)
                .replace(Regex("""\b(for|with|and|at|rs|inr)\b""", RegexOption.IGNORE_CASE), " ")
                .trim()
                .replace(Regex("""\s+"""), " ")

            description = textWithoutAmount.ifBlank { "Voice Expense" }.replaceFirstChar { it.uppercase() }
        } else {
            amountPaise = 0L
            description = text.replaceFirstChar { it.uppercase() }
        }

        val splits = distributePaiseEqually(amountPaise, memberNames)

        return AiExpenseParseResult(
            description = description,
            totalAmount = amountPaise / 100.0,
            totalAmountPaise = amountPaise,
            paidByName = matchedPayer,
            splits = splits,
            isOfflineFallback = true
        )
    }

    private fun parseReceiptOcr(text: String, memberNames: List<String>): AiExpenseParseResult {
        val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }

        val merchantName = extractMerchant(lines)
        val amountPaise = extractTotalAmount(lines)
        val paidByName = extractPayer(lines, memberNames)

        val splits = distributePaiseEqually(amountPaise, memberNames)

        return AiExpenseParseResult(
            description = merchantName.ifBlank { "Receipt Expense" },
            totalAmount = amountPaise / 100.0,
            totalAmountPaise = amountPaise,
            paidByName = paidByName,
            splits = splits,
            isOfflineFallback = true
        )
    }

    private fun extractMerchant(lines: List<String>): String {
        for (line in lines.take(5)) {
            val lower = line.lowercase()
            // Skip lines with dates or numbers only
            if (line.any { it.isDigit() } && line.length < 10) continue
            if (line.contains("/") || line.contains("-") && line.any { it.isDigit() }) continue
            if (IGNORE_MERCHANT_KEYWORDS.any { lower.contains(it) }) continue
            if (line.length in 3..40) {
                // Strip special trailing chars
                return line.trim(',', '.', ':', '-', '*', '#')
            }
        }
        return lines.firstOrNull()?.take(30) ?: "Receipt Expense"
    }

    private fun extractTotalAmount(lines: List<String>): Long {
        extractKeywordTotalPaise(lines)?.let { return it }

        // Pass 2: Look for reasonable positive amounts near the bottom half,
        // strongly preferring decimal currency values over bare integer IDs/counts.
        val decimalCandidates = mutableListOf<Long>()
        val integerCandidates = mutableListOf<Long>()
        val bottomLines = lines.takeLast(lines.size.coerceAtMost(15))

        for (line in bottomLines) {
            val lower = line.lowercase()
            if (IGNORE_AMOUNT_LINE_KEYWORDS.any { lower.contains(it) }) continue
            // Skip balance 0.00 / change lines
            if (lower.contains("balance") && !lower.contains("due")) continue

            for (candidate in extractPositiveNumbers(line)) {
                if (candidate.hasDecimal && candidate.value in 1.0..500_000.0) {
                    decimalCandidates.add((candidate.value * 100.0).roundToLong())
                } else if (!candidate.hasDecimal && candidate.value in 1.0..50_000.0) {
                    integerCandidates.add((candidate.value * 100.0).roundToLong())
                }
            }
        }

        return decimalCandidates.maxOrNull() ?: integerCandidates.maxOrNull() ?: 0L
    }

    fun extractKeywordTotalPaiseFromReceipt(rawText: String): Long? {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        return extractKeywordTotalPaise(lines)
    }

    fun extractTotalAmountPaiseFromReceipt(rawText: String): Long {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }
        return extractTotalAmount(lines)
    }

    /**
     * Checks whether a candidate rupee amount actually appears in [rawText]
     * (preventing LLM hallucinations like 1200000 from passing through unverified).
     */
    fun isAmountGroundedInText(amountRupees: Double, rawText: String): Boolean {
        if (amountRupees <= 0.0 || amountRupees > 500_000.0) return false
        val numbersInText = rawText.lines()
            .flatMap { extractPositiveNumbers(it) }
            .map { it.value }
        return numbersInText.any { abs(it - amountRupees) <= 1.0 }
    }

    /**
     * Guards against offline LLMs stripping decimal points or returning paise/cents
     * in the rupee field (e.g., "505.00" -> 50500). If [candidateRupees] is ~100x
     * a rupee number grounded in [rawText] and [candidateRupees] itself does not
     * appear as an explicit decimal/keyword currency amount in [rawText], scales it
     * back down by 100x (50500 -> 505.0).
     */
    fun normalizeLlmRupeeAmount(candidateRupees: Double, rawText: String): Double {
        if (candidateRupees <= 0.0) return 0.0
        val numbersInText = rawText.lines()
            .flatMap { extractPositiveNumbers(it) }
        val directGrounded = numbersInText.any { abs(it.value - candidateRupees) <= 0.5 }
        val rescaled = candidateRupees / 100.0
        if (candidateRupees >= 100.0 && rescaled >= 1.0) {
            val rescaledGrounded = numbersInText.any { abs(it.value - rescaled) <= 0.05 }
            if (rescaledGrounded && !directGrounded) {
                return rescaled
            }
            // Even if an integer 50500 matched some non-decimal artifact, prefer an exact decimal match like 505.00
            val exactDecimalRescaled = numbersInText.any { it.hasDecimal && abs(it.value - rescaled) <= 0.05 }
            val exactDecimalDirect = numbersInText.any { it.hasDecimal && abs(it.value - candidateRupees) <= 0.05 }
            if (exactDecimalRescaled && !exactDecimalDirect) {
                return rescaled
            }
        }
        return candidateRupees
    }

    private data class ParsedNumber(val value: Double, val hasDecimal: Boolean)

    private fun extractKeywordTotalPaise(lines: List<String>): Long? {
        // Pass 1: Look for explicit TOTAL keywords in priority order
        for (keyword in TOTAL_KEYWORDS) {
            for (line in lines.asReversed()) {
                val lower = line.lowercase()
                if (IGNORE_AMOUNT_LINE_KEYWORDS.any { lower.contains(it) }) continue
                if (lower.contains(keyword)) {
                    val numbers = extractPositiveNumbers(line)
                    val preferred = numbers.lastOrNull { it.hasDecimal && it.value > 0.0 }
                        ?: numbers.lastOrNull { it.value > 0.0 }
                    if (preferred != null && preferred.value in 0.01..500_000.0) {
                        return (preferred.value * 100.0).roundToLong()
                    }
                }
            }
        }
        return null
    }

    private fun extractPositiveNumbers(line: String): List<ParsedNumber> {
        // Thousands groups MUST end in 3 digits (1,250 or 1,23,456), while trailing ,dd (505,00) is a decimal comma!
        val regex = Regex(
            """(?:^|[\s:₹$])(?:₹|rs\.?|inr|\$)?\s*([0-9]{1,3}(?:,[0-9]{2})*,[0-9]{3}|[0-9]{1,6})([.,][0-9]{1,2})?(?=$|\s|[^0-9A-Za-z.,-])""",
            RegexOption.IGNORE_CASE
        )
        return regex.findAll(line).mapNotNull { match ->
            val intPart = match.groupValues[1].replace(",", "")
            val decPart = match.groupValues[2].replace(",", ".")
            val fullStr = intPart + decPart
            val value = fullStr.toDoubleOrNull() ?: return@mapNotNull null
            ParsedNumber(value = value, hasDecimal = decPart.isNotEmpty())
        }.toList()
    }

    private fun extractPayer(lines: List<String>, memberNames: List<String>): String? {
        if (memberNames.isEmpty()) return null
        val fullText = lines.joinToString(" ")
        for (name in memberNames) {
            if (fullText.contains(name, ignoreCase = true)) {
                return name
            }
        }
        return null
    }

    /**
     * Strictly distributes paise among members, ensuring:
     * sum(splits.amountPaise) == totalAmountPaise (no 1-paise discrepancy).
     */
    fun distributePaiseEqually(totalPaise: Long, memberNames: List<String>): List<AiExpenseSplit> {
        if (memberNames.isEmpty() || totalPaise <= 0L) {
            return emptyList()
        }

        val count = memberNames.size
        val perPerson = totalPaise / count
        var remainder = (totalPaise % count).toInt()

        val splits = mutableListOf<AiExpenseSplit>()
        for (member in memberNames) {
            val extra = if (remainder > 0) {
                remainder--
                1L
            } else 0L
            val memberPaise = perPerson + extra
            splits.add(
                AiExpenseSplit(
                    memberName = member,
                    amount = memberPaise / 100.0
                )
            )
        }

        // Double check paise sum conservation
        val calculatedSum = splits.sumOf { (it.amount * 100.0).roundToLong() }
        val diff = totalPaise - calculatedSum
        if (diff != 0L && splits.isNotEmpty()) {
            val first = splits[0]
            val adjustedPaise = ((first.amount * 100.0).roundToLong() + diff)
            splits[0] = first.copy(amount = adjustedPaise / 100.0)
        }

        return splits
    }

    private fun fallbackEmptyResult(memberNames: List<String>): AiExpenseParseResult =
        AiExpenseParseResult(
            description = "Expense",
            totalAmount = 0.0,
            totalAmountPaise = 0L,
            paidByName = memberNames.firstOrNull(),
            splits = emptyList(),
            isOfflineFallback = true
        )
}
