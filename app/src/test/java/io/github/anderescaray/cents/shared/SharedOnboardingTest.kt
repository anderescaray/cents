package io.github.anderescaray.cents.shared

import androidx.activity.ComponentDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.TransactionFilter
import io.github.anderescaray.cents.sharedsync.createRecoveryCode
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
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDate

/** Making, joining, filling and closing a space, over a real store, once in each language. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class SharedOnboardingTest(
    private val language: String,
) {
    @get:Rule
    val composeRule = createComposeRule()

    private val service = OnboardingService()
    private lateinit var rig: SharedOnboardingRig
    private val opened = mutableStateListOf<String>()

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        RuntimeEnvironment.setQualifiers("$language-w411dp-h2000dp")
    }

    @After
    fun tearDown() {
        try {
            rig.close()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun text(
        id: Int,
        vararg args: Any,
    ) = RuntimeEnvironment.getApplication().getString(id, *args)

    /** Two debts to the owner and one between the others, so that everything pending has to be said. */
    private fun trip() =
        Space(ID, "Lisbon", mapOf(rig.self to "Ana", "bea" to "Bea", "luis" to "Luis"), icon = "L")
            .save(SharedExpense("dinner", "Dinner", 6_000, rig.self, mapOf("bea" to 6_000L)))
            .save(SharedExpense("hotel", "Hotel", 1_500, "bea", mapOf("luis" to 1_500L)))
            .save(SharedExpense("taxi", "Taxi", 700, "luis", mapOf(rig.self to 700L)))

    private fun space(id: String = ID) = rig.book().spaces.getValue(id)

    private fun content(screen: @Composable (SharedBook) -> Unit): @Composable () -> Unit =
        {
            CentsTheme {
                val book by rig.vm.book.collectAsStateWithLifecycle()
                SharedProblem(rig.vm)
                book?.let { screen(it) }
            }
        }

    private fun show(screen: @Composable (SharedBook) -> Unit) = composeRule.setContent(content(screen))

    private fun waitFor(words: String) =
        composeRule.waitUntil(TIMEOUT) { composeRule.onAllNodesWithText(words).fetchSemanticsNodes().isNotEmpty() }

    private fun tap(words: String) {
        waitFor(words)
        composeRule
            .onAllNodesWithText(words)
            .onFirst()
            .performScrollTo()
            .performClick()
    }

    private fun tap(id: Int) = tap(text(id))

    /** In a dialog or a short sheet, which have nowhere to scroll. */
    private fun choose(words: String) {
        waitFor(words)
        composeRule.onAllNodesWithText(words).onFirst().performClick()
    }

    private fun choose(id: Int) = choose(text(id))

    @Composable
    private fun Create(
        book: SharedBook,
        code: String = "",
    ) = CreateForm(rig.vm, book, code, {}, { opened += it })

    @Test
    fun `with no service a space is made here and two people are added by name`() {
        rig = SharedOnboardingRig()
        show { book ->
            val made = opened.firstOrNull()?.let { book.spaces[it] }
            if (made == null) Create(book) else MembersSheet(made, book, rig.vm) {}
        }
        waitFor(text(R.string.sh_createflow_local))
        // Nothing that cannot work is offered.
        composeRule.onAllNodesWithText(text(R.string.sh_createflow_join)).assertCountEquals(0)
        composeRule.onAllNodesWithText(text(R.string.sh_createflow_recover)).assertCountEquals(0)

        tap(R.string.sh_createflow_trip)
        composeRule.onNodeWithText(text(R.string.sh_createflow_create)).assertIsNotEnabled()
        val fields = composeRule.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("Rome")
        fields[1].performTextInput("Ana")
        tap(R.string.sh_createflow_create)
        composeRule.waitUntil(TIMEOUT) { rig.book().spaces.isNotEmpty() }

        listOf("Bea", "Luis").forEach { name ->
            waitFor(text(R.string.sh_members))
            composeRule.onNodeWithTag(ADD_NAME_TAG).performTextInput(name)
            composeRule.onNodeWithContentDescription(text(R.string.sh_createflow_add_action)).performClick()
            composeRule.waitUntil(TIMEOUT) { name in space(opened.first()).members.values }
        }
        val made = space(opened.first())
        assertEquals("Rome", made.name)
        assertEquals(listOf("Ana", "Bea", "Luis"), made.listed(rig.self).map { it.second })
        assertFalse(made.isHouse || made.linked)
    }

    @Test
    fun `the same people are only names in the new space`() {
        rig = SharedOnboardingRig()
        val old = trip().copy(budget = 9_000, categories = mapOf("food" to SpaceCategory("food", "Food")))
        rig.add(old.local { copy(favorite = true, pinned = true, budgets = mapOf("" to 5_000L)) })
        show { CreateForm(rig.vm, it, "", {}, { id -> opened += id }, like = it.spaces[ID]) }
        tap(R.string.sh_createflow_house)
        composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextInput("Flat")
        tap(R.string.sh_createflow_create)
        composeRule.waitUntil(TIMEOUT) { opened.isNotEmpty() }

        val made = space(opened.single())
        assertEquals(old.members, made.members)
        assertTrue(made.isHouse && made.expenses.isEmpty() && made.categories.isEmpty() && made.budget == 0L)
        assertEquals(LocalState(), made.local)
        assertEquals(3, space().expenses.size)
    }

    @Test
    fun `a second tap on create makes no second space`() {
        rig = SharedOnboardingRig()
        show { Create(it) }
        tap(R.string.sh_createflow_trip)
        composeRule.onAllNodes(hasSetTextAction())[0].performTextInput("Rome")
        composeRule.onAllNodes(hasSetTextAction())[1].performTextInput("Ana")
        tap(R.string.sh_createflow_create)
        composeRule.waitUntil(TIMEOUT) { opened.size == 1 }
        tap(R.string.sh_createflow_create)
        composeRule.waitUntil(TIMEOUT) { opened.size == 2 }

        assertEquals(1, rig.book().spaces.size)
        assertEquals(1, opened.toSet().size)
        assertEquals(null, rig.vm.error.value)
    }

    @Test
    fun `back returns to the types with the draft kept, and a turned phone keeps it too`() {
        rig = SharedOnboardingRig()
        val restoration = StateRestorationTester(composeRule)
        restoration.setContent(content { Create(it) })
        tap(R.string.sh_createflow_trip)
        composeRule.onAllNodes(hasSetTextAction())[0].performTextInput("Rome")
        restoration.emulateSavedInstanceStateRestore()
        waitFor("Rome")

        composeRule.runOnUiThread {
            (ShadowDialog.getLatestDialog() as ComponentDialog).onBackPressedDispatcher.onBackPressed()
        }
        tap(R.string.sh_createflow_house)
        waitFor("Rome")
    }

    @Test
    fun `a code that is wrong or out of date says so by the field and keeps it`() {
        rig = SharedOnboardingRig(service)
        show { Create(it, code = "not-a-code") }
        waitFor(text(R.string.sh_createflow_self))
        composeRule.onAllNodes(hasSetTextAction())[0].performTextInput("Ana")
        tap(R.string.sh_join)
        waitFor(text(R.string.sh_createflow_bad_code))
        composeRule.onNodeWithText("not-a-code").assertExists()

        // Well formed, and refused by the service, which is what an expired one looks like.
        composeRule.onNodeWithTag(JOIN_CODE_TAG).performTextReplacement(inviteLink(INVENTED))
        composeRule.onAllNodesWithText(text(R.string.sh_createflow_bad_code)).assertCountEquals(0)
        tap(R.string.sh_join)
        waitFor(text(R.string.sh_createflow_bad_code))
        assertTrue(opened.isEmpty() && rig.book().spaces.isEmpty())
        assertEquals(null, rig.vm.error.value)
    }

    @Test
    fun `an invitation that fails can be tried again, sent and cancelled`() {
        rig = SharedOnboardingRig(service)
        rig.add(trip())
        service.invites = false
        show { InviteSheet(it.spaces.getValue(ID), rig.vm) {} }
        tap(R.string.sh_createflow_invite_make)
        waitFor(text(R.string.sh_createflow_invite_failed))
        composeRule.runOnUiThread { rig.vm.error.value = null }

        service.invites = true
        tap(R.string.sh_createflow_invite_retry)
        waitFor(text(R.string.sh_createflow_invite_ready))
        composeRule.waitUntil(TIMEOUT) {
            composeRule
                .onAllNodesWithContentDescription(text(R.string.sharing_qr))
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        tap(R.string.sh_createflow_revoke)
        waitFor(text(R.string.sh_createflow_revoked))
        composeRule.onAllNodesWithText(text(R.string.sh_createflow_invite_ready)).assertCountEquals(0)
    }

    @Test
    fun `whoever cannot invite is told why`() {
        rig = SharedOnboardingRig(service)
        rig.add(trip().local { copy(linked = true, lost = true) })
        show { InviteSheet(it.spaces.getValue(ID), rig.vm) {} }
        waitFor(text(R.string.sh_createflow_invite_lost))
        composeRule.onAllNodesWithText(text(R.string.sh_createflow_invite_make)).assertCountEquals(0)
    }

    @Test
    fun `archiving says everything still pending and settles none of it`() {
        rig = SharedOnboardingRig()
        rig.add(trip())
        var left = 0
        show { SpaceSettings(it.spaces.getValue(ID), it, rig.vm, {}, { left++ }) }
        tap(R.string.sh_createflow_archive)
        val pending = rig.book().totals.inSpace(ID)
        assertFalse(pending.settled)
        waitFor(text(R.string.sh_createflow_pending_kept))
        composeRule.onNodeWithText(text(R.string.sh_createflow_owes_you, "Bea", euros(4_500))).assertExists()
        composeRule.onNodeWithText(text(R.string.sh_createflow_owes_you, "Luis", euros(800))).assertExists()
        composeRule.onNodeWithTag(CONFIRM_ENDING_TAG).performScrollTo().performClick()
        composeRule.waitUntil(TIMEOUT) { left == 1 }

        assertTrue(space().archived)
        assertEquals(pending, rig.book().totals.inSpace(ID))
        assertEquals(3, space().expenses.size)
    }

    @Test
    fun `deleting a space asks about the group its movements are in`() {
        rig = SharedOnboardingRig()
        rig.add(trip())
        rig.groupMovement(ID)
        var left = 0
        show { book -> book.spaces[ID]?.let { SpaceSettings(it, book, rig.vm, {}, { left++ }) } }
        tap(R.string.sh_createflow_delete_local)
        tap(R.string.sh_createflow_group_archive)
        composeRule.onNodeWithTag(CONFIRM_ENDING_TAG).performScrollTo().performClick()
        composeRule.waitUntil(TIMEOUT) { left == 1 }

        assertEquals(listOf(true to null), rig.groups().map { it.archived to it.spaceId })
    }

    @Test
    fun `the movements are not left narrowed to a group that went with its space`() {
        rig = SharedOnboardingRig()
        rig.add(trip())
        rig.filters.apply(TransactionFilter(groupId = rig.groups().single().id))
        var left = 0
        show { book -> book.spaces[ID]?.let { SpaceSettings(it, book, rig.vm, {}, { left++ }) } }
        tap(R.string.sh_createflow_delete_local)
        waitFor(text(R.string.sh_createflow_group_delete))
        composeRule.onNodeWithTag(CONFIRM_ENDING_TAG).performScrollTo().performClick()
        composeRule.waitUntil(TIMEOUT) { left == 1 }

        assertTrue(rig.groups().isEmpty())
        assertEquals(null, rig.filters.filter.value.groupId)
    }

    @Test
    fun `a space that went is gone though its recovery copy could not be saved`() {
        val service = OnboardingService()
        rig = SharedOnboardingRig(service)
        rig.add(trip())
        runBlocking {
            rig.store.invite(ID)
            rig.sync.createRecoveryCode(rig.self)
            service.backups = false
            val group = rig.groups().single().id
            assertEquals(group, rig.store.remove(rig.book().spaces.getValue(ID)))
        }
        assertTrue(rig.book().spaces.isEmpty())
    }

    @Test
    fun `what the others owe each other is said too`() {
        rig = SharedOnboardingRig()
        val people = mapOf(rig.self to "Ana", "bea" to "Bea", "luis" to "Luis")
        rig.add(Space(ID, "Lisbon", people).save(SharedExpense("h", "Hotel", 1_500, "bea", mapOf("luis" to 1_500L))))
        show { SpaceSettings(it.spaces.getValue(ID), it, rig.vm, {}, {}) }
        tap(R.string.sh_createflow_archive)
        waitFor(text(R.string.sh_createflow_owes, "Luis", "Bea", euros(1_500)))
    }

    @Test
    fun `the settings do not repeat what the space itself offers`() {
        rig = SharedOnboardingRig()
        rig.add(trip())
        show { SpaceSettings(it.spaces.getValue(ID), it, rig.vm, {}, {}) }
        waitFor(text(R.string.sh_export))
        composeRule.onAllNodesWithText(text(R.string.sh_createflow_invite_row)).assertCountEquals(0)
        composeRule.onAllNodesWithText(text(R.string.sh_overview_add_account)).assertCountEquals(1)
    }

    @Test
    fun `an administrator can remove somebody with expenses, once they confirm`() {
        rig = SharedOnboardingRig()
        rig.add(trip())
        val pending = rig.book().totals.inSpace(ID)
        show { MembersSheet(it.spaces.getValue(ID), it, rig.vm) {} }
        choose("Bea")
        choose(R.string.sh_remove_person)
        waitFor(text(R.string.sh_remove_ask, "Bea"))
        waitFor(text(R.string.sh_remove_kept))
        assertTrue("bea" in space().present)
        choose(R.string.sh_remove_person)
        composeRule.waitUntil(TIMEOUT) { "bea" !in space().present }

        assertEquals(3, space().expenses.size)
        assertEquals(pending, rig.book().totals.inSpace(ID))
        // Offered again among the people already known, and back with one tap.
        choose("Bea")
        composeRule.waitUntil(TIMEOUT) { "bea" in space().present }
    }

    @Test
    fun `a name already in the space is asked about and has to be told apart`() {
        rig = SharedOnboardingRig()
        rig.add(trip())
        show { MembersSheet(it.spaces.getValue(ID), it, rig.vm) {} }
        waitFor("Bea")
        val add = { composeRule.onNodeWithContentDescription(text(R.string.sh_createflow_add_action)).performClick() }
        composeRule.onNodeWithTag(ADD_NAME_TAG).performTextInput("bea")
        add()
        choose(R.string.sh_same_no)
        waitFor(text(R.string.sh_same_tell_apart))
        assertEquals(3, space().members.size)

        composeRule.onNodeWithTag(ADD_NAME_TAG).performTextReplacement("Bea Ruiz")
        add()
        composeRule.waitUntil(TIMEOUT) { "Bea Ruiz" in space().members.values }

        composeRule.onNodeWithTag(ADD_NAME_TAG).performTextInput("Luis")
        add()
        choose(R.string.sh_same_yes)
        composeRule.waitForIdle()
        assertEquals(4, space().members.size)
    }

    private fun add(name: String) {
        composeRule.onNodeWithTag(ADD_NAME_TAG).performTextReplacement(name)
        composeRule.onNodeWithContentDescription(text(R.string.sh_createflow_add_action)).performClick()
    }

    @Test
    fun `typing over somebody known adds somebody else`() {
        rig = SharedOnboardingRig()
        rig.add(trip(), Space("rome", "Rome", mapOf(rig.self to "Ana", "other-bea" to "Bea")))
        show { MembersSheet(it.spaces.getValue(ID), it, rig.vm) {} }
        // Two called Bea: the one in the space, and the one offered.
        val beas = { composeRule.onAllNodesWithText("Bea") }
        composeRule.waitUntil(TIMEOUT) { beas().fetchSemanticsNodes().size == 2 }
        beas().onLast().performClick()
        choose(R.string.action_cancel)
        add("Carlos")
        composeRule.waitUntil(TIMEOUT) { "Carlos" in space().members.values }
        assertFalse("other-bea" in space().members)

        beas().onLast().performClick()
        choose(R.string.sh_same_no)
        add("David")
        composeRule.waitUntil(TIMEOUT) { "David" in space().members.values }
        assertFalse("other-bea" in space().members)

        beas().onLast().performClick()
        choose(R.string.sh_same_no)
        // Retyped a letter at a time, their name is lost for a moment and they are not.
        composeRule.onNodeWithTag(ADD_NAME_TAG).performTextReplacement("Be")
        add("Bea Ruiz")
        composeRule.waitUntil(TIMEOUT) { space().members["other-bea"] == "Bea Ruiz" }
    }

    @Test
    fun `whoever is not the person taken out says so once and keeps their name`() {
        rig = SharedOnboardingRig()
        rig.add(
            trip()
                .copy(members = trip().members + (rig.self to "Bea"), gone = setOf("bea"))
                .local { copy(linked = true, admin = false) },
        )
        show { NamesakeQuestions(it.spaces.getValue(ID), it, rig.vm) }
        choose(R.string.sh_same_no)
        composeRule.waitUntil(TIMEOUT) { "bea" in rig.book().settings.strangers }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(text(R.string.sh_same_title, "Bea")).assertCountEquals(0)
        assertEquals("Bea", space().members[rig.self])
    }

    @Test
    fun `whoever was taken out and is typed again is the same person`() {
        rig = SharedOnboardingRig()
        rig.add(trip().expel("bea", LocalDate.parse("2026-09-20"), rig.self))
        show { MembersSheet(it.spaces.getValue(ID), it, rig.vm) {} }
        waitFor("Luis")
        add("bea")
        choose(R.string.sh_same_yes)
        composeRule.waitUntil(TIMEOUT) { "bea" in space().present }
        assertEquals(3, space().members.size)
    }

    @Test
    fun `whoever is known under another entry comes back as who they were here`() {
        rig = SharedOnboardingRig()
        rig.add(
            trip().expel("bea", LocalDate.parse("2026-09-20"), rig.self),
            Space("rome", "Rome", mapOf(rig.self to "Ana", "beatriz" to "Beatriz")),
        )
        runBlocking { rig.store.associate("bea", "beatriz") }
        show { MembersSheet(it.spaces.getValue(ID), it, rig.vm) {} }
        choose("Beatriz")
        composeRule.waitUntil(TIMEOUT) { "bea" in space().present }
        assertFalse("beatriz" in space().members)
    }

    @Test
    fun `a removal waits for what is still going on`() {
        rig = SharedOnboardingRig()
        rig.add(trip())
        show { MembersSheet(it.spaces.getValue(ID), it, rig.vm) {} }
        choose("Bea")
        choose(R.string.sh_remove_person)
        waitFor(text(R.string.sh_remove_ask, "Bea"))
        rig.vm.busy.value = true
        composeRule.waitForIdle()
        composeRule.onNodeWithText(text(R.string.sh_remove_person)).assertIsNotEnabled()
        rig.vm.busy.value = false
        composeRule.waitForIdle()
        choose(R.string.sh_remove_person)
        composeRule.waitUntil(TIMEOUT) { "bea" !in space().present }
    }

    @Test
    fun `not now lasts while the space is open`() {
        rig = SharedOnboardingRig()
        rig.add(
            trip().copy(members = trip().members + (rig.self to "Bea")).local { copy(linked = true, admin = false) },
        )
        var shown by mutableStateOf(true)
        show { NamesakeQuestions(it.spaces.getValue(ID), it, rig.vm, shown) }
        choose(R.string.sh_same_later)
        shown = false
        composeRule.waitForIdle()
        shown = true
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(text(R.string.sh_same_title, "Bea")).assertCountEquals(0)
    }

    @Test
    fun `whoever joins under a name already there says who they are`() {
        rig = SharedOnboardingRig()
        rig.add(
            trip().copy(members = trip().members + (rig.self to "Bea")).local { copy(linked = true, admin = false) },
        )
        show { NamesakeQuestions(it.spaces.getValue(ID), it, rig.vm) }
        choose(R.string.sh_same_not_me)
        waitFor(text(R.string.sh_rename))
        composeRule.onNodeWithText(text(R.string.sh_save)).assertIsNotEnabled()
        composeRule.onAllNodes(hasSetTextAction()).onFirst().performTextReplacement("Bea Ruiz")
        choose(R.string.sh_save)
        composeRule.waitUntil(TIMEOUT) { space().members[rig.self] == "Bea Ruiz" }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText(text(R.string.sh_same_title, "Bea")).assertCountEquals(0)
    }

    @Test
    fun `pinned in Shared and shown on Home are two switches`() {
        rig = SharedOnboardingRig()
        rig.add(trip())
        show { SpaceSettings(it.spaces.getValue(ID), it, rig.vm, {}, {}) }
        tap(R.string.sh_createflow_favorite)
        composeRule.waitUntil(TIMEOUT) { space().local.favorite }
        assertFalse(space().local.pinned)
        composeRule.waitUntil(TIMEOUT) { composeRule.onAllNodes(isOn()).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText(text(R.string.sh_createflow_favorite)).assertIsOn()
        composeRule.onNodeWithText(text(R.string.sh_createflow_home)).assertIsOff()

        tap(R.string.sh_createflow_home)
        composeRule.waitUntil(TIMEOUT) { space().local.pinned }
        tap(R.string.sh_createflow_favorite)
        composeRule.waitUntil(TIMEOUT) { !space().local.favorite }
        assertTrue(space().local.pinned)
    }

    companion object {
        private const val ID = "11111111-2222-4333-8444-555555555555"
        private const val TIMEOUT = 5_000L

        /** Thirty-two zero bytes: the shape of a code, and nobody's. */
        private val INVENTED = "A".repeat(43)

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun languages() = listOf("en", "es")
    }
}
