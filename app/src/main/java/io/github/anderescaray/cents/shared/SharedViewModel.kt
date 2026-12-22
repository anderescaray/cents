package io.github.anderescaray.cents.shared

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.anderescaray.cents.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val POLL_INTERVAL = 30_000L

@HiltViewModel
class SharedViewModel
    @Inject
    constructor(
        private val store: SharedStore,
    ) : ViewModel() {
        val configured get() = store.configured
        val error = MutableStateFlow<Int?>(null)
        val book: StateFlow<SharedBook?> =
            store.data
                .catch { error.value = R.string.sh_error }
                .stateIn(viewModelScope, SharingStarted.Lazily, null)
        val pending = MutableStateFlow<Set<String>>(emptySet())
        val busy = MutableStateFlow(false)

        fun perform(
            done: (String) -> Unit = {},
            action: suspend SharedStore.() -> String,
        ) {
            if (busy.value) return
            busy.value = true
            viewModelScope.launch {
                try {
                    val result = withContext(Dispatchers.IO) { store.action() }
                    done(result)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    error.value = R.string.sh_error
                } finally {
                    busy.value = false
                }
            }
        }

        fun change(
            space: Space,
            transform: (Space) -> Space,
        ) {
            viewModelScope.launch {
                try {
                    store.update(space.id, transform)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    error.value = R.string.sh_error
                }
            }
        }

        suspend fun poll() {
            if (!configured) return
            while (true) {
                store.data.first().spaces.values.filter { it.linked }.forEach { space ->
                    try {
                        store.refresh(space.id)
                        pending.value -= space.id
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        pending.value += space.id
                    }
                }
                delay(POLL_INTERVAL)
            }
        }
    }
