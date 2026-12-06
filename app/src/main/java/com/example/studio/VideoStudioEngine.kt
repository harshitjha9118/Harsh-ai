package com.example.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.Spannable
import android.text.SpannableString
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Contrast
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.google.common.collect.ImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import kotlin.coroutines.resume

data class VideoEditConfig(
    val sourceUris: List<Uri>,
    val startMs: Long = 0L,
    val endMs: Long = 0L, // 0 = full duration
    val speed: Float = 1.0f,
    val filterPreset: String = "NONE", // NONE, CINEMATIC, VIVID, NOIR, WARM_GOLD
    val aspectPreset: String = "ORIGINAL", // ORIGINAL, REEL_9_16, SQUARE_1_1, LANDSCAPE_16_9
    val targetHeight: Int = 1080, // 720, 1080, 2160
    val muteOriginalAudio: Boolean = false,
    val subtitleText: String = "",
    val enhanceContrast: Boolean = false
)

data class VideoExportOutcome(
    val outputFile: File,
    val galleryUri: Uri?,
    val durationMs: Long,
    val summary: String
)

class VideoStudioEngine(private val context: Context) {

    fun getVideoDurationMs(uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Exception) {
            0L
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Real Jetpack Media3 Transformer pipeline:
     * Trims, merges multiple clips, adjusts speed/slow-motion, applies color grading & AI enhancement,
     * crops to Reels/Shorts (9:16), burns Hindi/English subtitles via TextOverlay, and exports MP4 to Gallery.
     */
    @OptIn(UnstableApi::class)
    suspend fun processAndExportVideo(
        config: VideoEditConfig,
        onProgress: (Int) -> Unit
    ): Result<VideoExportOutcome> = withContext(Dispatchers.Main) {
        if (config.sourceUris.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Select at least one video first."))
        }

        val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
        val fileName = "HarshAI_Video_${System.currentTimeMillis()}.mp4"
        val outFile = File(exportsDir, fileName)

        val videoEffects = mutableListOf<Effect>()
        val audioProcessors = mutableListOf<AudioProcessor>()

        // 1. Speed / Slow-Motion
        val safeSpeed = config.speed.coerceIn(0.25f, 3.0f)
        if (safeSpeed != 1.0f) {
            videoEffects.add(SpeedChangeEffect(safeSpeed))
            val sonic = SonicAudioProcessor().apply {
                setSpeed(safeSpeed)
            }
            audioProcessors.add(sonic)
        }

        // 2. Color grading & AI Enhancement
        when (config.filterPreset.uppercase()) {
            "CINEMATIC" -> {
                videoEffects.add(
                    RgbAdjustment.Builder()
                        .setRedScale(1.08f)
                        .setGreenScale(1.01f)
                        .setBlueScale(1.14f)
                        .build()
                )
                videoEffects.add(Contrast(0.18f))
            }
            "VIVID" -> {
                videoEffects.add(
                    RgbAdjustment.Builder()
                        .setRedScale(1.16f)
                        .setGreenScale(1.12f)
                        .setBlueScale(1.16f)
                        .build()
                )
                videoEffects.add(Contrast(0.16f))
            }
            "WARM_GOLD" -> {
                videoEffects.add(
                    RgbAdjustment.Builder()
                        .setRedScale(1.18f)
                        .setGreenScale(1.06f)
                        .setBlueScale(0.86f)
                        .build()
                )
            }
            "NOIR" -> {
                videoEffects.add(RgbFilter.createGrayscaleFilter())
                videoEffects.add(Contrast(0.25f))
            }
        }

        if (config.enhanceContrast) {
            videoEffects.add(Contrast(0.20f))
        }

        // 3. Aspect ratio / Reels / Resolution preset
        when (config.aspectPreset.uppercase()) {
            "REEL_9_16" -> {
                videoEffects.add(
                    Presentation.createForAspectRatio(
                        9f / 16f,
                        Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                    )
                )
            }
            "SQUARE_1_1" -> {
                videoEffects.add(
                    Presentation.createForAspectRatio(
                        1f,
                        Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                    )
                )
            }
            "LANDSCAPE_16_9" -> {
                videoEffects.add(
                    Presentation.createForAspectRatio(
                        16f / 9f,
                        Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                    )
                )
            }
            else -> {
                if (config.targetHeight in listOf(720, 1080, 2160)) {
                    videoEffects.add(Presentation.createForHeight(config.targetHeight))
                }
            }
        }

        // 4. Hindi / English Subtitle Burn-In Overlay
        if (config.subtitleText.isNotBlank()) {
            val caption = "  ${config.subtitleText.trim()}  "
            val spannable = SpannableString(caption).apply {
                setSpan(ForegroundColorSpan(Color.WHITE), 0, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(BackgroundColorSpan(Color.argb(180, 7, 11, 20)), 0, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(RelativeSizeSpan(1.25f), 0, length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            val textOverlay: androidx.media3.effect.TextureOverlay = TextOverlay.createStaticTextOverlay(spannable)
            videoEffects.add(OverlayEffect(ImmutableList.of(textOverlay)))
        }

        val effects = Effects(audioProcessors, videoEffects)
        val editedItems = config.sourceUris.mapIndexed { idx, uri ->
            val itemBuilder = MediaItem.Builder().setUri(uri)
            if (idx == 0 && (config.startMs > 0L || config.endMs > 0L)) {
                val clipBuilder = MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(config.startMs.coerceAtLeast(0L))
                if (config.endMs > config.startMs) {
                    clipBuilder.setEndPositionMs(config.endMs)
                }
                itemBuilder.setClippingConfiguration(clipBuilder.build())
            }
            EditedMediaItem.Builder(itemBuilder.build())
                .setRemoveAudio(config.muteOriginalAudio)
                .setEffects(effects)
                .build()
        }

        val sequence = EditedMediaItemSequence.Builder(editedItems).build()
        val composition = Composition.Builder(listOf(sequence)).build()

        val exportResult = suspendCancellableCoroutine<Result<ExportResult>> { cont ->
            val handler = Handler(Looper.getMainLooper())
            val progressHolder = ProgressHolder()
            var progressRunnable: Runnable? = null

            val transformer = Transformer.Builder(context)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        progressRunnable?.let { handler.removeCallbacks(it) }
                        onProgress(100)
                        if (cont.isActive) cont.resume(Result.success(exportResult))
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        progressRunnable?.let { handler.removeCallbacks(it) }
                        if (cont.isActive) cont.resume(Result.failure(exportException))
                    }
                })
                .build()

            progressRunnable = object : Runnable {
                override fun run() {
                    val state = transformer.getProgress(progressHolder)
                    if (state != Transformer.PROGRESS_STATE_NOT_STARTED) {
                        onProgress(progressHolder.progress.coerceIn(0, 99))
                        handler.postDelayed(this, 250)
                    }
                }
            }

            try {
                transformer.start(composition, outFile.absolutePath)
                handler.postDelayed(progressRunnable, 250)
            } catch (e: Exception) {
                if (cont.isActive) cont.resume(Result.failure(e))
            }

            cont.invokeOnCancellation {
                progressRunnable.let { handler.removeCallbacks(it) }
                try {
                    transformer.cancel()
                } catch (_: Exception) {
                }
            }
        }

        exportResult.fold(
            onSuccess = { res ->
                val galleryUri = withContext(Dispatchers.IO) {
                    copyVideoToGallery(outFile, fileName)
                }
                Result.success(
                    VideoExportOutcome(
                        outputFile = outFile,
                        galleryUri = galleryUri,
                        durationMs = res.durationMs,
                        summary = "Exported ${outFile.name} (${res.durationMs / 1000}s) to Movies/HarshAI"
                    )
                )
            },
            onFailure = { err ->
                Result.failure(err)
            }
        )
    }

    /**
     * Real MediaExtractor + MediaMuxer audio extraction from a video URI to an .m4a file.
     */
    suspend fun extractAudioTrack(videoUri: Uri): Result<File> = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(context, videoUri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) {
                return@withContext Result.failure(IllegalStateException("Selected video has no audio track."))
            }

            val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
            val audioFile = File(exportsDir, "HarshAI_Audio_${System.currentTimeMillis()}.m4a")
            extractor.selectTrack(audioTrackIndex)
            muxer = MediaMuxer(audioFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val muxTrack = muxer.addTrack(audioFormat)
            muxer.start()

            val buffer = ByteBuffer.allocate(512 * 1024)
            val bufferInfo = android.media.MediaCodec.BufferInfo()
            while (true) {
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break
                bufferInfo.offset = 0
                bufferInfo.size = sampleSize
                bufferInfo.presentationTimeUs = extractor.sampleTime
                val sampleFlags = extractor.sampleFlags
                var codecFlags = 0
                if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    codecFlags = codecFlags or android.media.MediaCodec.BUFFER_FLAG_KEY_FRAME
                }
                if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                    codecFlags = codecFlags or android.media.MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
                }
                bufferInfo.flags = codecFlags
                muxer.writeSampleData(muxTrack, buffer, bufferInfo)
                extractor.advance()
            }
            muxer.stop()
            Result.success(audioFile)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun copyVideoToGallery(sourceFile: File, displayName: String): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || !sourceFile.exists()) return null
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/HarshAI")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } catch (_: Exception) {
            null
        }
    }
}
