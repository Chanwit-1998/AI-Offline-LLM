package com.druk.ai_offline_llm.conversation

import android.content.Context
import android.util.Log
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object AiZipExporter {
    private const val TAG = "AiZipExporter"
    private const val MAX_FILES = 40
    private const val MAX_TOTAL_BYTES = 8 * 1024 * 1024

    data class PackedFile(val relativePath: String, val content: String)

    private val fenceStart = Regex(
        """```\s*file(?:\s*:\s*|\s+path\s*=\s*)([^\n`]+)""",
        RegexOption.IGNORE_CASE,
    )

    fun extractFiles(text: String): List<PackedFile> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<PackedFile>()
        var i = 0
        while (i < text.length && out.size < MAX_FILES) {
            val m = fenceStart.find(text, i) ?: break
            val pathRaw = m.groupValues[1].trim().trim('"', '\'')
            val contentStart = m.range.last + 1
            val bodyStart = if (contentStart < text.length && text[contentStart] == '\n') contentStart + 1 else contentStart
            val endIdx = text.indexOf("```", bodyStart)
            if (endIdx < 0) break
            val body = text.substring(bodyStart, endIdx).trimEnd('\n')
            val path = sanitizeRelativePath(pathRaw)
            if (path != null && body.isNotEmpty()) out.add(PackedFile(path, body))
            i = endIdx + 3
        }
        val map = LinkedHashMap<String, PackedFile>()
        for (f in out) map[f.relativePath] = f
        return map.values.toList()
    }

    fun packageToZip(context: Context, text: String, preferredName: String = "ai_package.zip", minFiles: Int = 1): File? {
        val files = extractFiles(text)
        if (files.size < minFiles) return null
        return try {
            val dir = File(context.filesDir, "chat_attachments").apply { mkdirs() }
            val safeName = preferredName.replace(Regex("[^A-Za-z0-9._-]"), "_").let {
                if (it.lowercase().endsWith(".zip")) it else "$it.zip"
            }
            val outFile = File(dir, "${System.currentTimeMillis()}_$safeName")
            var total = 0
            ZipOutputStream(BufferedOutputStream(FileOutputStream(outFile))).use { zos ->
                for (f in files) {
                    val bytes = f.content.toByteArray(Charsets.UTF_8)
                    if (total + bytes.size > MAX_TOTAL_BYTES) break
                    zos.putNextEntry(ZipEntry(f.relativePath))
                    zos.write(bytes)
                    zos.closeEntry()
                    total += bytes.size
                }
            }
            if (outFile.length() == 0L) { outFile.delete(); null } else outFile
        } catch (t: Throwable) {
            Log.e(TAG, "packageToZip failed", t); null
        }
    }

    fun suggestZipName(userText: String?, fileCount: Int): String {
        val fromUser = userText?.let {
            Regex("""([A-Za-z0-9._-]+)\.zip""", RegexOption.IGNORE_CASE).find(it)?.groupValues?.get(1)
        }
        if (!fromUser.isNullOrBlank()) return "$fromUser.zip"
        return if (fileCount <= 1) "ai_file.zip" else "ai_package.zip"
    }

    private fun sanitizeRelativePath(raw: String): String? {
        var p = raw.trim().replace('\\', '/')
        while (p.startsWith("./")) p = p.drop(2)
        if (p.isBlank() || p.startsWith("/") || p.contains("..")) return null
        p = p.substringBefore(' ').trim()
        if (p.isBlank() || p.length > 200) return null
        if (p.substringAfterLast('/').isBlank()) return null
        return p
    }
}
