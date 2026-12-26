package io.github.anderescaray.cents.shared

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import io.github.anderescaray.cents.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class SharedDetailTest(
    private val language: String,
) {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var rig: SharedOverviewRig
    private val self get() = rig.data.self

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        RuntimeEnvironment.setQualifiers("$language-w411dp-h2000dp")
        rig = SharedOverviewRig(composeRule, language)
    }

    @After
    fun tearDown() {
        try {
            rig.data.close()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun halves(
        id: String,
        title: String,
        cents: Long,
        payer: String,
    ) = SharedExpense(id, title, cents, payer, mapOf(self to cents / 2, "ana" to cents / 2), date = "2026-09-10")

    private fun open(vararg expenses: SharedExpense) {
        val members = mapOf(self to "Ander", "ana" to "Ana")
        rig.data.add(Space(ID, "Rome", members, expenses = expenses.associateBy { it.id }))
        rig.show(SharedRequest(space = ID))
        rig.await("Rome")
    }

    private fun records() =
        rig.data
            .book()
            .spaces
            .getValue(ID)
            .expenses

    @Test
    fun `a subtotal appears only over what was asked for`() {
        open(halves("a", "Café", 1_000, self), halves("b", "Museum", 4_000, "ana"))
        rig.await("Museum")
        assertEquals(0, rig.shown(rig.text(R.string.sh_detail_clear)))

        composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("cafe")
        rig.await(rig.text(R.string.sh_detail_filtered, rig.euros(10)))
        assertTrue(rig.shown("Café") > 0)
        assertEquals(0, rig.shown("Museum"))
        assertTrue("what is pending is not filtered", rig.shown(rig.euros(15)) > 0)

        rig.tap(rig.text(R.string.sh_detail_clear))
        rig.await("Museum")
        assertEquals(0, rig.shown(rig.text(R.string.sh_detail_clear)))
    }

    @Test
    fun `the filter sheet counts what it would show`() {
        open(halves("a", "Café", 1_000, self), halves("b", "Museum", 4_000, "ana"))
        rig.tap(rig.text(R.string.sh_detail_filters))
        rig.await(rig.plural(R.plurals.sh_detail_see, 2))
        rig.tap(rig.text(R.string.sh_detail_payments))
        rig.tap(rig.text(R.string.sh_detail_none_title))
        rig.await(rig.text(R.string.sh_detail_none))
        rig.await(rig.text(R.string.sh_detail_filters_on, 1))
    }

    @Test
    fun `an expense a payment rests on is not offered for deletion`() {
        val paid =
            SharedExpense("p", "Pago", 2_000, "ana", mapOf(self to 2_000L), date = "2026-09-12", settlement = true)
        open(halves("a", "Museum", 4_000, self), paid)
        rig.tap("Museum")
        rig.await(rig.text(R.string.sh_detail_resting_note))
        assertTrue(rig.shown(rig.text(R.string.sh_edit_expense)) > 0)
        composeRule.onAllNodesWithText(rig.text(R.string.sh_delete)).assertCountEquals(0)
        assertNotNull(records()["a"])
    }

    @Test
    fun `what somebody else changed meanwhile is asked about, and nothing typed is lost`() {
        open(halves("a", "Museum", 4_000, self))
        rig.tap("Museum")
        rig.tap(rig.text(R.string.sh_edit_expense))
        composeRule.onNodeWithTag(EXPENSE_TITLE_TAG).performTextReplacement("Gallery")
        runBlocking {
            rig.data.store.update(ID) { it.save(it.expenses.getValue("a").copy(date = "2026-09-11")) }
        }
        rig.await(rig.text(R.string.sh_editor_moved))
        composeRule.onNodeWithText(rig.text(R.string.sh_editor_save)).performClick()
        rig.await(rig.text(R.string.sh_core_changed))
        assertEquals("Museum", records()["a"]?.title)
        composeRule.onNodeWithTag(EXPENSE_TITLE_TAG).assertTextEquals("Gallery")

        composeRule.onNodeWithText(rig.text(R.string.sh_editor_save)).performClick()
        composeRule.waitUntil(5_000L) { records()["a"]?.title == "Gallery" }
    }

    @Test
    fun `an untouched form takes what somebody else wrote and is saved at once`() {
        open(halves("a", "Museum", 4_000, self))
        rig.tap("Museum")
        rig.tap(rig.text(R.string.sh_edit_expense))
        runBlocking { rig.data.store.update(ID) { it.save(it.expenses.getValue("a").copy(title = "Museums")) } }
        composeRule.waitUntil(5_000L) {
            composeRule.onAllNodesWithText("Museums").fetchSemanticsNodes().size > 1
        }
        composeRule.onNodeWithTag(EXPENSE_TITLE_TAG).performTextReplacement("Gallery")
        composeRule.onNodeWithText(rig.text(R.string.sh_editor_save)).performClick()
        composeRule.waitUntil(5_000L) { records()["a"]?.title == "Gallery" }
    }

    @Test
    fun `what was written with a payment is there to be read`() {
        val paid = SharedExpense("p", "Hotel deposit", 2_000, "ana", mapOf(self to 2_000L), settlement = true)
        open(paid)
        rig.tap("Hotel deposit")
        rig.await(rig.text(R.string.sh_detail_payment))
        assertTrue(rig.shown("Hotel deposit") > 1)
    }

    @Test
    fun `deleting asks first and can be taken back`() {
        open(halves("a", "Museum", 4_000, self))
        rig.tap("Museum")
        rig.await(rig.text(R.string.sh_detail_effect_in, rig.euros(20)))
        rig.tap(rig.text(R.string.sh_delete))
        rig.await(rig.text(R.string.sh_detail_delete_title))
        assertNotNull(records()["a"])

        composeRule
            .onAllNodesWithText(rig.text(R.string.sh_delete))
            .onLast()
            .performClick()
        rig.await(rig.text(R.string.sh_removed))
        assertNull(records()["a"])
        rig.tap(rig.text(R.string.action_undo))
        rig.await("Museum")
        assertNotNull(records()["a"])
    }

    @Test
    fun `a thousand expenses are added up once and built as they are reached`() {
        RuntimeEnvironment.setQualifiers("$language-w411dp-h800dp")
        val start = LocalDate.of(2026, 9, 10)
        val many =
            List(MANY) {
                halves("e$it", "Expense #$it.", 1_000, self).copy(date = start.minusDays(it / 3L).toString())
            }
        open(*many.toTypedArray())
        val space = requireNotNull(rig.data.vm.book.value).spaces.getValue(ID)
        val payments = space.payments()

        rig.reach("Expense #0.")
        assertTrue(rig.shown("Expense #") in 1..SCREENFUL)
        rig.reach("Expense #${MANY - 1}.")
        assertTrue(rig.shown("Expense #") in 1..SCREENFUL)
        assertSame(space, requireNotNull(rig.data.vm.book.value).spaces.getValue(ID))
        assertSame(payments, space.payments())
    }

    @Test
    fun `an empty space says what to do first`() {
        open()
        rig.await(rig.text(R.string.sh_detail_empty_title))
        assertEquals("no zeros to look at", 0, rig.shown("€"))
    }

    companion object {
        private const val ID = "rome"
        private const val MANY = 1_000
        private const val SCREENFUL = 40

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages() = listOf("en", "es")
    }
}
