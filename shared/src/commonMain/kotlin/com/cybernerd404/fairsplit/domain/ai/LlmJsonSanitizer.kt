package com.cybernerd404.fairsplit.domain.ai

/**
 * Extracts and sanitizes a JSON object from LLM output that may include markdown code fences
 * (e.g. ```json ... ```) or surrounding prose.
 */
object LlmJsonSanitizer {
    fun extractJson(rawText: String): String? {
        val trimmed = rawText.trim()
        val withoutFences = trimmed
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val start = withoutFences.indexOf('{')
        val end = withoutFences.lastIndexOf('}')
        if (start != -1 && end != -1 && end > start) {
            return withoutFences.substring(start, end + 1)
        }
        return null
    }
}
