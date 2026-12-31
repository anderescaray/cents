package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.sharedsync.Batch
import io.github.anderescaray.cents.sharedsync.Change
import io.github.anderescaray.cents.sharedsync.Exchange
import io.github.anderescaray.cents.sharedsync.WriteMode

/** How many changes go in one batch. The service takes up to 500. */
private const val BATCH_SIZE = 200

/** Queues [changed] for the service, and remembers which generated charges were deleted. */
internal fun Space.queue(
    changed: Map<String, String>,
    previous: Set<String>? = null,
): Space {
    val gone = changed.filterValues { it == DELETED }.keys.mapNotNull(::generatedId)
    // One that was already here, or was deleted, was put there by a person and not by its rule.
    val edited =
        if (previous == null) {
            emptySet()
        } else {
            changed.keys
                .filter { it in previous || generatedId(it) in local.removed }
                .mapNotNull(::generatedId)
                .toSet()
        }
    if (!linked && gone.isEmpty()) return this
    return local {
        copy(
            dirty = if (linked) dirty + changed.keys else dirty,
            removed = removed + gone,
            edited = if (linked) this.edited + edited else this.edited,
        )
    }
}

/** From the beginning once, after an update that knows records the version before it left out. */
internal fun Space.readAgain(): Space =
    if (local.kinds >= RECORD_KINDS) this else local { copy(cursor = 0L, kinds = RECORD_KINDS) }

/**
 * Names the next batch if none is waiting. It is stored before it is sent and sent again
 * unchanged until the service has answered, so a lost answer cannot make a change count twice or
 * land on top of someone else's later one.
 */
internal fun Space.nextBatch(): Space {
    if (local.outbox != null || local.dirty.isEmpty()) return this
    val now = items()
    val chosen = local.dirty.take(BATCH_SIZE)
    val changes =
        chosen.associateWith { id ->
            val value = now[id]?.invoke() ?: DELETED
            val mode =
                when {
                    isGuarded(id) -> WriteMode.GUARD

                    // Never on top of what another phone made of the same charge.
                    value != DELETED && generatedId(id)?.let { it !in local.edited } == true -> WriteMode.NEW

                    else -> WriteMode.SET
                }
            Change(value, mode)
        }
    return local { copy(outbox = Batch(newId(), changes), dirty = dirty - chosen.toSet()) }
}

/** Applies what the service answered, under the changes it has not seen yet. */
internal fun Space.receive(answer: Exchange): Space {
    // NEW never replaces an existing server row. Take that row now, even when our
    // generated charge is in a later batch, since the cursor will pass it on this page.
    val waiting =
        local.dirty.filterTo(mutableSetOf()) { id ->
            val generated = generatedId(id)
            generated == null || generated in local.edited || generated in local.removed
        }
    if (!answer.accepted) {
        local.outbox?.changes?.forEach { (id, change) ->
            if (change.mode != WriteMode.NEW) waiting.add(id)
        }
    }
    val arrived =
        answer.records
            // Who is who, and what the space is, count only from an administrator.
            .filter { it.id !in waiting && (it.guarded || !isGuarded(it.id)) }
            .associate { it.id to it.value }
    val gone = arrived.filterValues { it == DELETED }.keys.mapNotNull(::generatedId)
    val next =
        local.copy(
            cursor = answer.cursor,
            dirty = local.dirty - arrived.keys,
            peers = answer.peers,
            admin = answer.admin,
            user = answer.self,
            lost = false,
            outbox = if (answer.accepted) null else local.outbox,
            removed = local.removed + gone,
        )
    val read = if (arrived.isEmpty()) copy(local = next) else decodeSpace(id, records() + arrived, next)
    return read.welcomeBack()
}

/**
 * Whoever was taken out and has a phone here again is in for good, not only while it is connected.
 * An administrator's phone writes it down, since nobody else may.
 */
private fun Space.welcomeBack(): Space {
    val back = gone intersect connected
    if (!local.admin || back.isEmpty()) return this
    return copy(gone = gone - back).local { copy(dirty = dirty + back.map { GONE + it }) }
}

/** The id of a charge a rule wrote, or null for anything else. */
internal fun generatedId(record: String): String? =
    record.substringAfter('/').takeIf {
        (record.startsWith(EXPENSE) || record.startsWith(ENTRY)) &&
            it.startsWith(GENERATED)
    }
