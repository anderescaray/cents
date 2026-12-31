package io.github.anderescaray.cents.shared

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import io.github.anderescaray.cents.domain.model.searchKey
import io.github.anderescaray.cents.ui.components.CentsChip
import io.github.anderescaray.cents.ui.components.RoundIconButton
import io.github.anderescaray.cents.ui.components.screenMargin
import io.github.anderescaray.cents.ui.theme.CentsDimens
import io.github.anderescaray.cents.ui.theme.CentsTheme

internal const val ADD_NAME_TAG = "sharedAddName"

/** The owner first and the rest by name. Records come back in no order anybody would recognise. */
internal fun Space.listed(self: String): List<Pair<String, String>> =
    present.toList().sortedWith(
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
    // Somebody already known whose name has to be told apart first. Blank for somebody new.
    var known by rememberSaveable { mutableStateOf("") }
    var knownName by rememberSaveable { mutableStateOf("") }
    var asking by rememberSaveable { mutableStateOf(false) }
    var apart by rememberSaveable { mutableStateOf(false) }
    val double = remember(space, name) { space.namesake(name) }
    val clear = {
        name = ""
        known = ""
        knownName = ""
        apart = false
    }
    Row(
        Modifier.screenMargin().fillMaxWidth(),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(CentsDimens.spacingS),
    ) {
        NameField(name, knownName, clear, { known = "" }) { name = it }
        AddButton(name.isNotBlank() && !busy) {
            val typed = name.trim()
            // Read again here: a second tap finds the field already empty.
            if (typed.isNotEmpty() && double != null) {
                asking = true
            } else if (typed.isNotEmpty()) {
                vm.perform({ clear() }) {
                    update(space.id) { it.readmit(known.ifEmpty(::newId), typed) }
                    space.id
                }
            }
        }
    }
    if (apart && double != null) FieldProblem(stringResource(R.string.sh_same_tell_apart))
    if (asking) {
        val forget = { if (known.isNotEmpty()) clear() }
        AlreadyHere(name.trim(), { bringBack(space, vm, double, clear) }, { apart = true }, forget) { asking = false }
    }
    data?.let { book ->
        KnownPeople(space, book) { id, called ->
            if (space.namesake(called, except = id) == null) {
                vm.change(space) { it.readmit(id, called) }
            } else {
                name = called
                known = id
                knownName = called
                asking = true
            }
        }
    }
}

/** Whoever is here already is nobody to add. Whoever was taken out comes back as who they were. */
private fun bringBack(
    space: Space,
    vm: SharedViewModel,
    person: String?,
    done: () -> Unit,
) {
    if (person != null && person !in space.present) {
        vm.change(space) { it.readmit(person, it.members.getValue(person)) }
    }
    done()
}

/** The name being typed. [other] when it is no longer an edit of [knownName], but somebody else's. */
@Composable
private fun RowScope.NameField(
    name: String,
    knownName: String,
    clear: () -> Unit,
    other: () -> Unit,
    change: (String) -> Unit,
) = LabelledField(
    stringResource(R.string.sh_createflow_add),
    name,
    { typed ->
        if (typed.isEmpty()) clear() else change(typed)
        if (knownName.searchKey() !in typed.searchKey()) other()
    },
    Modifier.weight(1f),
    Modifier.testTag(ADD_NAME_TAG),
)

@Composable
private fun AddButton(
    enabled: Boolean,
    add: () -> Unit,
) = RoundIconButton(
    R.drawable.ic_plus,
    stringResource(R.string.sh_createflow_add_action),
    add,
    Modifier.padding(bottom = 3.dp),
    filled = enabled,
    background = CentsTheme.colors.fill,
    enabled = enabled,
)

@Composable
private fun KnownPeople(
    space: Space,
    book: SharedBook,
    add: (String, String) -> Unit,
) {
    // One chip a person, however many entries the owner has for them, and none for who is here.
    val known =
        remember(space, book) {
            // Only an administrator can bring back somebody who was taken out.
            val here = (if (space.admin) space.present else space.members).keys + space.merges.keys
            book.contacts().filter { contact -> contact.memberIds.none { it in here } }
        }
    if (known.isEmpty()) return
    SheetSection(stringResource(R.string.sh_createflow_known)) {
        Box(Modifier.screenMargin()) {
            Choices {
                known.forEach { (id, name, entries) ->
                    // Under the entry they had here, when the owner has them under several.
                    val back = entries.find { it in space.gone && it in space.members }
                    CentsChip(
                        name,
                        { add(back ?: id, name) },
                        colorArgb = colorOf(id),
                    )
                }
            }
        }
    }
}
