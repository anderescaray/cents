package io.github.anderescaray.cents.ui.feature.accounts

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.SavingsPot
import io.github.anderescaray.cents.domain.repository.PotRepository
import io.github.anderescaray.cents.ui.navigation.Destination
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

@HiltViewModel
class PotViewModel
    @Inject
    constructor(
        private val repository: PotRepository,
        private val clock: Clock,
        savedStateHandle: SavedStateHandle,
    ) : ViewModel() {
        private val accountId = savedStateHandle.toRoute<Destination.AccountDetail>().accountId

        val failed = MutableStateFlow(false)
        val pots =
            repository
                .observe(accountId)
                .catch { failed.value = true }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

        fun save(
            before: SavingsPot?,
            draft: SavingsPot,
            delta: Money,
        ) {
            update(before, draft.adjust(LocalDate.now(clock), delta))
        }

        fun update(
            before: SavingsPot?,
            after: SavingsPot?,
        ) {
            viewModelScope.launch {
                failed.value =
                    try {
                        !repository.replace(accountId, before, after)
                    } catch (_: IOException) {
                        true
                    }
            }
        }
    }
