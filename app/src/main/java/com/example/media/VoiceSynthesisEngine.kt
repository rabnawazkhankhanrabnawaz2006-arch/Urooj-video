package com.example.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "VoiceSynthesisEngine"
private const val UTTERANCE_TIMEOUT_MS = 60_000L
private const val MAX_TTS_CHUNK_CHARS = 3400

data class VoiceLanguageOption(
    val tag: String,
    val displayName: String,
    val nativeLabel: String
)

data class SynthesizedAudioResult(
    val file: File,
    val durationSec: Int,
    val fileSizeBytes: Long
)

class VoiceSynthesisEngine(context: Context) {
    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private val pendingUtterances = ConcurrentHashMap<String, CompletableDeferred<Result<Unit>>>()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _initError = MutableStateFlow<String?>(null)
    val initError: StateFlow<String?> = _initError.asStateFlow()

    val supportedLanguages = listOf(
        VoiceLanguageOption("en-US", "English (US)", "English"),
        VoiceLanguageOption("en-GB", "English (UK)", "British English"),
        VoiceLanguageOption("ur-PK", "Urdu (Pakistan)", "اردو"),
        VoiceLanguageOption("ar-SA", "Arabic", "العربية"),
        VoiceLanguageOption("hi-IN", "Hindi", "हिन्दी"),
        VoiceLanguageOption("es-ES", "Spanish", "Español"),
        VoiceLanguageOption("fr-FR", "French", "Français"),
        VoiceLanguageOption("tr-TR", "Turkish", "Türkçe")
    )

    init {
        val engine = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                _isReady.value = true
                _initError.value = null
            } else {
                _isReady.value = false
                _initError.value = "Android TextToSpeech engine failed to initialize (code $status)."
                Log.e(TAG, _initError.value!!)
            }
        }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (utteranceId?.startsWith("preview_") == true) {
                    _isSpeaking.value = true
                }
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId?.startsWith("preview_") == true) {
                    _isSpeaking.value = false
                }
                if (utteranceId != null) {
                    pendingUtterances.remove(utteranceId)?.complete(Result.success(Unit))
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId?.startsWith("preview_") == true) {
                    _isSpeaking.value = false
                }
                if (utteranceId != null) {
                    pendingUtterances.remove(utteranceId)
                        ?.complete(Result.failure(IllegalStateException("TTS synthesis failed.")))
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId?.startsWith("preview_") == true) {
                    _isSpeaking.value = false
                }
                if (utteranceId != null) {
                    pendingUtterances.remove(utteranceId)
                        ?.complete(Result.failure(IllegalStateException("TTS synthesis error code $errorCode.")))
                }
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if (utteranceId?.startsWith("preview_") == true) {
                    _isSpeaking.value = false
                }
                if (utteranceId != null) {
                    pendingUtterances.remove(utteranceId)
                        ?.complete(Result.failure(CancellationException("TTS stopped.")))
                }
            }
        })
        tts = engine
    }

    private fun configureVoice(
        engine: TextToSpeech,
        languageTag: String,
        gender: String,
        speed: Float,
        pitch: Float
    ): String? {
        val locale = Locale.forLanguageTag(languageTag)
        val langResult = engine.setLanguage(locale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            return "Language $languageTag is not installed on this device's TTS engine."
        }
        engine.setSpeechRate(speed.coerceIn(0.5f, 2.0f))
        engine.setPitch(pitch.coerceIn(0.5f, 1.5f))

        val matchingVoices = engine.voices
            ?.filter { it.locale.language.equals(locale.language, ignoreCase = true) }
            .orEmpty()

        val selected: Voice? = if (matchingVoices.isNotEmpty()) {
            val isFemaleWanted = gender.equals("Female", ignoreCase = true)
            matchingVoices.firstOrNull { voice ->
                val lower = voice.name.lowercase()
                if (isFemaleWanted) {
                    "female" in lower || "-f-" in lower || "sfg" in lower || "tpf" in lower || "iol" in lower
                } else {
                    "male" in lower || "-m-" in lower || "iom" in lower || "sfb" in lower
                }
            } ?: if (isFemaleWanted) matchingVoices.firstOrNull() else matchingVoices.lastOrNull()
        } else null

        if (selected != null) {
            engine.voice = selected
        }
        return null
    }

    fun speakPreview(
        text: String,
        languageTag: String,
        gender: String,
        speed: Float,
        pitch: Float
    ): String? {
        val engine = tts ?: return "TTS engine not ready."
        if (!_isReady.value) return _initError.value ?: "TTS engine is still initializing."
        if (text.isBlank()) return "Enter speech text to preview."

        val warning = configureVoice(engine, languageTag, gender, speed, pitch)
        val params = Bundle().apply {
            putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        }
        val utteranceId = "preview_${UUID.randomUUID()}"
        val res = engine.speak(text.take(MAX_TTS_CHUNK_CHARS), TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        if (res != TextToSpeech.SUCCESS) {
            return "Failed to start speech preview (code $res)."
        }
        return warning
    }

    fun stopSpeaking() {
        tts?.stop()
        _isSpeaking.value = false
    }

    suspend fun synthesizeToWav(
        text: String,
        languageTag: String,
        gender: String,
        speed: Float,
        pitch: Float,
        outputNamePrefix: String = "voice"
    ): Result<SynthesizedAudioResult> = withContext(Dispatchers.IO) {
        val tempFiles = mutableListOf<File>()
        try {
            val engine = tts ?: return@withContext Result.failure(IllegalStateException("TTS engine unavailable."))
            if (!_isReady.value) {
                return@withContext Result.failure(
                    IllegalStateException(_initError.value ?: "TTS engine is not ready yet.")
                )
            }
            require(text.isNotBlank()) { "Voiceover text cannot be empty." }

            val audioDir = File(appContext.filesDir, "studio/audio").apply { mkdirs() }
            val outFile = File(audioDir, "${outputNamePrefix}_${System.currentTimeMillis()}.wav")

            val langIssue = configureVoice(engine, languageTag, gender, speed, pitch)
            if (langIssue != null) {
                return@withContext Result.failure(IllegalStateException(langIssue))
            }

            val chunks = splitTextIntoTtsChunks(text.trim(), MAX_TTS_CHUNK_CHARS)
            if (chunks.size == 1) {
                val synthResult = synthesizeChunk(engine, chunks.first(), outFile)
                if (synthResult.isFailure) {
                    return@withContext Result.failure(synthResult.exceptionOrNull()!!)
                }
            } else {
                for (i in chunks.indices) {
                    val partFile = File(audioDir, "part_${System.currentTimeMillis()}_$i.wav")
                    tempFiles.add(partFile)
                    val synthResult = synthesizeChunk(engine, chunks[i], partFile)
                    if (synthResult.isFailure) {
                        return@withContext Result.failure(synthResult.exceptionOrNull()!!)
                    }
                }
                mergeWavFiles(tempFiles, outFile)
            }

            if (!outFile.exists() || outFile.length() <= 44L) {
                return@withContext Result.failure(IllegalStateException("Synthesized audio file is empty."))
            }

            val durationSec = parseWavDurationSeconds(outFile).coerceAtLeast(1)
            Result.success(
                SynthesizedAudioResult(
                    file = outFile,
                    durationSec = durationSec,
                    fileSizeBytes = outFile.length()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "WAV synthesis failed", e)
            Result.failure(e)
        } finally {
            tempFiles.forEach { runCatching { it.delete() } }
        }
    }

    private suspend fun synthesizeChunk(
        engine: TextToSpeech,
        chunkText: String,
        targetFile: File
    ): Result<Unit> {
        val utteranceId = "synth_${UUID.randomUUID()}"
        val deferred = CompletableDeferred<Result<Unit>>()
        pendingUtterances[utteranceId] = deferred
        return try {
            val status = engine.synthesizeToFile(chunkText, Bundle(), targetFile, utteranceId)
            if (status != TextToSpeech.SUCCESS) {
                pendingUtterances.remove(utteranceId)
                Result.failure(IllegalStateException("synthesizeToFile rejected request (code $status)."))
            } else {
                withTimeout(UTTERANCE_TIMEOUT_MS) {
                    deferred.await()
                }
            }
        } catch (e: CancellationException) {
            pendingUtterances.remove(utteranceId)
            throw e
        } catch (e: Exception) {
            pendingUtterances.remove(utteranceId)
            Result.failure(e)
        }
    }

    private fun splitTextIntoTtsChunks(text: String, maxChars: Int): List<String> {
        if (text.length <= maxChars) return listOf(text)
        val chunks = mutableListOf<String>()
        var start = 0
        while (start < text.length) {
            val endLimit = (start + maxChars).coerceAtMost(text.length)
            if (endLimit == text.length) {
                chunks.add(text.substring(start).trim())
                break
            }
            val splitAt = listOf('.', '!', '?', '\n', '،', '۔')
                .mapNotNull { ch ->
                    val idx = text.lastIndexOf(ch, endLimit - 1)
                    if (idx > start + maxChars / 2) idx + 1 else null
                }
                .maxOrNull()
                ?: text.lastIndexOf(' ', endLimit - 1).takeIf { it > start + maxChars / 2 }?.plus(1)
                ?: endLimit
            chunks.add(text.substring(start, splitAt).trim())
            start = splitAt
        }
        return chunks.filter { it.isNotBlank() }
    }

    private fun mergeWavFiles(parts: List<File>, output: File) {
        val validParts = parts.filter { it.exists() && it.length() > 44L }
        if (validParts.isEmpty()) throw IllegalStateException("No valid audio chunks to merge.")

        val header = ByteArray(44)
        validParts.first().inputStream().use { it.read(header) }
        val totalAudioDataSize = validParts.sumOf { (it.length() - 44L).coerceAtLeast(0L) }
        val totalRiffSize = (totalAudioDataSize + 36L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val dataSizeInt = totalAudioDataSize.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

        // Update RIFF chunk size (bytes 4..7) and data subchunk size (bytes 40..43) little-endian
        writeLittleEndianInt(header, 4, totalRiffSize)
        writeLittleEndianInt(header, 40, dataSizeInt)

        FileOutputStream(output).use { out ->
            out.write(header)
            val buf = ByteArray(16 * 1024)
            validParts.forEach { part ->
                part.inputStream().use { input ->
                    var skipped = 0L
                    while (skipped < 44L) {
                        val s = input.skip(44L - skipped)
                        if (s <= 0) break
                        skipped += s
                    }
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                    }
                }
            }
        }
    }

    private fun writeLittleEndianInt(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value shr 8) and 0xFF).toByte()
        target[offset + 2] = ((value shr 16) and 0xFF).toByte()
        target[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun parseWavDurationSeconds(file: File): Int {
        return try {
            RandomAccessFile(file, "r").use { raf ->
                if (raf.length() < 44) return 1
                raf.seek(28)
                val b0 = raf.read() and 0xFF
                val b1 = raf.read() and 0xFF
                val b2 = raf.read() and 0xFF
                val b3 = raf.read() and 0xFF
                val byteRate = b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
                if (byteRate <= 0) 1 else ((file.length() - 44).toDouble() / byteRate).toInt().coerceAtLeast(1)
            }
        } catch (_: Exception) {
            1
        }
    }

    suspend fun exportAudioToDownloads(sourceFile: File, displayName: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            try {
                require(sourceFile.exists()) { "Source audio file not found." }
                val resolver = appContext.contentResolver
                val safeName = displayName.replace(Regex("[^a-zA-Z0-9_\\- ]"), "").trim().ifEmpty { "ai_voice" }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, "$safeName.wav")
                    put(MediaStore.MediaColumns.MIME_TYPE, "audio/wav")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Urooj Video Maker")
                        put(MediaStore.MediaColumns.IS_PENDING, 1)
                    }
                }
                val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI
                } else {
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                }
                val uri = resolver.insert(collection, values)
                    ?: return@withContext Result.failure(IllegalStateException("Unable to create MediaStore download entry."))
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                } ?: return@withContext Result.failure(IllegalStateException("Unable to open output stream."))

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                Result.success(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export audio", e)
                Result.failure(e)
            }
        }

    fun shutdown() {
        pendingUtterances.values.forEach {
            it.complete(Result.failure(CancellationException("Engine shut down.")))
        }
        pendingUtterances.clear()
        tts?.stop()
        tts?.shutdown()
        tts = null
    }
}
