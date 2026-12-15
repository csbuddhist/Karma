package com.karma.android.ui

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.karma.android.AppLanguage
import com.karma.android.R
import com.karma.android.evidence.EvidenceStore
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.karma_mobile_ffi.AuditEventRecord
import uniffi.karma_mobile_ffi.KarmaCore

/**
 * One evidence export, from the verified password to the written ZIP. It outlives the
 * administrator screen, because opening the system file picker stops the activity and so
 * locks the administrator area. The authorization is kept in memory only, covers a single
 * file picker result and expires.
 */
object EvidenceExport {
    private const val AUTHORIZATION_MS = 5 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val runningState = MutableStateFlow(false)
    val running: StateFlow<Boolean> = runningState.asStateFlow()
    /** Elapsed realtime until which a file picker result may be written; main thread only. */
    private var authorizedUntil = 0L

    /** Call only after the administrator password was verified for this export. */
    fun authorize() {
        authorizedUntil = SystemClock.elapsedRealtime() + AUTHORIZATION_MS
    }

    /** Handles the file picker result; [uri] is `null` when it was cancelled. */
    fun onPicked(context: Context, core: KarmaCore, uri: Uri?) {
        val authorized = SystemClock.elapsedRealtime() < authorizedUntil
        authorizedUntil = 0
        if (uri == null) return
        val application = context.applicationContext
        val strings = AppLanguage.localized(application)
        runningState.value = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    if (!authorized) throw IOException("authorization expired")
                    val output = application.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                    output.use { EvidenceStore.exportZip(application, it) }
                }.also {
                    // The picker already created the document; do not leave an empty or partial ZIP.
                    if (it.isFailure) runCatching { DocumentsContract.deleteDocument(application.contentResolver, uri) }
                    val outcome = if (it.isSuccess) "exported" else "failed"
                    runCatching {
                        core.recordAudit(AuditEventRecord(System.currentTimeMillis(), "evidence_export", outcome, null, null, null))
                    }
                }
            }
            runningState.value = false
            val message = result.fold(
                onSuccess = {
                    if (it.unreadable == 0) strings.getString(R.string.evidence_exported, it.exported)
                    else strings.getString(R.string.evidence_exported_with_unreadable, it.exported, it.unreadable)
                },
                onFailure = { strings.getString(if (authorized) R.string.evidence_export_failed else R.string.evidence_export_expired) },
            )
            Toast.makeText(application, message, Toast.LENGTH_LONG).show()
        }
    }
}

/**
 * Returns a function that opens the file picker for an authorized export. Must be called
 * from a composition that stays while the administrator area is locked.
 */
@Composable
fun rememberEvidenceExportLauncher(core: KarmaCore): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        EvidenceExport.onPicked(context, core, uri)
    }
    return {
        EvidenceExport.authorize()
        launcher.launch("karma-evidence-${SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())}.zip")
    }
}
