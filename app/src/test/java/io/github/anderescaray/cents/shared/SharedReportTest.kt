package io.github.anderescaray.cents.shared

import androidx.compose.ui.test.junit4.createComposeRule
import io.github.anderescaray.cents.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** The report and the balances, once in each language the app speaks. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class SharedReportTest(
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
    fun `only refunds draw no ring and say why`() {
        runBlocking { books.space("rome", "Rome", books.bill("back", books.self, "laura" to 900L, refund = true)) }
        assertEquals(
            emptyMap<String, Long>(),
            books.book.spaces
                .getValue("rome")
                .byCategory()
                .slices(),
        )

        books.show { SpaceReport(it.spaces.getValue("rome"), it.selfId, books.vm) }

        books.shows(books.text(R.string.sh_payments_only_refunds))
        books.shows(books.text(R.string.sh_payments_total), times = 0)
    }

    @Test
    fun `a category opens its own expenses`() {
        var asked: ExpenseFilter? = null
        val food = books.bill("dinner", books.self, "laura" to 5_000L, category = "food")
        runBlocking {
            books.space("rome", "Rome", food)
            books.store.update("rome") { it.copy(categories = mapOf("food" to SpaceCategory("food", "Food"))) }
        }
        books.show { SpaceReport(it.spaces.getValue("rome"), it.selfId, books.vm) { asked = it } }

        books.tap("Food")
        assertNull(asked)
        books.tap(books.text(R.string.sh_payments_see_expenses))

        assertEquals(ExpenseFilter(category = "food"), asked)
    }

    @Test
    fun `the ring knows which arc is under the finger`() {
        val slices = listOf("a" to 3_000L, "b" to 1_000L)

        assertEquals("a", sliceAt(0.95f, 0.5f, slices))
        assertEquals("b", sliceAt(0.18f, 0.18f, slices))
        assertNull(sliceAt(0.5f, 0.5f, slices))
        assertNull(sliceAt(0f, 0f, slices))
    }

    @Test
    fun `everybody settled offers to put the space away`() {
        books.lauraBothWays()
        books.pay(
            books.book.totals.dues
                .first { it.spaceId == "rome" },
        )
        books.show { Balances(it.spaces.getValue("rome"), it, books.vm) }

        books.shows(books.text(R.string.sh_visual_all_settled))
        books.shows(books.text(R.string.sh_payments_archive))
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages() = listOf(arrayOf<Any>("en"), arrayOf<Any>("es"))
    }
}
