package com.cybernerd404.fairsplit.data.utils

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UuidUtilsTest {
    @Test
    fun generateUuidV4_producesValidUuid() {
        val id1 = generateUuidV4()
        val id2 = generateUuidV4()
        assertTrue(isValidUuid(id1), "Generated UUID $id1 must be valid")
        assertTrue(isValidUuid(id2), "Generated UUID $id2 must be valid")
        assertTrue(id1 != id2, "Generated UUIDs must be unique")
    }

    @Test
    fun isValidUuid_rejectsLegacyCustomIds() {
        assertFalse(isValidUuid("epic_shop_4362"))
        assertFalse(isValidUuid("exp_dinner_1234"))
        assertFalse(isValidUuid(""))
        assertFalse(isValidUuid(null))
        assertTrue(isValidUuid("99c2f4d0-9248-4bba-9943-bd4b3fa5df30"))
    }
}
