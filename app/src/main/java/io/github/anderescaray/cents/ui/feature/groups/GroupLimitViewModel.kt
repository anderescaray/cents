package io.github.anderescaray.cents.ui.feature.groups

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.anderescaray.cents.domain.model.CategoryKind
import io.github.anderescaray.cents.domain.model.GroupLimit
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.repository.CategoryRepository
import io.github.anderescaray.cents.domain.repository.GroupLimits
import io.github.anderescaray.cents.ui.navigation.Destination
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

@HiltViewModel
class GroupLimitViewModel
    @Inject
    constructor(
        private val repository: GroupLimits,
        private val categories: CategoryRepository,
        savedStateHandle: SavedStateHandle,
    ) : ViewModel() {
        private val id = savedStateHandle.toRoute<Destination.GroupDetail>().groupId
        val failed = MutableStateFlow(false)

        fun observe(currency: String) =
            combine(
                categories.observeAllCategories(),
                repository.observe(id, currency),
            ) { all, amounts ->
                val expenses = all.filter { it.kind == CategoryKind.EXPENSE && (!it.archived || it.id in amounts) }
                listOf(GroupLimit(null, amounts[null])) + expenses.map { GroupLimit(it, amounts[it.id]) }
            }.catch { failed.value = true }

        fun save(
            categoryId: Long?,
            amount: Money,
        ) {
            viewModelScope.launch {
                try {
                    repository.set(id, categoryId, amount)
                } catch (_: IOException) {
                    failed.value = true
                }
            }
        }
    }
