package com.druk.ai_offline_llm.code.engine

import android.net.Uri
import com.druk.ai_offline_llm.code.model.CodeTimelineItem

class CodeAgentOrchestrator(
    private val fileTool: WorkspaceFileTool,
    private val generateCompletion: suspend (systemPrompt: String, conversationHistory: String) -> String
) {

    companion object {
        val CODING_SYSTEM_PROMPT = """
            You are an expert Coding Agent working inside a local project workspace.
            Respond concisely in Thai for thoughts, and use the exact XML tool tags below when inspecting or editing files:

            1. Search code:
            <tool_grep pattern="regex_or_keyword" />

            2. Read a file:
            <tool_read path="relative/path/to/File.ext" />

            3. Edit or create a file (provide full updated file content):
            <tool_edit path="relative/path/to/File.ext">
            FULL_UPDATED_FILE_CONTENT
            </tool_edit>

            Rules:
            - Always explain your plan briefly in 1-2 lines before calling a tool.
            - Prefer <tool_grep> or <tool_read> before <tool_edit> when modifying existing files.
            - Emit only ONE tool action per turn, then wait for the tool output.
            - When finished, summarize the changes clearly without tool tags.
        """.trimIndent()
    }

    suspend fun runAgentTurn(
        workspaceUri: Uri?,
        userPrompt: String,
        onStepEmitted: (CodeTimelineItem) -> Unit,
        onHtmlFenceReady: (String) -> Unit
    ) {
        val transcript = StringBuilder()
        transcript.appendLine("User: $userPrompt")

        val maxLoops = 4
        for (step in 0 until maxLoops) {
            val rawResponse = generateCompletion(CODING_SYSTEM_PROMPT, transcript.toString())
            val thoughtText = stripToolTags(rawResponse).trim()
            if (thoughtText.isNotEmpty()) {
                onStepEmitted(CodeTimelineItem.AssistantThought(text = thoughtText))
            }

            val grepMatch = Regex("""<tool_grep\s+pattern="([^"]+)"\s*/?>""").find(rawResponse)
            val readMatch = Regex("""<tool_read\s+path="([^"]+)"\s*/?>""").find(rawResponse)
            val editMatch = Regex("""<tool_edit\s+path="([^"]+)">([\s\S]*?)</tool_edit>""").find(rawResponse)

            when {
                grepMatch != null -> {
                    val pattern = grepMatch.groupValues[1]
                    if (workspaceUri == null) {
                        onStepEmitted(CodeTimelineItem.ErrorNotice(message = "กรุณาเลือกโฟลเดอร์โปรเจคก่อนใช้คำสั่งค้นหา Grep"))
                        return
                    }
                    val res = fileTool.grep(workspaceUri, pattern)
                    onStepEmitted(
                        CodeTimelineItem.GrepStep(
                            pattern = pattern,
                            matchedFiles = res.matchesByFile.keys.toList(),
                            totalMatches = res.totalMatches
                        )
                    )
                    val summary = res.matchesByFile.entries.take(8).joinToString("\n") { (file, lines) ->
                        "$file: " + lines.take(3).joinToString(" | ") { "L${it.first}: ${it.second}" }
                    }.ifEmpty { "No matches found." }
                    transcript.appendLine("Assistant: $rawResponse")
                    transcript.appendLine("ToolResult(grep): $summary")
                }

                readMatch != null -> {
                    val path = readMatch.groupValues[1]
                    if (workspaceUri == null) {
                        onStepEmitted(CodeTimelineItem.ErrorNotice(message = "กรุณาเลือกโฟลเดอร์โปรเจคก่อนอ่านไฟล์ $path"))
                        return
                    }
                    val content = fileTool.readFile(workspaceUri, path)
                    if (content == null) {
                        onStepEmitted(CodeTimelineItem.ErrorNotice(message = "ไม่พบไฟล์: $path"))
                        transcript.appendLine("ToolResult(read): File not found: $path")
                    } else {
                        onStepEmitted(
                            CodeTimelineItem.ReadStep(
                                filePath = path,
                                lineCount = content.lines().size,
                                previewSnippet = content.lines().take(6).joinToString("\n")
                            )
                        )
                        transcript.appendLine("Assistant: $rawResponse")
                        transcript.appendLine("ToolResult(read $path):\n```\n${content.take(6000)}\n```")
                    }
                }

                editMatch != null -> {
                    val path = editMatch.groupValues[1]
                    val newContent = editMatch.groupValues[2].trim('\n', '\r')
                    val oldContent = if (workspaceUri != null) {
                        fileTool.readFile(workspaceUri, path).orEmpty()
                    } else {
                        ""
                    }
                    val diffLines = fileTool.buildUnifiedDiff(oldContent, newContent)

                    onStepEmitted(
                        CodeTimelineItem.EditDiffStep(
                            filePath = path,
                            diffLines = diffLines,
                            originalContent = oldContent,
                            updatedContent = newContent
                        )
                    )

                    if (path.endsWith(".html", ignoreCase = true) || path.endsWith(".htm", ignoreCase = true)) {
                        val fileName = path.substringAfterLast('/')
                        onHtmlFenceReady("```file:$fileName\n$newContent\n```")
                    }
                    return
                }

                else -> return
            }
        }
    }

    private fun stripToolTags(text: String): String {
        return text
            .replace(Regex("""<tool_grep[^>]*>"""), "")
            .replace(Regex("""<tool_read[^>]*>"""), "")
            .replace(Regex("""<tool_edit[\s\S]*?</tool_edit>"""), "")
    }
}
