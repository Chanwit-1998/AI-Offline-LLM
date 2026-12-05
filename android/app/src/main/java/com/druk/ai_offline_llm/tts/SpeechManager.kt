package com.druk.ai_offline_llm.tts

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.druk.ai_offline_llm.storage.StoragePreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale
import java.util.UUID

data class SpeechPlaybackState(
    val activeKey: String? = null,
    val isGenerating: Boolean = false,
    val isPlaying: Boolean = false,
    val errorMessage: String? = null
)

data class SystemTtsVoiceOption(
    val name: String,
    val displayName: String,
    val genderTag: String,
    val isNetworkRequired: Boolean
)

private data class VoicePresetSpec(
    val id: String,
    val label: String,
    val gender: String,
    val isOnline: Boolean,
    val pitchScale: Float,
    val rateScale: Float,
    val preferAltVoice: Boolean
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

        private val VOICE_PRESETS = listOf(
            VoicePresetSpec("preset:offline_female_soft", "เสียงหญิง นุ่มนวล • ออฟไลน์", StoragePreferences.TTS_GENDER_FEMALE, false, 1.07f, 0.96f, false),
            VoicePresetSpec("preset:offline_female_bright", "เสียงหญิง สดใส • ออฟไลน์", StoragePreferences.TTS_GENDER_FEMALE, false, 1.15f, 1.04f, true),
            VoicePresetSpec("preset:offline_female_news", "เสียงหญิง ผู้ประกาศ • ออฟไลน์", StoragePreferences.TTS_GENDER_FEMALE, false, 1.01f, 1.03f, false),
            VoicePresetSpec("preset:offline_male_calm", "เสียงชาย สุขุม • ออฟไลน์", StoragePreferences.TTS_GENDER_MALE, false, 0.84f, 0.96f, false),
            VoicePresetSpec("preset:offline_male_warm", "เสียงชาย อบอุ่น • ออฟไลน์", StoragePreferences.TTS_GENDER_MALE, false, 0.90f, 0.99f, true),
            VoicePresetSpec("preset:offline_male_deep", "เสียงชาย ทุ้มลึก • ออฟไลน์", StoragePreferences.TTS_GENDER_MALE, false, 0.78f, 0.93f, false),
            VoicePresetSpec("preset:online_female_natural", "เสียงหญิง ธรรมชาติ HD • ออนไลน์", StoragePreferences.TTS_GENDER_FEMALE, true, 1.04f, 0.98f, false),
            VoicePresetSpec("preset:online_female_sweet", "เสียงหญิง อ่อนหวาน HD • ออนไลน์", StoragePreferences.TTS_GENDER_FEMALE, true, 1.13f, 1.02f, true),
            VoicePresetSpec("preset:online_female_narrator", "เสียงหญิง เล่าเรื่อง HD • ออนไลน์", StoragePreferences.TTS_GENDER_FEMALE, true, 0.98f, 0.94f, false),
            VoicePresetSpec("preset:online_male_pro", "เสียงชาย มืออาชีพ HD • ออนไลน์", StoragePreferences.TTS_GENDER_MALE, true, 0.85f, 0.98f, false),
            VoicePresetSpec("preset:online_male_friendly", "เสียงชาย เป็นกันเอง HD • ออนไลน์", StoragePreferences.TTS_GENDER_MALE, true, 0.92f, 1.03f, true),
            VoicePresetSpec("preset:online_male_deep", "เสียงชาย ทุ้มนุ่ม HD • ออนไลน์", StoragePreferences.TTS_GENDER_MALE, true, 0.79f, 0.95f, false)
        )
    }

    private val appContext = context.applicationContext
    private val prefs = StoragePreferences(appContext)

    private var nativeTts: TextToSpeech? = null
    private var nativeTtsReady: Boolean = false
    private var pendingNativeTask: Pair<String, String>? = null

    @Volatile
    private var lastNativeUtteranceId: String? = null

    private val _state = MutableStateFlow(SpeechPlaybackState())
    val state: StateFlow<SpeechPlaybackState> = _state.asStateFlow()

    private val _availableThaiVoices = MutableStateFlow<List<SystemTtsVoiceOption>>(emptyList())
    val availableThaiVoices: StateFlow<List<SystemTtsVoiceOption>> = _availableThaiVoices.asStateFlow()

    init {
        runCatching {
            File(appContext.filesDir, "f5_tts_models").deleteRecursively()
        }
        ensureNativeTts()
    }

    fun refreshVoices() {
        val tts = nativeTts
        if (tts != null && nativeTtsReady) {
            scanThaiVoicesInternal(tts)
        } else {
            nativeTts = null
            nativeTtsReady = false
            ensureNativeTts()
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

        _state.value = SpeechPlaybackState(
            activeKey = key,
            isGenerating = false,
            isPlaying = true,
            errorMessage = null
        )
        ensureNativeTts()
        if (nativeTtsReady && nativeTts != null) {
            speakWithNativeInternal(key, cleanText)
        } else {
            pendingNativeTask = key to cleanText
        }
    }

    fun stop() {
        pendingNativeTask = null
        lastNativeUtteranceId = null
        runCatching { nativeTts?.stop() }
        _state.value = SpeechPlaybackState()
    }

    fun enqueueStreamingSentence(key: String, text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        val current = _state.value
        if (current.activeKey != key) {
            stop()
            _state.value = SpeechPlaybackState(
                activeKey = key,
                isGenerating = false,
                isPlaying = true,
                errorMessage = null
            )
        } else {
            _state.value = current.copy(
                isGenerating = false,
                isPlaying = true,
                errorMessage = null
            )
        }

        ensureNativeTts()
        if (nativeTtsReady && nativeTts != null) {
            speakQueuedInternal(key, clean)
        } else {
            val prev = pendingNativeTask
            pendingNativeTask = if (prev != null && prev.first == key) {
                key to "${prev.second} $clean"
            } else {
                key to clean
            }
        }
    }

    private fun speakQueuedInternal(key: String, text: String) {
        val tts = nativeTts ?: return
        val processedText = if (prefs.systemTtsNaturalTone) {
            enhanceThaiProsody(text)
        } else {
            text
        }
        val hasThai = processedText.any { ch -> ch in '\u0E00'..'\u0E7F' }
        val targetLocale = if (hasThai) Locale("th", "TH") else Locale.getDefault()
        configureNaturalSpeech(tts, targetLocale)

        val chunks = splitSpeechChunks(processedText)
        val params = Bundle()
        chunks.forEachIndexed { index, chunk ->
            val utteranceId = "${key}_stream_${index}_${UUID.randomUUID()}"
            if (index == chunks.lastIndex) {
                lastNativeUtteranceId = utteranceId
            }
            tts.speak(chunk, TextToSpeech.QUEUE_ADD, params, utteranceId)
        }
    }

    private fun ensureNativeTts() {
        if (nativeTts != null) return
        var engine: TextToSpeech? = null
        engine = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                nativeTtsReady = true
                engine?.let { scanThaiVoicesInternal(it) }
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

    private fun classifyVoiceGender(voice: Voice): String {
        val featuresStr = runCatching { voice.features?.joinToString(" ") }.getOrNull().orEmpty()
        val meta = "${voice.name} $featuresStr".lowercase()
        val femaleTokens = listOf("female", "-f0", "_f0", "woman", "girl", "mol", "ied", "thc", "premwadee", "achara", "kanya")
        if (femaleTokens.any { it in meta }) {
            return StoragePreferences.TTS_GENDER_FEMALE
        }
        val maleTokens = listOf("male", "-m0", "_m0", "man", "boy", "mij", "thd", "niwat", "pattara", "nattapong")
        if (maleTokens.any { it in meta }) {
            return StoragePreferences.TTS_GENDER_MALE
        }
        return "unknown"
    }

    private fun scanThaiVoicesInternal(tts: TextToSpeech) {
        val voices = runCatching { tts.voices }.getOrNull().orEmpty()
        val thaiVoices = voices.filter { v ->
            v.locale.language.equals("th", ignoreCase = true)
        }.sortedWith(
            compareBy<Voice> { it.isNetworkConnectionRequired }
                .thenBy { it.name.lowercase() }
        )

        var femaleIdx = 0
        var maleIdx = 0
        var unknownIdx = 0

        val systemMapped = thaiVoices.map { v ->
            val gender = classifyVoiceGender(v)
            val netLabel = if (v.isNetworkConnectionRequired) "ออนไลน์" else "ออฟไลน์"
            val shortTag = v.name
                .removePrefix("th-th-x-")
                .removePrefix("th-TH-x-")
                .removeSuffix("-local")
                .removeSuffix("-network")
                .take(14)

            val label = when (gender) {
                StoragePreferences.TTS_GENDER_FEMALE -> {
                    femaleIdx++
                    "เสียงหญิง #$femaleIdx ($shortTag • $netLabel)"
                }
                StoragePreferences.TTS_GENDER_MALE -> {
                    maleIdx++
                    "เสียงชาย #$maleIdx ($shortTag • $netLabel)"
                }
                else -> {
                    unknownIdx++
                    "เสียงระบบ #$unknownIdx ($shortTag • $netLabel)"
                }
            }

            SystemTtsVoiceOption(
                name = v.name,
                displayName = label,
                genderTag = gender,
                isNetworkRequired = v.isNetworkConnectionRequired
            )
        }

        val hasAnyThaiVoice = thaiVoices.isNotEmpty()
        val hasOnlineVoice = thaiVoices.any { it.isNetworkConnectionRequired }
        val presetMapped = if (hasAnyThaiVoice) {
            VOICE_PRESETS.filter { !it.isOnline || hasOnlineVoice }.map { spec ->
                SystemTtsVoiceOption(
                    name = spec.id,
                    displayName = spec.label,
                    genderTag = spec.gender,
                    isNetworkRequired = spec.isOnline
                )
            }
        } else {
            emptyList()
        }

        _availableThaiVoices.value = systemMapped + presetMapped
    }

    private fun speakWithNativeInternal(key: String, text: String) {
        val tts = nativeTts ?: return
        val processedText = if (prefs.systemTtsNaturalTone) {
            enhanceThaiProsody(text)
        } else {
            text
        }
        val hasThai = processedText.any { ch -> ch in '\u0E00'..'\u0E7F' }
        val targetLocale = if (hasThai) Locale("th", "TH") else Locale.getDefault()
        configureNaturalSpeech(tts, targetLocale)

        val chunks = splitSpeechChunks(processedText)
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

    private fun enhanceThaiProsody(raw: String): String {
        var cleaned = raw
            .replace(Regex("```[\\s\\S]*?```"), " โค้ดตัวอย่าง ")
            .replace(Regex("`([^`]+)`"), "$1")
            .replace(Regex("https?://\\S+"), " ลิงก์เว็บไซต์ ")
            .replace(Regex("[*_~#>|]+"), " ")
            .replace(Regex("[\\p{So}\\p{Cn}]"), " ")
            .replace(Regex("\\s*\\n+\\s*"), ". ")
            .replace(Regex("\\s*[:;—–]\\s*"), ", ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
        if (cleaned.isEmpty()) {
            cleaned = raw.trim()
        }
        return cleaned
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
            voice.locale.language.equals(chosenLocale.language, ignoreCase = true)
        }.sortedBy { it.isNetworkConnectionRequired }

        val desiredGender = prefs.systemTtsVoiceGender
        val explicitVoiceName = prefs.systemTtsVoiceName
        val presetSpec = VOICE_PRESETS.firstOrNull { it.id == explicitVoiceName }

        if (presetSpec != null) {
            val netPool = matchingVoices
                .filter { it.isNetworkConnectionRequired == presetSpec.isOnline }
                .ifEmpty { matchingVoices }
            val genderPool = netPool
                .filter { classifyVoiceGender(it) == presetSpec.gender }
                .ifEmpty { netPool }
            val chosenVoice = if (presetSpec.preferAltVoice && genderPool.size > 1) {
                genderPool[1]
            } else {
                genderPool.firstOrNull()
            }
            if (chosenVoice != null) {
                runCatching { tts.voice = chosenVoice }
            }
            val finalPitch = (prefs.systemTtsPitch.coerceIn(0.75f, 1.25f) * presetSpec.pitchScale)
                .coerceIn(0.68f, 1.35f)
            val finalRate = (prefs.systemTtsRate.coerceIn(0.7f, 1.5f) * presetSpec.rateScale)
                .coerceIn(0.65f, 1.65f)
            tts.setPitch(finalPitch)
            tts.setSpeechRate(finalRate)
            return
        }

        val selectedVoice: Voice? = when {
            !explicitVoiceName.isNullOrBlank() -> {
                matchingVoices.firstOrNull { it.name == explicitVoiceName }
            }
            desiredGender == StoragePreferences.TTS_GENDER_FEMALE -> {
                matchingVoices.firstOrNull { classifyVoiceGender(it) == StoragePreferences.TTS_GENDER_FEMALE }
            }
            desiredGender == StoragePreferences.TTS_GENDER_MALE -> {
                matchingVoices.firstOrNull { classifyVoiceGender(it) == StoragePreferences.TTS_GENDER_MALE }
            }
            else -> null
        } ?: matchingVoices.firstOrNull { voice ->
            val name = voice.name.lowercase()
            !voice.isNetworkConnectionRequired &&
                ("th-th" in name || "neural" in name || "wavenet" in name || "high" in name || "default" in name)
        } ?: matchingVoices.firstOrNull()

        val actualGender = if (selectedVoice != null) {
            runCatching { tts.voice = selectedVoice }
            classifyVoiceGender(selectedVoice)
        } else {
            "unknown"
        }

        var pitch = prefs.systemTtsPitch.coerceIn(0.75f, 1.25f)
        if (explicitVoiceName.isNullOrBlank()) {
            if (desiredGender == StoragePreferences.TTS_GENDER_MALE && actualGender != StoragePreferences.TTS_GENDER_MALE) {
                pitch = (pitch - 0.13f).coerceIn(0.70f, 1.30f)
            } else if (desiredGender == StoragePreferences.TTS_GENDER_FEMALE && actualGender != StoragePreferences.TTS_GENDER_FEMALE) {
                pitch = (pitch + 0.05f).coerceIn(0.70f, 1.30f)
            }
        }
        if (prefs.systemTtsNaturalTone && kotlin.math.abs(pitch - 1.0f) < 0.01f && desiredGender == StoragePreferences.TTS_GENDER_AUTO) {
            pitch = 1.02f
        }

        tts.setPitch(pitch)
        tts.setSpeechRate(prefs.systemTtsRate.coerceIn(0.7f, 1.5f))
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
