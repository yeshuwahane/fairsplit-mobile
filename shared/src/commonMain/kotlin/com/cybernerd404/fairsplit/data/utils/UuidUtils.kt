package com.cybernerd404.fairsplit.data.utils

import kotlin.random.Random

private val UUID_REGEX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

fun isValidUuid(value: String?): Boolean {
    if (value.isNullOrBlank()) return false
    return UUID_REGEX.matches(value.trim())
}

fun generateUuidV4(): String {
    val bytes = Random.nextBytes(16)
    bytes[6] = ((bytes[6].toInt() and 0x0F) or 0x40).toByte() // version 4
    bytes[8] = ((bytes[8].toInt() and 0x3F) or 0x80).toByte() // variant 1

    val hex = CharArray(36)
    val digits = "0123456789abcdef"
    var charIdx = 0
    for (i in 0 until 16) {
        if (i == 4 || i == 6 || i == 8 || i == 10) {
            hex[charIdx++] = '-'
        }
        val b = bytes[i].toInt() and 0xFF
        hex[charIdx++] = digits[b ushr 4]
        hex[charIdx++] = digits[b and 0x0F]
    }
    return hex.concatToString()
}
