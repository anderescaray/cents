package io.github.anderescaray.cents.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.HIDDEN_AMOUNT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The people, over a real store, once in each language the app speaks. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class SharedContactSheetTest(
    private val language: String,
) {
    @get:Rule
    val rule = createComposeRule()
    private lateinit var books: SharedContactBooks

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers("$language-w411dp-h2000dp")
        Dispatchers.setMain(UnconfinedTestDispatcher())
        books = SharedContactBooks(rule)
    }

    @After
    fun tearDown() {
        books.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `somebody both ways is under both chips and the sheet says both and the net`() {
        books.lauraBothWays()
        books.show { Contacts(it, books.vm) {} }

        books.tap(books.text(R.string.sh_contacts_settled))
        books.shows("Laura", times = 0)
        books.tap(books.text(R.string.sh_contacts_i_owe))
        books.shows("Laura")
        books.tap(books.text(R.string.sh_contacts_owe_me))
        books.shows(euros(5_000L), substring = true)
        books.shows(euros(2_000L), substring = true)

        books.tap("Laura")
        books.shows(books.text(R.string.sh_contacts_breakdown).uppercase())
        books.shows("Rome")
        books.shows(books.text(R.string.sh_contacts_individual))
        books.shows(euros(3_000L), substring = true)
    }

    @Test
    fun `no figure of a person is written while amounts are hidden`() {
        books.lauraBothWays()
        books.show(hidden = true) { Contacts(it, books.vm) {} }

        books.tap("Laura")

        books.shows(HIDDEN_AMOUNT, substring = true)
        listOf("50", "20", "30").forEach { figure ->
            listOf(",", ".").forEach { books.shows("$figure${it}00", times = 0, substring = true) }
        }
    }

    @Test
    fun `a debt is written down only when it is saved`() {
        books.lauraBothWays()
        books.show { DirectDebtSheet("laura", "Laura", books.vm) {} }

        books.type(DIRECT_DEBT_AMOUNT_TAG, "5")
        books.shows(books.text(R.string.sh_contacts_effect_in, "Laura", euros(500L)))
        assertEquals(-2_000L, books.book.individualWith("laura"))
        books.tap(books.text(R.string.sh_save))

        rule.waitUntil { books.book.individualWith("laura") == -1_500L }
    }

    @Test
    fun `a new person is added and opens settled with room for a debt`() {
        books.show { book ->
            var adding by remember { mutableStateOf(false) }
            Contacts(book, books.vm, adding, { adding = it }) {}
        }
        books.tap(books.text(R.string.sh_add_person))
        rule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Marta")
        rule.onAllNodesWithText(books.text(R.string.sh_add_person)).onLast().performClick()

        rule.waitUntil { books.book.contacts().any { it.name == "Marta" } }
        rule.waitForIdle()
        books.shows(books.text(R.string.people_add_debt))
        books.shows(books.text(R.string.sh_payments_pay), times = 0)
    }

    @Test
    fun `somebody settled can be removed from the list`() {
        runBlocking { books.space("rome", "Rome") }
        books.show { Contacts(it, books.vm) {} }

        books.tap("Laura")
        books.tap(books.text(R.string.sh_contacts_forget))
        books.shows(books.text(R.string.sh_contacts_forget_spaces, "Rome"), substring = true)
        books.tap(books.text(R.string.action_delete))

        rule.waitUntil { books.book.contacts().isEmpty() }
        assertEquals(
            setOf(books.self, "laura"),
            books.book.spaces
                .getValue("rome")
                .members.keys,
        )
    }

    @Test
    fun `somebody with something pending stays, and the sheet says why`() {
        books.lauraBothWays()
        books.show { Contacts(it, books.vm) {} }

        books.tap("Laura")
        books.shows(books.text(R.string.sh_contacts_forget_pending))
        books.tap(books.text(R.string.sh_contacts_forget))
        books.shows(books.text(R.string.sh_contacts_forget_ask, "Laura"), times = 0)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages() = listOf(arrayOf<Any>("en"), arrayOf<Any>("es"))
    }
}
