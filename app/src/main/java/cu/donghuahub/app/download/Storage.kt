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

    /** Guarda en Movies/DonghuaHub/<Serie>/<archivo> y devuelve el URI como texto. */
    suspend fun saveToMovies(ctx: Context, src: File, folder: String, displayName: String, mime: String): String =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= 29) {
                val resolver = ctx.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                    put(MediaStore.Video.Media.MIME_TYPE, mime)
                    put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/DonghuaHub/$folder")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("No se pudo crear el archivo en Películas")
                try {
                    resolver.openOutputStream(uri)!!.use { out -> src.inputStream().use { it.copyTo(out, 256 * 1024) } }
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                } catch (e: Exception) {
                    resolver.delete(uri, null, null)
                    throw e
                }
                src.delete()
                uri.toString()
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                    "DonghuaHub/$folder",
                ).apply { mkdirs() }
                val dest = File(dir, displayName)
                src.copyTo(dest, overwrite = true)
                src.delete()
                MediaScannerConnection.scanFile(ctx, arrayOf(dest.absolutePath), arrayOf(mime), null)
                Uri.fromFile(dest).toString()
            }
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
            if (uri.scheme == "file") File(uri.path!!).delete() else ctx.contentResolver.delete(uri, null, null)
        } catch (e: Exception) {
            // ya no existe
        }
    }
}
