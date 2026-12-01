package com.druk.ai_offline_llm.storage

import android.content.Context
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri

class StoragePreferences(context: Context) {

    private val prefs = context.getSharedPreferences("storage_prefs", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_URI = "model_storage_uri"
        const val TTS_GENDER_AUTO = "auto"
        const val TTS_GENDER_FEMALE = "female"
        const val TTS_GENDER_MALE = "male"
    }

    var modelStorageUri: Uri?
        get() = prefs.getString(KEY_URI, null)?.toUri()
        set(value) = prefs.edit { putString(KEY_URI, value?.toString()) }

    /** Speech rate for Android Native TTS (0.7f - 1.5f). */
    var systemTtsRate: Float
        get() = prefs.getFloat("system_tts_rate", 1.00f)
        set(value) = prefs.edit { putFloat("system_tts_rate", value) }

    /** Voice pitch for Android Native TTS (0.75f - 1.25f). */
    var systemTtsPitch: Float
        get() = prefs.getFloat("system_tts_pitch", 1.00f)
        set(value) = prefs.edit { putFloat("system_tts_pitch", value) }

    /** Preferred voice gender: auto, female, male. */
    var systemTtsVoiceGender: String
        get() = prefs.getString("system_tts_voice_gender", TTS_GENDER_AUTO) ?: TTS_GENDER_AUTO
        set(value) = prefs.edit { putString("system_tts_voice_gender", value) }

    /** Specific Android TTS Voice.name chosen by the user (null = auto by gender). */
    var systemTtsVoiceName: String?
        get() = prefs.getString("system_tts_voice_name", null)
        set(value) = prefs.edit {
            if (value.isNullOrBlank()) remove("system_tts_voice_name")
            else putString("system_tts_voice_name", value)
        }

    /** Natural tone & prosody enhancement (clean markdown/emojis and natural pauses). */
    var systemTtsNaturalTone: Boolean
        get() = prefs.getBoolean("system_tts_natural_tone", true)
        set(value) = prefs.edit { putBoolean("system_tts_natural_tone", value) }

    /** Play a chime when generation finishes while the app is backgrounded. */
    var soundOnCompletion: Boolean
        get() = prefs.getBoolean("sound_on_completion", true)
        set(value) = prefs.edit { putBoolean("sound_on_completion", value) }

    /** Per-token typewriter haptic while a response streams in. */
    var hapticOnGeneration: Boolean
        get() = prefs.getBoolean("haptic_on_generation", true)
        set(value) = prefs.edit { putBoolean("haptic_on_generation", value) }

    /**
     * Disable llama.cpp CPU weight repacking (load weights memory-mapped only).
     */
    var repackEnabled: Boolean
        get() = !prefs.getBoolean("disable_repack", false)
        set(value) = prefs.edit { putBoolean("disable_repack", !value) }

    fun getCustomModelMetadata(filename: String): Pair<String, Boolean>? {
        val value = prefs.getString("custom_model_$filename", null) ?: return null
        val parts = value.split("|", limit = 2)
        if (parts.size != 2) return null
        return Pair(parts[0], parts[1].toBoolean())
    }

    fun setCustomModelMetadata(filename: String, name: String, hasChatTemplate: Boolean) {
        prefs.edit { putString("custom_model_$filename", "$name|$hasChatTemplate") }
    }

    fun removeCustomModelMetadata(filename: String) {
        prefs.edit { remove("custom_model_$filename") }
    }

    fun getModelGenerationParams(filename: String): Map<String, Float>? {
        val json = prefs.getString("gen_params_$filename", null) ?: return null
        return try {
            json.split(",").associate {
                val (k, v) = it.split("=", limit = 2)
                k to v.toFloat()
            }
        } catch (_: Exception) { null }
    }

    fun setModelGenerationParams(filename: String, params: Map<String, Float>) {
        val encoded = params.entries.joinToString(",") { "${it.key}=${it.value}" }
        prefs.edit { putString("gen_params_$filename", encoded) }
    }

    fun isModelToolEnabled(filename: String, toolName: String): Boolean {
        val perModelKey = "model_tool_${filename}_$toolName"
        if (prefs.contains(perModelKey)) {
            return prefs.getBoolean(perModelKey, false)
        }
        val legacyOverrideKey = "tool_override_${filename}_$toolName"
        if (prefs.contains(legacyOverrideKey)) {
            return prefs.getBoolean(legacyOverrideKey, false)
        }
        return false
    }

    fun setModelToolEnabled(filename: String, toolName: String, enabled: Boolean) {
        prefs.edit {
            putBoolean("model_tool_${filename}_$toolName", enabled)
            remove("tool_override_${filename}_$toolName")
        }
    }

    fun isToolEnabledDefault(toolName: String): Boolean {
        return prefs.getBoolean("tool_enabled_$toolName", false)
    }

    fun setToolEnabledDefault(toolName: String, enabled: Boolean) {
        prefs.edit { putBoolean("tool_enabled_$toolName", enabled) }
    }

    fun hasToolOverride(filename: String, toolName: String): Boolean {
        return prefs.contains("model_tool_${filename}_$toolName") ||
            prefs.contains("tool_override_${filename}_$toolName")
    }

    fun setToolOverride(filename: String, toolName: String, enabled: Boolean) {
        setModelToolEnabled(filename, toolName, enabled)
    }

    fun effectiveToolEnabled(filename: String, toolName: String): Boolean {
        return isModelToolEnabled(filename, toolName)
    }

    fun getModelSystemPromptId(filename: String): String? {
        return prefs.getString("model_prompt_id_$filename", null)
    }

    fun setModelSystemPromptId(filename: String, promptId: String?) {
        prefs.edit {
            if (promptId.isNullOrBlank()) {
                remove("model_prompt_id_$filename")
            } else {
                putString("model_prompt_id_$filename", promptId)
            }
        }
    }

    fun getModelCustomPromptText(filename: String): String? {
        return prefs.getString("model_prompt_text_$filename", null)
    }

    fun setModelCustomPromptText(filename: String, text: String?) {
        prefs.edit {
            if (text.isNullOrBlank()) {
                remove("model_prompt_text_$filename")
            } else {
                putString("model_prompt_text_$filename", text)
            }
        }
    }

    fun resetModelProfile(filename: String) {
        val toolPrefix = "model_tool_${filename}_"
        val legacyToolPrefix = "tool_override_${filename}_"
        val keysToRemove = prefs.all.keys.filter {
            it == "gen_params_$filename" ||
                it == "model_prompt_id_$filename" ||
                it == "model_prompt_text_$filename" ||
                it.startsWith(toolPrefix) ||
                it.startsWith(legacyToolPrefix)
        }
        prefs.edit {
            keysToRemove.forEach { remove(it) }
        }
    }

    fun getDetectedCaps(filename: String): Pair<Boolean, Boolean>? {
        if (!prefs.contains("caps_tools_$filename")) return null
        return Pair(
            prefs.getBoolean("caps_tools_$filename", false),
            prefs.getBoolean("caps_thinking_$filename", false),
        )
    }

    fun setDetectedCaps(filename: String, supportsTools: Boolean, supportsThinking: Boolean) {
        prefs.edit {
            putBoolean("caps_tools_$filename", supportsTools)
            putBoolean("caps_thinking_$filename", supportsThinking)
        }
    }

    fun wasVisionModuleHintShown(filename: String): Boolean {
        return prefs.getBoolean("vision_hint_$filename", false)
    }

    fun setVisionModuleHintShown(filename: String) {
        prefs.edit { putBoolean("vision_hint_$filename", true) }
    }

    fun clear() {
        prefs.edit { clear() }
    }
}
