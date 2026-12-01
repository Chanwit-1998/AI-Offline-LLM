package com.druk.sdcpp

import java.io.File

object StableDiffusionEngine {

    init {
        System.loadLibrary("sdcpp")
    }

    data class GenPreset(
        val width: Int,
        val height: Int,
        val steps: Int,
        val cfgScale: Float,
    )

    data class GenProgress(
        val phase: Int,
        val step: Int,
        val totalSteps: Int,
    )

    fun presetForModel(filename: String): GenPreset {
        val lower = filename.lowercase()
        val isFastDistilled = lower.contains("sdxs") ||
            lower.contains("turbo") ||
            lower.contains("lightning") ||
            lower.contains("lcm") ||
            lower.contains("hyper")
        return if (isFastDistilled) {
            GenPreset(width = 384, height = 384, steps = 1, cfgScale = 1.0f)
        } else {
            GenPreset(width = 384, height = 384, steps = 6, cfgScale = 5.5f)
        }
    }

    fun getProgress(): GenProgress {
        val packed = runCatching { nativeGetProgress() }.getOrDefault(0L)
        val phase = ((packed ushr 32) and 0xFFL).toInt()
        val step = ((packed ushr 16) and 0xFFFFL).toInt()
        val total = (packed and 0xFFFFL).toInt()
        return GenProgress(phase = phase, step = step, totalSteps = total)
    }

    /**
     * Generates a PNG image using a real filesystem [modelFile].
     * Returns `null` on success, or an error description on failure.
     */
    fun generatePng(
        modelFile: File,
        modelKey: String,
        prompt: String,
        outputFile: File,
        negativePrompt: String = "blurry, low quality, distorted, watermark, text",
        preset: GenPreset = presetForModel(modelKey),
        seed: Long = -1L,
        threads: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 4),
    ): String? {
        outputFile.parentFile?.mkdirs()
        return nativeGeneratePng(
            modelPath = modelFile.absolutePath,
            modelKey = modelKey,
            prompt = prompt,
            negativePrompt = negativePrompt,
            outputPngPath = outputFile.absolutePath,
            width = preset.width,
            height = preset.height,
            steps = preset.steps,
            cfgScale = preset.cfgScale,
            seed = seed,
            threads = threads,
        )
    }

    fun cancel() = nativeCancel()
    fun unload() = nativeUnload()

    private external fun nativeGeneratePng(
        modelPath: String,
        modelKey: String,
        prompt: String,
        negativePrompt: String,
        outputPngPath: String,
        width: Int,
        height: Int,
        steps: Int,
        cfgScale: Float,
        seed: Long,
        threads: Int,
    ): String?

    private external fun nativeGetProgress(): Long
    private external fun nativeCancel()
    private external fun nativeUnload()
}
