package com.example.device

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File

data class DeviceFileItem(
    val name: String,
    val uriString: String,
    val mimeType: String,
    val sizeBytes: Long,
    val source: String
)

/**
 * Scoped-storage-safe file access: files Jarvis itself saved
 * (Download/Jarvis, Pictures/Jarvis, Movies/Jarvis) plus the app-specific
 * external folder. No broad storage permission is required or requested.
 */
object DeviceFiles {

    fun listJarvisFiles(context: Context): List<DeviceFileItem> {
        val out = ArrayList<DeviceFileItem>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val seeds = listOf(
                "Download/ARU%" to "Download/ARU",
                "Pictures/ARU%" to "Pictures/ARU",
                "Movies/ARU%" to "Movies/ARU",
                "Download/Jarvis%" to "Download/Jarvis",
                "Pictures/Jarvis%" to "Pictures/Jarvis",
                "Movies/Jarvis%" to "Movies/Jarvis"
            )
            for ((like, label) in seeds) {
                runCatching {
                    context.contentResolver.query(
                        MediaStore.Files.getContentUri("external"),
                        arrayOf(
                            MediaStore.Files.FileColumns._ID,
                            MediaStore.Files.FileColumns.DISPLAY_NAME,
                            MediaStore.Files.FileColumns.MIME_TYPE,
                            MediaStore.Files.FileColumns.SIZE
                        ),
                        MediaStore.Files.FileColumns.RELATIVE_PATH + " LIKE ?",
                        arrayOf(like),
                        MediaStore.Files.FileColumns.DATE_ADDED + " DESC"
                    )?.use { c ->
                        while (c.moveToNext() && out.size < 300) {
                            val id = c.getLong(0)
                            val uri = MediaStore.Files.getContentUri("external").buildUpon()
                                .appendPath(id.toString()).build()
                            out.add(
                                DeviceFileItem(
                                    name = c.getString(1).orEmpty().ifBlank { "file" },
                                    uriString = uri.toString(),
                                    mimeType = c.getString(2).orEmpty().ifBlank { "*/*" },
                                    sizeBytes = if (c.isNull(3)) 0L else c.getLong(3),
                                    source = label
                                )
                            )
                        }
                    }
                }
            }
        }
        // App-specific external folders (always accessible, no permission needed).
        // ARU is the current folder; legacy Jarvis folder is still listed so
        // files saved before the rename remain visible.
        runCatching {
            for (folderName in listOf("ARU", "Jarvis")) {
                val dir = File(context.getExternalFilesDir(null), folderName)
                dir.listFiles()?.sortedByDescending { it.lastModified() }?.take(100)?.forEach { f ->
                    if (out.none { it.name == f.name }) {
                        out.add(
                            DeviceFileItem(
                                name = f.name,
                                uriString = Uri.fromFile(f).toString(),
                                mimeType = mimeForName(f.name),
                                sizeBytes = f.length(),
                                source = "App folder"
                            )
                        )
                    }
                }
            }
        }
        return out
    }

    fun readTextPreview(context: Context, uriString: String, maxChars: Int = 12_000): String {
        val uri = Uri.parse(uriString)
        return context.contentResolver.openInputStream(uri)?.bufferedReader()
            ?.use { it.readText().take(maxChars) }.orEmpty()
    }

    fun openFile(context: Context, item: DeviceFileItem) {
        val uri = Uri.parse(item.uriString)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, item.mimeType.ifBlank { "*/*" })
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun shareFile(context: Context, item: DeviceFileItem) {
        val uri = Uri.parse(item.uriString)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = item.mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, "Share ${item.name}")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun mimeForName(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "pdf" -> "application/pdf"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "mp4" -> "video/mp4"
        "txt" -> "text/plain"
        "html", "htm" -> "text/html"
        "csv" -> "text/csv"
        "json" -> "application/json"
        else -> "*/*"
    }

    /** Saves generated image bytes into Pictures/Jarvis; returns content uri string. */
    fun saveImageBytes(context: Context, bytes: ByteArray, fileName: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/ARU")
            }
            val uri = context.contentResolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
            ) ?: throw IllegalStateException("Could not create image file")
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            return uri.toString()
        }
        val dir = File(context.getExternalFilesDir(null), "ARU")
        dir.mkdirs()
        val f = File(dir, fileName)
        f.writeBytes(bytes)
        return Uri.fromFile(f).toString()
    }

    /** Saves generated video bytes into Movies/Jarvis; returns content uri string. */
    fun saveVideoBytes(context: Context, bytes: ByteArray, fileName: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/ARU")
            }
            val uri = context.contentResolver.insert(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values
            ) ?: throw IllegalStateException("Could not create video file")
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
            return uri.toString()
        }
        val dir = File(context.getExternalFilesDir(null), "ARU")
        dir.mkdirs()
        val f = File(dir, fileName)
        f.writeBytes(bytes)
        return Uri.fromFile(f).toString()
    }

    fun listImageHistory(context: Context): List<String> {
        return listJarvisFiles(context)
            .filter { it.mimeType.startsWith("image/") }
            .map { it.uriString }
            .take(40)
    }
}
