package de.needanapp.needafile.transfer

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import de.needanapp.design.components.ContentDialog
import de.needanapp.design.components.DialogOption
import de.needanapp.design.components.DialogOptions
import de.needanapp.needafile.R
import de.needanapp.needafile.core.FileEntry
import de.needanapp.needafile.core.formatSize
import de.needanapp.needafile.core.toast
import de.needanapp.needafile.errors.describeError
import de.needanapp.needafile.files.getVirtualInnerPath
import de.needanapp.needafile.files.isVirtualPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * [conflicts] among the [items] already exist in the folder [targetPath]. [onDecision] gets the items to copy and the
 * files in them to leave out.
 */
class TransferConflict(
    val items: List<FileEntry>,
    val conflicts: List<FileEntry>,
    val targetPath: String,
    val isMove: Boolean,
    val onDecision: (items: List<FileEntry>, skipped: SkippedFiles) -> Unit,
) {
    fun decide(choice: ConflictChoice, comparison: TransferComparison?) = when (choice) {
        ConflictChoice.OVERWRITE -> onDecision(items, SkippedFiles.NONE)

        ConflictChoice.SKIP -> onDecision(items - conflicts.toSet(), SkippedFiles.NONE)

        ConflictChoice.DIFFERENT_SIZE -> {
            val skipped = comparison?.skipped ?: SkippedFiles.NONE
            val isNothingLeft = comparison != null && comparison.copied(choice).files == 0 && !comparison.hasNewFolders
            onDecision(if (isNothingLeft) emptyList() else items.filterNot { it.sourcePath() in skipped }, skipped)
        }
    }

    private fun FileEntry.sourcePath() = if (path.isVirtualPath()) path.getVirtualInnerPath() else path
}

/** What comparing both sides came to. */
private sealed interface Comparing {
    data object Running : Comparing
    class Done(val comparison: TransferComparison) : Comparing
    class Failed(val message: String) : Comparing
}

/**
 * Asks what happens to items that already exist in the target folder [targetName], with what each answer copies;
 * cancelling copies nothing. The sizes are compared while the dialog shows, which on a server may take a moment.
 */
@Composable
fun TransferConflictPrompt(conflict: TransferConflict, targetName: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var picked by remember(conflict) { mutableStateOf(ConflictChoice.DIFFERENT_SIZE) }
    val state by produceState<Comparing>(Comparing.Running, conflict) {
        value = withContext(Dispatchers.IO) {
            try {
                Comparing.Done(TransferComparison.of(context, conflict.items, conflict.targetPath) { !isActive })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Comparing.Failed(context.describeError(e))
            }
        }
    }
    val comparison = (state as? Comparing.Done)?.comparison
    val failure = (state as? Comparing.Failed)?.message
    // without the sizes only the other two answers are possible, the harmless one is chosen then
    val choice = if (failure != null && picked == ConflictChoice.DIFFERENT_SIZE) ConflictChoice.SKIP else picked

    @Composable
    fun option(value: ConflictChoice, title: Int, enabled: Boolean = true): DialogOption<ConflictChoice> {
        val copied = comparison?.copied(value)
        val detail = when {
            copied != null -> stringResource(R.string.transfer_choice_amount, pluralStringResource(R.plurals.count_files, copied.files, copied.files), copied.bytes.formatSize())
            failure == null -> stringResource(R.string.transfer_comparing)
            else -> null
        }
        return DialogOption(value, stringResource(title), detail, enabled)
    }

    val counts = comparison?.let {
        "\n\n" + stringResource(R.string.transfer_same_size, it.same.files) + "\n" + stringResource(R.string.transfer_other_size, it.changed.files)
    }.orEmpty()
    ContentDialog(
        title = if (conflict.items.size == 1) stringResource(R.string.transfer_conflict_title) else stringResource(R.string.transfer_conflict_count, conflict.conflicts.size, conflict.items.size),
        confirmLabel = stringResource(if (conflict.isMove) R.string.transfer_conflict_move else R.string.transfer_conflict_copy),
        onConfirm = {
            onDismiss()
            if (choice == ConflictChoice.DIFFERENT_SIZE && comparison?.copied(choice)?.files == 0 && !comparison.hasNewFolders) {
                context.toast(R.string.transfer_nothing_differs)
            }
            conflict.decide(choice, comparison)
        },
        onDismiss = onDismiss,
        confirmEnabled = choice != ConflictChoice.DIFFERENT_SIZE || comparison != null,
        icon = Icons.Outlined.FileCopy,
        caption = (conflict.conflicts.singleOrNull()?.name?.plus("\n\n").orEmpty()) + targetName + counts,
        note = failure?.let { stringResource(R.string.transfer_compare_failed, it) },
    ) {
        DialogOptions(
            listOf(
                option(ConflictChoice.DIFFERENT_SIZE, R.string.transfer_only_other_size, enabled = failure == null),
                option(ConflictChoice.OVERWRITE, R.string.transfer_overwrite_all),
                option(ConflictChoice.SKIP, R.string.transfer_skip_existing),
            ),
            choice,
            { picked = it },
        )
    }
}
