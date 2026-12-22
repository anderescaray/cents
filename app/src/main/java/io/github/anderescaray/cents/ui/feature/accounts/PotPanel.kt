package io.github.anderescaray.cents.ui.feature.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.domain.model.AccountWithBalance
import io.github.anderescaray.cents.domain.model.Money
import io.github.anderescaray.cents.domain.model.PotSummary
import io.github.anderescaray.cents.domain.model.SavingsPot
import io.github.anderescaray.cents.ui.components.CentsAlert
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsSegmentedControl
import io.github.anderescaray.cents.ui.components.CentsSheet
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.feature.recurring.NotificationsOffRow
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme
import io.github.anderescaray.cents.ui.util.AmountEntry
import io.github.anderescaray.cents.ui.util.MoneyFormatter
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID

@Composable
internal fun PotPanel(
    account: AccountWithBalance,
    viewModel: PotViewModel = hiltViewModel(),
) {
    val pots by viewModel.pots.collectAsStateWithLifecycle()
    val failed by viewModel.failed.collectAsStateWithLifecycle()
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    if (failed) {
        CentsAlert(
            title = stringResource(R.string.pots_title),
            message = stringResource(R.string.pots_failed),
            confirmLabel = stringResource(R.string.action_ok),
            onConfirm = { viewModel.failed.value = false },
            onDismiss = { viewModel.failed.value = false },
        )
    }
    val summary = PotSummary(account.balance, pots ?: return)
    PotList(summary) { editing = it }
    editing?.let { id ->
        val before = summary.pots.find { it.id == id }
        PotEditor(
            summary = summary,
            original = before ?: SavingsPot(id, "", null, null, emptyList()),
            onClose = { editing = null },
            onSave = { draft, delta ->
                viewModel.save(before, draft, delta)
                editing = null
            },
            onRemove = {
                viewModel.update(before, null)
                editing = null
            },
        )
    }
}

@Composable
private fun PotList(
    summary: PotSummary,
    onEdit: (String) -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val currency = summary.balance.currency
    CentsListSection(footer = if (expanded) stringResource(R.string.pots_local) else null) {
        CentsListRow(
            title = stringResource(R.string.pots_title),
            subtitle = summary.deficit?.let { stringResource(R.string.pots_short, MoneyFormatter.format(it)) },
            value = if (expanded) stringResource(R.string.pots_hide) else null,
            valueColor = CentsTheme.colors.accentText,
            showChevron = !expanded,
            showSeparator = expanded,
            onClick = { expanded = !expanded },
        )
        if (expanded) {
            CentsListRow(
                title = stringResource(R.string.pots_free),
                value = MoneyFormatter.format(summary.free),
                valueColor = if (summary.free.isNegative) CentsTheme.colors.destructiveText else null,
            )
            summary.pots.forEach { pot ->
                CentsListRow(
                    title = pot.name,
                    subtitle = pot.target?.let { stringResource(R.string.pots_goal, MoneyFormatter.format(it)) },
                    value = MoneyFormatter.format(pot.reserved(currency)),
                    showChevron = true,
                    onClick = { onEdit(pot.id) },
                )
            }
            CentsListRow(
                title = stringResource(R.string.pots_create),
                showSeparator = false,
                onClick = { onEdit(UUID.randomUUID().toString()) },
            )
        }
    }
}

@Composable
private fun PotEditor(
    summary: PotSummary,
    original: SavingsPot,
    onClose: () -> Unit,
    onSave: (SavingsPot, Money) -> Unit,
    onRemove: () -> Unit,
) {
    val currency = summary.balance.currency
    var name by rememberSaveable { mutableStateOf(original.name) }
    var release by rememberSaveable { mutableStateOf(false) }
    var amount by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf(AmountEntry.fromMinorUnits(original.target?.minorUnits ?: 0L)) }
    var monthly by rememberSaveable { mutableStateOf(AmountEntry.fromMinorUnits(original.monthly?.minorUnits ?: 0L)) }
    val delta = Money(AmountEntry.toMinorUnits(amount), currency).let { if (release) -it else it }
    val allowed = summary.canAdjust(original, delta)
    val fresh = original.name.isEmpty()
    val draft =
        original.copy(
            name = name.trim(),
            target = target.optional(currency),
            monthly = monthly.optional(currency),
        )
    CentsSheet(title = if (fresh) stringResource(R.string.pots_create) else original.name, onDismiss = onClose) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(vertical = CentsDimens.spacingL),
            verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingL),
        ) {
            CentsListSection {
                CentsTextField(name, { name = it }, stringResource(R.string.pots_name))
            }
            if (!fresh) {
                val deposit = stringResource(R.string.pots_deposit)
                val withdraw = stringResource(R.string.pots_release)
                CentsSegmentedControl(
                    options = listOf(false, true),
                    selected = release,
                    onSelect = { release = it },
                    label = { if (it) withdraw else deposit },
                    modifier = Modifier.padding(horizontal = CentsDimens.screenMargin),
                )
            }
            PotAmount(
                stringResource(R.string.pots_amount),
                amount,
                if (allowed) {
                    stringResource(R.string.pots_result, MoneyFormatter.format(original.reserved(currency) + delta))
                } else {
                    stringResource(R.string.pots_insufficient)
                },
            ) { amount = it }
            PotAmount(stringResource(R.string.pots_target), target) { target = it }
            PotAmount(stringResource(R.string.pots_monthly), monthly, stringResource(R.string.pots_hint)) {
                monthly = it
            }
            if (draft.monthly != null) NotificationsOffRow()
            CentsButton(
                text = stringResource(R.string.action_save),
                enabled = draft.name.isNotEmpty() && allowed,
                onClick = { onSave(draft, delta) },
                modifier = Modifier.padding(horizontal = CentsDimens.screenMargin),
            )
            if (!fresh) PotHistory(original, onRemove)
        }
    }
}

private fun String.optional(currency: String): Money? =
    Money(AmountEntry.toMinorUnits(this), currency).takeUnless { it.isZero }

@Composable
private fun PotAmount(
    label: String,
    value: String,
    footer: String? = null,
    onChange: (String) -> Unit,
) {
    CentsListSection(header = label, footer = footer) {
        CentsTextField(
            value = AmountEntry.toTypedText(value),
            onValueChange = { onChange(AmountEntry.sanitize(it)) },
            placeholder = stringResource(R.string.pots_input),
            numeric = true,
        )
    }
}

@Composable
private fun PotHistory(
    pot: SavingsPot,
    onRemove: () -> Unit,
) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    if (pot.changes.isNotEmpty()) {
        val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        CentsListSection(header = stringResource(R.string.pots_history)) {
            pot.changes.asReversed().forEach { entry ->
                CentsListRow(title = entry.day.format(date), value = MoneyFormatter.format(entry.delta))
            }
        }
    }
    CentsListSection {
        CentsListRow(
            title = stringResource(R.string.pots_remove),
            showSeparator = false,
            onClick = { confirm = true },
        )
    }
    if (confirm) {
        CentsAlert(
            title = stringResource(R.string.pots_remove),
            message = stringResource(R.string.pots_remove_info),
            confirmLabel = stringResource(R.string.action_delete),
            dismissLabel = stringResource(R.string.action_cancel),
            onConfirm = onRemove,
            onDismiss = { confirm = false },
            destructive = true,
        )
    }
}
