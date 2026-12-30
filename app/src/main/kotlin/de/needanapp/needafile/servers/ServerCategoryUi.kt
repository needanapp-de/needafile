package de.needanapp.needafile.servers

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.needanapp.design.components.CardAction
import de.needanapp.design.components.CardMenu
import de.needanapp.design.components.ConfirmDialog
import de.needanapp.design.components.DialogFact
import de.needanapp.design.components.FloatingItemCard
import de.needanapp.design.components.PillAction
import de.needanapp.design.components.PillBar
import de.needanapp.design.components.TextInputDialog
import de.needanapp.needafile.R
import de.needanapp.needafile.core.formatCount
import de.needanapp.needafile.remote.RemoteServersStore
import de.needanapp.needafile.remote.ServerCategoriesStore
import de.needanapp.needafile.remote.ServerCategory
import de.needanapp.needafile.settings.config

/** What can be asked about the categories of the servers. */
sealed interface CategoryDialog {
    /** Names a new category; the server [assignServerId] (when given) goes into it. */
    data class New(val assignServerId: String? = null) : CategoryDialog

    data class Rename(val category: ServerCategory) : CategoryDialog

    data class Delete(val category: ServerCategory) : CategoryDialog
}

/**
 * Shows [dialog] and does what it asks; [onChanged] follows any change. A new category is opened on the servers page,
 * so what goes there next is seen.
 */
@Composable
fun CategoryDialogs(dialog: CategoryDialog?, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val taken = stringResource(R.string.server_category_taken)
    when (dialog) {
        null -> Unit

        is CategoryDialog.New -> TextInputDialog(
            title = stringResource(R.string.server_category_new),
            label = stringResource(R.string.server_category_name),
            initialValue = "",
            confirmLabel = stringResource(R.string.server_category_create),
            onConfirm = { name ->
                val category = ServerCategoriesStore.add(context, name)
                dialog.assignServerId?.let { RemoteServersStore.setCategory(context, setOf(it), category.id) }
                context.config.openServerCategory = category.id
                onChanged()
            },
            onDismiss = onDismiss,
            validate = { name -> if (ServerCategoriesStore.isTaken(context, name)) taken else null },
            icon = Icons.AutoMirrored.Outlined.Label,
        )

        is CategoryDialog.Rename -> TextInputDialog(
            title = stringResource(R.string.server_category_rename_title),
            label = stringResource(R.string.server_category_name),
            initialValue = dialog.category.name,
            confirmLabel = stringResource(R.string.server_category_rename),
            onConfirm = { name ->
                ServerCategoriesStore.rename(context, dialog.category.id, name)
                onChanged()
            },
            onDismiss = onDismiss,
            validate = { name -> if (ServerCategoriesStore.isTaken(context, name, exceptId = dialog.category.id)) taken else null },
            icon = Icons.Outlined.DriveFileRenameOutline,
        )

        is CategoryDialog.Delete -> ConfirmDialog(
            title = stringResource(R.string.server_category_delete_title),
            message = stringResource(R.string.server_category_delete_message),
            confirmLabel = stringResource(R.string.delete),
            onConfirm = {
                ServerCategoriesStore.delete(context, dialog.category.id)
                onChanged()
            },
            onDismiss = onDismiss,
            isDestructive = true,
            icon = Icons.Outlined.Delete,
            caption = dialog.category.name,
            facts = listOf(
                DialogFact(
                    stringResource(R.string.fact_servers_inside),
                    remember(dialog) { RemoteServersStore.getServers(context).count { it.category == dialog.category.id } }.formatCount(),
                ),
            ),
        )
    }
}

/**
 * A category as a card floating in place of the pill, like a server's info: its name and number of servers, the actions
 * rename, move up, move down and delete (after asking, its servers stay). Back runs [onClose]; it slides away while
 * [visible] is false. [onMove] gets -1 for up and 1 for down; [position] and [count] say where it stands among the
 * categories, so it can't move past their ends.
 */
@Composable
fun CategoryCard(
    category: ServerCategory,
    servers: Int,
    position: Int,
    count: Int,
    onRename: () -> Unit,
    onMove: (Int) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    val actions = listOf(
        CardAction(Icons.Outlined.DriveFileRenameOutline, stringResource(R.string.server_category_rename)) {
            onClose()
            onRename()
        },
        CardAction(Icons.Outlined.ArrowUpward, stringResource(R.string.server_category_up), enabled = position > 0) { onMove(-1) },
        CardAction(Icons.Outlined.ArrowDownward, stringResource(R.string.server_category_down), enabled = position < count - 1) { onMove(1) },
        CardAction(Icons.Outlined.Delete, stringResource(R.string.delete), isDestructive = true) {
            onClose()
            onDelete()
        },
    )
    FloatingItemCard(
        title = category.name,
        subtitle = pluralStringResource(R.plurals.server_category_summary, servers, servers),
        menu = CardMenu(actions, emptyList()),
        expanded = false,
        onFold = onClose,
        visible = visible,
        modifier = modifier,
        details = {
            Text(
                stringResource(R.string.server_category_delete_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 14.dp),
            )
        },
    )
}

/** What the plus of the servers page makes: a server or a category. */
@Composable
fun serverCreateBar(onAddServer: () -> Unit, onNewCategory: () -> Unit) = PillBar(
    icon = Icons.Outlined.Add,
    label = stringResource(R.string.create_new_title),
    groups = listOf(
        listOf(
            PillAction(Icons.Outlined.Dns, stringResource(R.string.add_server), shortLabel = stringResource(R.string.server_short), onClick = onAddServer),
            PillAction(Icons.AutoMirrored.Outlined.Label, stringResource(R.string.server_category_new), shortLabel = stringResource(R.string.server_category), onClick = onNewCategory),
        ),
    ),
)
