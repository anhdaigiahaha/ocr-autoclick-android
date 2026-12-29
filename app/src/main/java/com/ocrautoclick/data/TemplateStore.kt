package com.ocrautoclick.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TemplateStore(context: Context) {

    val dir: File = File(context.filesDir, "templates").also { it.mkdirs() }

    fun saveTemplate(bitmap: Bitmap, suggestedPrefix: String = "mau"): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date())
        val safePrefix = suggestedPrefix.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "mau" }
        val fileName = "${safePrefix}_$stamp.png"
        val outFile = File(dir, fileName)
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        return fileName
    }

    fun loadTemplate(fileName: String): Bitmap? {
        if (fileName.isBlank()) return null
        val file = File(dir, fileName)
        if (!file.exists()) return null
        return BitmapFactory.decodeFile(file.absolutePath)
    }

    fun listTemplates(): List<String> =
        dir.listFiles { f -> f.isFile && f.extension.lowercase(Locale.US) in setOf("png", "jpg", "jpeg") }
            ?.sortedByDescending { it.lastModified() }
            ?.map { it.name }
            ?: emptyList()

    fun deleteTemplate(fileName: String): Boolean {
        if (fileName.isBlank()) return false
        return File(dir, fileName).delete()
    }

    fun fileFor(fileName: String): File = File(dir, fileName)
}
