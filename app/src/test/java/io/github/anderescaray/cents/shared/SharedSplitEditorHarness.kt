package io.github.anderescaray.cents.shared

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performSemanticsAction
import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.account
import io.github.anderescaray.cents.data.local.createTestDatabase
import io.github.anderescaray.cents.data.local.entity.TransactionEntity
import io.github.anderescaray.cents.data.repository.RoomAccountRepository
import io.github.anderescaray.cents.data.repository.RoomCategoryRepository
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.Transaction
import io.github.anderescaray.cents.domain.model.TransactionKind
import io.github.anderescaray.cents.family.FamilyProjection
import io.github.anderescaray.cents.family.FamilySharing
import io.github.anderescaray.cents.sharedsync.MemorySecrets
import io.github.anderescaray.cents.sharedsync.SharedSync
import io.github.anderescaray.cents.ui.feature.ViewModelKeeper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.robolectric.RuntimeEnvironment
import java.lang.reflect.Proxy
import java.time.Clock
import java.time.LocalDate

/** A real store with Lisbon in it: the owner, Ana, Luis and Bea. */
@OptIn(ExperimentalCoroutinesApi::class)
abstract class SharedSplitEditorHarness {
    @get:Rule
    val rule: ComposeContentTestRule = createComposeRule()

    private val clock = Clock.systemUTC()
    private val viewModels = ViewModelKeeper()
    internal lateinit var db: CentsDatabase
    internal lateinit var store: SharedStore
    internal lateinit var ledger: SharedLedger
    internal lateinit var vm: SharedViewModel
    internal lateinit var self: String
    protected var accountId = 0L
        private set
    protected val today: LocalDate = LocalDate.now()

    @Before
    fun setUpStore() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db = createTestDatabase()
        val sync = SharedSync({ MemorySecrets() }, null)
        store = SharedStore(db, sync, clock)
        ledger = SharedLedger(db, store, clock)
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
        runBlocking {
            accountId = db.accountDao().insert(account(openingBalanceMinor = 100_000L))
            self = store.load().selfId
            val everybody = mapOf(self to "Me", "ana" to "Ana", "luis" to "Luis", "bea" to "Bea")
            store.add(Space(TRIP, "Lisbon", everybody))
        }
    }

    @After
    fun tearDownStore() {
        try {
            viewModels.cancelAll()
            db.close()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("${method.name} is not expected here")
        } as T

    protected fun text(
        id: Int,
        vararg args: Any,
    ): String = RuntimeEnvironment.getApplication().getString(id, *args)

    internal fun book() = runBlocking { store.load() }

    internal fun trip() = book().spaces.getValue(TRIP)

    /** A movement of the bank's, as the form hands it over. */
    protected fun movement(
        cents: Long,
        kind: TransactionKind = TransactionKind.EXPENSE,
        note: String = "BANK 1234",
    ): Transaction {
        val now = clock.instant()
        val entity =
            TransactionEntity(
                accountId = accountId,
                categoryId = null,
                kind = kind,
                amountMinor = cents,
                currency = "EUR",
                date = today,
                note = note,
                createdAt = now,
                updatedAt = now,
            )
        val id = runBlocking { db.transactionDao().insert(entity) }
        return Transaction(id, accountId, null, kind, Money(cents, "EUR"), today, note)
    }

    protected fun linkOf(movement: Transaction) = runBlocking { db.sharedDao().link(movement.id) }

    protected fun shown(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    protected fun await(condition: () -> Boolean) = rule.waitUntil(TIMEOUT, condition)

    /** Taps by what it does and not by where it is, because a sheet scrolls. */
    protected fun press(text: String) {
        val button = hasText(text) and clickable
        await { rule.onAllNodes(button).fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodes(button).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    /** The one furthest down, when a name is on several. */
    protected fun pressLast(text: String) {
        rule.onAllNodes(hasText(text) and clickable).onLast().performSemanticsAction(SemanticsActions.OnClick)
        rule.waitForIdle()
    }

    protected fun press(
        id: Int,
        vararg args: Any,
    ) = press(text(id, *args))

    companion object {
        const val TRIP = "trip"
        const val TIMEOUT = 5_000L
        private val clickable = hasClickAction()
    }
}
