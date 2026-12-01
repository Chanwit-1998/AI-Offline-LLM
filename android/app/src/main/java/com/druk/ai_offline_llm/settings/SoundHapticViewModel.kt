package com.druk.ai_offline_llm.settings

import android.app.Application
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import com.druk.ai_offline_llm.storage.StoragePreferences
import com.druk.ai_offline_llm.tts.SpeechManager
import com.druk.ai_offline_llm.tts.SpeechPlaybackState
import com.druk.ai_offline_llm.tts.SystemTtsVoiceOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SoundHapticViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = StoragePreferences(app)
    private val speechManager = SpeechManager.getInstance(app)

    private val _soundEnabled = MutableStateFlow(prefs.soundOnCompletion)
    val soundEnabled: StateFlow<Boolean> = _soundEnabled.asStateFlow()

    private val _hapticEnabled = MutableStateFlow(prefs.hapticOnGeneration)
    val hapticEnabled: StateFlow<Boolean> = _hapticEnabled.asStateFlow()

    private val _systemTtsRate = MutableStateFlow(prefs.systemTtsRate)
    val systemTtsRate: StateFlow<Float> = _systemTtsRate.asStateFlow()

    private val _systemTtsPitch = MutableStateFlow(prefs.systemTtsPitch)
    val systemTtsPitch: StateFlow<Float> = _systemTtsPitch.asStateFlow()

    private val _systemTtsVoiceGender = MutableStateFlow(prefs.systemTtsVoiceGender)
    val systemTtsVoiceGender: StateFlow<String> = _systemTtsVoiceGender.asStateFlow()

    private val _systemTtsVoiceName = MutableStateFlow(prefs.systemTtsVoiceName)
    val systemTtsVoiceName: StateFlow<String?> = _systemTtsVoiceName.asStateFlow()

    private val _systemTtsNaturalTone = MutableStateFlow(prefs.systemTtsNaturalTone)
    val systemTtsNaturalTone: StateFlow<Boolean> = _systemTtsNaturalTone.asStateFlow()

    val availableThaiVoices: StateFlow<List<SystemTtsVoiceOption>> = speechManager.availableThaiVoices
    val playbackState: StateFlow<SpeechPlaybackState> = speechManager.state

    init {
        speechManager.refreshVoices()
    }

    fun setSoundEnabled(value: Boolean) {
        prefs.soundOnCompletion = value
        _soundEnabled.value = value
    }

    fun setHapticEnabled(value: Boolean) {
        prefs.hapticOnGeneration = value
        _hapticEnabled.value = value
    }

    fun setSystemTtsRate(rate: Float) {
        val clamped = rate.coerceIn(0.7f, 1.5f)
        prefs.systemTtsRate = clamped
        _systemTtsRate.value = clamped
    }

    fun setSystemTtsPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.75f, 1.25f)
        prefs.systemTtsPitch = clamped
        _systemTtsPitch.value = clamped
    }

    fun setSystemTtsVoiceGender(gender: String) {
        prefs.systemTtsVoiceGender = gender
        _systemTtsVoiceGender.value = gender
        // Reset explicit voice override so gender preference takes effect immediately
        prefs.systemTtsVoiceName = null
        _systemTtsVoiceName.value = null
    }

    fun selectSystemTtsVoice(voiceName: String?) {
        prefs.systemTtsVoiceName = voiceName
        _systemTtsVoiceName.value = voiceName
    }

    fun setSystemTtsNaturalTone(enabled: Boolean) {
        prefs.systemTtsNaturalTone = enabled
        _systemTtsNaturalTone.value = enabled
    }

    fun refreshVoices() {
        speechManager.refreshVoices()
    }

    fun openSystemTtsSettings() {
        val ctx = getApplication<Application>()
        val ttsIntent = Intent("com.android.settings.TTS_SETTINGS").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching {
            ctx.startActivity(ttsIntent)
            true
        }.getOrDefault(false)

        if (!opened) {
            runCatching {
                val fallback = Intent(Settings.ACTION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(fallback)
            }
        }
    }

    fun toggleTestVoice() {
        val isMale = _systemTtsVoiceGender.value == StoragePreferences.TTS_GENDER_MALE
        val sampleText = if (isMale) {
            "สวัสดีครับ ยินดีต้อนรับเข้าสู่ระบบผู้ช่วยอัจฉริยะ นี่คือเสียงทดสอบการอ่านออกเสียงภาษาไทยครับ"
        } else {
            "สวัสดีค่ะ ยินดีต้อนรับเข้าสู่ระบบผู้ช่วยอัจฉริยะ นี่คือเสียงทดสอบการอ่านออกเสียงภาษาไทยค่ะ"
        }
        speechManager.toggleSpeak("settings_voice_preview", sampleText)
    }

    fun stopTestVoice() {
        speechManager.stop()
    }
}
