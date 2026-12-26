package io.github.anderescaray.cents.shared

import android.content.Intent
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.ui.components.HIDDEN_AMOUNT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.LocalDate

/** Paying and reminding, over a real store, once in each language the app speaks. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class SharedPaymentSheetTest(
    private val language: String,
) {
    @get:Rule
    val rule = createComposeRule()
    private lateinit var books: SharedContactBooks
    private var closed = false

    @Before
    fun setUp() {
        RuntimeEnvironment.setQualifiers("$language-w411dp-h2000dp")
        Dispatchers.setMain(UnconfinedTestDispatcher())
        books = SharedContactBooks(rule)
        books.lauraBothWays()
    }

    @After
    fun tearDown() {
        books.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `one of several is chosen by the owner and paid in part`() {
        open()
        rule.onNodeWithTag(PAYMENT_CONFIRM_TAG).assertDoesNotExist()

        books.tap(books.text(R.string.sh_payments_pays_you, "Laura"))
        books.type(PAYMENT_AMOUNT_TAG, "15")
        confirm()

        rule.waitUntil { closed }
        assertEquals(3_500L, rome()?.cents)
        assertEquals(-2_000L, books.book.individualWith("laura"))
    }

    @Test
    fun `an excess is a new debt only because it was asked for`() {
        open(start = rome())
        books.type(PAYMENT_AMOUNT_TAG, "60")
        rule.onNodeWithTag(PAYMENT_CONFIRM_TAG).assertIsNotEnabled()
        books.shows(books.text(R.string.sh_payments_excess_choose))

        books.tap(books.text(R.string.sh_payments_excess_keep, euros(1_000L)))
        rule.onNodeWithTag(PAYMENT_CONFIRM_TAG).assertIsEnabled()
        confirm()

        rule.waitUntil { closed }
        assertEquals(null, rome())
        assertEquals(-3_000L, books.book.individualWith("laura"))
    }

    @Test
    fun `a movement larger than what is pending can only be written down apart`() {
        open(start = rome(), movement = bank(6_000L))

        books.shows(books.text(R.string.sh_payments_too_small, euros(6_000L), euros(5_000L)))
        rule.onNodeWithTag(PAYMENT_CONFIRM_TAG).assertDoesNotExist()

        books.tap(books.text(R.string.sh_payments_by_hand))
        books.shows(books.text(R.string.sh_payments_bank_apart))
        rule.onNodeWithTag(PAYMENT_CONFIRM_TAG).assertIsEnabled()
        confirm()
        rule.waitUntil { closed }
        val paid =
            books.book.spaces
                .getValue("rome")
                .expenses.values
                .single { it.settlement }
        assertEquals("on the bank's day", "2026-09-18", paid.date)
    }

    @Test
    fun `what is pending is read again while the sheet is open`() {
        open(start = rome())
        change { it.save(books.bill("lunch", books.self, "laura" to 1_000L)) }

        books.shows(books.text(R.string.sh_payments_changed, euros(5_000L), euros(6_000L)))
        rule.onNodeWithTag(PAYMENT_CONFIRM_TAG).assertIsNotEnabled()
        books.tap(books.text(R.string.sh_payments_use, euros(6_000L)))
        rule.onNodeWithTag(PAYMENT_CONFIRM_TAG).assertIsEnabled()

        books.pay(checkNotNull(rome()))
        rule.waitUntil { rule.onAllNodes(hasTestTag(PAYMENT_CONFIRM_TAG)).fetchSemanticsNodes().isEmpty() }
        books.shows(books.text(R.string.sh_payments_gone))
    }

    @Test
    fun `a reminder carries the name the amount and the space alone`() {
        val due = checkNotNull(rome())
        books.show { ReminderSheet(it.spaces.getValue("rome"), due) { closed = true } }
        books.tap(books.text(R.string.sh_payments_share_reminder))

        assertTrue(closed)
        assertEquals(books.text(R.string.sh_payments_reminder, "Laura", euros(5_000L), "Rome"), sent())
    }

    @Test
    fun `a reminder is masked until the owner asks to see it`() {
        val due = checkNotNull(rome())
        books.show(hidden = true) { ReminderSheet(it.spaces.getValue("rome"), due) {} }
        books.shows(books.text(R.string.sh_payments_reminder, "Laura", HIDDEN_AMOUNT, "Rome"))
        books.tap(books.text(R.string.sh_payments_share_reminder))
        assertEquals(null, sent())

        books.tap(books.text(R.string.sh_payments_show_amount))
        books.tap(books.text(R.string.sh_payments_share_reminder))
        assertEquals(books.text(R.string.sh_payments_reminder, "Laura", euros(5_000L), "Rome"), sent())
    }

    private fun open(
        start: Due? = null,
        movement: Transaction? = null,
    ) {
        val dues = books.book.totals.duesWith("laura")
        books.show { PaymentSheet(it, dues, books.vm, { closed = true }, movement, start) }
    }

    private fun confirm() {
        rule.onNodeWithTag(PAYMENT_CONFIRM_TAG).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun rome(): Due? =
        books.book.totals.dues
            .find { it.spaceId == "rome" }

    private fun change(edit: (Space) -> Space) {
        runBlocking { books.store.update("rome", edit) }
        rule.waitUntil {
            books.vm.book.value
                ?.totals
                ?.dues
                ?.any { it.cents == 6_000L } == true
        }
        rule.waitForIdle()
    }

    private fun sent(): String? {
        val chooser = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity ?: return null
        @Suppress("DEPRECATION")
        return chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)?.getStringExtra(Intent.EXTRA_TEXT)
    }

    private fun bank(cents: Long) =
        Transaction(
            id = 9L,
            accountId = 1L,
            categoryId = null,
            kind = TransactionKind.INCOME,
            amount = Money(cents, "EUR"),
            date = LocalDate.of(2026, 9, 18),
            note = "Bizum",
        )

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages() = listOf(arrayOf<Any>("en"), arrayOf<Any>("es"))
    }
}
