package app.pensel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import app.pensel.core.model.ProjectSummary
import app.pensel.feature.gallery.BackupAction
import app.pensel.feature.gallery.R as GalleryR
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.util.UUID

class GalleryBackupBinding(
    val busy: Boolean,
    val message: String?,
    val onMessageShown: () -> Unit,
    val onExportDrawing: (ProjectSummary) -> Unit,
    val onBackupAction: (BackupAction) -> Unit,
)

/**
 * Connects the gallery's `.pensel` file export/import and `.zip` sketchbook backup actions to Android's Storage Access
 * Framework (SAF), so users can save to or open from local storage, Google Drive, Nextcloud, or any other provider
 * installed on the device – with zero permissions and zero proprietary SDKs (decision 0012).
 */
@Composable
fun rememberGalleryBackup(container: AppContainer): GalleryBackupBinding {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf<ProjectSummary?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }

    val createDrawingFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val project = pendingExport
        pendingExport = null
        if (uri == null || project == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            try {
                val ok = exportDrawingToUri(context, container, project, uri)
                message = if (ok) {
                    resources.getString(GalleryR.string.backup_exported_drawing, project.name)
                } else {
                    resources.getString(GalleryR.string.backup_error_export)
                }
            } catch (e: Exception) {
                Log.w(Tag, "export drawing failed", e)
                message = resources.getString(GalleryR.string.backup_error_export)
            } finally {
                busy = false
            }
        }
    }

    val openDrawingFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            try {
                val imported = importDrawingFromUri(context, container, uri)
                message = resources.getString(GalleryR.string.backup_imported_drawing, imported.name)
            } catch (e: Exception) {
                Log.w(Tag, "import drawing failed", e)
                message = resources.getString(GalleryR.string.backup_error_import)
            } finally {
                busy = false
            }
        }
    }

    val createBackupZip = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            try {
                val count = exportBackupToUri(context, container, uri)
                message = resources.getQuantityString(GalleryR.plurals.backup_exported_count, count, count)
            } catch (e: Exception) {
                Log.w(Tag, "export backup failed", e)
                message = resources.getString(GalleryR.string.backup_error_export)
            } finally {
                busy = false
            }
        }
    }

    val openBackupZip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            busy = true
            try {
                val count = importBackupFromUri(context, container, uri)
                message = resources.getQuantityString(GalleryR.plurals.backup_imported_count, count, count)
            } catch (e: Exception) {
                Log.w(Tag, "restore backup failed", e)
                message = resources.getString(GalleryR.string.backup_error_restore)
            } finally {
                busy = false
            }
        }
    }

    return GalleryBackupBinding(
        busy = busy,
        message = message,
        onMessageShown = { message = null },
        onExportDrawing = { project ->
            pendingExport = project
            createDrawingFile.launch(suggestedDrawingFileName(project.name))
        },
        onBackupAction = { action ->
            when (action) {
                BackupAction.ImportDrawing -> openDrawingFile.launch(arrayOf("*/*"))
                BackupAction.ExportBackup -> createBackupZip.launch("pensel-backup-${LocalDate.now()}.zip")
                BackupAction.ImportBackup -> openBackupZip.launch(arrayOf("application/zip", "application/octet-stream"))
            }
        },
    )
}

private suspend fun exportDrawingToUri(context: Context, container: AppContainer, project: ProjectSummary, uri: Uri): Boolean {
    val tmp = tempFile(context, "export-${UUID.randomUUID()}.pensel")
    try {
        if (!container.storage.exportDocument(project.id, tmp)) return false
        copyFileToUri(context, tmp, uri)
        return true
    } finally {
        tmp.delete()
    }
}

private suspend fun importDrawingFromUri(context: Context, container: AppContainer, uri: Uri): ProjectSummary {
    val tmp = tempFile(context, "import-${UUID.randomUUID()}.pensel")
    try {
        copyUriToFile(context, uri, tmp)
        val fallback = displayName(context, uri)?.removeSuffix(".pensel")?.trim().orEmpty()
        return container.storage.importDocument(tmp, fallbackName = fallback)
    } finally {
        tmp.delete()
    }
}

private suspend fun exportBackupToUri(context: Context, container: AppContainer, uri: Uri): Int {
    val tmp = tempFile(context, "backup-${UUID.randomUUID()}.zip")
    try {
        val count = container.storage.exportBackupZip(tmp)
        copyFileToUri(context, tmp, uri)
        return count
    } finally {
        tmp.delete()
    }
}

private suspend fun importBackupFromUri(context: Context, container: AppContainer, uri: Uri): Int {
    val tmp = tempFile(context, "restore-${UUID.randomUUID()}.zip")
    try {
        copyUriToFile(context, uri, tmp)
        return container.storage.importBackupZip(tmp)
    } finally {
        tmp.delete()
    }
}

private suspend fun copyFileToUri(context: Context, source: File, target: Uri) = withContext(Dispatchers.IO) {
    val out = context.contentResolver.openOutputStream(target) ?: throw IOException("Could not open output stream")
    out.use { output -> source.inputStream().use { input -> input.copyTo(output) } }
}

private suspend fun copyUriToFile(context: Context, source: Uri, target: File) = withContext(Dispatchers.IO) {
    val input = context.contentResolver.openInputStream(source) ?: throw IOException("Could not open input stream")
    input.use { stream -> target.outputStream().use { out -> stream.copyTo(out) } }
}

private fun tempFile(context: Context, name: String): File {
    val dir = File(context.cacheDir, "backup-tmp").apply { mkdirs() }
    return File(dir, name)
}

private fun displayName(context: Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
        }
    }.getOrNull()

private fun suggestedDrawingFileName(name: String): String {
    val sanitized = name.trim().replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "drawing" }
    return if (sanitized.endsWith(".pensel", ignoreCase = true)) sanitized else "$sanitized.pensel"
}

private const val Tag = "PenselBackup"
