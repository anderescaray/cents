package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.account
import io.github.anderescaray.cents.data.local.createTestDatabase
import io.github.anderescaray.cents.data.local.transaction
import io.github.anderescaray.cents.data.repository.RoomAccountRepository
import io.github.anderescaray.cents.data.repository.RoomCategoryRepository
import io.github.anderescaray.cents.family.FamilyProjection
import io.github.anderescaray.cents.family.FamilySharing
import io.github.anderescaray.cents.sharedsync.MemorySecrets
import io.github.anderescaray.cents.sharedsync.SharedSync
import io.github.anderescaray.cents.sharedsync.SyncServer
import io.github.anderescaray.cents.ui.feature.ViewModelKeeper
import io.github.anderescaray.cents.ui.filter.TransactionFilterStore
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import java.lang.reflect.Proxy
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** A phone with its own store, with no service or with one that answers as [service] says. */
internal class SharedOnboardingRig(
    service: OnboardingService? = null,
) {
    private val clock = Clock.fixed(Instant.parse("2026-09-20T10:00:00Z"), ZoneOffset.UTC)
    private val viewModels = ViewModelKeeper()
    private val server = service?.let { MockWebServer().apply { dispatcher = it } }
    private val db: CentsDatabase = createTestDatabase()
    val filters = TransactionFilterStore()
    val sync: SharedSync
    val store: SharedStore
    val vm: SharedViewModel
    val self: String

    init {
        server?.start()
        val address = server?.url("/")?.toString()?.removeSuffix("/")
        sync = SharedSync({ MemorySecrets() }, address?.let { SyncServer(it, "test-key") })
        store = SharedStore(db, sync, clock)
        val projection = FamilyProjection(unused(), unused(), unused(), unused(), unused(), unused(), clock)
        val family = FamilySharing({ MemorySecrets() }, sync, projection)
        vm =
            viewModels.keep(
                SharedViewModel(
                    store,
                    SharedLedger(db, store, clock),
                    SharedRefresh(store, family),
                    family,
                    RoomAccountRepository(db.accountDao(), db.transactionDao(), db, clock),
                    RoomCategoryRepository(db.categoryDao(), db, clock),
                    filters,
                ),
            )
        self = runBlocking { store.load().selfId }
    }

    fun book() = runBlocking { store.load() }

    fun add(vararg spaces: Space) = runBlocking { spaces.forEach { store.add(it) } }

    /** One of the owner's movements, under the group [spaceId] made. */
    fun groupMovement(spaceId: String) =
        runBlocking {
            val group = checkNotNull(db.groupDao().ofSpace(spaceId)).id
            val account = db.accountDao().insert(account())
            db.transactionDao().insert(transaction(account).copy(groupId = group))
        }

    fun groups() = runBlocking { db.groupDao().all() }

    fun close() {
        viewModels.cancelAll()
        db.close()
        server?.close()
    }

    private inline fun <reified T> unused(): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, _ ->
            error("${method.name} is not expected here")
        } as T
}

/** Just enough of the service to be invited by it, or refused. No code in here is a real one. */
internal class OnboardingService : Dispatcher() {
    @Volatile
    var invites = true

    /** False when the copy behind the recovery code cannot be saved. */
    @Volatile
    var backups = true

    override fun dispatch(request: RecordedRequest): MockResponse {
        val asked = request.url.pathSegments.last()
        val down = (asked == "cents_invite" && !invites) || (asked == "cents_backup" && !backups)
        if (down) return MockResponse(code = 503)
        val body =
            when (asked) {
                "signup" -> {
                    """{"access_token":"t","refresh_token":"r","expires_at":9999999999,"user":{"id":"u1"}}"""
                }

                "cents_exchange" -> {
                    """{"accepted":true,"seq":1,"more":false,"records":[],"stale":false,"self":"u1",""" +
                        """"members":[{"id":"u1","admin":true}]}"""
                }

                // What the service says of a code that is wrong, spent or out of date alike.
                "cents_join" -> {
                    "null"
                }

                else -> {
                    "true"
                }
            }
        return MockResponse(body = body)
    }
}
