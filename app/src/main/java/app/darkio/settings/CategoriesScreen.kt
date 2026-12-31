package app.darkio.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import app.darkio.R
import app.darkio.data.AppCategory
import app.darkio.data.AppEntry
import app.darkio.data.Category
import app.darkio.data.categoryNameError
import app.darkio.drawer.categoryName
import app.darkio.ui.theme.DarkIOColors
import app.darkio.ui.theme.DarkIOShapes
import app.darkio.ui.theme.DarkIOSize
import app.darkio.ui.theme.DarkIOSpace
import app.darkio.ui.theme.DarkIOType

/** Id'et for feltet til en ny kategori; rigtige id'er er aldrig tomme. */
private const val NEW = ""

/** Indstillinger → Kategorier: opret, omdøb, slet og sortér. "alle" ligger altid først og vises ikke. [apps] er alle installerede. */
@Composable
fun CategoriesScreen(
    categories: List<Category>,
    apps: List<AppEntry>,
    onAdd: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onMove: (id: String, up: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingId by rememberSaveable { mutableStateOf<String?>(null) }
    val names = categories.associate { it.id to categoryName(it) }
    val fixedNames = listOf(stringResource(AppCategory.ALL.labelRes), stringResource(R.string.category_most_used))
    fun taken(id: String) = names.filterKeys { it != id }.values + fixedNames
    BackHandler(enabled = editingId != null) { editingId = null }
    Box(modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .background(DarkIOColors.Bg)
                // Vinduet panorerer ikke (adjustNothing), så listen gør selv plads til tastaturet.
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = DarkIOSpace.S4, end = DarkIOSpace.S4, top = DarkIOSpace.TopInset, bottom = DarkIOSpace.S5)
                .testTag("categories"),
            verticalArrangement = Arrangement.spacedBy(DarkIOSpace.S3),
        ) {
            BasicText(stringResource(R.string.categories_title), style = DarkIOType.Title.copy(color = DarkIOColors.Ink))
            categories.forEachIndexed { index, category ->
                key(category.id) {
                    val id = category.id
                    val name = names.getValue(id)
                    Column(Modifier.fillMaxWidth().clip(DarkIOShapes.Lg).background(DarkIOColors.Surface).padding(DarkIOSpace.S3)) {
                        if (editingId == id) {
                            NameEditor(name, taken(id), onCancel = { editingId = null }) {
                                if (it != name) onRename(id, it)
                                editingId = null
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DarkIOSpace.S2)) {
                                BasicText(name, Modifier.weight(1f).testTag("categoryItem_$id"), style = DarkIOType.Item.copy(color = DarkIOColors.Ink))
                                StepButton(R.string.category_up_glyph, stringResource(R.string.category_move_up, name), "categoryUp_$id", index > 0) { onMove(id, true) }
                                StepButton(R.string.category_down_glyph, stringResource(R.string.category_move_down, name), "categoryDown_$id", index < categories.lastIndex) { onMove(id, false) }
                            }
                            Row {
                                TextButton(R.string.category_rename, "categoryRename_$id", stringResource(R.string.category_rename_label, name)) { editingId = id }
                                if (id != AppCategory.OTHER.slug) {
                                    TextButton(R.string.category_delete, "categoryDelete_$id", stringResource(R.string.category_delete_label, name)) {
                                        editingId = null
                                        deletingId = id
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (editingId == NEW) {
                Column(Modifier.fillMaxWidth().clip(DarkIOShapes.Lg).background(DarkIOColors.Surface).padding(DarkIOSpace.S3)) {
                    NameEditor("", taken(NEW), onCancel = { editingId = null }) {
                        onAdd(it)
                        editingId = null
                    }
                }
            } else {
                TextButton(R.string.category_add, "categoryAdd") { editingId = NEW }
            }
        }
        val deleting = categories.firstOrNull { it.id == deletingId }
        if (deleting != null) {
            val count = apps.count { it.category == deleting.id }
            val name = names.getValue(deleting.id)
            ConfirmationSheet(
                title = stringResource(R.string.category_delete_title, name),
                text = if (count == 0) stringResource(R.string.category_delete_empty) else pluralStringResource(R.plurals.category_delete_desc, count, count, names[AppCategory.OTHER.slug].orEmpty()),
                confirmLabel = R.string.category_delete_action,
                sheetTag = "deleteCategorySheet",
                confirmTag = "confirmDelete",
                cancelTag = "cancelDelete",
                onConfirm = {
                    deletingId = null
                    onDelete(deleting.id)
                },
                onDismiss = { deletingId = null },
            )
        }
    }
}

/** Navnefelt med gem og annullér; [onSave] får det trimmede navn, når det kan bruges. */
@Composable
private fun NameEditor(initial: String, taken: List<String>, onCancel: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    var error by rememberSaveable { mutableStateOf<Int?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // Et uændret navn lukker bare feltet.
    fun save() {
        val name = text.trim()
        error = if (name == initial && initial.isNotEmpty()) null else categoryNameError(name, taken)
        if (error == null) onSave(name)
    }
    val label = stringResource(R.string.category_name_field)
    // Hele editoren ses over tastaturet, også når det åbner eller fejlteksten kommer til.
    val editor = remember { BringIntoViewRequester() }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(keyboard, error) {
        withFrameNanos {} // Efter layout, så fejlteksten er målt.
        editor.bringIntoView()
    }
    Column(Modifier.bringIntoViewRequester(editor)) {
        BasicTextField(
            value = text,
            onValueChange = { text = it; error = null },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = DarkIOSize.FieldHeight)
                .clip(DarkIOShapes.Md)
                .background(DarkIOColors.Bg)
                .padding(DarkIOSpace.S3)
                .focusRequester(focus)
                .semantics { contentDescription = label }
                .testTag("categoryName"),
            textStyle = DarkIOType.Input.copy(color = DarkIOColors.Ink),
            cursorBrush = SolidColor(DarkIOColors.Accent),
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { save() }),
        )
        error?.let {
            BasicText(stringResource(it), Modifier.padding(top = DarkIOSpace.S2).testTag("categoryError"), style = DarkIOType.Data.copy(color = DarkIOColors.Danger))
        }
        Row {
            TextButton(R.string.category_save, "categorySave") { save() }
            TextButton(R.string.category_cancel, "categoryCancel", onClick = onCancel)
        }
    }
}

/** [description] erstatter teksten for TalkBack, når den skal nævne kategorien. */
@Composable
private fun TextButton(text: Int, tag: String, description: String? = null, onClick: () -> Unit) {
    Box(
        Modifier
            .testTag(tag)
            .heightIn(min = DarkIOSize.TouchTarget)
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
            .padding(horizontal = DarkIOSpace.S3),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(stringResource(text), style = DarkIOType.Button.copy(color = DarkIOColors.Accent))
    }
}
