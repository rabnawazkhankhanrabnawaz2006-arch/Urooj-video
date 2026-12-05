package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ProjectType(val label: String) {
    TEXT_TO_VIDEO("Text to Video"),
    IMAGE_TO_VIDEO("Image to Video"),
    LONG_VIDEO("Long Video"),
    SCRIPT_ONLY("AI Script"),
    VOICE_OVER("AI Voice"),
    EDITOR_MIX("Video Editor");

    companion object {
        fun fromRaw(raw: String): ProjectType =
            entries.firstOrNull { it.name == raw } ?: TEXT_TO_VIDEO
    }
}

enum class ProjectStatus(val label: String) {
    DRAFT("Draft"),
    GENERATING_SCRIPT("Writing Script"),
    GENERATING_SCENES("Generating Scenes"),
    RENDERING_VIDEO("Rendering MP4"),
    COMPLETED("Completed"),
    FAILED("Failed");

    companion object {
        fun fromRaw(raw: String): ProjectStatus =
            entries.firstOrNull { it.name == raw } ?: DRAFT
    }
}

enum class VisualStyle(val label: String, val promptDirective: String) {
    CINEMATIC("Cinematic", "35mm anamorphic film, dramatic volumetric lighting, shallow depth of field, rich color grading"),
    REALISTIC("Realistic", "photorealistic 8k DSLR photography, natural ambient lighting, crisp realistic textures"),
    CARTOON("Cartoon", "vibrant stylized 2D animated feature film look, expressive cel shading, bold clean outlines"),
    RENDER_3D("3D Render", "Octane 3D animated cinema render, global illumination, subsurface scattering, stylized realism"),
    DOCUMENTARY("Documentary", "authentic National Geographic documentary cinematography, natural lighting, grounded composition"),
    ANIMATION("Animation", "lush painterly anime-inspired studio animation, luminous atmosphere, dynamic framing");

    companion object {
        fun fromLabel(label: String): VisualStyle =
            entries.firstOrNull { it.label.equals(label, ignoreCase = true) } ?: CINEMATIC
    }
}

enum class AspectRatioOption(val ratio: String, val width720: Int, val height720: Int, val width1080: Int, val height1080: Int) {
    LANDSCAPE_16_9("16:9", 1280, 720, 1920, 1080),
    PORTRAIT_9_16("9:16", 720, 1280, 1080, 1920),
    SQUARE_1_1("1:1", 720, 720, 1080, 1080);

    companion object {
        fun fromRatio(raw: String): AspectRatioOption =
            entries.firstOrNull { it.ratio == raw } ?: LANDSCAPE_16_9
    }
}

enum class PlatformPreset(val label: String, val defaultAspect: AspectRatioOption, val defaultDurationSec: Int) {
    YOUTUBE("YouTube", AspectRatioOption.LANDSCAPE_16_9, 30),
    TIKTOK("TikTok", AspectRatioOption.PORTRAIT_9_16, 20),
    INSTAGRAM("Instagram", AspectRatioOption.SQUARE_1_1, 15),
    CUSTOM("Custom", AspectRatioOption.LANDSCAPE_16_9, 24);

    companion object {
        fun fromLabel(raw: String): PlatformPreset =
            entries.firstOrNull { it.label.equals(raw, ignoreCase = true) } ?: YOUTUBE
    }
}

enum class ExportResolution(val label: String, val scaleFactor: Float) {
    HD_720P("720p", 1.0f),
    FHD_1080P("1080p", 1.5f),
    UHD_4K("4K", 3.0f);

    companion object {
        fun fromLabel(raw: String): ExportResolution =
            entries.firstOrNull { it.label.equals(raw, ignoreCase = true) } ?: FHD_1080P
    }
}

enum class CameraMotion(val label: String) {
    ZOOM_IN("Zoom In"),
    ZOOM_OUT("Zoom Out"),
    PAN_LEFT("Pan Left"),
    PAN_RIGHT("Pan Right"),
    KEN_BURNS("Ken Burns"),
    STATIC("Static");

    companion object {
        fun fromRaw(raw: String): CameraMotion =
            entries.firstOrNull { it.name == raw } ?: KEN_BURNS
    }
}

enum class TransitionType(val label: String) {
    CROSSFADE("Crossfade"),
    FADE_BLACK("Fade Black"),
    SLIDE_LEFT("Slide Left"),
    CUT("Hard Cut");

    companion object {
        fun fromRaw(raw: String): TransitionType =
            entries.firstOrNull { it.name == raw } ?: CROSSFADE
    }
}

enum class ColorFilter(val label: String) {
    NONE("Natural"),
    TEAL_ORANGE("Teal & Orange"),
    WARM_SUNSET("Warm Golden"),
    NOIR("Noir Mono"),
    VINTAGE("Vintage Film"),
    NEON_VIOLET("Neon Violet");

    companion object {
        fun fromLabel(raw: String): ColorFilter =
            entries.firstOrNull { it.label.equals(raw, ignoreCase = true) } ?: NONE
    }
}

enum class SceneStatus(val label: String) {
    PENDING("Pending"),
    GENERATING("Generating"),
    READY("Ready"),
    FAILED("Failed");

    companion object {
        fun fromRaw(raw: String): SceneStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class ScriptCategory(val label: String) {
    YOUTUBE_STORY("YouTube Story"),
    EDUCATIONAL("Educational"),
    DOCUMENTARY("Documentary"),
    MOTIVATIONAL("Motivational"),
    ISLAMIC_EDUCATIONAL("Islamic Educational")
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String = "",
    val photoUrl: String = "",
    val preferredLanguage: String = "en",
    val darkThemeEnabled: Boolean = true,
    val storageUsedBytes: Long = 0L,
    val storageQuotaBytes: Long = 2_147_483_648L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VideoProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val projectType: String = ProjectType.TEXT_TO_VIDEO.name,
    val status: String = ProjectStatus.DRAFT.name,
    val prompt: String = "",
    val visualStyle: String = VisualStyle.CINEMATIC.label,
    val aspectRatio: String = AspectRatioOption.LANDSCAPE_16_9.ratio,
    val platformPreset: String = PlatformPreset.YOUTUBE.label,
    val resolution: String = ExportResolution.FHD_1080P.label,
    val targetDurationSec: Long = 30L,
    val renderedDurationSec: Long = 0L,
    val characterBible: String = "",
    val scriptText: String = "",
    val voiceLanguage: String = "en-US",
    val voiceGender: String = "Female",
    val subtitleEnabled: Boolean = true,
    val filterName: String = ColorFilter.NONE.label,
    val sceneCount: Long = 0L,
    val completedScenes: Long = 0L,
    val progressPercent: Long = 0L,
    val localVideoPath: String = "",
    val localAudioPath: String = "",
    val localThumbnailPath: String = "",
    val errorMessage: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class VideoScene(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val orderIndex: Long = 0L,
    val title: String = "",
    val visualPrompt: String = "",
    val narrationText: String = "",
    val subtitleText: String = "",
    val cameraMotion: String = CameraMotion.KEN_BURNS.name,
    val transitionType: String = TransitionType.CROSSFADE.name,
    val durationSec: Long = 5L,
    val status: String = SceneStatus.PENDING.name,
    val localImagePath: String = "",
    val localAudioPath: String = "",
    val errorMessage: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GenerationHistory(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val actionType: String = "SCRIPT_GEN",
    val title: String = "",
    val detail: String = "",
    val status: String = "SUCCESS",
    val outputFormat: String = "JSON",
    val durationSec: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val localOutputPath: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
