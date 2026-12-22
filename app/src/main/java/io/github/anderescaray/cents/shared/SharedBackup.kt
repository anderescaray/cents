package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.data.local.CentsDatabase
import io.github.anderescaray.cents.data.local.entity.RefundEntity
import io.github.anderescaray.cents.data.local.entity.SharedLinkEntity
import io.github.anderescaray.cents.data.local.entity.SharedSettingsEntity
import io.github.anderescaray.cents.data.local.entity.SpaceEntity
import io.github.anderescaray.cents.data.local.entity.SpaceRecordEntity
import io.github.anderescaray.cents.domain.model.BackupLink
import io.github.anderescaray.cents.domain.model.BackupRefund
import io.github.anderescaray.cents.domain.model.BackupShared
import io.github.anderescaray.cents.domain.model.BackupSpace
import io.github.anderescaray.cents.domain.model.LinkRole
import kotlinx.serialization.encodeToString
import kotlin.random.Random

/** Shared spaces in and out of a backup. The keys to them never are: those have their own code. */
internal class SharedBackup(
    database: CentsDatabase,
) {
    private val dao = database.sharedDao()

    suspend fun read(): BackupShared? {
        val settings = dao.settings() ?: return null
        return BackupShared(
            selfId = settings.selfId,
            settings = settings.value,
            spaces =
                dao.spaces().map { space ->
                    BackupSpace(space.id, space.state, dao.records(space.id).associate { it.id to it.value })
                },
            links =
                dao.links().map { BackupLink(it.transactionId, it.spaceId, it.recordId, it.role.name, it.categoryId) },
            refunds = dao.refunds().map { BackupRefund(it.expenseId, it.refundId, it.amountMinor) },
        )
    }

    /**
     * A space this phone is still connected to stays as it is: the file is older than what its other
     * members have, and putting it back would undo their changes as well as the owner's. The rest
     * come from the file. The movements are already in by now, so what ties them can go in too.
     */
    suspend fun write(backup: BackupShared?) {
        val rows = dao.spaces()
        val states = rows.associate { it.id to bookJson.decodeFromString<LocalState>(it.state) }
        // Its personal category was replaced along with every other, and is found again by name.
        rows.forEach { row ->
            val state = states.getValue(row.id).copy(contributions = null)
            dao.save(row.copy(state = bookJson.encodeToString(state), version = Random.nextLong()))
        }
        if (backup == null) return
        val live = states.filterValues { it.linked && !it.lost }.keys
        rows.filter { it.id !in live }.forEach { dao.deleteSpace(it.id) }
        val current = dao.settings()
        val self = if (live.isEmpty() || current == null) backup.selfId else current.selfId
        val restored = bookJson.decodeFromString<BookSettings>(backup.settings)
        dao.save(SharedSettingsEntity(selfId = self, value = bookJson.encodeToString(restored)))
        backup.spaces.filter { it.id !in live }.forEach { restore(it, backup.selfId, self) }
        backup.links.forEach { link ->
            val role = LinkRole.entries.firstOrNull { it.name == link.role } ?: return@forEach
            dao.save(SharedLinkEntity(link.transactionId, link.spaceId, link.recordId, role, link.categoryId))
        }
        backup.refunds.forEach { dao.save(RefundEntity(it.expenseId, it.refundId, it.amountMinor)) }
    }

    private suspend fun restore(
        saved: BackupSpace,
        before: String,
        self: String,
    ) {
        // What was waiting to be sent then is old news now. The service's word is taken from the start.
        val original = bookJson.decodeFromString<LocalState>(saved.state)
        val state =
            original.copy(
                lost = original.linked,
                admin = !original.linked,
                user = "",
                peers = emptyList(),
                cursor = 0L,
                dirty = emptySet(),
                outbox = null,
            )
        val space = decodeSpace(saved.id, saved.records, state).asPerson(before, self)
        dao.save(SpaceEntity(space.id, bookJson.encodeToString(space.local), Random.nextLong()))
        dao.save(space.records().map { SpaceRecordEntity(space.id, it.key, it.value) })
    }
}
