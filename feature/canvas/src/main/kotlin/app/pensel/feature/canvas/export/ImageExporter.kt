package app.pensel.feature.canvas.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import app.pensel.core.model.ExportFormat
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * Writes exported images: into the shared Pictures/Pensel folder (MediaStore, no permission needed) or into a
 * private cache file handed to other apps through a [FileProvider] for sharing. Call off the main thread.
 */
class ImageExporter(context: Context) {
    private val app = context.applicationContext

    /** The largest export bitmap that fits comfortably in memory (plan §2.10, risk R7). */
    fun maxPixels(): Long {
        val rt = Runtime.getRuntime()
        val free = rt.maxMemory() - (rt.totalMemory() - rt.freeMemory())
        // 4 bytes per pixel, plus headroom for the encoder and the rest of the app.
        return (free / 4 / 3).coerceIn(1_000_000L, MaxPixels)
    }

    /** Saves into Pictures/Pensel; returns the new image's content URI. */
    fun saveToPictures(bitmap: Bitmap, fileName: String, format: ExportFormat): Uri {
        val resolver = app.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$Folder")
            // Hidden from other apps until it is completely written.
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException("MediaStore refused the image")
        try {
            resolver.openOutputStream(uri)?.use { compress(bitmap, format, it) } ?: throw IOException("no output stream")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    /** Writes a temporary file for sharing and returns a URI other apps may read. */
    fun writeForSharing(bitmap: Bitmap, fileName: String, format: ExportFormat): Uri {
        val dir = File(app.cacheDir, "exports").apply { mkdirs() }
        // Only the latest shared image is kept.
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, fileName)
        file.outputStream().use { compress(bitmap, format, it) }
        return FileProvider.getUriForFile(app, "${app.packageName}.files", file)
    }

    private fun compress(bitmap: Bitmap, format: ExportFormat, out: OutputStream) {
        val ok = when (format) {
            ExportFormat.Png -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            ExportFormat.Jpeg -> bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
        }
        if (!ok) throw IOException("could not encode the image")
    }

    companion object {
        const val Folder = "Pensel"
        /** 64 MP: well beyond print size for a sketch, and still encodable in a few seconds. */
        private const val MaxPixels = 64_000_000L
    }
}
