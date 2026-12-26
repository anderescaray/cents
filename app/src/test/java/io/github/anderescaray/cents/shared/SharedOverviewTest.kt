package io.github.anderescaray.cents.shared

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.household.HouseEntry
import io.github.anderescaray.cents.household.HouseKind
import io.github.anderescaray.cents.household.Household
import io.github.anderescaray.cents.ui.theme.CentsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class SharedOverviewTest(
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

    private fun trip(vararg expenses: SharedExpense) =
        Space(
            "rome",
            "Rome",
            mapOf(self to "Ander", "ana" to "Ana", "bea" to "Bea"),
            expenses = expenses.associateBy { it.id },
        )

    private fun house(): Space {
        val opening = HouseEntry(HouseKind.OPEN, "j", 84_000, "2026-09-01", name = "Joint", memberId = self, by = self)
        return Space(
            "home",
            "Home",
            mapOf(self to "Ander", "ana" to "Ana"),
            isHouse = true,
            household = Household(listOf(opening)),
            expenses =
                mapOf("c" to SharedExpense("c", "Power", 4_200, "ana", mapOf(self to 4_200L), date = "2026-09-10")),
        )
    }

    @Test
    fun `a book not read yet invents nothing`() {
        composeRule.setContent { CentsTheme { SharedContent(null, rig.data.vm, {}, {}) } }
        rig.await(rig.text(R.string.sh_shared))
        assertEquals(0, rig.shown("€"))
        assertEquals(0, rig.shown(rig.text(R.string.sh_overview_welcome)))
    }

    @Test
    fun `with nothing shared the only thing on offer is to begin`() {
        rig.show()
        rig.await(rig.text(R.string.sh_overview_welcome))
        assertEquals(0, rig.shown("€"))
    }

    @Test
    fun `somebody without spaces is not told they have nothing`() {
        runBlocking {
            rig.data.store.edit { it.withDirectPeople(mapOf("ana" to "Ana"), "Ander") }
            rig.data.store.update(DIRECT_LEDGER_ID) {
                it.save(SharedExpense("d", "Taxi", 2_000, "ana", mapOf(self to 2_000L), date = "2026-09-10"))
            }
        }
        rig.show()
        rig.await(rig.text(R.string.sh_overview_only_people_title))
        assertTrue(rig.shown(rig.euros(20)) > 0)
        assertEquals(0, rig.shown(rig.text(R.string.sh_overview_welcome)))
    }

    @Test
    fun `people are put in the order the owner wants, without dragging too`() {
        runBlocking {
            rig.data.store.edit { it.withDirectPeople(mapOf("ana" to "Ana", "bea" to "Bea", "zoe" to "Zoe"), "Ander") }
        }
        rig.show()
        rig.tap(rig.text(R.string.sh_people))
        rig.tap(rig.text(R.string.sh_contacts_order))
        val up = rig.text(R.string.sh_overview_move_up)
        val down = rig.text(R.string.sh_overview_move_down)
        val handle = "${rig.text(R.string.sh_overview_reorder)}, Zoe"

        fun steps() =
            composeRule
                .onNodeWithContentDescription(handle)
                .fetchSemanticsNode()
                .config[SemanticsActions.CustomActions]
        // The steps left say where the list has drawn the row, which comes after the write.
        listOf(listOf(up, down), listOf(down)).forEach { left ->
            val step = steps().single { it.label == up }
            composeRule.runOnIdle { step.action() }
            composeRule.waitUntil(5_000L) { steps().map { it.label } == left }
        }

        assertEquals(
            listOf("Zoe", "Ana", "Bea"),
            rig.data
                .book()
                .peopleLines()
                .map { it.contact.name },
        )
    }

    private fun people(vararg names: String) {
        runBlocking { rig.data.store.edit { it.withDirectPeople(names.associateBy { it.lowercase() }, "Ander") } }
        rig.show()
        rig.tap(rig.text(R.string.sh_people))
        rig.tap(rig.text(R.string.sh_contacts_order))
    }

    private fun grip(name: String) =
        composeRule.onNodeWithContentDescription("${rig.text(R.string.sh_overview_reorder)}, $name")

    private fun middle(name: String) =
        grip(name)
            .fetchSemanticsNode()
            .boundsInRoot.center.y

    /** Drags [name] as a finger does, bit by bit, until it is where [other] is. */
    private fun drag(
        name: String,
        other: String,
    ) {
        val way = middle(other) - middle(name)
        grip(name).performTouchInput {
            down(center)
            repeat(20) { moveBy(Offset(0f, way / 20)) }
            up()
        }
        composeRule.waitForIdle()
    }

    /** What is written, which comes a moment after it is let go. */
    private fun kept(vararg names: String) =
        composeRule.waitUntil("${names.toList()} is kept", 5_000L) {
            rig.data
                .book()
                .peopleLines()
                .map { it.contact.name } == names.toList()
        }

    @Test
    fun `a person dragged far lands where the finger let go`() {
        people("Ana", "Bea", "Cris", "Dani", "Eva", "Fran")
        drag("Ana", "Eva")
        kept("Bea", "Cris", "Dani", "Eva", "Ana", "Fran")
    }

    @Test
    fun `a second drag keeps what the first one did`() {
        people("Ana", "Bea", "Cris", "Dani")
        // Held and let go in its place, which moves nothing.
        drag("Dani", "Dani")
        drag("Bea", "Ana")
        drag("Dani", "Cris")
        kept("Bea", "Ana", "Dani", "Cris")
    }

    @Test
    fun `a pinned space and the others are put in order apart`() {
        rig.data.add(
            trip().copy(id = "a", name = "Alps", local = LocalState(favorite = true)),
            trip().copy(id = "b", name = "Berlin"),
            trip().copy(id = "c", name = "Cairo"),
        )
        rig.show()
        rig.tap(rig.text(R.string.sh_overview_reorder))
        drag("Cairo", "Alps")
        composeRule.waitUntil("Cairo goes before Berlin and after Alps", 5_000L) {
            val order =
                rig.data
                    .book()
                    .spaceList()
                    .active
            order.map { it.name } == listOf("Alps", "Cairo", "Berlin")
        }
    }

    @Test
    fun `a card hides neither side of what is pending`() {
        val debts =
            trip(
                SharedExpense("a", "Taxi", 3_000, self, mapOf("ana" to 3_000L), date = "2026-09-10"),
                SharedExpense("b", "Lunch", 1_200, "bea", mapOf(self to 1_200L), date = "2026-09-11"),
            ).copy(id = DIRECT_LEDGER_ID, local = LocalState(direct = true, owner = self))
        composeRule.setContent { CentsTheme { SpaceCard(debts, self, unreachable = false) {} } }
        assertTrue(rig.shown(rig.euros(30)) > 0)
        assertTrue(rig.shown(rig.euros(12)) > 0)
        assertEquals("nor nets them", 0, rig.shown(rig.euros(18)))
    }

    @Test
    fun `a space nothing has happened in is not called settled`() {
        composeRule.setContent { CentsTheme { SpaceCard(trip(), self, unreachable = false) {} } }
        assertTrue(rig.shown(rig.text(R.string.sh_overview_quiet)) > 0)
        assertEquals(0, rig.shown(rig.text(R.string.sh_visual_settled)))
    }

    @Test
    fun `a joint account and what is owed there are never one figure`() {
        rig.data.add(house())
        rig.show()
        rig.await(rig.text(R.string.sh_overview_fund))
        assertTrue(rig.shown(rig.euros(840)) > 0)
        assertTrue(rig.shown(rig.text(R.string.sh_owe, rig.euros(42))) > 0)
        assertEquals("a debt carries no sign", 0, rig.shown("−"))
        assertEquals("nor is it taken from the account", 0, rig.shown(rig.euros(798)))
    }

    @Test
    fun `a space that is not here leaves the list and not an empty screen`() {
        rig.data.add(trip())
        rig.show(SharedRequest(space = "gone"))
        rig.await(rig.text(R.string.sh_shared))
        rig.await("Rome")
    }

    @Test
    fun `adding from the list offers each space, a new one and last a movement`() {
        rig.data.add(trip(), house())
        rig.show(SharedRequest(add = true))
        rig.await(rig.text(R.string.sh_overview_add_expense, "Rome"))
        rig.await(rig.text(R.string.sh_overview_add_expense, "Home"))
        rig.await(rig.text(R.string.sh_createflow_create))
        rig.tap(rig.text(R.string.sh_overview_add_own))
        assertEquals(1, rig.movements)
        assertEquals(0, rig.shown(rig.text(R.string.sh_overview_add_own)))
    }

    @Test
    fun `adding from people is a debt`() {
        rig.data.add(trip())
        var request by mutableStateOf<SharedRequest?>(null)
        rig.show { request }
        rig.tap(rig.text(R.string.sh_people))
        request = SharedRequest(add = true)
        rig.await(rig.text(R.string.sh_overview_add_debt))
        assertEquals(0, rig.shown(rig.text(R.string.sh_overview_add_expense, "Rome")))
    }

    @Test
    fun `adding with nothing yet is a space, and can be left`() {
        rig.show(SharedRequest(add = true))
        rig.await(rig.text(R.string.sh_overview_add_own))
        assertTrue(rig.shown(rig.text(R.string.sh_createflow_create)) > 0)
        assertEquals(0, rig.shown(rig.text(R.string.sh_overview_add_debt)))
        rig.tap(rig.text(R.string.action_cancel))
        assertEquals(0, rig.shown(rig.text(R.string.sh_overview_add_own)))
    }

    @Test
    fun `the first space moves Shared to the tabs, also when somebody was added before`() {
        runBlocking { rig.data.store.edit { it.withDirectPeople(mapOf("ana" to "Ana"), "Ander") } }
        makeOslo()
        assertEquals(1, rig.activations)
    }

    @Test
    fun `a second space moves nothing`() {
        rig.data.add(trip())
        makeOslo()
        assertEquals(0, rig.activations)
    }

    private fun makeOslo() {
        rig.show(SharedRequest(code = ""))
        rig.tap(rig.text(R.string.sh_createflow_trip))
        composeRule.onAllNodes(hasSetTextAction())[0].performTextInput("Oslo")
        composeRule.onAllNodes(hasSetTextAction())[1].performTextReplacement("Ander")
        composeRule.onNodeWithText(rig.text(R.string.sh_createflow_create)).performClick()
        composeRule.waitUntil(5_000) {
            val spaces = runBlocking { rig.data.store.load() }.spaces.values
            spaces.any { it.name == "Oslo" }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `adding inside a space is only about that space`() {
        rig.data.add(trip(), house())
        rig.show(SharedRequest(space = "rome", add = true))
        rig.await(rig.text(R.string.sh_overview_add_expense, "Rome"))
        assertEquals(0, rig.shown(rig.text(R.string.sh_overview_add_expense, "Home")))
        assertTrue(rig.shown(rig.text(R.string.sh_overview_add_own)) > 0)
    }

    @Test
    fun `where there is a joint account it pays, and nobody owes anything`() {
        rig.data.add(house())
        rig.show(SharedRequest(space = "home", add = true))
        rig.tap(rig.text(R.string.sh_overview_add_expense, "Home"))
        composeRule.onNodeWithTag(EXPENSE_AMOUNT_TAG).performTextInput("25")
        rig.await(rig.text(R.string.sh_editor_from_fund, "Joint"))
        assertEquals("nobody to share it between", 0, rig.shown(rig.text(R.string.sh_editor_for_all)))
        composeRule.onNodeWithText(rig.text(R.string.sh_editor_save)).performClick()
        composeRule.waitUntil(5_000L) { home().household.entries.any { it.kind == HouseKind.EXPENSE } }
        assertEquals(81_500L, home().household.balanceCents)
        assertEquals(1, home().expenses.size)
        assertEquals("what is owed is another matter", -4_200L, home().balances()[self])
    }

    @Test
    fun `the split page starts with the owner paying even in a household`() {
        rig.data.add(house())
        var request by mutableStateOf(SharedRequest(space = "home"))
        rig.show { request }
        rig.tap(rig.text(R.string.sh_detail_page_split))
        request = SharedRequest(add = true)
        rig.tap(rig.text(R.string.sh_overview_add_expense, "Home"))
        composeRule.onNodeWithTag(EXPENSE_AMOUNT_TAG).performTextInput("20")
        rig.await(rig.text(R.string.sh_editor_for_all))
        composeRule.onNodeWithText(rig.text(R.string.sh_editor_save)).performClick()
        composeRule.waitUntil(5_000L) { home().expenses.size == 2 }
        assertEquals(84_000L, home().household.balanceCents)
        assertEquals(-3_200L, home().balances()[self])
    }

    @Test
    fun `somebody paying for the rest is still possible beside a joint account`() {
        rig.data.add(house())
        rig.show(SharedRequest(space = "home", add = true))
        rig.tap(rig.text(R.string.sh_overview_add_expense, "Home"))
        composeRule.onNodeWithTag(EXPENSE_AMOUNT_TAG).performTextInput("20")
        composeRule.onAllNodesWithText(rig.text(R.string.sh_you)).onLast().performClick()
        composeRule.onNodeWithText(rig.text(R.string.sh_editor_save)).performClick()
        composeRule.waitUntil(5_000L) { home().expenses.size == 2 }
        assertEquals(84_000L, home().household.balanceCents)
        assertEquals(-3_200L, home().balances()[self])
    }

    @Test
    fun `the joint account is deleted once it is confirmed, and can be brought back`() {
        rig.data.add(house())
        rig.show(SharedRequest(space = "home"))
        val delete = rig.text(R.string.hh_delete_account)
        rig.reach(delete)
        rig.tap(delete)
        rig.await(rig.text(R.string.hh_delete_account_warning))
        assertEquals(1, home().household.accounts.size)
        composeRule.onAllNodesWithText(delete).onLast().performClick()
        composeRule.waitUntil(5_000L) { home().household.accounts.isEmpty() }
        rig.await(rig.text(R.string.hh_no_account))
        assertTrue("its page stays, to add another", rig.shown(rig.text(R.string.hh_open)) > 0)
        assertEquals("what is owed is another matter", -4_200L, home().balances()[self])
        rig.data.vm.undo()
        composeRule.waitUntil(5_000L) { home().household.balanceCents == 84_000L }
    }

    @Test
    fun `a trip keeps adding a joint account in settings`() {
        rig.data.add(trip())
        rig.show(SharedRequest(space = "rome"))
        rig.tap(rig.text(R.string.sh_manage))
        rig.tap(rig.text(R.string.sh_overview_add_account))
        openJoint()
    }

    @Test
    fun `a trip starts with expenses and has no empty account page`() {
        rig.data.add(trip())
        rig.show(SharedRequest(space = "rome"))
        rig.await(rig.text(R.string.sh_expenses))
        assertEquals(0, rig.shown(rig.text(R.string.sh_account)))
    }

    private fun openJoint() {
        // The page under the sheet has a field too: the name is the first of the sheet's two.
        val fields = composeRule.onAllNodes(hasSetTextAction())
        fields[fields.fetchSemanticsNodes().size - 2].performTextInput("Joint")
        composeRule
            .onAllNodes(hasText(rig.text(R.string.hh_open)) and hasClickAction())
            .onLast()
            .performSemanticsAction(SemanticsActions.OnClick)
        val rome = {
            rig.data
                .book()
                .spaces
                .getValue("rome")
        }
        composeRule.waitUntil(5_000L) { rome().household.accounts.any { it.name == "Joint" } }
        assertFalse("it is still a trip", rome().isHouse)
        rig.await(rig.text(R.string.hh_total).uppercase())
    }

    @Test
    fun `putting money in raises the joint account and owes nobody anything`() {
        rig.data.add(house())
        rig.show(SharedRequest(space = "home", add = true))
        rig.tap(rig.text(R.string.sh_as_deposit))
        composeRule.onNodeWithTag(EXPENSE_AMOUNT_TAG).performTextInput("60")
        composeRule.onNodeWithText(rig.text(R.string.sh_save)).performClick()
        composeRule.waitUntil(5_000L) { home().household.balanceCents == 90_000L }
        assertEquals(-4_200L, home().balances()[self])
    }

    @Test
    fun `somebody in the breakdown opens as themselves`() {
        runBlocking {
            rig.data.store.edit { it.withDirectPeople(mapOf("ana" to "Ana"), "Ander") }
            rig.data.store.update(DIRECT_LEDGER_ID) {
                it.save(SharedExpense("d", "Taxi", 2_000, "ana", mapOf(self to 2_000L), date = "2026-09-10"))
            }
        }
        rig.show()
        rig.tap(rig.euros(20))
        rig.tap(rig.text(R.string.sh_overview_with, "Ana"))
        rig.await(rig.text(R.string.sh_contacts_individual))
    }

    private fun home() = runBlocking { rig.data.store.load() }.spaces.getValue("home")

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages() = listOf("en", "es")
    }
}
