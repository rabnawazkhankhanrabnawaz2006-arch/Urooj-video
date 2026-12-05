package com.example.media

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.Log
import androidx.core.content.FileProvider
import com.example.data.AspectRatioOption
import com.example.data.CameraMotion
import com.example.data.ColorFilter
import com.example.data.ExportResolution
import com.example.data.TransitionType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlin.math.min

private const val TAG = "VideoCompositorEngine"

data class CompositorClip(
    val bitmap: Bitmap? = null,
    val imagePath: String? = null,
    val durationSec: Int,
    val cameraMotion: CameraMotion,
    val transitionType: TransitionType,
    val subtitleText: String
)

data class VideoRenderRequest(
    val title: String,
    val clips: List<CompositorClip>,
    val aspectRatio: AspectRatioOption,
    val resolution: ExportResolution,
    val colorFilter: ColorFilter,
    val subtitleEnabled: Boolean,
    val textOverlay: String = "",
    val speedMultiplier: Float = 1.0f,
    val trimStartSec: Int = 0,
    val trimEndSec: Int = 0,
    val audioFilePath: String = "",
    val audioUri: Uri? = null
)

data class VideoRenderOutput(
    val file: File,
    val renderedDurationSec: Int,
    val fileSizeBytes: Long,
    val width: Int,
    val height: Int,
    val audioMuxed: Boolean,
    val resolutionNote: String
)

class VideoCompositorEngine(private val context: Context) {

    fun is4kEncodingSupported(): Boolean {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        for (info in list.codecInfos) {
            if (!info.isEncoder) continue
            if (info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }) {
                val caps = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
                if (caps != null && caps.isSizeSupported(3840, 2160)) {
                    return true
                }
            }
        }
        return false
    }

    fun resolveDimensions(
        aspectRatio: AspectRatioOption,
        resolution: ExportResolution
    ): Triple<Int, Int, String> {
        var note = ""
        val targetRes = if (resolution == ExportResolution.UHD_4K && !is4kEncodingSupported()) {
            note = "Hardware H.264 4K encoding is unsupported on this device; encoded at 1080p."
            ExportResolution.FHD_1080P
        } else {
            resolution
        }

        val (w, h) = when (targetRes) {
            ExportResolution.HD_720P -> aspectRatio.width720 to aspectRatio.height720
            ExportResolution.FHD_1080P -> aspectRatio.width1080 to aspectRatio.height1080
            ExportResolution.UHD_4K -> when (aspectRatio) {
                AspectRatioOption.LANDSCAPE_16_9 -> 3840 to 2160
                AspectRatioOption.PORTRAIT_9_16 -> 2160 to 3840
                AspectRatioOption.SQUARE_1_1 -> 2160 to 2160
            }
        }
        return Triple((w / 16) * 16, (h / 16) * 16, note)
    }

    suspend fun renderMp4(
        request: VideoRenderRequest,
        onProgress: (Float, String) -> Unit
    ): Result<VideoRenderOutput> = withContext(Dispatchers.Default) {
        var videoEncoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var audioExtractor: MediaExtractor? = null
        var preparedAudioAac: File? = null
        val decodedCache = object : LinkedHashMap<String, Bitmap>(4, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
                return size > 3
            }
        }

        fun resolveClipBitmap(clip: CompositorClip): Bitmap? {
            if (clip.bitmap != null && !clip.bitmap.isRecycled) return clip.bitmap
            val path = clip.imagePath ?: return null
            decodedCache[path]?.takeIf { !it.isRecycled }?.let { return it }
            val decoded = decodeScaledBitmapFromFile(path, 1280)
            if (decoded != null) decodedCache[path] = decoded
            return decoded
        }

        try {
            val validClips = request.clips.filter { it.bitmap != null || !it.imagePath.isNullOrBlank() }
            require(validClips.isNotEmpty()) { "At least one scene image or clip is required to render MP4." }

            val (width, height, initialNote) = resolveDimensions(request.aspectRatio, request.resolution)
            var resolutionNote = initialNote
            val fps = 24
            val frameDurationUs = 1_000_000L / fps
            val speed = request.speedMultiplier.coerceIn(0.5f, 2.0f)

            val rawTotalSec = validClips.sumOf { it.durationSec.coerceAtLeast(1) }
            val trimStart = request.trimStartSec.coerceIn(0, (rawTotalSec - 1).coerceAtLeast(0))
            val trimEnd = if (request.trimEndSec in (trimStart + 1)..rawTotalSec) {
                request.trimEndSec
            } else {
                rawTotalSec
            }
            val effectiveSec = ((trimEnd - trimStart) / speed).coerceAtLeast(1f)
            val totalFrames = (effectiveSec * fps).toInt().coerceAtLeast(fps)

            val outDir = File(context.filesDir, "studio/videos").apply { mkdirs() }
            val safeSlug = request.title.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(32).ifEmpty { "studio" }
            val outFile = File(outDir, "${safeSlug}_${System.currentTimeMillis()}.mp4")

            // Prepare optional audio track cleanly as AAC/M4A for MediaMuxer MP4 compliance
            val audioPrep = prepareAudioAsAacM4a(request.audioFilePath, request.audioUri)
            preparedAudioAac = audioPrep.first
            val audioNote = audioPrep.second
            if (!audioNote.isNullOrBlank()) {
                resolutionNote = listOf(resolutionNote, audioNote).filter { it.isNotBlank() }.joinToString(" ")
            }

            val videoFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                val bitRate = when {
                    width >= 3840 -> 14_000_000
                    width >= 1920 -> 6_000_000
                    else -> 3_000_000
                }
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                }
            }

            videoEncoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            videoEncoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val inputSurface = videoEncoder.createInputSurface()
            videoEncoder.start()

            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var videoTrackIndex = -1
            var audioTrackIndex = -1
            if (preparedAudioAac != null && preparedAudioAac.exists()) {
                val extractor = MediaExtractor()
                extractor.setDataSource(preparedAudioAac.absolutePath)
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true) || mime.startsWith("audio/3gpp")) {
                        extractor.selectTrack(i)
                        audioTrackIndex = muxer.addTrack(fmt)
                        audioExtractor = extractor
                        break
                    }
                }
                if (audioExtractor == null) {
                    extractor.release()
                }
            }

            val bufferInfo = MediaCodec.BufferInfo()
            val filterPaint = buildFilterPaint(request.colorFilter)
            val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = (height * 0.036f).coerceIn(22f, 56f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setShadowLayer(4f, 0f, 2f, Color.BLACK)
            }
            val overlayPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(235, 245, 243, 255)
                textSize = (height * 0.030f).coerceIn(18f, 44f)
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                setShadowLayer(4f, 0f, 2f, Color.argb(200, 11, 7, 24))
            }

            data class ClipWindow(val startSec: Float, val endSec: Float, val clip: CompositorClip)
            var cursor = 0f
            val windows = validClips.map { clip ->
                val d = clip.durationSec.coerceAtLeast(1).toFloat()
                val w = ClipWindow(cursor, cursor + d, clip)
                cursor += d
                w
            }

            var encodedFrameIndex = 0L

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) {
                    videoEncoder.signalEndOfInputStream()
                }
                var emptyTries = 0
                while (true) {
                    val outIndex = videoEncoder.dequeueOutputBuffer(bufferInfo, 10_000L)
                    when {
                        outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!endOfStream || ++emptyTries > 80) break
                        }
                        outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            videoTrackIndex = muxer.addTrack(videoEncoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        outIndex >= 0 -> {
                            emptyTries = 0
                            val encodedData = videoEncoder.getOutputBuffer(outIndex)
                            val isConfig = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                            if (encodedData != null && bufferInfo.size > 0 && !isConfig && muxerStarted) {
                                // Enforce deterministic exact frame PTS (Surface timestamps otherwise reflect encode wall-clock)
                                bufferInfo.presentationTimeUs = encodedFrameIndex * frameDurationUs
                                encodedFrameIndex++
                                encodedData.position(bufferInfo.offset)
                                encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(videoTrackIndex, encodedData, bufferInfo)
                            }
                            videoEncoder.releaseOutputBuffer(outIndex, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                break
                            }
                        }
                    }
                }
            }

            for (frameIdx in 0 until totalFrames) {
                currentCoroutineContext().ensureActive()
                val timelineSec = trimStart + (frameIdx.toFloat() / fps) * speed
                val activeWindowIdx = windows.indexOfFirst { timelineSec >= it.startSec && timelineSec < it.endSec }
                    .let { if (it == -1) windows.lastIndex else it }
                val activeWindow = windows[activeWindowIdx]
                val prevWindow = if (activeWindowIdx > 0) windows[activeWindowIdx - 1] else null

                val clipProgress = ((timelineSec - activeWindow.startSec) /
                    (activeWindow.endSec - activeWindow.startSec).coerceAtLeast(0.1f)).coerceIn(0f, 1f)

                val activeBmp = resolveClipBitmap(activeWindow.clip)
                val prevBmp = prevWindow?.let { resolveClipBitmap(it.clip) }

                val canvas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    inputSurface.lockHardwareCanvas()
                } else {
                    inputSurface.lockCanvas(null)
                }

                try {
                    canvas.drawColor(Color.rgb(7, 5, 15))
                    if (activeBmp != null) {
                        drawAnimatedClip(
                            canvas = canvas,
                            width = width,
                            height = height,
                            bitmap = activeBmp,
                            motion = activeWindow.clip.cameraMotion,
                            progress = clipProgress,
                            paint = filterPaint,
                            alpha = 255
                        )
                    }

                    val elapsedInClip = timelineSec - activeWindow.startSec
                    val transitionDur = 0.55f
                    if (prevWindow != null && prevBmp != null && elapsedInClip < transitionDur) {
                        val t = (elapsedInClip / transitionDur).coerceIn(0f, 1f)
                        when (activeWindow.clip.transitionType) {
                            TransitionType.CROSSFADE -> {
                                val prevAlpha = ((1f - t) * 255).toInt().coerceIn(0, 255)
                                drawAnimatedClip(canvas, width, height, prevBmp, prevWindow.clip.cameraMotion, 1f, filterPaint, prevAlpha)
                            }
                            TransitionType.FADE_BLACK -> {
                                val blackAlpha = ((1f - t) * 255).toInt().coerceIn(0, 255)
                                canvas.drawColor(Color.argb(blackAlpha, 7, 5, 15))
                            }
                            TransitionType.SLIDE_LEFT -> {
                                canvas.save()
                                canvas.translate(-width * t, 0f)
                                drawAnimatedClip(canvas, width, height, prevBmp, prevWindow.clip.cameraMotion, 1f, filterPaint, 255)
                                canvas.restore()
                            }
                            TransitionType.CUT -> Unit
                        }
                    }

                    if (request.subtitleEnabled && activeWindow.clip.subtitleText.isNotBlank()) {
                        drawSubtitleBar(canvas, width, height, activeWindow.clip.subtitleText, subtitlePaint)
                    }

                    if (request.textOverlay.isNotBlank()) {
                        drawTextOverlay(canvas, width, request.textOverlay, overlayPaint)
                    }
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                drainEncoder(endOfStream = false)

                if (frameIdx % 6 == 0 || frameIdx == totalFrames - 1) {
                    val pct = (frameIdx + 1).toFloat() / totalFrames.toFloat()
                    onProgress(pct * 0.9f, "Encoding frame ${frameIdx + 1}/$totalFrames (${width}x$height)")
                }
            }

            drainEncoder(endOfStream = true)

            var audioMuxed = false
            if (muxerStarted && audioTrackIndex >= 0 && audioExtractor != null) {
                onProgress(0.95f, "Muxing audio track into MP4...")
                val audioBuf = ByteBuffer.allocate(256 * 1024)
                val audioInfo = MediaCodec.BufferInfo()
                val maxAudioUs = (effectiveSec * 1_000_000L).toLong()
                while (true) {
                    val sampleSize = audioExtractor.readSampleData(audioBuf, 0)
                    if (sampleSize < 0) break
                    val pts = audioExtractor.sampleTime
                    if (pts > maxAudioUs) break
                    audioInfo.offset = 0
                    audioInfo.size = sampleSize
                    audioInfo.presentationTimeUs = pts.coerceAtLeast(0L)
                    audioInfo.flags = audioExtractor.sampleFlags
                    muxer.writeSampleData(audioTrackIndex, audioBuf, audioInfo)
                    audioExtractor.advance()
                    audioMuxed = true
                }
            }

            onProgress(1.0f, "Finalizing MP4 export...")
            Result.success(
                VideoRenderOutput(
                    file = outFile,
                    renderedDurationSec = effectiveSec.toInt().coerceAtLeast(1),
                    fileSizeBytes = outFile.length(),
                    width = width,
                    height = height,
                    audioMuxed = audioMuxed,
                    resolutionNote = resolutionNote
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Video rendering failed", e)
            Result.failure(e)
        } finally {
            runCatching { audioExtractor?.release() }
            if (preparedAudioAac != null && preparedAudioAac.name.startsWith("tmp_aac_")) {
                runCatching { preparedAudioAac.delete() }
            }
            runCatching {
                videoEncoder?.stop()
                videoEncoder?.release()
            }
            runCatching {
                if (muxerStarted) muxer?.stop()
                muxer?.release()
            }
            decodedCache.clear()
        }
    }

    private fun drawAnimatedClip(
        canvas: Canvas,
        width: Int,
        height: Int,
        bitmap: Bitmap,
        motion: CameraMotion,
        progress: Float,
        paint: Paint,
        alpha: Int
    ) {
        val baseScale = maxOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
        val (zoom, panXFrac, panYFrac) = when (motion) {
            CameraMotion.ZOOM_IN -> Triple(1.0f + 0.16f * progress, 0f, 0f)
            CameraMotion.ZOOM_OUT -> Triple(1.16f - 0.16f * progress, 0f, 0f)
            CameraMotion.PAN_LEFT -> Triple(1.14f, 0.06f - 0.12f * progress, 0f)
            CameraMotion.PAN_RIGHT -> Triple(1.14f, -0.06f + 0.12f * progress, 0f)
            CameraMotion.KEN_BURNS -> Triple(1.04f + 0.12f * progress, -0.04f + 0.08f * progress, -0.02f + 0.04f * progress)
            CameraMotion.STATIC -> Triple(1.0f, 0f, 0f)
        }

        val drawW = bitmap.width * baseScale * zoom
        val drawH = bitmap.height * baseScale * zoom
        val left = (width - drawW) / 2f + panXFrac * width
        val top = (height - drawH) / 2f + panYFrac * height

        paint.alpha = alpha
        canvas.drawBitmap(
            bitmap,
            Rect(0, 0, bitmap.width, bitmap.height),
            RectF(left, top, left + drawW, top + drawH),
            paint
        )
    }

    private fun buildFilterPaint(filter: ColorFilter): Paint {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val matrix = when (filter) {
            ColorFilter.NONE -> null
            ColorFilter.NOIR -> ColorMatrix().apply { setSaturation(0f) }
            ColorFilter.WARM_SUNSET -> ColorMatrix(
                floatArrayOf(
                    1.14f, 0f, 0f, 0f, 12f,
                    0f, 1.04f, 0f, 0f, 4f,
                    0f, 0f, 0.86f, 0f, -8f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ColorFilter.TEAL_ORANGE -> ColorMatrix(
                floatArrayOf(
                    1.10f, 0.04f, -0.05f, 0f, 6f,
                    0f, 1.02f, 0.05f, 0f, 0f,
                    -0.06f, 0.08f, 1.12f, 0f, 8f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ColorFilter.VINTAGE -> ColorMatrix(
                floatArrayOf(
                    0.95f, 0.15f, 0.05f, 0f, 14f,
                    0.05f, 0.88f, 0.05f, 0f, 10f,
                    0.02f, 0.08f, 0.75f, 0f, 14f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ColorFilter.NEON_VIOLET -> ColorMatrix(
                floatArrayOf(
                    1.10f, 0f, 0.12f, 0f, 6f,
                    0f, 0.94f, 0.08f, 0f, 0f,
                    0.10f, 0.06f, 1.18f, 0f, 12f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        }
        if (matrix != null) {
            paint.colorFilter = ColorMatrixColorFilter(matrix)
        }
        return paint
    }

    private fun drawSubtitleBar(
        canvas: Canvas,
        width: Int,
        height: Int,
        text: String,
        paint: TextPaint
    ) {
        val maxWidth = (width * 0.84f).toInt().coerceAtLeast(100)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, maxWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(4f, 1.1f)
            .setMaxLines(3)
            .build()

        val boxWidth = (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: maxWidth.toFloat()
        val padH = 28f
        val padV = 16f
        val left = (width - boxWidth) / 2f - padH
        val top = height - layout.height - height * 0.08f - padV
        val right = (width + boxWidth) / 2f + padH
        val bottom = top + layout.height + padV * 2f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(185, 10, 7, 22)
        }
        canvas.drawRoundRect(RectF(left, top, right, bottom), 20f, 20f, bgPaint)

        canvas.save()
        canvas.translate((width - maxWidth) / 2f, top + padV)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun drawTextOverlay(
        canvas: Canvas,
        width: Int,
        text: String,
        paint: TextPaint
    ) {
        val margin = width * 0.05f
        val pillPadH = 22f
        val pillPadV = 12f
        val textWidth = paint.measureText(text).coerceAtMost(width * 0.7f)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(165, 59, 31, 120)
        }
        canvas.drawRoundRect(
            RectF(margin, margin, margin + textWidth + pillPadH * 2, margin + paint.textSize + pillPadV * 2),
            18f,
            18f,
            bgPaint
        )
        canvas.drawText(text, margin + pillPadH, margin + pillPadV + paint.textSize * 0.85f, paint)
    }

    private fun prepareAudioAsAacM4a(audioFilePath: String, audioUri: Uri?): Pair<File?, String?> {
        var copiedUriTemp: File? = null
        return try {
            val sourceFile: File? = when {
                audioFilePath.isNotBlank() -> File(audioFilePath).takeIf { it.exists() }
                audioUri != null -> {
                    val tmp = File(context.cacheDir, "tmp_audio_${System.currentTimeMillis()}")
                    context.contentResolver.openInputStream(audioUri)?.use { input ->
                        FileOutputStream(tmp).use { output -> input.copyTo(output) }
                    }
                    copiedUriTemp = tmp
                    tmp.takeIf { it.exists() && it.length() > 44L }
                }
                else -> null
            }

            if (sourceFile == null) return null to null

            // Check RIFF/WAV header
            val header = ByteArray(4)
            sourceFile.inputStream().use { it.read(header) }
            if (String(header) == "RIFF") {
                val m4a = encodeWavToAacM4a(sourceFile)
                if (m4a == null) return null to "Voice WAV could not be AAC-encoded; exported video without audio."
                return m4a to null
            }

            // Probe container track MIME
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(sourceFile.absolutePath)
                var audioMime = ""
                for (i in 0 until extractor.trackCount) {
                    val m = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                    if (m.startsWith("audio/")) {
                        audioMime = m
                        break
                    }
                }
                when {
                    audioMime.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true) -> {
                        // Copy to tmp_aac_* if it came from URI so cleanup removes temporary copy
                        if (copiedUriTemp != null) {
                            val stableTmp = File(context.cacheDir, "tmp_aac_${System.currentTimeMillis()}.m4a")
                            sourceFile.copyTo(stableTmp, overwrite = true)
                            stableTmp to null
                        } else {
                            sourceFile to null
                        }
                    }
                    audioMime.isNotBlank() -> {
                        val transcoded = transcodeAudioFileToAacM4a(sourceFile, audioMime)
                        if (transcoded != null) {
                            transcoded to null
                        } else {
                            null to "Picked audio ($audioMime) could not be transcoded to AAC; exported video without audio."
                        }
                    }
                    else -> null to "Picked audio file had no readable audio track."
                }
            } finally {
                runCatching { extractor.release() }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Audio preparation skipped: ${e.message}")
            null to "Audio track skipped: ${e.localizedMessage ?: "unsupported format"}."
        } finally {
            copiedUriTemp?.delete()
        }
    }

    private fun transcodeAudioFileToAacM4a(sourceFile: File, mime: String): File? {
        var extractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            extractor = MediaExtractor().apply { setDataSource(sourceFile.absolutePath) }
            var selectedTrack = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                if (fmt.getString(MediaFormat.KEY_MIME).orEmpty() == mime) {
                    selectedTrack = i
                    inputFormat = fmt
                    break
                }
            }
            if (selectedTrack < 0 || inputFormat == null) return null
            extractor.selectTrack(selectedTrack)

            val sampleRate = runCatching { inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(44100)
            val channels = runCatching { inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(2).coerceIn(1, 2)

            decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            val outM4a = File(context.cacheDir, "tmp_aac_${System.currentTimeMillis()}.m4a")
            val encFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32768)
            }
            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC).apply {
                configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                start()
            }
            muxer = MediaMuxer(outM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            var trackIdx = -1
            var extractorDone = false
            var decoderDone = false
            var encoderDone = false
            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            var pcmSamplesEncoded = 0L
            var idleCycles = 0

            while (!encoderDone && idleCycles < 500) {
                if (!extractorDone) {
                    val inIdx = decoder.dequeueInputBuffer(3_000L)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)!!
                        val read = extractor.readSampleData(inBuf, 0)
                        if (read < 0) {
                            decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            extractorDone = true
                        } else {
                            decoder.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                if (!decoderDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 3_000L)
                    if (outIdx >= 0) {
                        val pcmBuf = decoder.getOutputBuffer(outIdx)
                        if (pcmBuf != null && decInfo.size > 0) {
                            pcmBuf.position(decInfo.offset)
                            pcmBuf.limit(decInfo.offset + decInfo.size)
                            val bytes = ByteArray(decInfo.size)
                            pcmBuf.get(bytes)

                            var offset = 0
                            while (offset < bytes.size) {
                                val encInIdx = encoder.dequeueInputBuffer(5_000L)
                                if (encInIdx >= 0) {
                                    val encInBuf = encoder.getInputBuffer(encInIdx)!!
                                    encInBuf.clear()
                                    val toWrite = min(encInBuf.remaining(), bytes.size - offset)
                                    encInBuf.put(bytes, offset, toWrite)
                                    val ptsUs = (pcmSamplesEncoded * 1_000_000L) / (sampleRate * channels * 2)
                                    encoder.queueInputBuffer(encInIdx, 0, toWrite, ptsUs, 0)
                                    pcmSamplesEncoded += toWrite
                                    offset += toWrite
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outIdx, false)
                        if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            decoderDone = true
                            val encInIdx = encoder.dequeueInputBuffer(5_000L)
                            if (encInIdx >= 0) {
                                encoder.queueInputBuffer(encInIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            }
                        }
                    }
                }

                val encOutIdx = encoder.dequeueOutputBuffer(encInfo, 3_000L)
                when {
                    encOutIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        trackIdx = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    encOutIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        if (decoderDone) idleCycles++
                    }
                    encOutIdx >= 0 -> {
                        idleCycles = 0
                        val outBuf = encoder.getOutputBuffer(encOutIdx)
                        if (outBuf != null && encInfo.size > 0 && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                            outBuf.position(encInfo.offset)
                            outBuf.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(trackIdx, outBuf, encInfo)
                        }
                        encoder.releaseOutputBuffer(encOutIdx, false)
                        if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            encoderDone = true
                        }
                    }
                }
            }
            if (outM4a.exists() && outM4a.length() > 0) outM4a else null
        } catch (e: Exception) {
            Log.w(TAG, "Audio transcoding ($mime -> AAC) failed: ${e.message}")
            null
        } finally {
            runCatching { extractor?.release() }
            runCatching { decoder?.stop(); decoder?.release() }
            runCatching { encoder?.stop(); encoder?.release() }
            runCatching { if (muxerStarted) muxer?.stop(); muxer?.release() }
        }
    }

    private fun encodeWavToAacM4a(wavFile: File): File? {
        var codec: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        return try {
            RandomAccessFile(wavFile, "r").use { raf ->
                if (raf.length() <= 44) return null
                raf.seek(22)
                val channels = (raf.read() and 0xFF) or ((raf.read() and 0xFF) shl 8)
                val sr0 = raf.read() and 0xFF
                val sr1 = raf.read() and 0xFF
                val sr2 = raf.read() and 0xFF
                val sr3 = raf.read() and 0xFF
                val sampleRate = sr0 or (sr1 shl 8) or (sr2 shl 16) or (sr3 shl 24)
                val safeRate = if (sampleRate in 8000..48000) sampleRate else 22050
                val safeChannels = if (channels in 1..2) channels else 1

                val outM4a = File(context.cacheDir, "tmp_aac_${System.currentTimeMillis()}.m4a")
                val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, safeRate, safeChannels).apply {
                    setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                    setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
                    setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
                }

                codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                codec!!.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                codec!!.start()

                muxer = MediaMuxer(outM4a.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                var trackIdx = -1
                val info = MediaCodec.BufferInfo()
                raf.seek(44)
                val pcmChunk = ByteArray(4096)
                var totalBytesRead = 0L
                val bytesPerSec = safeRate * safeChannels * 2
                var inputDone = false
                var idleEosRetries = 0

                while (idleEosRetries < 100) {
                    if (!inputDone) {
                        val inIdx = codec!!.dequeueInputBuffer(5_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec!!.getInputBuffer(inIdx)
                            inBuf?.clear()
                            val read = raf.read(pcmChunk, 0, min(pcmChunk.size, inBuf?.remaining() ?: pcmChunk.size))
                            if (read < 0) {
                                codec!!.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                inBuf?.put(pcmChunk, 0, read)
                                val ptsUs = (totalBytesRead * 1_000_000L) / bytesPerSec
                                codec!!.queueInputBuffer(inIdx, 0, read, ptsUs, 0)
                                totalBytesRead += read
                            }
                        }
                    }

                    val outIdx = codec!!.dequeueOutputBuffer(info, 5_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            trackIdx = muxer!!.addTrack(codec!!.outputFormat)
                            muxer!!.start()
                            muxerStarted = true
                        }
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (inputDone) idleEosRetries++
                        }
                        outIdx >= 0 -> {
                            idleEosRetries = 0
                            val outBuf = codec!!.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                muxer!!.writeSampleData(trackIdx, outBuf, info)
                            }
                            codec!!.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
                outM4a
            }
        } catch (e: Exception) {
            Log.w(TAG, "WAV to AAC conversion failed: ${e.message}")
            null
        } finally {
            runCatching { codec?.stop(); codec?.release() }
            runCatching { if (muxerStarted) muxer?.stop(); muxer?.release() }
        }
    }

    suspend fun exportVideoToMovies(sourceFile: File, title: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            try {
                require(sourceFile.exists()) { "Video file does not exist." }
                val safeName = title.replace(Regex("[^a-zA-Z0-9_\\- ]"), "").trim().ifEmpty { "Urooj_Video_Maker" }
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, "$safeName.mp4")
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Urooj Video Maker")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext Result.failure(IllegalStateException("Unable to create Movies MediaStore entry."))
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input -> input.copyTo(out) }
                } ?: return@withContext Result.failure(IllegalStateException("Unable to open MediaStore stream."))

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                Result.success(uri)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Export to Movies failed", e)
                Result.failure(e)
            }
        }

    fun shareFile(file: File, mimeType: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Share via").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun saveBitmapToStudioFile(bitmap: Bitmap, subdir: String, prefix: String): File {
        val dir = File(context.filesDir, "studio/$subdir").apply { mkdirs() }
        val file = File(dir, "${prefix}_${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        return file
    }

    fun decodeScaledBitmapFromFile(path: String, maxDim: Int = 1280): Bitmap? {
        return try {
            val file = File(path)
            if (!file.exists()) return null
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, boundsOpts)
            var sampleSize = 1
            while (boundsOpts.outWidth / sampleSize > maxDim || boundsOpts.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            BitmapFactory.decodeFile(path, decodeOpts)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode file bitmap", e)
            null
        }
    }

    fun decodeScaledBitmapFromUri(uri: Uri, maxDim: Int = 1280): Bitmap? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            var sampleSize = 1
            while (boundsOpts.outWidth / sampleSize > maxDim || boundsOpts.outHeight / sampleSize > maxDim) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to decode URI bitmap", e)
            null
        }
    }

    fun computeStudioStorageBytes(): Long {
        val studioDir = File(context.filesDir, "studio")
        if (!studioDir.exists()) return 0L
        return studioDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
