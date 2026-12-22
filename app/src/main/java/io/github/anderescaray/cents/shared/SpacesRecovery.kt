package io.github.anderescaray.cents.shared

import io.github.anderescaray.cents.sharedsync.backup
import io.github.anderescaray.cents.sharedsync.restore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

suspend fun SharedStore.recoveryCode(): String =
    network.withLock {
        val book = data.first()
        transport.backup(book.selfId, book.spaces.filterValues { it.linked }.keys)
    }

// DataStore is updated only after every room has been verified. A failed transfer can be
// retried with the same code on this installation, including after process death.
suspend fun SharedStore.recover(code: String): String =
    withContext(Dispatchers.IO) {
        network.withLock {
            require(data.first().spaces.isEmpty())
            val bundle = transport.restore(code)
            val user = transport.userId()
            val spaces =
                bundle.keys.keys.associateWith { id ->
                    val rows = transport.exchange(id, emptyMap())
                    decodeSpace(id, rows).copy(owner = transport.owner(id) == user)
                }
            edit {
                require(it.spaces.isEmpty())
                SharedBook(bundle.selfId, spaces)
            }
            spaces.keys.first()
        }
    }
