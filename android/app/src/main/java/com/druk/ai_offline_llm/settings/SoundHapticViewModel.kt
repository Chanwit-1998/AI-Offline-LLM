package com.druk.ai_offline_llm.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.druk.ai_offline_llm.storage.StoragePreferences
import com.druk.ai_offline_llm.tts.SpeechManager
import com.druk.ai_offline_llm.tts.SpeechPlaybackState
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

    val playbackState: StateFlow<SpeechPlaybackState> = speechManager.state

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

    fun toggleTestVoice() {
        val sampleText = "สวัสดีค่ะ ยินดีต้อนรับเข้าสู่ระบบผู้ช่วยอัจฉริยะ นี่คือเสียงทดสอบการอ่านออกเสียงค่ะ"
        speechManager.toggleSpeak("settings_voice_preview", sampleText)
    }

    fun stopTestVoice() {
        speechManager.stop()
    }
}
