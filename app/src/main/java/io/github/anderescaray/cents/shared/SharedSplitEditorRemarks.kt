package io.github.anderescaray.cents.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

/** Under the names: who carries the odd cent, or what is left and who to give it to. */
@Composable
internal fun SplitRemarks(
    people: Map<String, String>,
    self: String,
    split: SplitDraft,
    total: Long,
    onChange: (SplitDraft) -> Unit,
) {
    val rest = split.problem(total) as? SplitProblem.Rest
    when {
        split.people.isEmpty() || total <= 0L -> {
            Unit
        }

        split.mode == SplitMode.EQUAL -> {
            OddCents(people, self, split.people, total)
        }

        split.mode == SplitMode.WEIGHTS -> {
            Note(stringResource(R.string.sh_editor_weights_note), Inset)
        }

        rest != null -> {
            LeftOver(
                rest,
                people.filterKeys { it in split.takers(total) },
                self,
            ) { onChange(split.giveRest(it, total)) }
        }
    }
}

@Composable
private fun OddCents(
    people: Map<String, String>,
    self: String,
    chosen: Set<String>,
    total: Long,
) {
    val odd = remember(chosen, total) { extraCent(total, chosen) }
    if (odd.isEmpty()) return
    val you = stringResource(R.string.sh_editor_to_me)
    val names = people.filterKeys { it in odd }.map { (id, name) -> if (id == self) you else name }
    Note(stringResource(R.string.sh_editor_extra_cent, joined(names)), Inset)
}

@Composable
private fun LeftOver(
    rest: SplitProblem.Rest,
    takers: Map<String, String>,
    self: String,
    give: (String) -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingXs)) {
        Text(
            reason(rest, emptyMap(), self),
            Inset,
            style = CentsTheme.typography.subhead,
            color = CentsTheme.colors.warningText,
        )
        if (takers.isNotEmpty()) {
            WideChoices {
                CentsChip(
                    stringResource(if (rest.over) R.string.sh_editor_take_rest else R.string.sh_editor_give_rest),
                    { choosing = !choosing },
                    selected = choosing,
                )
            }
        }
        Expanding(choosing && takers.isNotEmpty()) {
            WideChoices {
                takers.forEach { (id, name) ->
                    val label = if (id == self) stringResource(R.string.sh_you) else name
                    CentsChip(label, {
                        choosing = false
                        give(id)
                    })
                }
            }
        }
    }
}

/**
 * A name to type. [add] writes it down and hands back who it is, to be ticked at once. A name one of
 * [known] has is asked about first, and [same] is told which of them it is.
 */
@Composable
internal fun AddPerson(
    note: String?,
    known: Map<String, String> = emptyMap(),
    same: (String) -> Unit = {},
    add: (String) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf("") }
    var asking by rememberSaveable { mutableStateOf(false) }
    var apart by rememberSaveable { mutableStateOf(false) }
    val double = known.namesake(name)
    Column(verticalArrangement = Arrangement.spacedBy(CentsDimens.spacingS)) {
        Box(Modifier.clip(RoundedCornerShape(14.dp)).background(CentsTheme.colors.fill)) {
            CentsTextField(
                name,
                { name = it },
                stringResource(R.string.sh_editor_person_name),
                Modifier.testTag(NEW_PERSON_TAG),
            )
        }
        if (note != null) Note(note)
        if (apart && double != null) Note(stringResource(R.string.sh_same_tell_apart))
        if (name.isNotBlank()) {
            Choices {
                CentsChip(stringResource(R.string.sh_editor_add), {
                    if (double == null) add(name.trim()) else asking = true
                }, selected = true)
            }
        }
    }
    if (asking && double != null) {
        AlreadyHere(name.trim(), { same(double) }, { apart = true }) { asking = false }
    }
}

internal const val NEW_PERSON_TAG = "sharedNewPerson"
