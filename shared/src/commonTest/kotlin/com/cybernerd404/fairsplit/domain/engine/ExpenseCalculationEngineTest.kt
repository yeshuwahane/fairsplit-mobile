package com.cybernerd404.fairsplit.domain.engine

import com.cybernerd404.fairsplit.domain.model.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ExpenseCalculationEngineTest {

    private fun member(id: String, name: String, isMe: Boolean = false) = Member(
        id = id,
        name = name,
        avatarInitials = name.take(2).uppercase(),
        isCurrentUser = isMe
    )

    @Test
    fun split100RupeesAmong3Members_conservesExact10000Paise() {
        val alice = member("u1", "Alice", isMe = true)
        val bob = member("u2", "Bob")
        val charlie = member("u3", "Charlie")
        val members = listOf(alice, bob, charlie)

        // Integer paise split check
        val paiseShares = Money.splitEqually(totalPaise = 10_000L, participantCount = 3)
        assertEquals(listOf(3334L, 3333L, 3333L), paiseShares)
        assertEquals(10_000L, paiseShares.sum())

        // Engine equal shares check
        val shares = ExpenseCalculationEngine.calculateEqualShares(100.0, members)
        assertEquals(3, shares.size)
        assertEquals(33.34, shares[0].shareAmount)
        assertEquals(33.33, shares[1].shareAmount)
        assertEquals(33.33, shares[2].shareAmount)
        assertEquals(10_000L, shares.sumOf { Money.toPaise(it.shareAmount) })
    }

    @Test
    fun multiPayerMultiExpense_balancesSumToZeroAndSettlementsAreMinimal() {
        val a = member("u_a", "A", isMe = true)
        val b = member("u_b", "B")
        val c = member("u_c", "C")
        val members = listOf(a, b, c)

        val exp1Shares = ExpenseCalculationEngine.calculateEqualShares(1200.0, members)
        val exp2Shares = ExpenseCalculationEngine.calculateEqualShares(600.0, members)

        val exp1 = Expense(
            id = "e1",
            epicId = "epic_1",
            epicName = "Trip",
            title = "Hotel",
            amount = 1200.0,
            paidBy = a,
            participants = members,
            date = "Today",
            category = ExpenseCategory.STAY,
            shares = exp1Shares,
            yourShare = 400.0,
            yourBalanceImpact = 800.0,
            createdBy = a,
            createdAtTime = "10:00 AM"
        )
        val exp2 = Expense(
            id = "e2",
            epicId = "epic_1",
            epicName = "Trip",
            title = "Cab",
            amount = 600.0,
            paidBy = b,
            participants = members,
            date = "Today",
            category = ExpenseCategory.TRAVEL,
            shares = exp2Shares,
            yourShare = 200.0,
            yourBalanceImpact = -200.0,
            createdBy = b,
            createdAtTime = "11:00 AM"
        )

        val updatedMembers = ExpenseCalculationEngine.calculateMemberBalances(members, listOf(exp1, exp2))
        val byId = updatedMembers.associateBy { it.id }

        // A paid 1200, owed 600 -> +600; B paid 600, owed 600 -> 0; C paid 0, owed 600 -> -600
        assertEquals(60_000L, Money.toPaise(byId.getValue("u_a").balance))
        assertEquals(0L, Money.toPaise(byId.getValue("u_b").balance))
        assertEquals(-60_000L, Money.toPaise(byId.getValue("u_c").balance))

        // Zero-sum invariant across all members
        val netSumPaise = updatedMembers.sumOf { Money.toPaise(it.balance) }
        assertEquals(0L, netSumPaise)

        // Minimal debt simplification: single transfer C -> A for ₹600
        val settlements = ExpenseCalculationEngine.calculateSettlements(updatedMembers)
        assertEquals(1, settlements.size)
        assertEquals("u_c", settlements[0].fromMember.id)
        assertEquals("u_a", settlements[0].toMember.id)
        assertEquals(60_000L, Money.toPaise(settlements[0].amount))
    }

    @Test
    fun asymmetricExpensesWithRemainders_conservesNetZeroBalanceAndSettlementSum() {
        val m1 = member("m1", "Yash", isMe = true)
        val m2 = member("m2", "Rahul")
        val m3 = member("m3", "Aman")
        val m4 = member("m4", "Priya")
        val all = listOf(m1, m2, m3, m4)

        val exp1 = Expense(
            id = "e1", epicId = "g1", epicName = "Trip", title = "Snacks",
            amount = 100.0, paidBy = m1, participants = listOf(m1, m2, m3),
            date = "Today", category = ExpenseCategory.FOOD,
            shares = ExpenseCalculationEngine.calculateEqualShares(100.0, listOf(m1, m2, m3)),
            yourShare = 33.34, yourBalanceImpact = 66.66, createdBy = m1, createdAtTime = "1 PM"
        )
        val exp2 = Expense(
            id = "e2", epicId = "g1", epicName = "Trip", title = "Auto",
            amount = 50.0, paidBy = m2, participants = listOf(m2, m3, m4),
            date = "Today", category = ExpenseCategory.TRAVEL,
            shares = ExpenseCalculationEngine.calculateEqualShares(50.0, listOf(m2, m3, m4)),
            yourShare = 0.0, yourBalanceImpact = 0.0, createdBy = m2, createdAtTime = "2 PM"
        )

        val balances = ExpenseCalculationEngine.calculateMemberBalances(all, listOf(exp1, exp2))
        assertEquals(0L, balances.sumOf { Money.toPaise(it.balance) })

        val settlements = ExpenseCalculationEngine.calculateSettlements(balances)
        val settledInflow = settlements.filter { it.toMember.id == "m1" }.sumOf { Money.toPaise(it.amount) }
        val m1NetPaise = Money.toPaise(balances.first { it.id == "m1" }.balance)
        assertTrue(m1NetPaise > 0L)
        assertEquals(m1NetPaise, settledInflow)
    }
}
