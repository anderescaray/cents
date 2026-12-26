package io.github.anderescaray.cents.shared

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.Household
import io.github.anderescaray.cents.ui.theme.CentsTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** What a movement of the bank's can be, over a real store, once in each language the app speaks. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class SharedMovementTest(
    private val language: String,
) : SharedSplitEditorHarness() {
    private lateinit var restorer: StateRestorationTester

    private fun show(
        movement: Transaction,
        open: Boolean = false,
    ) {
        RuntimeEnvironment.setQualifiers("$language-w411dp-h2000dp")
        val shown = mutableStateOf(movement)
        restorer = StateRestorationTester(rule)
        restorer.setContent { CentsTheme { ShareMovementContent(shown.value, vm, open) } }
        rule.waitForIdle()
    }

    /** The chip, which is worded by the way the money went. */
    private fun open(movement: Transaction) {
        show(movement)
        press(if (movement.kind == TransactionKind.EXPENSE) R.string.sh_split else R.string.people_received_chip)
    }

    /** Ana owes [cents] to the owner outside any space; less than nothing, the owner owes her. */
    private fun directWithAna(cents: Long) =
        runBlocking {
            store.edit { it.withDirectPeople(mapOf("ana" to "Ana"), "Me") }
            val debt =
                if (cents > 0L) {
                    SharedExpense("d", "Taxi", cents, self, mapOf("ana" to cents))
                } else {
                    SharedExpense("d", "Taxi", -cents, "ana", mapOf(self to -cents))
                }
            store.update(DIRECT_LEDGER_ID) { it.save(debt) }
        }

    private fun inTrip(expense: SharedExpense) = runBlocking { store.update(TRIP) { it.save(expense) } }

    /** In English the chip under the sheet says the same words. */
    private fun split() = pressLast(text(R.string.sh_movement_split))

    private fun awaitLink(movement: Transaction) = await { linkOf(movement) != null }

    @Test
    fun `naming a person writes nothing, and the review says where it leaves things`() {
        val paid = movement(3_000L)
        open(paid)
        press(R.string.sh_movement_gave)
        press("Luis")
        assertNull(linkOf(paid))
        assertEquals(0L, book().directBalanceWith("luis"))

        press(R.string.sh_movement_link)
        awaitLink(paid)
        assertEquals(3_000L, book().directBalanceWith("luis"))
        assertTrue(trip().expenses.isEmpty())
    }

    @Test
    fun `money received can be borrowed, under the words that are chosen`() {
        val got = movement(3_000L, TransactionKind.INCOME, note = "")
        open(got)
        press(R.string.sh_movement_received)
        press("Ana")
        rule.onNodeWithTag(LOAN_CONCEPT_TAG).performTextInput("Rent")
        press(R.string.sh_movement_link)
        awaitLink(got)
        assertEquals(-3_000L, book().directBalanceWith("ana"))
        val written =
            book()
                .spaces
                .getValue(DIRECT_LEDGER_ID)
                .expenses.values
                .single()
        assertEquals("Rent", written.title)
    }

    @Test
    fun `more than what is pending is neither a payment nor a loan`() {
        directWithAna(2_000L)
        val got = movement(3_000L, TransactionKind.INCOME)
        open(got)
        press(R.string.sh_movement_received)
        press("Ana")
        assertTrue(shown(text(R.string.sh_movement_too_much)))
        assertFalse(shown(text(R.string.sh_movement_borrowed)))
        assertFalse(shown(text(R.string.sh_movement_paid_back)))
        press(R.string.sh_movement_someone_else)
        assertTrue(shown(text(R.string.sh_movement_from_whom)))
        assertNull(linkOf(got))
        assertEquals(2_000L, book().directBalanceWith("ana"))
    }

    @Test
    fun `picking what it pays writes nothing by itself`() {
        directWithAna(5_000L)
        val got = movement(3_000L, TransactionKind.INCOME)
        open(got)
        press(R.string.sh_movement_received)
        pressLast("Ana")
        assertTrue(shown(text(R.string.sh_movement_paid_back)))
        assertFalse(shown(text(R.string.sh_movement_borrowed)))
        press(R.string.sh_editor_individual)
        assertNull(linkOf(got))
        assertEquals(5_000L, book().directBalanceWith("ana"))
    }

    @Test
    fun `somebody added is on the list and has been given nothing`() {
        val paid = movement(3_000L)
        open(paid)
        press(R.string.sh_movement_gave)
        press(R.string.sh_editor_add_person)
        rule.onNodeWithTag(NEW_PERSON_TAG).performTextInput("Marta")
        press(R.string.sh_editor_add)
        await { shown("Marta") && book().contacts().any { it.name == "Marta" } }
        assertTrue(shown(text(R.string.sh_movement_to_whom)))
        assertNull(linkOf(paid))
    }

    @Test
    fun `a space is told the words that are typed and never the note`() {
        val paid = movement(12_000L)
        open(paid)
        split()
        press("Lisbon")
        rule.onNodeWithText(text(R.string.sh_editor_save_movement)).assertIsNotEnabled()
        rule.onNodeWithTag(EXPENSE_TITLE_TAG).performTextInput("Dinner")
        press(R.string.sh_editor_save_movement)
        awaitLink(paid)
        val written = trip().expenses.values.single()
        assertEquals("Dinner", written.title)
        assertEquals(trip().members.keys.associateWith { 3_000L }, written.shares)
        assertEquals(paid.date, written.day)
        assertFalse("BANK" in trip().toString())
    }

    @Test
    fun `the note is used when it is asked for`() {
        val paid = movement(12_000L)
        open(paid)
        split()
        press("Lisbon")
        press(R.string.sh_editor_use_note, "BANK 1234")
        rule.onNodeWithTag(EXPENSE_TITLE_TAG).assertTextEquals("BANK 1234")
    }

    @Test
    fun `outside a space it is split on this phone alone`() {
        val paid = movement(6_000L)
        open(paid)
        split()
        press(R.string.sh_editor_individual)
        rule.onNodeWithTag(EXPENSE_TITLE_TAG).assertTextEquals("BANK 1234")
        rule.onNodeWithText(text(R.string.sh_editor_save_movement)).assertIsNotEnabled()
        // The bank said the day and there is no category, so there is nothing more to choose.
        rule.onNodeWithTag(EDITOR_MORE_TAG).assertDoesNotExist()
        pressLast("Ana")
        pressLast("Luis")
        press(R.string.sh_editor_save_movement)
        awaitLink(paid)
        assertEquals(DIRECT_LEDGER_ID, linkOf(paid)?.spaceId)
        assertEquals(2_000L, book().directBalanceWith("ana"))
        assertEquals(2_000L, book().directBalanceWith("luis"))
        assertTrue(trip().expenses.isEmpty())
    }

    @Test
    fun `what was written by hand is looked at before it is tied`() {
        inTrip(SharedExpense("e", "Hotel", 12_000L, self, equalShares(12_000L, setOf(self, "ana")), date = "$today"))
        val paid = movement(12_000L)
        open(paid)
        press(R.string.sh_movement_existing)
        press("Hotel")
        assertNull(linkOf(paid))
        press(R.string.sh_movement_link)
        awaitLink(paid)
        assertEquals("e", linkOf(paid)?.recordId)
        assertEquals(1, trip().expenses.size)
    }

    @Test
    fun `money that came in is never offered a shop refund or a purchase`() {
        val shares = equalShares(3_000L, setOf(self, "ana"))
        inTrip(SharedExpense("r", "Shoes", 3_000L, self, shares, date = "$today", refund = true))
        inTrip(SharedExpense("p", "Lunch", 3_000L, self, shares, date = "$today"))
        open(movement(3_000L, TransactionKind.INCOME))
        assertTrue(shown(text(R.string.sh_movement_received)))
        assertFalse(shown(text(R.string.sh_movement_existing)))
    }

    @Test
    fun `an advance goes to the household it was chosen in`() {
        val opened =
            HouseEntry(
                kind = HouseKind.OPEN,
                accountId = "j",
                cents = 0L,
                date = "$today",
                name = "Joint",
                memberId = self,
            )
        runBlocking { store.update(TRIP) { it.copy(household = Household(listOf(opened))) } }
        val paid = movement(4_000L)
        open(paid)
        press(R.string.sh_as_deposit)
        assertNull(linkOf(paid))
        press(R.string.sh_movement_link)
        awaitLink(paid)
        val entry = trip().household.entries.single { it.kind == HouseKind.DEPOSIT }
        assertEquals(4_000L, entry.cents)
        assertEquals("j", entry.accountId)
    }

    @Test
    fun `a return is suggested, and ignoring it is remembered`() {
        directWithAna(3_000L)
        val got = movement(3_000L, TransactionKind.INCOME, note = "BIZUM ANA LUIS")
        show(got)
        val question = text(R.string.sh_movement_is_return, "Ana")
        await { shown(question) }
        press(R.string.sh_movement_review)
        assertNull(linkOf(got))
        press(R.string.sh_movement_ignore)
        await { !shown(question) }
        assertTrue(got.id in book().settings.dismissed)
        assertNull(linkOf(got))
    }

    @Test
    fun `several possible returns are listed and none is chosen`() {
        directWithAna(3_000L)
        inTrip(SharedExpense("e", "Hotel", 6_000L, self, equalShares(6_000L, setOf(self, "luis"))))
        val got = movement(3_000L, TransactionKind.INCOME, note = "BIZUM ANA LUIS")
        show(got)
        await { shown(text(R.string.sh_movement_are_returns)) }
        assertTrue(shown("Ana") && shown("Luis"))
        assertNull(linkOf(got))
    }

    @Test
    fun `unlinking keeps both, and removing keeps the movement`() {
        val paid = tied()
        show(paid, open = true)
        press(R.string.sh_movement_unlink)
        await { linkOf(paid) == null }
        assertEquals(1, trip().expenses.size)

        runBlocking { ledger.attach(paid.id, TRIP, "e") }
        await { vm.links.value.containsValue(paid.id) }
        press(text(R.string.sh_shared_with, "Lisbon"))
        press(R.string.sh_unshare)
        assertEquals(1, trip().expenses.size)
        press(R.string.sh_remove_member)
        await { trip().expenses.isEmpty() }
        assertNotNull(runBlocking { db.transactionDao().findById(paid.id) })
    }

    @Test
    fun `an amount that is no longer the bank's is said`() {
        val paid = tied()
        val edited = paid.copy(amount = paid.amount.copy(minorUnits = 11_000L))
        show(edited, open = true)
        val said = text(R.string.sh_movement_differs, euros(12_000L), euros(11_000L))
        await { shown(said) }
    }

    @Test
    fun `a turned phone comes back to the same step with what was typed`() {
        val paid = movement(12_000L)
        open(paid)
        split()
        press("Lisbon")
        rule.onNodeWithTag(EXPENSE_TITLE_TAG).performTextReplacement("Dinner")
        restorer.emulateSavedInstanceStateRestore()
        rule.onNodeWithTag(EXPENSE_TITLE_TAG).assertTextContains("Dinner")
        assertNull(linkOf(paid))
    }

    private fun tied(): Transaction {
        inTrip(SharedExpense("e", "Hotel", 12_000L, self, equalShares(12_000L, setOf(self, "ana")), date = "$today"))
        return movement(12_000L).also { paid -> runBlocking { ledger.attach(paid.id, TRIP, "e") } }
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages() = listOf("en", "es")
    }
}
