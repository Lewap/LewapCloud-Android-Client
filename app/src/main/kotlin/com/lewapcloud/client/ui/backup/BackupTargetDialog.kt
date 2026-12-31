package com.lewapcloud.client.ui.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.lewapcloud.client.data.remote.dto.BackupTargetDto
import com.lewapcloud.client.data.remote.dto.BackupTargetRequest

/**
 * Add/edit form for a backup target (mirrors the web GUI's target form).
 * [target] == null adds a new target; otherwise the name is read-only —
 * it keys the backup state and remote snapshots, so the server rejects
 * changes (AGENTS.md §5.6).
 *
 * Pre-validates with the same rules as the server ([BackupViewModel.validateTarget])
 * and only calls [onSave] when the form is valid; server-side errors
 * (e.g. 409 duplicate name) surface as snackbars from the ViewModel.
 */
@Composable
fun BackupTargetDialog(
    target: BackupTargetDto?,
    onDismiss: () -> Unit,
    onSave: (BackupTargetRequest) -> Unit,
) {
    val isEdit = target != null
    var name by remember { mutableStateOf(target?.name ?: "") }
    var host by remember { mutableStateOf(target?.host ?: "") }
    var port by remember { mutableStateOf((target?.port ?: 22).toString()) }
    var user by remember { mutableStateOf(target?.user ?: "") }
    var keyPath by remember { mutableStateOf(target?.keyPath ?: "") }
    var remotePath by remember { mutableStateOf(target?.remotePath ?: "") }
    var enabled by remember { mutableStateOf(target?.enabled ?: true) }
    var error by remember { mutableStateOf<String?>(null) }

    fun buildRequest(): BackupTargetRequest = BackupTargetRequest(
        name = name.trim(),
        host = host.trim(),
        // Unparseable ports become -1 and fail validation with the server's message.
        port = port.trim().toIntOrNull() ?: -1,
        user = user.trim(),
        keyPath = keyPath.trim(),
        remotePath = remotePath.trim(),
        enabled = enabled,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (isEdit) "Edit backup target: ${target!!.name}" else "Add backup target",
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        error = null
                    },
                    label = { Text("Name") },
                    singleLine = true,
                    // The name keys the backup state and remote snapshots — immutable.
                    readOnly = isEdit,
                    supportingText = if (isEdit) {
                        { Text("The name cannot be changed") }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = host,
                    onValueChange = {
                        host = it
                        error = null
                    },
                    label = { Text("Host") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = {
                        port = it
                        error = null
                    },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = user,
                    onValueChange = {
                        user = it
                        error = null
                    },
                    label = { Text("User") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = keyPath,
                    onValueChange = {
                        keyPath = it
                        error = null
                    },
                    label = { Text("SSH key path (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = remotePath,
                    onValueChange = {
                        remotePath = it
                        error = null
                    },
                    label = { Text("Remote path") },
                    singleLine = true,
                    supportingText = { Text("Absolute path on the target host") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                    Text("Enabled", modifier = Modifier.padding(start = 8.dp))
                }
                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val request = buildRequest()
                    val invalid = BackupViewModel.validateTarget(request, isCreate = !isEdit)
                    if (invalid != null) {
                        error = invalid
                    } else {
                        onSave(request)
                        onDismiss()
                    }
                },
            ) {
                Text(if (isEdit) "Save" else "Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}