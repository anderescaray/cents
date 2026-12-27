package io.github.anderescaray.cents.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.data.local.category
import io.github.anderescaray.cents.data.local.entity.TransactionEntity
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.medium
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.Instant
import java.time.LocalDate

/** The one split editor over a real store, once in each language the app speaks. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class SharedSplitEditorTest(
    private val language: String,
) : SharedSplitEditorHarness() {
    private var open by mutableStateOf(true)

    private fun show(
        editing: String? = null,
        paid: Boolean = false,
        save: ((ExpenseDraft) -> Unit)? = null,
    ) {
        RuntimeEnvironment.setQualifiers("$language-w411dp-h2000dp")
        val restoration = StateRestorationTester(rule)
        restorer = restoration
        restoration.setContent {
            CentsTheme {
                val book by vm.book.collectAsStateWithLifecycle()
                val space = book?.spaces?.get(TRIP)
                if (open && space != null) {
                    val previous = editing?.let(space.expenses::getValue)
                    ExpenseForm(space, self, vm, { open = false }, previous, paid) { draft ->
                        if (save == null) vm.save(space, draft) { open = false } else save(draft)
                    }
                }
            }
        }
        await { shown(text(R.string.sh_editor_save)) }
    }

    private lateinit var restorer: StateRestorationTester

    private fun type(
        amount: String,
        title: String = "Dinner",
    ) {
        rule.onNodeWithTag(EXPENSE_AMOUNT_TAG).performTextInput(amount)
        rule.onNodeWithTag(EXPENSE_TITLE_TAG).performTextInput(title)
    }

    /** Opens a part that is folded away because what it says is usually right. */
    private fun unfold(tag: String) {
        rule.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    private fun share(
        person: String,
        typed: String,
    ) = rule.onNodeWithTag(shareTag(person)).performTextReplacement(typed)

    private fun summary(text: String) = rule.onNodeWithTag(EDITOR_SUMMARY_TAG).assertTextEquals(text)

    private fun button() = rule.onNodeWithText(text(R.string.sh_editor_save))

    private fun saved(): SharedExpense {
        press(R.string.sh_editor_save)
        await { !open }
        return trip().expenses.values.single()
    }

    @Test
    fun `120 paid for four says what is mine and what comes back, and saves it`() {
        show()
        button().assertIsNotEnabled()
        summary(text(R.string.sh_editor_no_total))
        type("120")
        val share = text(R.string.sh_editor_share, euros(3_000L))
        summary("$share · ${text(R.string.sh_editor_back, euros(9_000L))}")
        assertEquals(trip().members.keys.associateWith { 3_000L }, saved().shares)
    }

    @Test
    fun `an amount is enough, and the category is optional`() {
        show()
        rule.onNodeWithTag(EXPENSE_AMOUNT_TAG).performTextInput("40")
        assertFalse("how it is split stays out of the way", shown(text(R.string.sh_editor_include_me)))
        assertFalse(shown(text(R.string.sh_category)))
        unfold(EDITOR_MORE_TAG)
        assertTrue(shown(text(R.string.sh_category)) && shown(text(R.string.sh_editor_category_none)))
        val expense = saved()
        assertEquals("", expense.category)
        assertEquals(text(R.string.people_shared_expense_default), expense.title)
        assertEquals(self, expense.payer)
        assertEquals(trip().members.keys, expense.shares.keys)
    }

    @Test
    fun `what the owner pays leaves their account, under their category and in the trip's group`() {
        val food =
            runBlocking {
                db.categoryDao().insert(category(name = "Eating out"))
            }
        show()
        type("120")
        await { shown(text(R.string.sh_book_category)) }
        press(R.string.sh_book_category)
        press("Eating out")
        val expense = saved()
        val movement = runBlocking { db.transactionDao().findById(ledger.links.first().getValue(expense.id)) }
        checkNotNull(movement)
        assertEquals(12_000L, movement.amountMinor)
        assertEquals(accountId, movement.accountId)
        assertEquals(food, movement.categoryId)
        assertEquals(runBlocking { db.groupDao().ofSpace(TRIP)?.id }, checkNotNull(movement.groupId))
    }

    @Test
    fun `it can be left out of the owner's accounts`() {
        show()
        type("120")
        await { shown(text(R.string.sh_book)) }
        press(R.string.sh_book_none)
        saved()
        assertTrue(runBlocking { db.transactionDao().observeAll().first() }.isEmpty())
    }

    @Test
    fun `equal parts are changed by typing over one, and come back with a tap`() {
        show()
        type("60")
        unfold(EDITOR_PEOPLE_TAG)
        rule.onNodeWithTag(shareTag(self)).assertTextEquals("15")
        share(self, "30")
        rule.onNodeWithTag(shareTag("ana")).assertTextEquals("10")
        press(R.string.sh_editor_equal)
        rule.onNodeWithTag(shareTag(self)).assertTextEquals("15")
        share("bea", "0")
        val expected = mapOf(self to 2_000L, "ana" to 2_000L, "luis" to 2_000L, "bea" to 0L)
        assertEquals(expected, saved().shares)
    }

    @Test
    fun `what the owner paid and somebody else wrote is entered from its detail`() {
        val shares = equalShares(6_000L, setOf(self, "ana"))
        val theirs = SharedExpense("e", "Hotel", 6_000L, self, shares, by = "ana")
        runBlocking { store.update(TRIP) { it.save(theirs) } }
        rule.setContent {
            CentsTheme {
                val book by vm.book.collectAsStateWithLifecycle()
                book?.let { RecordDetailSheet(it.spaces.getValue(TRIP), theirs, it, vm) {} }
            }
        }
        press(R.string.sh_detail_link)
        await { shown(text(R.string.sh_book_category)) }
        press(R.string.action_save)
        await { shown(text(R.string.sh_detail_linked)) }
        val movement = runBlocking { db.transactionDao().observeAll().first() }.single()
        assertEquals(6_000L, movement.amountMinor)
        assertEquals("Hotel", movement.note)
        assertEquals("the space keeps what it had", shares, trip().expenses.getValue("e").shares)
    }

    @Test
    fun `what the bank already told of is not written a second time`() {
        val before =
            runBlocking {
                val now = Instant.now()
                db.transactionDao().insert(
                    TransactionEntity(
                        accountId = accountId,
                        categoryId = null,
                        kind = TransactionKind.EXPENSE,
                        amountMinor = 12_000L,
                        currency = "EUR",
                        date = LocalDate.now(),
                        note = "Card",
                        createdAt = now,
                        updatedAt = now,
                    ),
                )
                db.transactionDao().observeAll().first()
            }
        show()
        type("120")
        await { shown("Card · " + LocalDate.now().medium()) }
        saved()
        assertEquals(before.size, runBlocking { db.transactionDao().observeAll().first() }.size)
    }

    @Test
    fun `what somebody else paid is not in the owner's accounts`() {
        show()
        type("120")
        press("Ana")
        assertFalse(shown(text(R.string.sh_book)))
        saved()
        assertTrue(runBlocking { db.transactionDao().observeAll().first() }.isEmpty())
    }

    @Test
    fun `what somebody else paid is owed`() {
        show()
        type("120")
        press("Ana")
        val share = text(R.string.sh_editor_share, euros(3_000L))
        summary("$share · ${text(R.string.sh_editor_owe, euros(3_000L))}")
    }

    @Test
    fun `a refund written before is still one after an edit`() {
        val back = SharedExpense("e", "Tickets", 4_000L, self, equalShares(4_000L, setOf(self, "ana")), refund = true)
        runBlocking { store.update(TRIP) { it.save(back) } }
        var written: SharedExpense? = null
        show(editing = "e") { written = it.expense }
        rule.onNodeWithTag(EXPENSE_TITLE_TAG).performTextReplacement("Train")
        press(R.string.sh_editor_save)
        assertEquals(back.copy(title = "Train"), written)
    }

    @Test
    fun `percentages are saved as cents`() {
        show()
        type("100")
        unfold(EDITOR_PEOPLE_TAG)
        assertFalse("equal parts need no choice", shown(text(R.string.sh_editor_percent)))
        share(self, "40")
        press(R.string.sh_editor_percent)
        share(self, "40")
        share("ana", "70")
        summary(text(R.string.sh_editor_over, text(R.string.sh_editor_points, "10")))
        button().assertIsNotEnabled()
        share("ana", "10")
        assertEquals(mapOf(self to 4_000L, "ana" to 1_000L, "luis" to 2_500L, "bea" to 2_500L), saved().shares)
    }

    @Test
    fun `with one person there are two names, and what one does not pay is the other's`() {
        val bought = movement(4_000L)
        runBlocking { store.edit { it.withDirectPeople(mapOf("ana" to "Ana", "luis" to "Luis"), "Me") } }
        rule.setContent {
            CentsTheme {
                val book by vm.book.collectAsStateWithLifecycle()
                book?.let { SplitMovement(Meeting(it, bought, emptyMap()), null, vm, {}, {}) { open = false } }
            }
        }
        press("Ana")
        share("ana", "35")
        rule.onNodeWithTag(shareTag(self)).assertTextEquals("5")
        share(self, "10")
        rule.onNodeWithTag(shareTag("ana")).assertTextEquals("30")
        press(R.string.sh_editor_save_movement)
        await { !open }
        val shares =
            book()
                .spaces
                .getValue(DIRECT_LEDGER_ID)
                .expenses.values
                .single()
                .shares
        assertEquals(mapOf(self to 1_000L, "ana" to 3_000L), shares)
    }

    @Test
    fun `what is left is given to one person`() {
        show()
        type("100")
        unfold(EDITOR_PEOPLE_TAG)
        share(self, "26")
        share("ana", "21")
        share("luis", "25")
        share("bea", "25")
        summary(text(R.string.sh_editor_missing, euros(300L)))
        press(R.string.sh_editor_give_rest)
        // Luis is a payer and a row too: the chip that takes the rest is the last one.
        pressLast("Luis")
        assertEquals(2_800L, saved().shares["luis"])
    }

    @Test
    fun `putting the parts right does not take their fields away`() {
        val shares = mapOf(self to 2_000L, "ana" to 8_000L)
        runBlocking { store.update(TRIP) { it.save(SharedExpense("e", "Hotel", 10_000L, self, shares)) } }
        show(editing = "e")
        rule.onNodeWithTag(EXPENSE_AMOUNT_TAG).performTextReplacement("120")
        share("ana", "100")
        button().assertIsEnabled()
        rule.onNodeWithTag(shareTag("ana")).assertTextEquals("100")
    }

    @Test
    fun `what the bank paid follows the record while the form is open`() {
        val bought = SharedExpense("e", "Hotel", 10_000L, self, equalShares(10_000L, setOf(self, "ana")))
        runBlocking { store.update(TRIP) { it.save(bought) } }
        show(editing = "e", paid = true)
        rule.onNodeWithTag(EXPENSE_TITLE_TAG).performTextReplacement("Hostel")
        val dearer = bought.copy(cents = 12_000L, shares = equalShares(12_000L, setOf(self, "ana")))
        runBlocking { store.update(TRIP) { it.save(dearer) } }
        rule.waitUntil(5_000L) { rule.onAllNodesWithText("120", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(EXPENSE_TITLE_TAG).assertTextEquals("Hostel")
        button().assertIsEnabled()
    }

    @Test
    fun `a failed save keeps everything typed`() {
        show { vm.submit({ open = false }) { throw Stale() } }
        type("120")
        press(R.string.sh_editor_save)
        await { vm.error.value != null }
        assertTrue(open)
        rule.onNodeWithTag(EXPENSE_TITLE_TAG).assertTextEquals("Dinner")
        button().assertIsEnabled()
        assertTrue(trip().expenses.isEmpty())
    }

    @Test
    fun `a turned phone keeps the draft`() {
        show()
        type("120")
        unfold(EDITOR_PEOPLE_TAG)
        share("ana", "12")
        restorer.emulateSavedInstanceStateRestore()
        rule.onNodeWithTag(EXPENSE_TITLE_TAG).assertTextEquals("Dinner")
        unfold(EDITOR_PEOPLE_TAG)
        rule.onNodeWithTag(shareTag("ana")).assertTextEquals("12")
        rule.onNodeWithTag(shareTag("luis")).assertTextEquals("36")
    }

    @Test
    fun `closing asks only when something was typed`() {
        show()
        type("5")
        press(R.string.action_cancel)
        assertTrue(open)
        press(R.string.sh_editor_discard_no)
        rule.onNodeWithTag(EXPENSE_TITLE_TAG).assertTextEquals("Dinner")
        press(R.string.action_cancel)
        press(R.string.sh_editor_discard_yes)
        assertFalse(open)
        assertTrue(trip().expenses.isEmpty())
    }

    @Test
    fun `closing an untouched form just closes it`() {
        show()
        press(R.string.action_cancel)
        assertFalse(open)
    }

    @Test
    fun `somebody added is in the split and is not who paid`() {
        show()
        type("100")
        unfold(EDITOR_PEOPLE_TAG)
        press(R.string.sh_editor_add_person)
        rule.onNodeWithTag(NEW_PERSON_TAG).performTextInput("Marta")
        press(R.string.sh_editor_add)
        // Written first and ticked right after, so what is waited for is what the form says.
        await { shown("20") }
        val expense = saved()
        val marta =
            trip()
                .members.entries
                .single { it.value == "Marta" }
                .key
        assertEquals(2_000L, expense.shares[marta])
        assertEquals(self, expense.payer)
    }

    @Test
    fun `who shares it is remembered only when asked`() {
        show()
        type("100")
        press("Bea")
        unfold(EDITOR_MORE_TAG)
        press(R.string.sh_editor_remember)
        val payer = saved().payer
        assertEquals(trip().members.keys, book().settings.participants[TRIP])
        assertEquals("bea", payer)
    }

    @Test
    fun `a new total on an expense split by amounts no longer adds up`() {
        val shares = mapOf(self to 2_000L, "ana" to 8_000L)
        runBlocking { store.update(TRIP) { it.save(SharedExpense("e", "Hotel", 10_000L, self, shares)) } }
        show(editing = "e")
        assertTrue(shown(text(R.string.sh_editor_affects, "Ana")))
        rule.onNodeWithTag(EXPENSE_AMOUNT_TAG).performTextReplacement("120")
        summary(text(R.string.sh_editor_missing, euros(2_000L)))
        button().assertIsNotEnabled()
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages() = listOf("en", "es")
    }
}
