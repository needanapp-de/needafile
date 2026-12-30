package de.needanapp.needafile.files

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.EditCalendar
import androidx.compose.material.icons.outlined.FindReplace
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.Today
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import de.needanapp.design.components.ContentDialog
import de.needanapp.design.components.DialogChip
import de.needanapp.design.components.DialogChips
import de.needanapp.design.components.DialogFact
import de.needanapp.design.components.DialogFacts
import de.needanapp.design.components.DialogSwitch
import de.needanapp.design.components.DialogTextField
import de.needanapp.design.components.DialogTool
import de.needanapp.design.components.DialogTools
import de.needanapp.needafile.R
import de.needanapp.needafile.core.FileEntry
import de.needanapp.needafile.core.formatSize
import de.needanapp.needafile.core.isAValidFilename
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** What of a file's name is changed; the rest is shown but can't be edited. */
private enum class NamePart(val label: Int) { NAME(R.string.rename_part_name), EXTENSION(R.string.rename_part_extension), BOTH(R.string.rename_part_both) }

private enum class RenameTool(val label: Int, val icon: ImageVector) {
    INSERT(R.string.rename_tool_insert, Icons.Outlined.Add),
    CLEAN_UP(R.string.rename_tool_clean_up, Icons.Outlined.AutoFixHigh),
    REPLACE(R.string.rename_mode_replace, Icons.Outlined.FindReplace),
}

/** What can be put into a name with one tap. */
private enum class NamePiece(val label: Int, val icon: ImageVector) {
    TODAY(R.string.rename_insert_today, Icons.Outlined.Today),
    MODIFIED(R.string.rename_insert_modified, Icons.Outlined.EditCalendar),
    NUMBER(R.string.rename_insert_number, Icons.Outlined.Tag),
    FOLDER(R.string.rename_insert_folder, Icons.Outlined.Folder),
}

/**
 * Renames one file or folder. A switch picks what of a file's name is changed: the name, the extension or both. Tools
 * help with the name, one open at a time: inserting a date, number or the folder's name, tidying up, and replacing.
 */
@Composable
fun RenameDialog(item: FileEntry, model: FileBrowserModel, operations: FileOperations, onDismiss: () -> Unit) {
    val parent = item.path.substringBeforeLast('/')
    val folderName = remember(item) { model.breadcrumbs(parent).lastOrNull()?.first.orEmpty() }
    val old = remember(item) { NameParts.of(item.name, item.isDirectory) }
    var part by rememberSaveable { mutableStateOf(if (item.isDirectory) NamePart.BOTH else NamePart.NAME) }
    // the part that isn't being edited
    var base by rememberSaveable { mutableStateOf(old.base) }
    var extension by rememberSaveable { mutableStateOf(old.extension) }
    val field = rememberTextFieldState(old.base, TextRange(0, old.base.length))

    // the actions below ask for the name when they run: one kept from an earlier composition would act on an old name
    fun currentParts(): NameParts {
        val typed = field.text.toString()
        return when (part) {
            NamePart.NAME -> NameParts(typed.trimStart(), extension)
            NamePart.EXTENSION -> NameParts(base, NameParts.extensionOf(typed))
            NamePart.BOTH -> NameParts.of(typed.trim(), item.isDirectory)
        }
    }

    fun errorOf(parts: NameParts) = if (parts.base.isBlank()) null else operations.validateNewName(parent, parts.full.trim(), item.name)

    val parts = currentParts()
    val name = parts.full.trim()
    val error = errorOf(parts)
    val canConfirm = parts.base.isNotBlank() && error == null

    fun edit(newPart: NamePart) {
        val parts = currentParts()
        base = parts.base
        extension = parts.extension
        part = newPart
        when (newPart) {
            NamePart.NAME -> field.set(parts.base, TextRange(parts.base.length))
            // not selected: the selection would seem to take in the name before it
            NamePart.EXTENSION -> parts.extension.removePrefix(".").let { field.set(it, TextRange(it.length)) }
            NamePart.BOTH -> field.set(parts.full, TextRange(parts.base.length))
        }
    }

    /** Changes the name without its extension, which the tools leave alone. */
    fun setBase(newBase: String, cursor: Int = newBase.length) {
        field.set(if (part == NamePart.BOTH) newBase + currentParts().extension else newBase, TextRange(cursor))
    }

    fun confirm() {
        val parts = currentParts()
        if (parts.base.isBlank() || errorOf(parts) != null) return
        val name = parts.full.trim()
        onDismiss()
        if (name != item.name) operations.renameTo(item, name)
    }

    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(part) { focusRequester.requestFocus() }
    var tool by rememberSaveable { mutableStateOf<RenameTool?>(null) }
    val inserted = remember { mutableStateMapOf<NamePiece, String>() }
    var cleaned by remember { mutableStateOf(CleanedName(old.base, emptySet())) }
    val find = rememberTextFieldState()
    val replacement = rememberTextFieldState()

    val changesExtension = !parts.extension.equals(old.extension, ignoreCase = true)
    ContentDialog(
        title = stringResource(if (item.isDirectory) R.string.rename_folder else R.string.rename_file),
        confirmLabel = stringResource(R.string.rename),
        onConfirm = ::confirm,
        onDismiss = onDismiss,
        confirmEnabled = canConfirm,
        icon = Icons.Outlined.DriveFileRenameOutline,
        confirmIcon = Icons.Filled.Check,
        caption = listOfNotNull(if (item.isDirectory) null else item.size.formatSize(), model.placeTrail(parent)).joinToString("\n"),
        // a file without an extension only gains from getting one
        note = if (changesExtension && old.extension.isNotEmpty()) {
            stringResource(R.string.rename_extension_warning, old.extension.removePrefix(".").uppercase(Locale.ROOT))
        } else {
            null
        },
        isWarning = true,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!item.isDirectory) DialogSwitch(NamePart.entries, part, { stringResource(it.label) }, { if (it != part) edit(it) })
            DialogTextField(
                state = field,
                label = stringResource(
                    when {
                        item.isDirectory -> R.string.folder_name
                        part == NamePart.BOTH -> R.string.filename
                        else -> part.label
                    },
                ),
                onDone = ::confirm,
                modifier = Modifier.focusRequester(focusRequester),
                before = if (part == NamePart.EXTENSION) "$base." else "",
                after = if (part == NamePart.NAME) extension else "",
                error = error,
            )
            if (part != NamePart.EXTENSION) {
                DialogTools(RenameTool.entries.map { DialogTool(it, it.icon, stringResource(it.label)) }, tool, { tool = it })
                when (tool) {
                    RenameTool.INSERT -> {
                        fun textOf(piece: NamePiece): String = when (piece) {
                            NamePiece.TODAY -> LocalDate.now().toString()
                            NamePiece.MODIFIED -> Instant.ofEpochMilli(item.modified).atZone(ZoneId.systemDefault()).toLocalDate().toString()
                            NamePiece.FOLDER -> folderName
                            NamePiece.NUMBER -> freeNumber { number ->
                                val candidate = insertIntoName(parts.base, number, field.selection.min).text + parts.extension
                                operations.validateNewName(parent, candidate) == null
                            }
                        }
                        DialogChips(
                            NamePiece.entries.filter {
                                when (it) {
                                    NamePiece.MODIFIED -> item.modified > 0
                                    NamePiece.FOLDER -> folderName.isNotBlank() && folderName.isAValidFilename()
                                    else -> true
                                }
                            }.map { piece ->
                                val present = inserted[piece]?.takeIf { it in parts.base }
                                DialogChip(
                                    label = stringResource(piece.label),
                                    onClick = {
                                        if (present != null) {
                                            inserted.remove(piece)
                                            setBase(parts.base.replaceFirst(present, ""))
                                        } else {
                                            // before a selection, which is never overwritten
                                            val result = insertIntoName(parts.base, textOf(piece), field.selection.min)
                                            inserted[piece] = result.inserted
                                            setBase(result.text, result.cursor)
                                        }
                                    },
                                    icon = piece.icon,
                                    isOn = present != null,
                                )
                            },
                        )
                    }

                    RenameTool.CLEAN_UP -> {
                        // what was typed since is the new name to tidy up
                        val current = cleaned.takeIf { it.result == parts.base } ?: CleanedName(parts.base, emptySet())
                        DialogChips(
                            NameCleanUp.entries.map { cleanUp ->
                                val isOn = cleanUp in current.on
                                val next = CleanedName(current.source, cleanUp.toggledIn(current.on))
                                DialogChip(
                                    label = stringResource(cleanUp.label),
                                    onClick = {
                                        cleaned = next
                                        setBase(next.result)
                                    },
                                    icon = if (isOn) Icons.Filled.Check else null,
                                    isOn = isOn,
                                    // one that would change nothing
                                    enabled = isOn || next.result != current.result,
                                )
                            },
                        )
                    }

                    RenameTool.REPLACE -> {
                        val wanted = find.text.toString()
                        val hits = if (wanted.isEmpty()) 0 else parts.base.split(wanted).size - 1
                        fun replaceAll() {
                            val searched = find.text.toString()
                            val base = currentParts().base
                            if (searched.isNotEmpty() && searched in base) setBase(base.replace(searched, replacement.text.toString()))
                        }
                        DialogTextField(find, stringResource(R.string.rename_find), onDone = ::replaceAll)
                        DialogTextField(replacement, stringResource(R.string.rename_replace_with), onDone = ::replaceAll)
                        DialogChips(
                            listOf(
                                DialogChip(
                                    label = if (hits > 0) pluralStringResource(R.plurals.rename_replace_hits, hits, hits) else stringResource(R.string.rename_mode_replace),
                                    onClick = ::replaceAll,
                                    icon = Icons.Outlined.FindReplace,
                                    enabled = hits > 0,
                                ),
                            ),
                        )
                    }

                    null -> Unit
                }
            }
            val facts = nameFacts(name, isFree = canConfirm && name != item.name)
            val previous = when {
                changesExtension -> old.extension.ifEmpty { stringResource(R.string.rename_no_extension) }
                tool != null && name != item.name && part != NamePart.EXTENSION -> item.name
                else -> null
            }
            DialogFacts(listOfNotNull(previous?.let { DialogFact(stringResource(R.string.fact_key_previous), it) }) + facts)
        }
    }
}

/** The name [source] tidied up by the ones [on]. */
private data class CleanedName(val source: String, val on: Set<NameCleanUp>) {
    val result = NameCleanUp.apply(source, on)
}

private val NameCleanUp.label
    get() = when (this) {
        NameCleanUp.COUNTER -> R.string.rename_clean_counter
        NameCleanUp.UMLAUTS -> R.string.rename_clean_umlauts
        NameCleanUp.SPACES -> R.string.rename_clean_spaces
        NameCleanUp.LOWER_CASE -> R.string.rename_clean_lower
        NameCleanUp.UPPER_CASE -> R.string.rename_clean_upper
    }

private fun TextFieldState.set(text: String, selection: TextRange) = edit {
    replace(0, length, text)
    this.selection = TextRange(selection.start.coerceIn(0, text.length), selection.end.coerceIn(0, text.length))
}
