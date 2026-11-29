package com.druk.ai_offline_llm.code.model

import android.net.Uri
import java.util.UUID

enum class DiffType {
    CONTEXT,
    ADDED,
    REMOVED
}

data class DiffLine(
    val lineNumber: Int,
    val content: String,
    val type: DiffType
)

enum class EditStatus {
    PENDING,
    APPLIED,
    REJECTED
}

sealed class CodeTimelineItem(open val id: String = UUID.randomUUID().toString()) {

    data class UserPrompt(
        override val id: String = UUID.randomUUID().toString(),
        val text: String
    ) : CodeTimelineItem(id)

    data class AssistantThought(
        override val id: String = UUID.randomUUID().toString(),
        val text: String
    ) : CodeTimelineItem(id)

    data class GrepStep(
        override val id: String = UUID.randomUUID().toString(),
        val pattern: String,
        val matchedFiles: List<String> = emptyList(),
        val totalMatches: Int = 0
    ) : CodeTimelineItem(id)

    data class ReadStep(
        override val id: String = UUID.randomUUID().toString(),
        val filePath: String,
        val lineCount: Int = 0,
        val previewSnippet: String = ""
    ) : CodeTimelineItem(id)

    data class EditDiffStep(
        override val id: String = UUID.randomUUID().toString(),
        val filePath: String,
        val diffLines: List<DiffLine>,
        val originalContent: String,
        val updatedContent: String,
        val status: EditStatus = EditStatus.PENDING
    ) : CodeTimelineItem(id)

    data class ErrorNotice(
        override val id: String = UUID.randomUUID().toString(),
        val message: String
    ) : CodeTimelineItem(id)
}

data class CodeAgentUiState(
    val workspaceUri: Uri? = null,
    val workspaceName: String = "ยังไม่ได้เลือกโฟลเดอร์",
    val items: List<CodeTimelineItem> = emptyList(),
    val isRunning: Boolean = false,
    val currentStatusText: String = "",
    val htmlPreviewMarkdown: String? = null
)
