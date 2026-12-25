package io.github.anderescaray.cents.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

internal const val ADD_NAME_TAG = "sharedAddName"

/** The owner first and the rest by name. Records come back in no order anybody would recognise. */
internal fun Space.listed(self: String): List<Pair<String, String>> =
    members.toList().sortedWith(
        compareByDescending<Pair<String, String>> { it.first == self }.thenBy(
            String.CASE_INSENSITIVE_ORDER,
        ) { it.second },
    )

/**
 * Somebody typed in, or one tap for somebody already known. Neither lets anybody in: a name is
 * only something to split with. The name stays in the field until it has been written.
 */
@Composable
internal fun AddByName(
    space: Space,
    vm: SharedViewModel,
) {
    val data by vm.book.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    Row(
        Modifier.screenMargin().fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
    ) {
        LabelledField(
            stringResource(R.string.sh_createflow_add),
            name,
            { name = it },
            Modifier.weight(1f),
            Modifier.testTag(ADD_NAME_TAG),
        )
        RoundIconButton(
            R.drawable.ic_plus,
            stringResource(R.string.sh_createflow_add_action),
            {
                val typed = name.trim()
                // Read again here: a second tap finds the field already empty.
                if (typed.isNotEmpty()) {
                    vm.perform({ name = "" }) {
                        update(space.id) { it.copy(members = it.members + (newId() to typed)) }
                        space.id
                    }
                }
            },
            Modifier.padding(bottom = 3.dp),
            filled = name.isNotBlank() && !busy,
            background = CentsTheme.colors.fill,
            enabled = name.isNotBlank() && !busy,
        )
    }
    Note(stringResource(R.string.sh_createflow_add_note), Modifier.screenMargin())
    data?.let { KnownPeople(space, it, vm) }
}

@Composable
private fun KnownPeople(
    space: Space,
    book: SharedBook,
    vm: SharedViewModel,
) {
    // One chip a person, however many entries the owner has for them, and none for who is here.
    val known =
        remember(space, book) {
            val here = space.members.keys + space.merges.keys
            book.contacts().filter { contact -> contact.memberIds.none { it in here } }
        }
    if (known.isEmpty()) return
    SheetSection(stringResource(R.string.sh_createflow_known)) {
        Box(Modifier.screenMargin()) {
            Choices {
                known.forEach { (id, name) ->
                    CentsChip(
                        name,
                        { vm.change(space) { it.copy(members = it.members + (id to name)) } },
                        colorArgb = colorOf(id),
                    )
                }
            }
        }
    }
}
