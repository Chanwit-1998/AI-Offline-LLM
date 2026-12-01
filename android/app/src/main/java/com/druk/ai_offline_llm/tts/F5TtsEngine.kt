package com.druk.ai_offline_llm.tts

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.druk.ai_offline_llm.storage.StorageDocuments
import com.druk.ai_offline_llm.storage.StoragePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.nio.ShortBuffer
import java.util.zip.ZipInputStream

data class ReferenceVoiceItem(
    val baseName: String,
    val wavFileName: String,
    val scriptText: String,
    val isBuiltInFallback: Boolean = false
)

class F5TtsEngine(private val context: Context) {

    companion object {
        private const val TAG = "F5TtsEngine"
        private const val SAMPLE_RATE = 24000
        private const val HOP_LENGTH = 256
        private const val MODEL_DIR_NAME = "f5_tts_models"
        private const val PREPROCESS_FILE = "Preprocess.onnx"
        private const val TRANSFORMER_FILE = "Transformer.onnx"
        private const val VOCODER_FILE = "Vocoder.onnx"
        private const val VOCAB_FILE = "vocab.json"
        private const val FALLBACK_WAV_FILE = "ref_voice.wav"
        private const val DEFAULT_FALLBACK_TEXT =
            "สวัสดีค่ะ ยินดีต้อนรับเข้าสู่ระบบผู้ช่วยอัจฉริยะ วันนี้อากาศแจ่มใสมาก มีเรื่องอะไรให้หนูช่วยดูแล บอกได้เลยนะคะ"
    }

    private val mutex = Mutex()
    private var env: OrtEnvironment? = null
    private var preprocessSession: OrtSession? = null
    private var transformerSession: OrtSession? = null
    private var vocoderSession: OrtSession? = null
    private var vocabMap: Map<String, Int> = emptyMap()

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var stopRequested: Boolean = false

    private fun getInternalModelDir(): File {
        return File(context.filesDir, MODEL_DIR_NAME).apply { mkdirs() }
    }

    fun isInternalModelReady(): Boolean {
        val dir = getInternalModelDir()
        return File(dir, PREPROCESS_FILE).length() > 1024L &&
            File(dir, TRANSFORMER_FILE).length() > 1024L &&
            File(dir, VOCODER_FILE).length() > 1024L &&
            File(dir, VOCAB_FILE).length() > 10L
    }

    fun scanAvailableVoices(folderUri: Uri?): List<ReferenceVoiceItem> {
        val results = mutableListOf<ReferenceVoiceItem>()
        if (folderUri != null) {
            val rootDoc = StorageDocuments.fromStorageUri(context, folderUri)
            if (rootDoc != null && rootDoc.exists()) {
                val files = rootDoc.listFiles()
                val txtMap = mutableMapOf<String, DocumentFile>()
                val wavFiles = mutableListOf<DocumentFile>()

                for (f in files) {
                    val name = f.name ?: continue
                    val lower = name.lowercase()
                    if (lower.endsWith(".txt")) {
                        txtMap[name.substringBeforeLast('.')] = f
                    } else if (lower.endsWith(".wav") && !lower.equals(FALLBACK_WAV_FILE, ignoreCase = true)) {
                        wavFiles.add(f)
                    }
                }

                for (wav in wavFiles.sortedBy { it.name?.lowercase() }) {
                    val wavName = wav.name ?: continue
                    val base = wavName.substringBeforeLast('.')
                    val txtDoc = txtMap[base]
                    val script = if (txtDoc != null) {
                        readTextFromUri(txtDoc.uri).trim()
                    } else {
                        ""
                    }
                    if (script.isNotBlank()) {
                        results.add(
                            ReferenceVoiceItem(
                                baseName = base,
                                wavFileName = wavName,
                                scriptText = script
                            )
                        )
                    }
                }
            }
        }

        val fallbackWav = File(getInternalModelDir(), FALLBACK_WAV_FILE)
        if (results.isEmpty() && fallbackWav.exists() && fallbackWav.length() > 1024L) {
            results.add(
                ReferenceVoiceItem(
                    baseName = "ref_voice (ค่าเริ่มต้นในโมเดล)",
                    wavFileName = FALLBACK_WAV_FILE,
                    scriptText = DEFAULT_FALLBACK_TEXT,
                    isBuiltInFallback = true
                )
            )
        }
        return results
    }

    suspend fun prepareModelsFromFolder(
        folderUri: Uri,
        onStatus: (String) -> Unit = {}
    ): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                val rootDoc = StorageDocuments.fromStorageUri(context, folderUri)
                    ?: error("ไม่สามารถเปิดโฟลเดอร์ที่เลือกได้")
                if (!rootDoc.exists() || !rootDoc.canRead()) {
                    error("ไม่มีสิทธิ์อ่านไฟล์ในโฟลเดอร์ที่เลือก")
                }

                val targetDir = getInternalModelDir()
                val files = rootDoc.listFiles()
                val zipDoc = files.firstOrNull {
                    it.name?.equals("F5_Voice.zip", ignoreCase = true) == true
                } ?: files.firstOrNull {
                    it.name?.lowercase()?.endsWith(".zip") == true &&
                        it.name?.lowercase()?.contains("f5") == true
                }

                val directDirDoc = if (files.any { it.name == TRANSFORMER_FILE }) {
                    rootDoc
                } else {
                    files.firstOrNull { it.isDirectory && it.name.equals("F5_Voice", ignoreCase = true) }
                }

                if (directDirDoc != null && directDirDoc.findFile(TRANSFORMER_FILE) != null) {
                    val required = listOf(PREPROCESS_FILE, TRANSFORMER_FILE, VOCODER_FILE, VOCAB_FILE, FALLBACK_WAV_FILE)
                    for (fileName in required) {
                        val src = directDirDoc.findFile(fileName) ?: continue
                        val dst = File(targetDir, fileName)
                        if (!dst.exists() || dst.length() != src.length()) {
                            onStatus("กำลังคัดลอก $fileName...")
                            copyUriToFile(src.uri, dst)
                        }
                    }
                } else if (zipDoc != null) {
                    onStatus("กำลังแตกไฟล์โมเดล F5_Voice.zip (รอสักครู่)...")
                    extractModelsFromZip(zipDoc.uri, targetDir, onStatus)
                } else if (!isInternalModelReady()) {
                    error("ไม่พบไฟล์ F5_Voice.zip หรือไฟล์โมเดล .onnx ในโฟลเดอร์นี้")
                }

                if (!isInternalModelReady()) {
                    error("ไฟล์โมเดล F5-TTS ไม่ครบถ้วน (ต้องมี Preprocess, Transformer, Vocoder และ vocab.json)")
                }
                closeSessionsLocked()
                Unit
            }
        }
    }

    private fun extractModelsFromZip(
        zipUri: Uri,
        targetDir: File,
        onStatus: (String) -> Unit
    ) {
        val wanted = setOf(PREPROCESS_FILE, TRANSFORMER_FILE, VOCODER_FILE, VOCAB_FILE, FALLBACK_WAV_FILE)
        val input = context.contentResolver.openInputStream(zipUri)
            ?: error("ไม่สามารถเปิดอ่านไฟล์ Zip ได้")
        ZipInputStream(input.buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val simpleName = entry.name.substringAfterLast('/')
                    if (simpleName in wanted) {
                        onStatus("กำลังแตกไฟล์ $simpleName...")
                        val outFile = File(targetDir, simpleName)
                        FileOutputStream(outFile).use { fos ->
                            val buf = ByteArray(65536)
                            while (true) {
                                val read = zis.read(buf)
                                if (read <= 0) break
                                fos.write(buf, 0, read)
                            }
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    private fun copyUriToFile(uri: Uri, dst: File) {
        val input = context.contentResolver.openInputStream(uri)
            ?: error("ไม่สามารถอ่านไฟล์จาก URI: $uri")
        input.use { ins ->
            FileOutputStream(dst).use { fos ->
                val buf = ByteArray(65536)
                while (true) {
                    val read = ins.read(buf)
                    if (read <= 0) break
                    fos.write(buf, 0, read)
                }
            }
        }
    }

    private fun readTextFromUri(uri: Uri): String {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            } ?: ""
        }.getOrDefault("")
    }

    private fun ensureSessionsLoadedLocked() {
        if (preprocessSession != null && transformerSession != null && vocoderSession != null && vocabMap.isNotEmpty()) {
            return
        }
        val dir = getInternalModelDir()
        if (!isInternalModelReady()) {
            error("ยังไม่ได้นำเข้าโมเดล F5-TTS กรุณาไปที่ การตั้งค่า > เสียงและการสั่น")
        }

        val vocabJson = File(dir, VOCAB_FILE).readText(Charsets.UTF_8)
        val rootObj = JSONObject(vocabJson)
        val vObj = if (rootObj.has("vocab")) rootObj.getJSONObject("vocab") else rootObj
        val parsedVocab = HashMap<String, Int>(vObj.length())
        val keys = vObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = vObj.optString(k, "").toIntOrNull() ?: vObj.optInt(k, -1)
            if (v >= 0) parsedVocab[k] = v
        }
        vocabMap = parsedVocab

        val ortEnv = env ?: OrtEnvironment.getEnvironment().also { env = it }
        val threads = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4)
        val opts = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(threads)
            setInterOpNumThreads(1)
            setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        }

        preprocessSession = ortEnv.createSession(File(dir, PREPROCESS_FILE).absolutePath, opts)
        transformerSession = ortEnv.createSession(File(dir, TRANSFORMER_FILE).absolutePath, opts)
        vocoderSession = ortEnv.createSession(File(dir, VOCODER_FILE).absolutePath, opts)
    }

    suspend fun unloadSessions() = withContext(Dispatchers.IO) {
        mutex.withLock {
            closeSessionsLocked()
        }
    }

    private fun closeSessionsLocked() {
        runCatching { preprocessSession?.close() }
        runCatching { transformerSession?.close() }
        runCatching { vocoderSession?.close() }
        preprocessSession = null
        transformerSession = null
        vocoderSession = null
        System.gc()
    }

    fun stopPlayback() {
        stopRequested = true
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
            activeTrack?.stop()
            activeTrack?.release()
        }
        activeTrack = null
    }

    suspend fun speakText(
        text: String,
        prefs: StoragePreferences,
        onStateChanged: (isGenerating: Boolean, isPlaying: Boolean) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        stopPlayback()
        stopRequested = false
        onStateChanged(true, false)

        runCatching {
            val folderUri = prefs.f5FolderUri
                ?: error("ยังไม่ได้เลือกโฟลเดอร์โมเดล F5-TTS ในหน้าตั้งค่าเสียง")
            val voices = scanAvailableVoices(folderUri)
            if (voices.isEmpty()) {
                error("ไม่พบไฟล์เสียงต้นแบบ (.wav + .txt) ในโฟลเดอร์")
            }
            val selectedName = prefs.f5SelectedVoice
            val voice = voices.firstOrNull { it.baseName == selectedName } ?: voices.first()

            val refWavStream = if (voice.isBuiltInFallback) {
                File(getInternalModelDir(), FALLBACK_WAV_FILE).inputStream()
            } else {
                val rootDoc = StorageDocuments.fromStorageUri(context, folderUri)
                    ?: error("ไม่สามารถเปิดโฟลเดอร์เสียงต้นแบบได้")
                val wavDoc = rootDoc.findFile(voice.wavFileName)
                    ?: error("ไม่พบไฟล์ ${voice.wavFileName}")
                context.contentResolver.openInputStream(wavDoc.uri)
                    ?: error("ไม่สามารถอ่านไฟล์ ${voice.wavFileName}")
            }

            val refShorts = refWavStream.use { decodeWavToMono24k(it) }
            if (refShorts.isEmpty()) {
                error("ไฟล์เสียงต้นแบบ ${voice.wavFileName} ไม่ถูกต้อง")
            }

            val chunks = splitTextForF5(text)
            val nfeSteps = prefs.f5NfeSteps.coerceIn(8, 32)

            for ((index, chunk) in chunks.withIndex()) {
                if (stopRequested || !isActive) break
                val generatedPcm = mutex.withLock {
                    if (stopRequested) return@withLock ShortArray(0)
                    ensureSessionsLoadedLocked()
                    synthesizeChunkLocked(
                        refShorts = refShorts,
                        refText = voice.scriptText,
                        genText = chunk,
                        nfeSteps = nfeSteps
                    )
                }
                if (stopRequested || !isActive || generatedPcm.isEmpty()) break
                if (index == 0) {
                    onStateChanged(false, true)
                }
                playPcmBlocking(generatedPcm)
            }
        }.also {
            onStateChanged(false, false)
        }
    }

    private fun synthesizeChunkLocked(
        refShorts: ShortArray,
        refText: String,
        genText: String,
        nfeSteps: Int
    ): ShortArray {
        val ortEnv = env!!
        val pre = preprocessSession!!
        val trans = transformerSession!!
        val voc = vocoderSession!!

        val allowed = vocabMap.keys
        val refIpa = ThaiG2P.textToIpa(refText, allowed)
        val genIpa = ThaiG2P.textToIpa(genText, allowed)
        val combinedIpa = (refIpa + " " + genIpa).trim()

        val textIds = IntArray(combinedIpa.length) { idx ->
            vocabMap[combinedIpa[idx].toString()] ?: 0
        }

        val refAudioLen = refShorts.size / HOP_LENGTH
        val condSignalLen = refAudioLen + 1
        val refBytesLen = refIpa.toByteArray(Charsets.UTF_8).size.coerceAtLeast(1)
        val genBytesLen = genIpa.toByteArray(Charsets.UTF_8).size.coerceAtLeast(1)
        val localSpeed = if (genBytesLen < 10) 0.55f else 1.0f
        val duration = refAudioLen + ((refAudioLen.toFloat() / refBytesLen) * genBytesLen / localSpeed).toInt()
        val maxDuration = maxOf(maxOf(textIds.size, condSignalLen) + 1, duration).toLong()

        val audioInputInfo = pre.inputInfo["audio"]?.info as? TensorInfo
        val audioTensor = createAudioInputTensor(ortEnv, refShorts, audioInputInfo?.type)
        val textTensor = OnnxTensor.createTensor(
            ortEnv,
            IntBuffer.wrap(textIds),
            longArrayOf(1L, textIds.size.toLong())
        )
        val durationTensor = OnnxTensor.createTensor(
            ortEnv,
            LongBuffer.wrap(longArrayOf(maxDuration)),
            longArrayOf(1L)
        )

        var preResult: OrtSession.Result? = null
        var prevStepResult: OrtSession.Result? = null
        var vocResult: OrtSession.Result? = null

        try {
            preResult = pre.run(
                mapOf(
                    "audio" to audioTensor,
                    "text_ids" to textTensor,
                    "max_duration" to durationTensor
                )
            )

            val initNoise = preResult.get("noise").orElseThrow() as OnnxTensor
            val ropeCosQ = preResult.get("rope_cos_q").orElseThrow() as OnnxTensor
            val ropeSinQ = preResult.get("rope_sin_q").orElseThrow() as OnnxTensor
            val ropeCosK = preResult.get("rope_cos_k").orElseThrow() as OnnxTensor
            val ropeSinK = preResult.get("rope_sin_k").orElseThrow() as OnnxTensor
            val catMelText = preResult.get("cat_mel_text").orElseThrow() as OnnxTensor
            val catMelTextDrop = preResult.get("cat_mel_text_drop").orElseThrow() as OnnxTensor
            val refSignalLen = preResult.get("ref_signal_len").orElseThrow() as OnnxTensor

            val stepInputName = trans.inputNames.firstOrNull {
                it !in setOf("noise", "rope_cos_q", "rope_sin_q", "rope_cos_k", "rope_sin_k", "cat_mel_text", "cat_mel_text_drop")
            } ?: "time_step.1"

            var currentNoise = initNoise
            for (step in 0 until nfeSteps) {
                if (stopRequested) return ShortArray(0)
                val stepTensor = OnnxTensor.createTensor(
                    ortEnv,
                    IntBuffer.wrap(intArrayOf(step)),
                    longArrayOf(1L)
                )
                val nextResult = try {
                    trans.run(
                        mapOf(
                            "noise" to currentNoise,
                            "rope_cos_q" to ropeCosQ,
                            "rope_sin_q" to ropeSinQ,
                            "rope_cos_k" to ropeCosK,
                            "rope_sin_k" to ropeSinK,
                            "cat_mel_text" to catMelText,
                            "cat_mel_text_drop" to catMelTextDrop,
                            stepInputName to stepTensor
                        )
                    )
                } finally {
                    stepTensor.close()
                }
                prevStepResult?.close()
                prevStepResult = nextResult
                currentNoise = nextResult.get("denoised").orElseThrow() as OnnxTensor
            }

            vocResult = voc.run(
                mapOf(
                    "denoised" to currentNoise,
                    "ref_signal_len" to refSignalLen
                )
            )
            val outTensor = vocResult.get("output_audio").orElseThrow() as OnnxTensor
            return extractOutputSamples(outTensor)
        } finally {
            runCatching { vocResult?.close() }
            runCatching { prevStepResult?.close() }
            runCatching { preResult?.close() }
            runCatching { audioTensor.close() }
            runCatching { textTensor.close() }
            runCatching { durationTensor.close() }
        }
    }

    private fun createAudioInputTensor(
        env: OrtEnvironment,
        shorts: ShortArray,
        javaType: OnnxJavaType?
    ): OnnxTensor {
        val shape = longArrayOf(1L, 1L, shorts.size.toLong())
        return when (javaType) {
            OnnxJavaType.FLOAT -> {
                val floats = FloatArray(shorts.size) { shorts[it] / 32768.0f }
                OnnxTensor.createTensor(env, FloatBuffer.wrap(floats), shape)
            }
            OnnxJavaType.FLOAT16 -> {
                val halfs = ShortArray(shorts.size) { floatToHalfBits(shorts[it] / 32768.0f) }
                OnnxTensor.createTensor(env, ShortBuffer.wrap(halfs), shape, OnnxJavaType.FLOAT16)
            }
            else -> {
                OnnxTensor.createTensor(env, ShortBuffer.wrap(shorts), shape)
            }
        }
    }

    private fun extractOutputSamples(tensor: OnnxTensor): ShortArray {
        val info = tensor.info
        return when (info.type) {
            OnnxJavaType.INT16 -> {
                val sb = tensor.shortBuffer
                val arr = ShortArray(sb.remaining())
                sb.get(arr)
                arr
            }
            OnnxJavaType.FLOAT -> {
                val fb = tensor.floatBuffer
                val arr = ShortArray(fb.remaining())
                var i = 0
                while (fb.hasRemaining()) {
                    val v = (fb.get() * 32767.0f).toInt().coerceIn(-32768, 32767)
                    arr[i++] = v.toShort()
                }
                arr
            }
            else -> {
                val sb = tensor.shortBuffer
                val arr = ShortArray(sb.remaining())
                sb.get(arr)
                arr
            }
        }
    }

    private fun floatToHalfBits(fval: Float): Short {
        val fbits = java.lang.Float.floatToIntBits(fval)
        val sign = (fbits ushr 16) and 0x8000
        var valBits = (fbits and 0x7fffffff) + 0x1000
        if (valBits >= 0x47800000) {
            return (sign or 0x7c00).toShort()
        }
        if (valBits >= 0x38800000) {
            return (sign or ((valBits - 0x38000000) ushr 13)).toShort()
        }
        if (valBits < 0x33000000) {
            return sign.toShort()
        }
        valBits = (fbits and 0x7fffffff) ushr 23
        return (sign or (((fbits and 0x7fffff) or 0x800000) + (0x800000 ushr (valBits - 102)) ushr (126 - valBits))).toShort()
    }

    private fun playPcmBlocking(pcm: ShortArray) {
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        activeTrack = track
        try {
            track.play()
            var offset = 0
            while (offset < pcm.size && !stopRequested) {
                val count = minOf(4096, pcm.size - offset)
                val written = track.write(pcm, offset, count)
                if (written <= 0) break
                offset += written
            }
            if (!stopRequested) {
                track.stop()
            }
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack playback interrupted: ${e.message}")
        } finally {
            runCatching { track.release() }
            if (activeTrack === track) {
                activeTrack = null
            }
        }
    }

    private fun splitTextForF5(text: String, maxChars: Int = 110): List<String> {
        if (text.length <= maxChars) return listOf(text)
        val parts = text.split(Regex("(?<=[.!?\\n])\\s+|\\s{2,}"))
        val out = mutableListOf<String>()
        val buf = StringBuilder()
        for (p in parts) {
            val clean = p.trim()
            if (clean.isEmpty()) continue
            if (buf.isEmpty()) {
                if (clean.length <= maxChars) {
                    buf.append(clean)
                } else {
                    var i = 0
                    while (i < clean.length) {
                        val end = minOf(i + maxChars, clean.length)
                        out.add(clean.substring(i, end).trim())
                        i = end
                    }
                }
            } else if (buf.length + 1 + clean.length <= maxChars) {
                buf.append(' ').append(clean)
            } else {
                out.add(buf.toString())
                buf.clear()
                buf.append(clean)
            }
        }
        if (buf.isNotEmpty()) out.add(buf.toString())
        return out.ifEmpty { listOf(text) }
    }

    private fun decodeWavToMono24k(input: InputStream): ShortArray {
        val raw = ByteArrayOutputStream().use { out ->
            input.copyTo(out)
            out.toByteArray()
        }
        if (raw.size < 44) return ShortArray(0)
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        if (bb.int != 0x46464952) return ShortArray(0) // "RIFF"
        bb.int // chunk size
        if (bb.int != 0x45564157) return ShortArray(0) // "WAVE"

        var channels = 1
        var sampleRate = SAMPLE_RATE
        var bitsPerSample = 16
        var pcmBytes: ByteArray? = null

        while (bb.remaining() >= 8) {
            val id = bb.int
            val size = bb.int
            if (size < 0 || size > bb.remaining()) break
            if (id == 0x20746d66) { // "fmt "
                val startPos = bb.position()
                bb.short // audioFormat
                channels = bb.short.toInt()
                sampleRate = bb.int
                bb.int // byteRate
                bb.short // blockAlign
                bitsPerSample = bb.short.toInt()
                bb.position(startPos + size)
            } else if (id == 0x61746164) { // "data"
                pcmBytes = ByteArray(size)
                bb.get(pcmBytes)
                break
            } else {
                bb.position(bb.position() + size)
            }
            if ((size and 1) == 1 && bb.hasRemaining()) {
                bb.get()
            }
        }

        val data = pcmBytes ?: return ShortArray(0)
        if (bitsPerSample != 16) return ShortArray(0)
        val frameCount = data.size / (2 * channels.coerceAtLeast(1))
        val mono = ShortArray(frameCount)
        val dataBuf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frameCount) {
            if (channels == 1) {
                mono[i] = dataBuf.short
            } else {
                var sum = 0
                for (c in 0 until channels) {
                    sum += dataBuf.short.toInt()
                }
                mono[i] = (sum / channels).toShort()
            }
        }

        if (sampleRate == SAMPLE_RATE || mono.isEmpty()) return mono
        val outLen = ((mono.size.toLong() * SAMPLE_RATE) / sampleRate).toInt().coerceAtLeast(1)
        return ShortArray(outLen) { idx ->
            val srcPos = idx.toDouble() * sampleRate / SAMPLE_RATE
            val i0 = srcPos.toInt().coerceIn(0, mono.size - 1)
            val i1 = (i0 + 1).coerceIn(0, mono.size - 1)
            val frac = srcPos - i0
            ((mono[i0] * (1.0 - frac)) + (mono[i1] * frac)).toInt().toShort()
        }
    }
}
