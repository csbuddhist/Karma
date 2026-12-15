package com.karma.android.ui

import android.text.format.Formatter
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.karma.android.R
import com.karma.android.evidence.EvidenceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.karma_mobile_ffi.AuthException
import uniffi.karma_mobile_ffi.KarmaCore

/**
 * Saved detection images: the switch, how many are stored, export as a ZIP after the
 * administrator password is entered again, and deletion. [onExport] opens the file picker.
 */
@Composable
fun EvidenceSection(core: KarmaCore, onAuthorize: (String) -> Boolean, onExport: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    val summary = remember(refresh) { EvidenceStore.summary(context) }
    var enabled by remember { mutableStateOf(EvidenceStore.isEnabled(context)) }
    var askPassword by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val exporting by EvidenceExport.running.collectAsState()

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_LONG).show()

    Text(stringResource(R.string.evidence_explanation), style = MaterialTheme.typography.bodySmall)
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.evidence_save), modifier = Modifier.weight(1f))
        Switch(checked = enabled, onCheckedChange = { value ->
            // Turning saving off is audited like other weakening changes.
            if (value || onAuthorize("disable_evidence")) {
                EvidenceStore.setEnabled(context, value)
                enabled = value
            }
        })
    }
    Text(
        stringResource(R.string.evidence_summary, summary.count, Formatter.formatShortFileSize(context, summary.bytes)),
        style = MaterialTheme.typography.bodyMedium,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(enabled = !busy && !exporting && summary.count > 0, onClick = { askPassword = true }) {
            Text(stringResource(R.string.evidence_export))
        }
        OutlinedButton(enabled = !busy && !exporting && summary.count > 0, onClick = { confirmDelete = true }) {
            Text(stringResource(R.string.evidence_delete_all))
        }
    }

    if (askPassword) {
        ExportPasswordDialog(core, onDismiss = { askPassword = false }) {
            askPassword = false
            onExport()
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.evidence_delete_all)) },
            text = { Text(stringResource(R.string.evidence_delete_confirm, summary.count)) },
            confirmButton = {
                Button(onClick = {
                    confirmDelete = false
                    if (onAuthorize("delete_evidence")) {
                        busy = true
                        scope.launch {
                            val deleted = withContext(Dispatchers.IO) { EvidenceStore.deleteAll(context) }
                            busy = false
                            refresh++
                            toast(context.getString(R.string.evidence_deleted, deleted))
                        }
                    }
                }) { Text(stringResource(R.string.confirm)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/**
 * Asks for the administrator password again, even inside an open administrator session,
 * because the export contains the images in the clear.
 */
@Composable
private fun ExportPasswordDialog(core: KarmaCore, onDismiss: () -> Unit, onVerified: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.evidence_export)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.evidence_export_warning), style = MaterialTheme.typography.bodySmall)
                PasswordField(password, { password = it }, stringResource(R.string.admin_password))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && password.isNotEmpty(), onClick = {
                val entered = password
                password = ""
                busy = true
                error = null
                scope.launch {
                    val result = withContext(Dispatchers.Default) {
                        runCatching {
                            val session = core.verifyAdminPassword(entered, System.currentTimeMillis())
                            try {
                                core.authorizePrivileged(session.token, "export_evidence", System.currentTimeMillis())
                            } finally {
                                core.endSession(session.token)
                            }
                        }
                    }
                    busy = false
                    result.onSuccess { onVerified() }.onFailure {
                        error = if (it is AuthException.RateLimited) {
                            context.getString(R.string.error_rate_limited, (it.retryAfterMs + 999) / 1000)
                        } else {
                            context.getString(R.string.error_wrong_secret)
                        }
                    }
                }
            }) { Text(stringResource(R.string.evidence_export)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
