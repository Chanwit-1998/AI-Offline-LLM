package com.druk.ai_offline_llm.settings

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.druk.ai_offline_llm.storage.StoragePreferences
import com.druk.ai_offline_llm.tts.ReferenceVoiceItem
import com.druk.ai_offline_llm.tts.SpeechManager
import com.druk.ai_offline_llm.tts.SpeechPlaybackState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URLDecoder

class SoundHapticViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = StoragePreferences(app)
    private val speechManager = SpeechManager.getInstance(app)

    private val _soundEnabled = MutableStateFlow(prefs.soundOnCompletion)
    val soundEnabled: StateFlow<Boolean> = _soundEnabled.asStateFlow()

    private val _hapticEnabled = MutableStateFlow(prefs.hapticOnGeneration)
    val hapticEnabled: StateFlow<Boolean> = _hapticEnabled.asStateFlow()

    private val _ttsEngineMode = MutableStateFlow(prefs.ttsEngineMode)
    val ttsEngineMode: StateFlow<String> = _ttsEngineMode.asStateFlow()

    private val _systemTtsRate = MutableStateFlow(prefs.systemTtsRate)
    val systemTtsRate: StateFlow<Float> = _systemTtsRate.asStateFlow()

    private val _f5NfeSteps = MutableStateFlow(prefs.f5NfeSteps)
    val f5NfeSteps: StateFlow<Int> = _f5NfeSteps.asStateFlow()

    private val _f5FolderDisplayPath = MutableStateFlow(formatFolderUri(prefs.f5FolderUri))
    val f5FolderDisplayPath: StateFlow<String> = _f5FolderDisplayPath.asStateFlow()

    private val _f5ModelReady = MutableStateFlow(speechManager.f5Engine.isInternalModelReady())
    val f5ModelReady: StateFlow<Boolean> = _f5ModelReady.asStateFlow()

    private val _f5Voices = MutableStateFlow<List<ReferenceVoiceItem>>(emptyList())
    val f5Voices: StateFlow<List<ReferenceVoiceItem>> = _f5Voices.asStateFlow()

    private val _f5SelectedVoice = MutableStateFlow(prefs.f5SelectedVoice)
    val f5SelectedVoice: StateFlow<String?> = _f5SelectedVoice.asStateFlow()

    private val _isImportingF5 = MutableStateFlow(false)
    val isImportingF5: StateFlow<Boolean> = _isImportingF5.asStateFlow()

    private val _importStatusText = MutableStateFlow<String?>(null)
    val importStatusText: StateFlow<String?> = _importStatusText.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    val playbackState: StateFlow<SpeechPlaybackState> = speechManager.state

    init {
        refreshF5State()
    }

    fun setSoundEnabled(value: Boolean) {
        prefs.soundOnCompletion = value
        _soundEnabled.value = value
    }

    fun setHapticEnabled(value: Boolean) {
        prefs.hapticOnGeneration = value
        _hapticEnabled.value = value
    }

    fun setTtsEngineMode(mode: String) {
        speechManager.switchEngineMode(mode)
        _ttsEngineMode.value = mode
        if (mode == StoragePreferences.TTS_ENGINE_F5) {
            refreshF5State()
        }
    }

    fun setSystemTtsRate(rate: Float) {
        val clamped = rate.coerceIn(0.7f, 1.5f)
        prefs.systemTtsRate = clamped
        _systemTtsRate.value = clamped
    }

    fun setF5NfeSteps(steps: Int) {
        val clamped = steps.coerceIn(8, 32)
        prefs.f5NfeSteps = clamped
        _f5NfeSteps.value = clamped
    }

    fun refreshF5State() {
        viewModelScope.launch {
            val ready = withContext(Dispatchers.IO) {
                speechManager.f5Engine.isInternalModelReady()
            }
            val voices = withContext(Dispatchers.IO) {
                speechManager.f5Engine.scanAvailableVoices(prefs.f5FolderUri)
            }
            _f5ModelReady.value = ready
            _f5FolderDisplayPath.value = formatFolderUri(prefs.f5FolderUri)
            _f5Voices.value = voices
            if (voices.isNotEmpty() && voices.none { it.baseName == prefs.f5SelectedVoice }) {
                val first = voices.first().baseName
                prefs.f5SelectedVoice = first
                _f5SelectedVoice.value = first
            } else {
                _f5SelectedVoice.value = prefs.f5SelectedVoice
            }
        }
    }

    fun onF5FolderSelected(uri: Uri) {
        if (_isImportingF5.value) return
        viewModelScope.launch {
            _isImportingF5.value = true
            _importStatusText.value = "กำลังตรวจสอบไฟล์ในโฟลเดอร์..."
            _statusMessage.value = null

            val result = speechManager.importF5Folder(uri) { progressMsg ->
                _importStatusText.value = progressMsg
            }

            result.onSuccess { voices ->
                _f5ModelReady.value = speechManager.f5Engine.isInternalModelReady()
                _f5FolderDisplayPath.value = formatFolderUri(uri)
                _f5Voices.value = voices
                _f5SelectedVoice.value = prefs.f5SelectedVoice
                _statusMessage.value = if (voices.isNotEmpty()) {
                    "นำเข้าโมเดลสำเร็จ (พบเสียงต้นแบบ ${voices.size} รายการ)"
                } else {
                    "นำเข้าโมเดลสำเร็จ แต่ยังไม่พบไฟล์คู่ .wav + .txt ในโฟลเดอร์"
                }
            }.onFailure { err ->
                _statusMessage.value = err.message ?: "ไม่สามารถนำเข้าโฟลเดอร์โมเดลได้"
            }

            _isImportingF5.value = false
            _importStatusText.value = null
        }
    }

    fun selectF5Voice(baseName: String) {
        prefs.f5SelectedVoice = baseName
        _f5SelectedVoice.value = baseName
    }

    fun toggleTestVoice() {
        val sampleText = "สวัสดีค่ะ ยินดีต้อนรับเข้าสู่ระบบผู้ช่วยอัจฉริยะ นี่คือเสียงทดสอบการอ่านออกเสียงค่ะ"
        speechManager.toggleSpeak("settings_voice_preview", sampleText)
    }

    fun stopTestVoice() {
        speechManager.stop()
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
        speechManager.clearError()
    }

    private fun formatFolderUri(uri: Uri?): String {
        if (uri == null) return "ยังไม่ได้เลือกโฟลเดอร์โมเดลเสียง"
        if (uri.scheme == "file") return uri.path ?: uri.toString()
        val raw = uri.lastPathSegment ?: return uri.toString()
        val decoded = runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        return when {
            decoded.startsWith("primary:") -> "Internal Storage/" + decoded.removePrefix("primary:")
            decoded.contains(":") -> decoded.substringAfter(":")
            else -> decoded
        }
    }
}
