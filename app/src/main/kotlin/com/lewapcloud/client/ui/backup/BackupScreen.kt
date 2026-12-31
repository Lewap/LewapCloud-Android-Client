package com.lewapcloud.client.ui.backup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.lewapcloud.client.data.remote.dto.BackupStatusDto
import com.lewapcloud.client.data.remote.dto.BackupTargetDto
import com.lewapcloud.client.util.FileFormat

/**
 * Admin backup screen (AGENTS.md §5.6) — mobile mirror of the web GUI's
 * backup panel: scheduler summary, "Run now", and per-target rows with
 * Run/Test/Edit/Delete. Polls /status every 5 s while resumed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupRoute(
    navController: NavHostController,
    viewModel: BackupViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    // Dialog state: add form, edit target, delete confirmation.
    var showAddDialog by remember { mutableStateOf(false) }
    var editingTarget by remember { mutableStateOf<BackupTargetDto?>(null) }
    var deleteCandidate by remember { mutableStateOf<BackupTargetDto?>(null) }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    // Poll /status every 5 s while the screen is resumed (mirrors the web
    // GUI's open-modal polling); stops on pause/dispose. Logout also stops
    // it: the session guard pops this screen and the ViewModel is cleared.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.startPolling()
                Lifecycle.Event.ON_PAUSE -> viewModel.stopPolling()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.stopPolling()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("Backup") },
                navigationIcon = {
                    IconButton(onClick = { navController.navigateUp() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::load, enabled = !state.loading) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                    IconButton(onClick = { showAddDialog = true }) {
                        Icon(Icons.Filled.Backup, contentDescription = "Add target")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
        ) {
            when {
                state.loading && state.status == null -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                else -> {
                    state.status?.let { BackupSummaryCard(it) }
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { viewModel.runNow(null) },
                        enabled = state.status?.running != true && !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (state.status?.running == true) "Running…" else "Run now")
                    }
                    Spacer(Modifier.height(16.dp))
                    if (state.rows.isEmpty()) {
                        Text(
                            "No backup targets configured. Use \"Add target\" to add one.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        state.rows.forEach { row ->
                            BackupTargetRow(
                                row = row,
                                actionsEnabled = !state.busy && state.status?.running != true,
                                onRun = { viewModel.runNow(row.target.name) },
                                onTest = { viewModel.testTarget(row.target.id) },
                                onEdit = { editingTarget = row.target },
                                onDelete = { deleteCandidate = row.target },
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        BackupTargetDialog(
            target = null,
            onDismiss = { showAddDialog = false },
            onSave = { viewModel.saveTarget(it, editId = null) },
        )
    }
    editingTarget?.let { target ->
        BackupTargetDialog(
            target = target,
            onDismiss = { editingTarget = null },
            onSave = { viewModel.saveTarget(it, editId = target.id) },
        )
    }
    deleteCandidate?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Delete backup target") },
            text = {
                Text(
                    "Delete backup target \"${target.name}\"?\n\n" +
                        "Its saved state is removed, but files already backed up " +
                        "on the target host are NOT deleted.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteTarget(target.id, target.name)
                        deleteCandidate = null
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) { Text("Cancel") }
            },
        )
    }
}

/** Scheduler/running badges + the interval summary line (mirrors the web GUI). */
@Composable
private fun BackupSummaryCard(status: BackupStatusDto) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BackupBadge(
                    text = if (status.schedulerEnabled) "Scheduler enabled" else "Scheduler disabled",
                    tone = if (status.schedulerEnabled) BadgeTone.Ok else BadgeTone.Warn,
                )
                BackupBadge(
                    text = if (status.running) "Running…" else "Idle",
                    tone = if (status.running) BadgeTone.Running else BadgeTone.Idle,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Checks every ${formatInterval(status.checkIntervalMs)}, " +
                    "backs up at least every ${formatInterval(status.backupIntervalMs)}, " +
                    "keeps ${status.keepSnapshots} snapshot(s) per target",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** One target row: badges, user@host → remotePath, last success/error, actions. */
@Composable
private fun BackupTargetRow(
    row: BackupTargetRow,
    actionsEnabled: Boolean,
    onRun: () -> Unit,
    onTest: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val target = row.target
    val state = row.state
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    target.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    "${target.host}:${target.port}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BackupBadge(
                    text = if (target.enabled) "Enabled" else "Disabled",
                    tone = if (target.enabled) BadgeTone.Ok else BadgeTone.Warn,
                )
                val probe = state?.lastProbeOk
                BackupBadge(
                    text = when (probe) {
                        null -> "Never probed"
                        true -> "Reachable"
                        false -> "Unreachable"
                    },
                    tone = when (probe) {
                        null -> BadgeTone.Idle
                        true -> BadgeTone.Ok
                        false -> BadgeTone.Fail
                    },
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "${target.user}@${target.host} → ${target.remotePath}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Last success: " + (state?.lastSuccess?.let { FileFormat.formatDate(it) } ?: "Never"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val lastError = state?.lastError
            if (lastError != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Last error (${state?.lastErrorAt?.let { FileFormat.formatDate(it) } ?: "—"}): $lastError",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onRun, enabled = actionsEnabled) { Text("Run") }
                TextButton(onClick = onTest, enabled = actionsEnabled) { Text("Test") }
                TextButton(onClick = onEdit, enabled = actionsEnabled) { Text("Edit") }
                TextButton(onClick = onDelete, enabled = actionsEnabled) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** Semantic badge tones, resolved to theme colors inside the composable. */
private enum class BadgeTone { Ok, Warn, Fail, Running, Idle }

@Composable
private fun BackupBadge(text: String, tone: BadgeTone) {
    val colors = when (tone) {
        BadgeTone.Ok -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        BadgeTone.Warn -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        BadgeTone.Fail -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        BadgeTone.Running -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        BadgeTone.Idle -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = colors.first,
        contentColor = colors.second,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

/** Formats a millisecond interval like the web GUI ("5 min", "30 s", "500 ms"). */
private fun formatInterval(ms: Long): String = when {
    ms >= 60_000 && ms % 60_000 == 0L -> "${ms / 60_000} min"
    ms >= 1_000 && ms % 1_000 == 0L -> "${ms / 1_000} s"
    else -> "$ms ms"
}