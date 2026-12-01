package com.druk.ai_offline_llm.tts

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.druk.ai_offline_llm.storage.StoragePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

data class SpeechPlaybackState(
    val activeKey: String? = null,
    val isGenerating: Boolean = false,
    val isPlaying: Boolean = false,
    val progressText: String? = null,
    val errorMessage: String? = null
)

class SpeechManager private constructor(context: Context) {

    companion object {
        @Volatile
        private var instance: SpeechManager? = null

        fun getInstance(context: Context): SpeechManager {
            return instance ?: synchronized(this) {
                instance ?: SpeechManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val appContext = context.applicationContext
    private val prefs = StoragePreferences(appContext)
    val f5Engine = F5TtsEngine(appContext)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var activeJob: Job? = null

    private var nativeTts: TextToSpeech? = null
    private var nativeTtsReady: Boolean = false
    private var pendingNativeTask: Pair<String, String>? = null

    @Volatile
    private var lastNativeUtteranceId: String? = null

    private val _state = MutableStateFlow(SpeechPlaybackState())
    val state: StateFlow<SpeechPlaybackState> = _state.asStateFlow()

    fun getEngineMode(): String = prefs.ttsEngineMode

    fun switchEngineMode(mode: String) {
        stop()
        prefs.ttsEngineMode = mode
        if (mode == StoragePreferences.TTS_ENGINE_SYSTEM) {
            scope.launch {
                f5Engine.unloadSessions()
            }
        }
    }

    fun clearError() {
        _state.value = _state.value.copy(errorMessage = null)
    }

    fun toggleSpeak(key: String, cleanText: String) {
        val current = _state.value
        if (current.activeKey == key && (current.isGenerating || current.isPlaying)) {
            stop()
            return
        }

        stop()
        if (cleanText.isBlank()) return

        if (prefs.ttsEngineMode == StoragePreferences.TTS_ENGINE_F5) {
            _state.value = SpeechPlaybackState(
                activeKey = key,
                isGenerating = true,
                isPlaying = false,
                progressText = "กำลังเตรียมรัน F5-TTS ONNX...",
                errorMessage = null
            )
            activeJob = scope.launch {
                val result = f5Engine.speakText(
                    text = cleanText,
                    prefs = prefs,
                    onStateChanged = { isGen, isPlay ->
                        if (_state.value.activeKey == key) {
                            _state.value = _state.value.copy(
                                isGenerating = isGen,
                                isPlaying = isPlay
                            )
                        }
                    },
                    onProgress = { msg ->
                        if (_state.value.activeKey == key) {
                            _state.value = _state.value.copy(progressText = msg)
                        }
                    }
                )
                result.onFailure { err ->
                    if (_state.value.activeKey == key) {
                        _state.value = SpeechPlaybackState(
                            progressText = _state.value.progressText,
                            errorMessage = err.message ?: "ไม่สามารถสร้างเสียงโคลน F5-TTS ได้"
                        )
                    }
                }
                if (result.isSuccess && _state.value.activeKey == key) {
                    _state.value = SpeechPlaybackState(
                        progressText = _state.value.progressText
                    )
                }
            }
        } else {
            _state.value = SpeechPlaybackState(
                activeKey = key,
                isGenerating = false,
                isPlaying = true,
                progressText = "กำลังอ่านด้วยระบบเสียงของเครื่อง...",
                errorMessage = null
            )
            ensureNativeTts()
            if (nativeTtsReady && nativeTts != null) {
                speakWithNativeInternal(key, cleanText)
            } else {
                pendingNativeTask = key to cleanText
            }
        }
    }

    fun stop() {
        activeJob?.cancel()
        activeJob = null
        pendingNativeTask = null
        lastNativeUtteranceId = null
        runCatching { nativeTts?.stop() }
        f5Engine.stopPlayback()
        _state.value = SpeechPlaybackState()
    }

    suspend fun importF5Folder(
        folderUri: Uri,
        onStatus: (String) -> Unit = {}
    ): Result<List<ReferenceVoiceItem>> {
        stop()
        val prep = f5Engine.prepareModelsFromFolder(folderUri, onStatus)
        if (prep.isFailure) {
            return Result.failure(prep.exceptionOrNull() ?: IllegalStateException("นำเข้าโมเดลไม่สำเร็จ"))
        }
        prefs.f5FolderUri = folderUri
        val voices = f5Engine.scanAvailableVoices(folderUri)
        if (voices.isNotEmpty() && voices.none { it.baseName == prefs.f5SelectedVoice }) {
            prefs.f5SelectedVoice = voices.first().baseName
        }
        return Result.success(voices)
    }

    private fun ensureNativeTts() {
        if (nativeTts != null) return
        var engine: TextToSpeech? = null
        engine = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                nativeTtsReady = true
                engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        val cur = _state.value
                        if (cur.activeKey != null) {
                            _state.value = cur.copy(
                                isGenerating = false,
                                isPlaying = true,
                                errorMessage = null
                            )
                        }
                    }

                    override fun onDone(utteranceId: String?) {
                        if (utteranceId != null && utteranceId == lastNativeUtteranceId) {
                            _state.value = SpeechPlaybackState()
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _state.value = SpeechPlaybackState(
                            errorMessage = "เกิดข้อผิดพลาดในการอ่านออกเสียง"
                        )
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _state.value = SpeechPlaybackState(
                            errorMessage = "เกิดข้อผิดพลาดในการอ่านออกเสียง ($errorCode)"
                        )
                    }
                })
                val pending = pendingNativeTask
                pendingNativeTask = null
                if (pending != null && _state.value.activeKey == pending.first) {
                    speakWithNativeInternal(pending.first, pending.second)
                }
            } else {
                nativeTtsReady = false
                _state.value = SpeechPlaybackState(
                    errorMessage = "ไม่สามารถเริ่มต้นระบบเสียงของเครื่องได้"
                )
            }
        }
        nativeTts = engine
    }

    private fun speakWithNativeInternal(key: String, text: String) {
        val tts = nativeTts ?: return
        val hasThai = text.any { ch -> ch in '\u0E00'..'\u0E7F' }
        val targetLocale = if (hasThai) Locale("th", "TH") else Locale.getDefault()
        configureNaturalSpeech(tts, targetLocale)

        val chunks = splitSpeechChunks(text)
        val params = Bundle()
        chunks.forEachIndexed { index, chunk ->
            val queueMode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val utteranceId = "${key}_${index}_${UUID.randomUUID()}"
            if (index == chunks.lastIndex) {
                lastNativeUtteranceId = utteranceId
            }
            tts.speak(chunk, queueMode, params, utteranceId)
        }
    }

    private fun configureNaturalSpeech(tts: TextToSpeech, locale: Locale) {
        val chosenLocale = if (locale.language == "th") Locale("th", "TH") else locale
        val availability = tts.isLanguageAvailable(chosenLocale)
        if (availability >= TextToSpeech.LANG_AVAILABLE) {
            tts.language = chosenLocale
        } else if (chosenLocale.language == "th") {
            val fallbackTh = Locale.forLanguageTag("th")
            if (tts.isLanguageAvailable(fallbackTh) >= TextToSpeech.LANG_AVAILABLE) {
                tts.language = fallbackTh
            }
        }

        val voices = runCatching { tts.voices }.getOrNull().orEmpty()
        val matchingVoices = voices.filter { voice ->
            voice.locale.language.equals(chosenLocale.language, ignoreCase = true) &&
                !voice.isNetworkConnectionRequired
        }.ifEmpty {
            voices.filter { voice ->
                voice.locale.language.equals(chosenLocale.language, ignoreCase = true)
            }
        }
        val preferredVoice = matchingVoices.firstOrNull { voice ->
            val name = voice.name.lowercase()
            "th-th" in name || "neural" in name || "wavenet" in name || "high" in name || "default" in name
        } ?: matchingVoices.firstOrNull()
        if (preferredVoice != null) {
            runCatching { tts.voice = preferredVoice }
        }

        tts.setPitch(if (chosenLocale.language == "th") 1.02f else 1.0f)
        tts.setSpeechRate(prefs.systemTtsRate.coerceIn(0.6f, 1.8f))
    }

    private fun splitSpeechChunks(text: String, maxLength: Int = 220): List<String> {
        if (text.length <= maxLength) return listOf(text)
        val sentences = text.split(Regex("(?<=[.!?\\n])\\s+"))
        val chunks = mutableListOf<String>()
        val current = StringBuilder()

        for (part in sentences) {
            val cleanPart = part.trim()
            if (cleanPart.isEmpty()) continue
            if (current.isEmpty()) {
                if (cleanPart.length <= maxLength) {
                    current.append(cleanPart)
                } else {
                    var start = 0
                    while (start < cleanPart.length) {
                        val end = minOf(start + maxLength, cleanPart.length)
                        chunks.add(cleanPart.substring(start, end).trim())
                        start = end
                    }
                }
            } else if (current.length + 1 + cleanPart.length <= maxLength) {
                current.append(' ').append(cleanPart)
            } else {
                chunks.add(current.toString())
                current.clear()
                current.append(cleanPart)
            }
        }
        if (current.isNotEmpty()) {
            chunks.add(current.toString())
        }
        return chunks.ifEmpty { listOf(text) }
    }
}
