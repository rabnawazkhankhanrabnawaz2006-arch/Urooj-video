package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.AspectRatioOption
import com.example.data.CameraMotion
import com.example.data.PlatformPreset
import com.example.data.ScriptCategory
import com.example.data.TransitionType
import com.example.data.VisualStyle
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.ImageSize
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "AiStudioService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val IMAGE_TIMEOUT_MS = 60_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class GeneratedScenePlan(
    val title: String,
    val visualPrompt: String,
    val narrationText: String,
    val subtitleText: String,
    val cameraMotion: CameraMotion,
    val transitionType: TransitionType,
    val durationSec: Int
)

data class GeneratedVideoBlueprint(
    val title: String,
    val characterBible: String,
    val fullScript: String,
    val scenes: List<GeneratedScenePlan>
)

data class GeneratedScriptResult(
    val title: String,
    val category: ScriptCategory,
    val characterBible: String,
    val fullScript: String,
    val scenes: List<GeneratedScenePlan>
)

class AiStudioService {
    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    private val blueprintSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "title" to Schema.string(description = "Catchy, concise video project title"),
                "characterBible" to Schema.string(
                    description = "Consistent visual guide describing characters, wardrobe, colors, and recurring locations so every scene looks cohesive"
                ),
                "fullScript" to Schema.string(description = "Complete cohesive voiceover narration script"),
                "scenes" to Schema.array(
                    description = "Ordered storyboard scenes",
                    items = Schema.obj(
                        properties = mapOf(
                            "title" to Schema.string(description = "Short scene heading"),
                            "visualPrompt" to Schema.string(
                                description = "Detailed visual frame description referencing the characterBible and lighting"
                            ),
                            "narrationText" to Schema.string(description = "Spoken voiceover for this scene"),
                            "subtitleText" to Schema.string(description = "Short crisp on-screen caption line"),
                            "cameraMotion" to Schema.enumeration(
                                values = CameraMotion.entries.map { it.name },
                                description = "Recommended camera movement"
                            ),
                            "transitionType" to Schema.enumeration(
                                values = TransitionType.entries.map { it.name },
                                description = "Transition into this scene"
                            ),
                            "durationSec" to Schema.integer(description = "Scene duration in seconds between 4 and 20")
                        )
                    )
                )
            )
        )
    }

    private val suggestionsSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "suggestions" to Schema.array(
                    items = Schema.string(description = "A vivid video production prompt"),
                    description = "4 creative video prompt ideas"
                )
            )
        )
    }

    private fun createStructuredModel(
        modelName: String,
        level: ThinkingLevel,
        schema: Schema,
        maxTokens: Int = 8192
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        }
    )

    private val primaryBlueprintModel by lazy {
        createStructuredModel("gemini-4-hydrogen", ThinkingLevel.LOW, blueprintSchema, 8192)
    }

    private val fallbackBlueprintModel by lazy {
        createStructuredModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, blueprintSchema, 8192)
    }

    private val primarySuggestionModel by lazy {
        createStructuredModel("gemini-4-hydrogen", ThinkingLevel.LOW, suggestionsSchema, 2048)
    }

    private val fallbackSuggestionModel by lazy {
        createStructuredModel("gemini-3.5-flash-lite", ThinkingLevel.MINIMAL, suggestionsSchema, 2048)
    }

    private fun imageModelFor(aspectRatio: AspectRatioOption): GenerativeModel {
        val sdkAspect = when (aspectRatio) {
            AspectRatioOption.LANDSCAPE_16_9 -> AspectRatio.LANDSCAPE_16x9
            AspectRatioOption.PORTRAIT_9_16 -> AspectRatio.PORTRAIT_9x16
            AspectRatioOption.SQUARE_1_1 -> AspectRatio.SQUARE_1x1
        }
        return Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
                imageConfig = ImageConfig.builder()
                    .setAspectRatio(sdkAspect)
                    .setImageSize(ImageSize.SIZE_1K)
                    .build()
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient failure; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    suspend fun generateVideoBlueprint(
        prompt: String,
        style: VisualStyle,
        targetDurationSec: Int,
        sceneCount: Int,
        languageCode: String,
        existingCharacterBible: String = "",
        onPartialProgress: (String) -> Unit = {}
    ): Result<GeneratedVideoBlueprint> {
        return try {
            val clampedScenes = sceneCount.coerceIn(2, 24)
            val avgDuration = (targetDurationSec / clampedScenes).coerceIn(4, 20)
            val instruction = buildString {
                appendLine("You are an expert film director and storyboard writer.")
                appendLine("Create a cohesive multi-scene video blueprint for this prompt: \"$prompt\".")
                appendLine("Visual Style: ${style.label} (${style.promptDirective}).")
                appendLine("Output language for narration & subtitles: $languageCode.")
                appendLine("Generate exactly $clampedScenes connected scenes averaging ~$avgDuration seconds each.")
                if (existingCharacterBible.isNotBlank()) {
                    appendLine("Preserve this character & location consistency bible: $existingCharacterBible")
                } else {
                    appendLine("Define a detailed characterBible specifying recurring characters, wardrobe, palette, and setting.")
                }
                appendLine("Every scene visualPrompt MUST explicitly maintain the characterBible and visual style.")
            }

            val jsonString = runWithFallback(primaryBlueprintModel, fallbackBlueprintModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(instruction).collect { chunk ->
                    val delta = chunk.text.orEmpty()
                    if (delta.isNotEmpty()) {
                        buffer.append(delta)
                        onPartialProgress("Writing storyboard (${buffer.length} chars)...")
                    }
                }
                buffer.toString()
            }

            if (jsonString.isBlank()) {
                return Result.failure(IllegalStateException("Gemini returned an empty storyboard response."))
            }

            Result.success(parseBlueprintJson(jsonString))
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Storyboard generation timed out", e)
            Result.failure(Exception("Storyboard generation timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Storyboard generation failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateScript(
        topic: String,
        category: ScriptCategory,
        targetMinutes: Int,
        languageCode: String,
        sceneCount: Int,
        onPartialProgress: (String) -> Unit = {}
    ): Result<GeneratedScriptResult> {
        return try {
            val clampedScenes = sceneCount.coerceIn(3, 24)
            val instruction = buildString {
                appendLine("You are an award-winning scriptwriter specializing in ${category.label} content.")
                appendLine("Topic: \"$topic\".")
                appendLine("Target runtime: $targetMinutes minute(s) divided into $clampedScenes structured scenes.")
                appendLine("Write the narrationText and subtitleText in language code: $languageCode.")
                if (category == ScriptCategory.ISLAMIC_EDUCATIONAL) {
                    appendLine("Maintain respectful, authentic, uplifting Islamic educational tone grounded in wisdom and compassion.")
                }
                appendLine("Provide a characterBible for consistent visuals, fullScript combining all narration, and detailed scenes.")
            }

            val jsonString = runWithFallback(primaryBlueprintModel, fallbackBlueprintModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(instruction).collect { chunk ->
                    val delta = chunk.text.orEmpty()
                    if (delta.isNotEmpty()) {
                        buffer.append(delta)
                        onPartialProgress("Streaming ${category.label} script (${buffer.length} chars)...")
                    }
                }
                buffer.toString()
            }

            if (jsonString.isBlank()) {
                return Result.failure(IllegalStateException("Gemini returned an empty script."))
            }
            val parsed = parseBlueprintJson(jsonString)
            Result.success(
                GeneratedScriptResult(
                    title = parsed.title,
                    category = category,
                    characterBible = parsed.characterBible,
                    fullScript = parsed.fullScript,
                    scenes = parsed.scenes
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Script generation timed out", e)
            Result.failure(Exception("Script generation timed out. Please try again."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Script generation failed", e)
            Result.failure(e)
        }
    }

    suspend fun generatePromptSuggestions(styleLabel: String): Result<List<String>> {
        return try {
            val prompt = "Give 4 vivid, original, production-ready video scene prompts suited for $styleLabel style."
            val jsonString = runWithFallback(primarySuggestionModel, fallbackSuggestionModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            val obj = JSONObject(jsonString)
            val arr = obj.getJSONArray("suggestions")
            val list = (0 until arr.length()).mapNotNull { idx ->
                arr.optString(idx).takeIf { it.isNotBlank() }
            }
            if (list.isEmpty()) {
                Result.failure(IllegalStateException("No prompt suggestions returned."))
            } else {
                Result.success(list)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Prompt suggestions failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateSceneImage(
        visualPrompt: String,
        characterBible: String,
        style: VisualStyle,
        aspectRatio: AspectRatioOption
    ): Result<Bitmap> {
        return try {
            val fullPrompt = buildString {
                append(visualPrompt.trim())
                if (characterBible.isNotBlank()) {
                    append(". Consistent character and world design: ")
                    append(characterBible.trim())
                }
                append(". Visual style: ")
                append(style.promptDirective)
                append(". No text, watermarks, or captions on image.")
            }
            val model = imageModelFor(aspectRatio)
            val bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
                val response = model.generateContent(fullPrompt)
                response.candidates.firstOrNull()
                    ?.content?.parts?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()?.image
            }
            if (bitmap != null) {
                Result.success(bitmap)
            } else {
                Result.failure(IllegalStateException("Image model returned no image output."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Image generation timed out", e)
            Result.failure(Exception("Image generation timed out after 60s. Please retry."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Image generation failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateImageFromReference(
        referenceBitmap: Bitmap,
        motionInstruction: String,
        style: VisualStyle,
        aspectRatio: AspectRatioOption
    ): Result<Bitmap> {
        return try {
            val model = imageModelFor(aspectRatio)
            val prompt = content {
                image(referenceBitmap)
                text(
                    "Maintain the exact subject, palette, and identity from the reference image while creating the next cinematic frame: $motionInstruction. Style: ${style.promptDirective}. No text."
                )
            }
            val bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
                val response = model.generateContent(prompt)
                response.candidates.firstOrNull()
                    ?.content?.parts?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()?.image
            }
            if (bitmap != null) Result.success(bitmap)
            else Result.failure(IllegalStateException("No image returned for image-to-video frame."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Reference image variation failed", e)
            Result.failure(e)
        }
    }

    suspend fun generateThumbnail(
        title: String,
        conceptPrompt: String,
        preset: PlatformPreset,
        aspectRatio: AspectRatioOption
    ): Result<Bitmap> {
        return try {
            val model = imageModelFor(aspectRatio)
            val prompt = "High-CTR ${preset.label} video thumbnail artwork for \"$title\". Concept: $conceptPrompt. Dramatic studio rim lighting, expressive focal subject, vivid depth, clean composition without cluttered text."
            val bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
                val response = model.generateContent(prompt)
                response.candidates.firstOrNull()
                    ?.content?.parts?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()?.image
            }
            if (bitmap != null) Result.success(bitmap)
            else Result.failure(IllegalStateException("Thumbnail model returned no image."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Thumbnail generation failed", e)
            Result.failure(e)
        }
    }

    suspend fun removeBackground(sourceBitmap: Bitmap, aspectRatio: AspectRatioOption): Result<Bitmap> {
        return try {
            val model = imageModelFor(aspectRatio)
            val prompt = content {
                image(sourceBitmap)
                text("Isolate the primary foreground subject cleanly and replace the entire background with a solid pure #07050F studio backdrop. Preserve the subject details accurately.")
            }
            val bitmap = withTimeout(IMAGE_TIMEOUT_MS) {
                val response = model.generateContent(prompt)
                response.candidates.firstOrNull()
                    ?.content?.parts?.filterIsInstance<ImagePart>()
                    ?.firstOrNull()?.image
            }
            if (bitmap != null) Result.success(bitmap)
            else Result.failure(IllegalStateException("Background removal returned no image."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Background removal failed", e)
            Result.failure(e)
        }
    }

    suspend fun submitCustomServerRenderJob(
        endpointUrl: String,
        projectTitle: String,
        prompt: String,
        durationSec: Int,
        aspectRatio: String,
        resolution: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            require(endpointUrl.startsWith("https://")) {
                "Custom render server endpoint must use HTTPS."
            }
            val bodyJson = JSONObject().apply {
                put("title", projectTitle)
                put("prompt", prompt)
                put("durationSec", durationSec)
                put("aspectRatio", aspectRatio)
                put("resolution", resolution)
            }.toString()

            val request = Request.Builder()
                .url(endpointUrl)
                .post(bodyJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val respBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Result.failure(IllegalStateException("Server HTTP ${response.code}: $respBody"))
                } else {
                    Result.success(respBody.ifBlank { "Queued job (HTTP ${response.code})" })
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Custom server render dispatch failed", e)
            Result.failure(e)
        }
    }

    private fun parseBlueprintJson(jsonString: String): GeneratedVideoBlueprint {
        val obj = JSONObject(jsonString)
        val title = obj.optString("title", "Untitled AI Film").ifBlank { "Untitled AI Film" }
        val bible = obj.optString("characterBible", "")
        val fullScript = obj.optString("fullScript", "")
        val scenesArray = obj.optJSONArray("scenes")
        val scenes = mutableListOf<GeneratedScenePlan>()
        if (scenesArray != null) {
            for (i in 0 until scenesArray.length()) {
                val item = scenesArray.optJSONObject(i) ?: continue
                scenes.add(
                    GeneratedScenePlan(
                        title = item.optString("title", "Scene ${i + 1}").ifBlank { "Scene ${i + 1}" },
                        visualPrompt = item.optString("visualPrompt", ""),
                        narrationText = item.optString("narrationText", ""),
                        subtitleText = item.optString("subtitleText", ""),
                        cameraMotion = CameraMotion.fromRaw(item.optString("cameraMotion", "KEN_BURNS")),
                        transitionType = TransitionType.fromRaw(item.optString("transitionType", "CROSSFADE")),
                        durationSec = item.optInt("durationSec", 6).coerceIn(3, 30)
                    )
                )
            }
        }
        return GeneratedVideoBlueprint(
            title = title,
            characterBible = bible,
            fullScript = fullScript,
            scenes = scenes
        )
    }
}
