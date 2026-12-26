package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The owner is `me` throughout. */
class SharedTotalsTest {
    private val names = listOf("me", "laura", "ana", "luis").associateWith { it }
    private val group = Space("roma", "Roma", names)
    private val direct = Space(DIRECT_LEDGER_ID, "", names, local = LocalState(direct = true, owner = "me"))

    private fun book(vararg spaces: Space) = SharedBook("me", spaces.associateBy { it.id })

    /** [payer] puts down [cents] for [people], each the same. */
    private fun bought(
        id: String,
        payer: String,
        cents: Long,
        vararg people: String,
        date: String = "2026-08-01",
    ) = SharedExpense(id, id, cents, payer, equalShares(cents, people.toSet()), date = date)

    private fun paid(
        id: String,
        from: String,
        to: String,
        cents: Long,
        date: String = "2026-08-20",
    ) = SharedExpense(id, "", cents, from, mapOf(to to cents), settlement = true, date = date)

    private fun Space.with(vararg records: SharedExpense) = records.fold(this) { space, record -> space.save(record) }

    private fun List<SharedExpense>.ids() = map { it.id }

    // What is pending

    @Test
    fun `an empty book is settled, with everybody`() {
        listOf(book(), book(group, direct)).forEach {
            assertTrue(it.totals.dues.isEmpty())
            assertTrue(it.totals.pending.settled)
            assertEquals(Pending(), it.totals.inSpace("roma"))
            assertEquals(Pending(), it.totals.with("laura"))
        }
    }

    @Test
    fun `a debt each way is two, and paying one leaves the other as it was`() {
        val roma = group.with(bought("hotel", "me", 5_000, "laura"))
        val lent = direct.with(bought("taxi", "laura", 2_000, "me"))
        val before = book(roma, lent).totals
        assertEquals(listOf(5_000L, -2_000L), before.duesWith("laura").map { it.signed })
        assertEquals(Pending(5_000, 2_000), before.with("laura"))
        assertEquals(3_000L, before.with("laura").net)
        assertTrue(before.with("laura").bothWays)

        val due = before.duesWith("laura").single { it.direct }
        val after = book(roma, lent.save(due.payment.settle(1_000))).totals
        assertEquals(listOf(5_000L, -1_000L), after.duesWith("laura").map { it.signed })
        assertEquals(before.inSpace("roma"), after.inSpace("roma"))
        assertEquals(4_000L, after.pending.net)
    }

    @Test
    fun `the same owed each way comes to nothing and is not settled`() {
        val totals =
            book(
                group.with(bought("hotel", "me", 2_000, "laura")),
                direct.with(bought("taxi", "laura", 2_000, "me")),
            ).totals
        assertEquals(0L, totals.with("laura").net)
        assertFalse(totals.with("laura").settled)
        assertFalse(totals.pending.settled)
    }

    @Test
    fun `what a joint account holds is nobody's debt`() {
        val house =
            group
                .copy(id = "casa", isHouse = true)
                .save(HouseEntry(HouseKind.OPEN, "j", 84_000, "2026-08-01", "Joint"))
                .save(HouseEntry(HouseKind.ADVANCE, "j", 3_000, "2026-08-02", memberId = "laura"))
                .with(bought("gift", "laura", 4_200, "me"))
        assertEquals(Pending(outgoing = 4_200), book(house).totals.pending)
    }

    @Test
    fun `an archived space still counts, and is told apart`() {
        val old = group.with(bought("hotel", "me", 5_000, "laura")).local { copy(archived = true) }
        val totals = book(old, direct.with(bought("taxi", "me", 700, "ana"))).totals
        assertEquals(Pending(incoming = 5_700), totals.pending)
        assertEquals(Pending(incoming = 5_000), totals.archived)
        assertEquals(listOf(true, false), totals.dues.map { it.archived })
    }

    @Test
    fun `payments between other people are none of the owner's`() {
        val totals = book(group.with(bought("hotel", "laura", 5_000, "ana"))).totals
        assertEquals(1, group.with(bought("hotel", "laura", 5_000, "ana")).payments().size)
        assertTrue(totals.dues.isEmpty())
        assertTrue(totals.pending.settled)
    }

    @Test
    fun `the payment is with who the space proposes, not with who paid`() {
        // I owe Laura, Laura owes Ana the same: I pay Ana, and stand even with Laura.
        val totals = book(group.with(bought("x", "laura", 3_000, "me"), bought("y", "ana", 3_000, "laura"))).totals
        assertEquals(Payment("me", "ana", 3_000), totals.dues.single().payment)
        assertTrue(totals.with("laura").settled)
        assertEquals(Pending(outgoing = 3_000), totals.with("ana"))
    }

    @Test
    fun `linking two entries of one person moves their debts together and counts nothing twice`() {
        val other = Space("paris", "Paris", mapOf("me" to "me", "lau" to "Lau"))
        val apart = book(group.with(bought("x", "me", 5_000, "laura")), other.with(bought("y", "lau", 2_000, "me")))
        val linked = apart.link("lau", "laura")
        assertEquals(Pending(5_000, 2_000), linked.totals.with("laura"))
        assertEquals(Pending(), linked.totals.with("lau"))
        assertEquals(apart.totals.pending, linked.totals.pending)
        assertEquals(apart.totals.dues, linked.totals.dues)
        assertEquals(Pending(incoming = 5_000), linked.unlink("lau").totals.with("laura"))
        assertEquals(Pending(outgoing = 2_000), linked.unlink("lau").totals.with("lau"))
    }

    @Test
    fun `two entries of one person in the same space stay two payments`() {
        val space = direct.with(bought("x", "me", 5_000, "laura"), bought("y", "ana", 2_000, "me"))
        val totals = book(space).link("ana", "laura").totals
        assertEquals(2, totals.duesWith("laura").size)
        assertEquals(Pending(5_000, 2_000), totals.with("laura"))
    }

    @Test
    fun `outside a space, what one owes the owner never pays what the owner owes another`() {
        val totals = book(direct.with(bought("x", "me", 2_000, "ana"), bought("y", "luis", 2_000, "me"))).totals
        assertEquals(Pending(incoming = 2_000), totals.with("ana"))
        assertEquals(Pending(outgoing = 2_000), totals.with("luis"))
        assertEquals(Pending(2_000, 2_000), totals.pending)
        assertTrue(totals.dues.all { it.direct })
        assertEquals(2, totals.dues.distinctBy { it.key }.size)
    }

    @Test
    fun `an amount too large to add is refused, never wrapped`() {
        val huge = bought("x", "me", Long.MAX_VALUE, "laura")
        assertEquals(Long.MAX_VALUE, book(group.with(huge)).totals.pending.net)
        val twice = book(group.with(huge), direct.with(huge))
        assertThrows(ArithmeticException::class.java) { twice.totals }
        assertThrows(ArithmeticException::class.java) { group.with(huge, huge.copy(id = "y")).balances() }
        assertThrows(ArithmeticException::class.java) { Pending(outgoing = Long.MAX_VALUE) + Pending(outgoing = 1) }
    }

    // What one record does

    private val dinner = bought("dinner", "me", 12_000, "me", "laura", "ana", "luis")

    @Test
    fun `an expense for four is a quarter to the payer and three back`() {
        assertEquals(Effect(share = 3_000, change = 9_000), dinner.effectOn("me"))
        assertEquals(Effect(share = 3_000, change = -3_000), dinner.effectOn("laura"))
        assertEquals(Effect(0, 0), dinner.effectOn("nobody"))
        assertEquals(Effect(share = 0, change = 6_000), bought("gift", "me", 6_000, "ana", "luis").effectOn("me"))
    }

    @Test
    fun `money a shop gave back does the opposite`() {
        val back = dinner.copy(id = "back", refund = true)
        assertEquals(Effect(share = -3_000, change = -9_000), back.effectOn("me"))
        assertEquals(Effect(share = -3_000, change = 3_000), back.effectOn("laura"))
    }

    @Test
    fun `a payment is no share of anything, and moves both sides`() {
        val payment = paid("p", "laura", "me", 3_000)
        assertEquals(Effect(share = 0, change = 3_000), payment.effectOn("laura"))
        assertEquals(Effect(share = 0, change = -3_000), payment.effectOn("me"))
        assertEquals(Effect(0, 0), payment.effectOn("ana"))
    }

    @Test
    fun `what every record does adds up to where each person stands`() {
        val back = bought("back", "laura", 2_000, "me", "laura", "ana").copy(refund = true)
        val space = group.with(dinner, back, bought("gift", "ana", 101, "me", "luis"), paid("p", "luis", "me", 900))
        names.keys.forEach { who ->
            assertEquals(space.balances()[who], space.expenses.values.sumOf { it.effectOn(who).change })
            assertEquals(space.figures(who).share, space.expenses.values.sumOf { it.effectOn(who).share })
        }
    }

    @Test
    fun `figures take off what a shop gave back and ignore payments between people`() {
        val back = bought("back", "me", 2_000, "me", "laura", "ana", "luis").copy(refund = true)
        val space = group.with(dinner, back)
        assertEquals(SpaceFigures(paid = 10_000, share = 2_500), space.figures("me"))
        assertEquals(space.figures("me"), space.save(paid("p", "laura", "me", 2_500)).figures("me"))
        assertEquals(
            SpaceFigures(paid = 0, share = 2_500),
            space.save(paid("p", "laura", "me", 2_500)).figures("laura"),
        )
        assertEquals(SpaceFigures(0, 0), group.figures("me"))
    }

    // Paying

    @Test
    fun `a preview keeps the sign, stops at nothing, and hands back what is left over`() {
        val owed = Due("roma", Payment("laura", "me", 5_000), incoming = true)
        assertEquals(PaymentPreview(5_000, 5_000, 0, 0), owed.preview(0))
        assertEquals(PaymentPreview(5_000, 3_000, 2_000, 0), owed.preview(2_000))
        assertEquals(PaymentPreview(5_000, 0, 5_000, 0), owed.preview(5_000))
        assertEquals(PaymentPreview(5_000, 0, 5_000, 1_000), owed.preview(6_000))
        assertEquals(PaymentPreview(5_000, 0, 5_000, Long.MAX_VALUE - 5_000), owed.preview(Long.MAX_VALUE))
        val owing = Due("roma", Payment("me", "laura", 5_000), incoming = false)
        assertEquals(PaymentPreview(-5_000, -3_000, 2_000, 0), owing.preview(2_000))
        assertEquals(PaymentPreview(-5_000, 0, 5_000, 1_000), owing.preview(6_000))
        assertThrows(IllegalArgumentException::class.java) { owed.preview(-1) }
    }

    @Test
    fun `an expense nobody has paid back can go, and so can any payment`() {
        val payment = paid("p", "laura", "me", 3_000)
        assertTrue(group.with(dinner).settledBy(dinner).isEmpty())
        assertTrue(group.with(dinner, payment).settledBy(payment).isEmpty())
    }

    @Test
    fun `the payments that paid an expense back rest on it, latest first`() {
        val part = paid("p1", "laura", "me", 1_000, "2026-08-10")
        val rest = paid("p2", "laura", "me", 2_000, "2026-08-11")
        val ana = paid("p3", "ana", "me", 3_000, "2026-08-12")
        assertEquals(listOf("p3", "p2", "p1"), group.with(dinner, part, rest, ana).settledBy(dinner).ids())
    }

    @Test
    fun `an older expense already paid does not hold a new one that is not`() {
        val old = bought("old", "me", 5_000, "laura", date = "2026-07-01")
        val space = group.with(old, paid("p", "laura", "me", 5_000, "2026-07-02"), dinner)
        assertTrue(space.settledBy(dinner).isEmpty())
    }

    @Test
    fun `taking a refund back only holds when somebody was paid for it`() {
        val ticket = bought("ticket", "me", 6_000, "laura")
        val back = bought("back", "me", 2_000, "laura", date = "2026-08-15").copy(refund = true)
        val unpaid = group.with(ticket, back, paid("p", "laura", "me", 4_000))
        assertTrue(unpaid.settledBy(back).isEmpty())
        assertEquals(listOf("p"), unpaid.settledBy(ticket).ids())
        val returned =
            group.with(
                ticket,
                paid("p", "laura", "me", 6_000, "2026-08-10"),
                back,
                paid("q", "me", "laura", 2_000),
            )
        assertEquals(listOf("q"), returned.settledBy(back).ids())
    }

    @Test
    fun `of several payments only the ones that rest on the expense are named`() {
        val old = bought("old", "me", 5_000, "laura", date = "2026-07-01")
        val trip = bought("trip", "me", 3_000, "laura")
        val ana = bought("other", "me", 4_000, "ana", date = "2026-07-01")
        val space =
            group.with(
                old,
                paid("p-old", "laura", "me", 5_000, "2026-07-02"),
                ana,
                paid("p-ana", "ana", "me", 4_000, "2026-07-03"),
                trip,
                paid("p-trip", "laura", "me", 3_000),
            )
        assertEquals(listOf("p-trip"), space.settledBy(trip).ids())
    }

    @Test
    fun `an old payment does not hold a debt that was only offset`() {
        val old = bought("old", "me", 5_000, "laura", date = "2026-07-01")
        val hers = bought("hers", "laura", 2_000, "me", date = "2026-07-10")
        val mine = bought("mine", "me", 2_000, "laura")
        val space = group.with(old, paid("p", "laura", "me", 5_000, "2026-07-02"), hers, mine)
        assertTrue(space.settledBy(mine).isEmpty())
    }

    @Test
    fun `a payment still rests on its expense after the one who paid is owed something else`() {
        val taxi = bought("taxi", "me", 5_000, "laura")
        val hers = bought("hers", "laura", 10_000, "me", date = "2026-08-25")
        val space = group.with(taxi, paid("p", "laura", "me", 5_000), hers)
        assertEquals(listOf("p"), space.settledBy(taxi).ids())
    }

    @Test
    fun `outside a space, paying one person never rests on a debt with another`() {
        val space =
            direct.with(
                bought("x", "me", 2_000, "ana"),
                bought("y", "luis", 2_000, "me"),
                bought("z", "laura", 2_000, "me"),
                paid("p", "me", "luis", 2_000),
            )
        assertTrue(space.settledBy(space.expenses.getValue("z")).isEmpty())
        assertEquals(listOf("p"), space.settledBy(space.expenses.getValue("y")).ids())
    }

    // The last thing that happened

    @Test
    fun `the last activity is the latest day, whatever was written last`() {
        assertNull(group.lastActivity())
        val late = bought("late", "me", 100, "ana", date = "2026-09-02")
        val space = group.with(late, dinner)
        assertEquals(Activity(late.day, ActivityKind.EXPENSE), space.lastActivity())
        assertEquals(ActivityKind.REFUND, group.with(late.copy(refund = true)).lastActivity()?.kind)
        assertEquals(
            ActivityKind.PAYMENT,
            space.save(paid("p", "ana", "me", 100, "2026-09-03")).lastActivity()?.kind,
        )
    }

    @Test
    fun `setting a joint account up is not activity, and using it is`() {
        val opened =
            group
                .save(HouseEntry(HouseKind.OPEN, "j", 100, "2026-10-01", "Joint"))
                .save(HouseEntry(HouseKind.BUDGET, "j", 100, "2026-10-05"))
        assertNull(opened.lastActivity())
        assertEquals(ActivityKind.EXPENSE, opened.with(dinner).lastActivity()?.kind)
        val used = opened.with(dinner).save(HouseEntry(HouseKind.EXPENSE, "j", 100, "2026-10-02"))
        assertEquals(Activity(LocalDate.parse("2026-10-02"), ActivityKind.JOINT), used.lastActivity())
    }
}
