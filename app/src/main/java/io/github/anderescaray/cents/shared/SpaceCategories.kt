package io.github.anderescaray.cents.shared

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import io.github.anderescaray.cents.R
import io.github.anderescaray.cents.ui.components.CentsButton
import io.github.anderescaray.cents.ui.components.CentsColorPicker
import io.github.anderescaray.cents.ui.components.CentsListRow
import io.github.anderescaray.cents.ui.components.CentsListSection
import io.github.anderescaray.cents.ui.components.CentsTextField
import io.github.anderescaray.cents.ui.feature.categories.CategoryPalette

/** The space's own categories. Everyone in it sees the same ones, and anyone can look after them. */
@Composable
internal fun SpaceCategories(
    space: Space,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var editing by remember { mutableStateOf<SpaceCategory?>(null) }
    val chosen = editing
    if (chosen != null) {
        CategoryForm(space, chosen, vm) { editing = null }
        return
    }
    val all = space.categories.values.sortedWith(compareBy({ it.archived }, { it.name.lowercase() }))
    Form(stringResource(R.string.categories_title), close) {
        CentsListSection {
            all.forEach { category ->
                CentsListRow(
                    category.name,
                    subtitle = if (category.archived) stringResource(R.string.sh_category_archived) else null,
                    leading = { space.CategoryMark(category.id) },
                    showChevron = true,
                    onClick = { editing = category },
                )
            }
            CentsListRow(
                stringResource(R.string.sh_category_new),
                showSeparator = false,
                onClick = { editing = SpaceCategory(newId(), "") },
            )
        }
    }
}

@Composable
private fun CategoryForm(
    space: Space,
    original: SpaceCategory,
    vm: SharedViewModel,
    close: () -> Unit,
) {
    var draft by remember { mutableStateOf(original) }
    val taken = space.categories.values.any { it.id != original.id && it.name.equals(draft.name.trim(), true) }

    fun save(category: SpaceCategory) {
        vm.change(space) { it.copy(categories = it.categories + (category.id to category)) }
        close()
    }
    val title = original.name.ifBlank { stringResource(R.string.sh_category_new) }
    Form(title, close) {
        CentsTextField(draft.name, { draft = draft.copy(name = it) }, stringResource(R.string.sh_category))
        if (taken) Note(stringResource(R.string.category_name_taken))
        Choices { IconChip(draft.emoji) { draft = draft.copy(emoji = it) } }
        CentsColorPicker(CategoryPalette, draft.shade, { draft = draft.copy(color = it) })
        CentsButton(
            stringResource(R.string.sh_save),
            { save(draft.copy(name = draft.name.trim())) },
            enabled = draft.name.isNotBlank() && !taken,
        )
        if (original.id in space.categories) {
            // Put away rather than deleted: what was filed under it keeps its name.
            val label = if (original.archived) R.string.sh_unarchive else R.string.sh_archive
            CentsListSection {
                CentsListRow(stringResource(label), showSeparator = false, onClick = {
                    save(original.copy(archived = !original.archived))
                })
            }
        }
    }
}
