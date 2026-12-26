package io.github.anderescaray.cents.shared

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.createTestDatabase
import io.github.anderescaray.cents.data.repository.RoomAccountRepository
import io.github.anderescaray.cents.data.repository.RoomCategoryRepository
import io.github.anderescaray.cents.family.FamilyProjection
import io.github.anderescaray.cents.family.FamilySharing
import io.github.anderescaray.cents.sharedsync.MemorySecrets
import io.github.anderescaray.cents.sharedsync.SharedSync
import io.github.anderescaray.cents.ui.components.LocalHideAmounts
import io.github.anderescaray.cents.ui.feature.ViewModelKeeper
import io.github.anderescaray.cents.ui.theme.CentsTheme
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment
import java.lang.reflect.Proxy
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Real shared books for the people and payment screens, and the few things a hand does on them. */
internal class SharedContactBooks(
    private val rule: ComposeContentTestRule,
) {
    private val clock = Clock.fixed(Instant.parse("2026-09-20T10:00:00Z"), ZoneOffset.UTC)
    private val viewModels = ViewModelKeeper()
    val db: CentsDatabase = createTestDatabase()
    private val sync = SharedSync({ MemorySecrets() }, null)
    val store = SharedStore(db, sync, clock)
    private val ledger = SharedLedger(db, store, clock)
    val vm: SharedViewModel
    val self: String
    val book: SharedBook get() = runBlocking { store.load() }

    init {
        val projection = FamilyProjection(unused(), unused(), unused(), unused(), unused(), unused(), clock)
        val family = FamilySharing({ MemorySecrets() }, sync, projection)
        vm =
            viewModels.keep(
                SharedViewModel(
                    store,
                    ledger,
                    SharedRefresh(store, family),
                    family,
                    RoomAccountRepository(db.accountDao(), db.transactionDao(), db, clock),
                    RoomCategoryRepository(db.categoryDao(), db, clock),
                ),
            )
        self = book.selfId
    }

    fun close() {
        viewModels.cancelAll()
        db.close()
    }

    /** Laura owes 50.00 in Rome, and is owed 20.00 between the two. */
    fun lauraBothWays() =
        runBlocking {
            space("rome", "Rome", bill("dinner", self, "laura" to 5_000L))
            store.edit { it.withDirectPeople(mapOf("laura" to "Laura"), "Me") }
            store.update(DIRECT_LEDGER_ID) { it.save(bill("taxi", "laura", self to 2_000L)) }
            Unit
        }

    suspend fun space(
        id: String,
        name: String,
        vararg expenses: SharedExpense,
    ) = store.add(
        Space(id, name, mapOf(self to "Me", "laura" to "Laura"), expenses = expenses.associateBy { it.id }),
    )

    fun bill(
        id: String,
        payer: String,
        share: Pair<String, Long>,
        refund: Boolean = false,
        category: String = "",
    ) = SharedExpense(
        id,
        id,
        share.second,
        payer,
        mapOf(share),
        category = category,
        refund = refund,
        date = "2026-09-19",
    )

    fun pay(due: Due) =
        runBlocking {
            ledger.settleDue(due, due.cents, clock.instant().atZone(ZoneOffset.UTC).toLocalDate())
        }

    fun show(
        hidden: Boolean = false,
        content: @Composable (SharedBook) -> Unit,
    ) {
        var drawn = false
        rule.setContent {
            val current by vm.book.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalHideAmounts provides hidden) {
                CentsTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        current?.let {
                            content(it)
                            SideEffect { drawn = true }
                        }
                    }
                }
            }
        }
        rule.waitUntil { drawn }
        rule.waitForIdle()
    }

    fun text(
        id: Int,
        vararg args: Any,
    ): String = RuntimeEnvironment.getApplication().getString(id, *args)

    fun shows(
        text: String,
        times: Int? = null,
        substring: Boolean = false,
    ) {
        val found = rule.onAllNodes(hasText(text, substring) and !hasSetTextAction()).fetchSemanticsNodes().size
        check(if (times == null) found > 0 else found == times) { "“$text” is there $found times" }
    }

    fun tap(text: String) {
        val node = rule.onAllNodes(hasText(text) and !hasSetTextAction()).onFirst()
        // What is not in a list has nowhere to scroll.
        runCatching { node.performScrollTo() }
        node.performClick()
        rule.waitForIdle()
    }

    fun type(
        tag: String,
        text: String,
    ) {
        rule.onNodeWithTag(tag).performTextReplacement(text)
        rule.waitForIdle()
    }

    /** Nothing is linked here, so nobody is ever shown the owner's own figures. */
    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("${method.name} is not expected here")
        } as T
}
