package com.druk.ai_offline_llm.code.engine

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.druk.ai_offline_llm.code.model.DiffLine
import com.druk.ai_offline_llm.code.model.DiffType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class WorkspaceFileTool(private val context: Context) {

    data class GrepResult(
        val matchesByFile: Map<String, List<Pair<Int, String>>>,
        val totalMatches: Int
    )

    suspend fun grep(rootUri: Uri, pattern: String, maxFiles: Int = 25): GrepResult =
        withContext(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(context, rootUri)
                ?: return@withContext GrepResult(emptyMap(), 0)

            val regex = runCatching { Regex(pattern, RegexOption.IGNORE_CASE) }
                .getOrElse { Regex(Regex.escape(pattern), RegexOption.IGNORE_CASE) }

            val results = linkedMapOf<String, MutableList<Pair<Int, String>>>()
            var count = 0

            fun scan(dir: DocumentFile, prefix: String) {
                if (results.size >= maxFiles) return
                for (child in dir.listFiles()) {
                    val name = child.name ?: continue
                    if (name.startsWith(".") || name in setOf("build", "node_modules", ".git", ".gradle")) continue
                    val relPath = if (prefix.isEmpty()) name else "$prefix/$name"

                    if (child.isDirectory) {
                        scan(child, relPath)
                    } else if (child.isFile && isTextCodeFile(name)) {
                        val content = readUriText(child.uri) ?: continue
                        content.lines().forEachIndexed { idx, line ->
                            if (regex.containsMatchIn(line)) {
                                results.getOrPut(relPath) { mutableListOf() }
                                    .add((idx + 1) to line.trim())
                                count++
                            }
                        }
                    }
                }
            }

            scan(root, "")
            GrepResult(results, count)
        }

    suspend fun readFile(rootUri: Uri, relativePath: String): String? =
        withContext(Dispatchers.IO) {
            val file = findDocumentFile(rootUri, relativePath) ?: return@withContext null
            readUriText(file.uri)
        }

    suspend fun writeFile(rootUri: Uri, relativePath: String, content: String): Boolean =
        withContext(Dispatchers.IO) {
            val root = DocumentFile.fromTreeUri(context, rootUri) ?: return@withContext false
            val target = findOrCreateFile(root, relativePath) ?: return@withContext false
            runCatching {
                context.contentResolver.openOutputStream(target.uri, "wt")?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                }
                true
            }.getOrDefault(false)
        }

    fun buildUnifiedDiff(oldText: String, newText: String): List<DiffLine> {
        val oldLines = oldText.lines()
        val newLines = newText.lines()
        val diff = mutableListOf<DiffLine>()

        var i = 0
        var j = 0
        while (i < oldLines.size || j < newLines.size) {
            when {
                i < oldLines.size && j < newLines.size && oldLines[i] == newLines[j] -> {
                    diff.add(DiffLine(lineNumber = j + 1, content = newLines[j], type = DiffType.CONTEXT))
                    i++
                    j++
                }
                j < newLines.size && (i >= oldLines.size || !oldLines.subList(i, oldLines.size).contains(newLines[j])) -> {
                    diff.add(DiffLine(lineNumber = j + 1, content = newLines[j], type = DiffType.ADDED))
                    j++
                }
                i < oldLines.size -> {
                    diff.add(DiffLine(lineNumber = i + 1, content = oldLines[i], type = DiffType.REMOVED))
                    i++
                }
            }
        }
        return diff
    }

    private fun findDocumentFile(rootUri: Uri, relativePath: String): DocumentFile? {
        var current = DocumentFile.fromTreeUri(context, rootUri) ?: return null
        val parts = relativePath.trimStart('/').split('/').filter { it.isNotBlank() }
        for (part in parts) {
            current = current.findFile(part) ?: return null
        }
        return current
    }

    private fun findOrCreateFile(root: DocumentFile, relativePath: String): DocumentFile? {
        val parts = relativePath.trimStart('/').split('/').filter { it.isNotBlank() }
        if (parts.isEmpty()) return null
        var dir = root
        for (i in 0 until parts.size - 1) {
            dir = dir.findFile(parts[i]) ?: dir.createDirectory(parts[i]) ?: return null
        }
        val fileName = parts.last()
        return dir.findFile(fileName) ?: dir.createFile("text/plain", fileName)
    }

    private fun readUriText(uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
    }.getOrNull()

    private fun isTextCodeFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in setOf(
            "kt", "java", "xml", "gradle", "kts", "py", "js", "ts", "tsx", "jsx",
            "html", "css", "json", "md", "txt", "yml", "yaml", "c", "cpp", "h", "sh"
        )
    }
}
