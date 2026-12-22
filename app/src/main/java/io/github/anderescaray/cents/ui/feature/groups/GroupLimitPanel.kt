package io.github.anderescaray.cents.ui.feature.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.CategorySpending
import io.github.anderescaray.cents.domain.model.GroupLimit
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsPickerSheet
import io.github.anderescaray.cents.ui.components.CentsSheet
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.components.PickerChoice
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry
import io.github.anderescaray.cents.ui.util.MoneyFormatter

private const val ALL = 0L

@Composable
internal fun GroupLimitPanel(
    total: Money,
    slices: List<CategorySpending>,
    viewModel: GroupLimitViewModel = hiltViewModel(),
) {
    val flow = remember(viewModel, total.currency) { viewModel.observe(total.currency) }
    val limits by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    var picking by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    val free = limits.filter { it.amount == null }
    CentsListSection(header = stringResource(R.string.group_limit_title)) {
        limits.filter { it.amount != null }.forEach { limit ->
            LimitRow(limit, limit.spent(total, slices)) { editing = limit.category?.id ?: ALL }
        }
        if (free.isNotEmpty()) {
            CentsListRow(
                title = stringResource(R.string.budgets_add),
                showSeparator = false,
                onClick = { picking = true },
            )
        }
    }
    if (picking) {
        val label = stringResource(R.string.budget_general_name)
        CentsPickerSheet(
            title = stringResource(R.string.budget_category_header),
            choices = free.map { PickerChoice(it.category?.id ?: ALL, it.category?.name ?: label) },
            selectedId = null,
            onChoose = {
                picking = false
                editing = it
            },
            onDismiss = { picking = false },
        )
    }
    limits.find { (it.category?.id ?: ALL) == editing }?.let { limit ->
        LimitEditor(limit, onClose = { editing = null }) { amount ->
            viewModel.save(limit.category?.id, Money(amount, total.currency))
            editing = null
        }
    }
    if (failed) {
        CentsAlert(
            title = stringResource(R.string.group_limit_title),
            message = stringResource(R.string.budget_write_failed_general),
            confirmLabel = stringResource(R.string.action_ok),
            onConfirm = { viewModel.failed.value = false },
            onDismiss = { viewModel.failed.value = false },
        )
    }
}

@Composable
private fun LimitRow(
    limit: GroupLimit,
    spent: Money,
    onEdit: () -> Unit,
) {
    val amount = limit.amount ?: return
    val left = amount - spent
    val label = if (left.isNegative) R.string.budget_row_over else R.string.budget_row_left
    CentsListRow(
        title = limit.category?.name ?: stringResource(R.string.budget_general_name),
        subtitle =
            stringResource(
                R.string.budget_row_spent,
                MoneyFormatter.format(spent),
                MoneyFormatter.format(amount),
            ),
        value = stringResource(label, MoneyFormatter.format(if (left.isNegative) -left else left)),
        valueColor = if (left.isNegative) CentsTheme.colors.destructiveText else null,
        onClick = onEdit,
    )
}

@Composable
private fun LimitEditor(
    limit: GroupLimit,
    onClose: () -> Unit,
    onSave: (Long) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(AmountEntry.fromMinorUnits(limit.amount?.minorUnits ?: 0L)) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    CentsSheet(title = limit.category?.name ?: stringResource(R.string.budget_general_name), onDismiss = onClose) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = CentsDimens.spacingL),
            verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingL),
        ) {
            CentsListSection(footer = stringResource(R.string.group_limit_info)) {
                CentsTextField(
                    value = AmountEntry.toTypedText(text),
                    onValueChange = { text = AmountEntry.sanitize(it) },
                    placeholder = stringResource(R.string.group_limit_amount),
                    numeric = true,
                )
            }
            CentsButton(
                text = stringResource(R.string.action_save),
                enabled = AmountEntry.toMinorUnits(text) > 0L,
                onClick = { onSave(AmountEntry.toMinorUnits(text)) },
                modifier = Modifier.padding(horizontal = CentsDimens.screenMargin),
            )
            if (limit.amount != null) {
                CentsListSection {
                    CentsListRow(
                        title = stringResource(R.string.budget_delete),
                        showSeparator = false,
                        onClick = { deleting = true },
                    )
                }
            }
        }
    }
    if (deleting) {
        CentsAlert(
            title = stringResource(R.string.budget_delete_title),
            message = stringResource(R.string.budget_delete_message),
            confirmLabel = stringResource(R.string.action_delete),
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = { onSave(0L) },
            onDismiss = { deleting = false },
            destructive = true,
        )
    }
}
