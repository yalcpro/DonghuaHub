package cu.donghuahub.app.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

object Storage {
    fun safe(s: String): String =
        s.replace(Regex("[\\\\/:*?\"<>|]"), "").replace(Regex("\\s+"), " ").trim().ifBlank { "Serie" }

    fun workDir(ctx: Context): File =
        (ctx.getExternalFilesDir("tmp") ?: File(ctx.filesDir, "tmp")).apply { mkdirs() }

    fun cleanTemp(ctx: Context, prefix: String) {
        workDir(ctx).listFiles()?.filter { it.name.startsWith(prefix) }?.forEach {
            if (it.isDirectory) it.deleteRecursively() else it.delete()
        }
    }

    /**
     * Guarda el video final.
     * - Si el usuario eligió una carpeta ([tree]): <carpeta>/<Serie>/archivo (o directo en la carpeta).
     * - Si no: Download/DonghuaHub/<Serie>/archivo.
     * [serieFolder] = null → sin subcarpeta por serie.
     */
    suspend fun save(
        ctx: Context, src: File, tree: String, serieFolder: String?, displayName: String, mime: String,
    ): String = withContext(Dispatchers.IO) {
        if (tree.isNotBlank()) return@withContext saveToTree(ctx, src, Uri.parse(tree), serieFolder, displayName, mime)
        val rel = "Download/DonghuaHub" + (serieFolder?.let { "/$it" } ?: "")
        if (Build.VERSION.SDK_INT >= 29) {
            val resolver = ctx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, rel)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("No se pudo crear el archivo en Descargas")
            try {
                resolver.openOutputStream(uri)!!.use { out -> src.inputStream().use { it.copyTo(out, 512 * 1024) } }
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            src.delete()
            uri.toString()
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                rel.removePrefix("Download/"),
            ).apply { mkdirs() }
            val dest = File(dir, displayName)
            src.copyTo(dest, overwrite = true)
            src.delete()
            MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), arrayOf(mime), null)
            Uri.fromFile(dest).toString()
        }
    }

    private fun saveToTree(ctx: Context, src: File, tree: Uri, serieFolder: String?, name: String, mime: String): String {
        var dir = androidx.documentfile.provider.DocumentFile.fromTreeUri(ctx, tree)
            ?: throw IOException("No se puede abrir la carpeta elegida. Elígela de nuevo en Ajustes.")
        if (!dir.canWrite()) throw IOException("Sin permiso para escribir en la carpeta elegida. Elígela de nuevo en Ajustes.")
        if (serieFolder != null) {
            dir = dir.findFile(serieFolder)?.takeIf { it.isDirectory }
                ?: dir.createDirectory(serieFolder)
                ?: throw IOException("No se pudo crear la carpeta $serieFolder")
        }
        dir.findFile(name)?.delete()
        val file = dir.createFile(mime, name.substringBeforeLast('.'))
            ?: throw IOException("No se pudo crear el archivo")
        try {
            ctx.contentResolver.openOutputStream(file.uri)!!.use { out -> src.inputStream().use { it.copyTo(out, 512 * 1024) } }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        src.delete()
        return file.uri.toString()
    }

    fun sizeOf(ctx: Context, uriStr: String): Long = try {
        val uri = Uri.parse(uriStr)
        if (uri.scheme == "file") File(uri.path!!).length()
        else ctx.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
    } catch (e: Exception) {
        0L
    }

    fun deleteOutput(ctx: Context, uriStr: String?) {
        if (uriStr.isNullOrBlank()) return
        try {
            val uri = Uri.parse(uriStr)
            when {
                uri.scheme == "file" -> File(uri.path!!).delete()
                android.provider.DocumentsContract.isDocumentUri(ctx, uri) &&
                    uri.authority != "media" -> android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, uri)
                else -> ctx.contentResolver.delete(uri, null, null)
            }
        } catch (e: Exception) {
            // ya no existe
        }
    }
}
