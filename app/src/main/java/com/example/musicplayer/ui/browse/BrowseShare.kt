package com.example.musicplayer.ui.browse

// Context: Grants temporary read access to selected files through the Android Sharesheet.

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.musicplayer.data.local.deleteStorageTree
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal suspend fun buildBrowseShare(context: Context, paths: List<String>): Intent = withContext(Dispatchers.IO) {
    val files = paths.map { File(it).absoluteFile }
    require(files.isNotEmpty() && files.all { it == it.canonicalFile && it.isFile && it.canRead() }) {
        "Some selected files are unavailable."
    }
    val authority = "${context.packageName}.browse-files"
    val cache = File(context.cacheDir, "browse-share")
    val thisShare = File(cache, UUID.randomUUID().toString())
    val scope = currentCoroutineContext()
    val uris = try {
        val staleBefore = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        cache.listFiles()?.filter { it.lastModified() < staleBefore }?.forEach { deleteStorageTree(it) }
        files.mapIndexed { index, file ->
            scope.ensureActive()
            try {
                FileProvider.getUriForFile(context, authority, file)
            } catch (_: IllegalArgumentException) {
                val copy = File(File(thisShare, index.toString()), file.name)
                if (!copy.parentFile!!.mkdirs()) throw IOException("Could not prepare the selected file for sharing.")
                file.inputStream().use { input ->
                    copy.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            scope.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                        }
                    }
                }
                FileProvider.getUriForFile(context, authority, copy)
            }
        }
    } catch (error: Exception) {
        deleteStorageTree(thisShare)
        throw error
    }

    val types = files.map {
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.extension.lowercase()) ?: "application/octet-stream"
    }.distinct()
    val type = types.singleOrNull() ?: types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
    val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE)
        .setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    if (uris.size == 1) intent.putExtra(Intent.EXTRA_STREAM, uris.single())
    else intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    intent.clipData = ClipData.newUri(context.contentResolver, "Files", uris.first()).apply {
        uris.drop(1).forEach { addItem(ClipData.Item(it)) }
    }
    Intent.createChooser(intent, "Share files")
}
