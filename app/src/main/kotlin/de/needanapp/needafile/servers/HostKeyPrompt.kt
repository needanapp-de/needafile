package de.needanapp.needafile.servers

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GppMaybe
import androidx.compose.material.icons.outlined.Key
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.needanapp.design.components.ContentDialog
import de.needanapp.design.components.DialogCode
import de.needanapp.needafile.R
import de.needanapp.needafile.remote.HostKeyException
import de.needanapp.needafile.security.KnownHosts

/**
 * Shows the SSH host key of [error] with its fingerprint and asks whether to trust it. A changed key is a warning with
 * the previous key below. Nothing is stored unless the user confirms; then [onTrusted] runs.
 */
@Composable
fun HostKeyPrompt(error: HostKeyException, onTrusted: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val rejection = error.rejection
    val presented = rejection.presented
    val previous = rejection.previous
    val address = if (rejection.port == DEFAULT_SSH_PORT) rejection.host else "${rejection.host}:${rejection.port}"

    ContentDialog(
        title = stringResource(if (previous == null) R.string.host_key_unknown_title else R.string.host_key_changed_title),
        confirmLabel = stringResource(if (previous == null) R.string.host_key_trust else R.string.host_key_accept_new),
        onConfirm = {
            KnownHosts(context).trust(rejection.host, rejection.port, presented)
            onDismiss()
            onTrusted()
        },
        onDismiss = onDismiss,
        isDestructive = previous != null,
        icon = if (previous == null) Icons.Outlined.Key else Icons.Outlined.GppMaybe,
        caption = "$address\n${presented.type}",
        note = stringResource(if (previous == null) R.string.host_key_unknown_message else R.string.host_key_changed_message, address),
    ) {
        DialogCode(stringResource(if (previous == null) R.string.host_key_current else R.string.fact_key_new), presented.fingerprint.inGroups())
        if (previous != null) {
            Spacer(Modifier.height(10.dp))
            // another kind of key is told, as its fingerprint can't be compared anyway
            val label = stringResource(R.string.fact_key_previous) + if (previous.type != presented.type) " (${previous.type})" else ""
            DialogCode(label, previous.fingerprint.inGroups())
        }
    }
}

/** "SHA256:" and the rest in groups of eight, which are easier to compare. */
private fun String.inGroups(): String {
    val start = indexOf(':') + 1
    return take(start) + drop(start).chunked(GROUP_LENGTH).joinToString(" ")
}

private const val GROUP_LENGTH = 8
private const val DEFAULT_SSH_PORT = 22
