package com.druk.ai_offline_llm.code.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.druk.ai_offline_llm.code.engine.CodeAgentOrchestrator
import com.druk.ai_offline_llm.code.engine.WorkspaceFileTool
import com.druk.ai_offline_llm.code.model.CodeAgentUiState
import com.druk.ai_offline_llm.code.model.CodeTimelineItem
import com.druk.ai_offline_llm.code.model.EditStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CodeAgentViewModel(
    application: Application,
    private val llmCaller: suspend (systemPrompt: String, prompt: String) -> String
) : AndroidViewModel(application) {

    private val fileTool = WorkspaceFileTool(application.applicationContext)
    private val orchestrator = CodeAgentOrchestrator(fileTool, llmCaller)

    private val _uiState = MutableStateFlow(CodeAgentUiState())
    val uiState: StateFlow<CodeAgentUiState> = _uiState.asStateFlow()

    fun setWorkspaceFolder(uri: Uri, folderDisplayName: String) {
        _uiState.update {
            it.copy(
                workspaceUri = uri,
                workspaceName = folderDisplayName
            )
        }
    }

    fun sendPrompt(prompt: String) {
        if (prompt.isBlank() || _uiState.value.isRunning) return

        _uiState.update {
            it.copy(
                isRunning = true,
                currentStatusText = "กำลังวิเคราะห์โค้ด...",
                items = it.items + CodeTimelineItem.UserPrompt(text = prompt.trim())
            )
        }

        viewModelScope.launch {
            try {
                orchestrator.runAgentTurn(
                    workspaceUri = _uiState.value.workspaceUri,
                    userPrompt = prompt.trim(),
                    onStepEmitted = { stepItem ->
                        _uiState.update { state ->
                            state.copy(items = state.items + stepItem)
                        }
                    },
                    onHtmlFenceReady = { fencedHtml ->
                        _uiState.update { state ->
                            state.copy(htmlPreviewMarkdown = fencedHtml)
                        }
                    }
                )
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        items = state.items + CodeTimelineItem.ErrorNotice(
                            message = "เกิดข้อผิดพลาด: ${e.message ?: "Unknown error"}"
                        )
                    )
                }
            } finally {
                _uiState.update { it.copy(isRunning = false, currentStatusText = "") }
            }
        }
    }

    fun applyEditStep(stepId: String) {
        val currentState = _uiState.value
        val uri = currentState.workspaceUri ?: return
        val target = currentState.items.filterIsInstance<CodeTimelineItem.EditDiffStep>()
            .find { it.id == stepId } ?: return

        viewModelScope.launch {
            val success = fileTool.writeFile(uri, target.filePath, target.updatedContent)
            if (success) {
                updateEditStatus(stepId, EditStatus.APPLIED)
            } else {
                _uiState.update {
                    it.copy(
                        items = it.items + CodeTimelineItem.ErrorNotice(message = "บันทึกไฟล์ ${target.filePath} ไม่สำเร็จ")
                    )
                }
            }
        }
    }

    fun rejectEditStep(stepId: String) {
        updateEditStatus(stepId, EditStatus.REJECTED)
    }

    fun openHtmlPreviewFor(fileName: String, html: String) {
        val cleanName = fileName.substringAfterLast('/').ifBlank { "preview.html" }
        _uiState.update {
            it.copy(htmlPreviewMarkdown = "```file:$cleanName\n$html\n```")
        }
    }

    fun dismissHtmlPreview() {
        _uiState.update { it.copy(htmlPreviewMarkdown = null) }
    }

    private fun updateEditStatus(stepId: String, newStatus: EditStatus) {
        _uiState.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item is CodeTimelineItem.EditDiffStep && item.id == stepId) {
                        item.copy(status = newStatus)
                    } else {
                        item
                    }
                }
            )
        }
    }
}
