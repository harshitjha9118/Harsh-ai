package com.example.studio

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

enum class PhotoFilterPreset(val label: String) {
    ORIGINAL("Original"),
    CINEMATIC("Cinematic"),
    VIVID("Vivid HDR"),
    WARM_GOLD("Warm Gold"),
    NOIR("B&W Noir"),
    COOL_CYBER("Cyber Cyan"),
    PORTRAIT_GLOW("Portrait Soft")
}

enum class CropAspectPreset(val label: String, val ratioW: Float, val ratioH: Float) {
    FREE("Original", 0f, 0f),
    SQUARE_1_1("1:1 Square", 1f, 1f),
    PORTRAIT_4_5("4:5 Insta", 4f, 5f),
    STORY_9_16("9:16 Story", 9f, 16f),
    WIDE_16_9("16:9 Wide", 16f, 9f),
    PASSPORT_35_45("Passport 35×45", 35f, 45f)
}

data class PhotoExportResult(
    val file: File,
    val galleryUri: Uri?,
    val summary: String
)

class PhotoStudioEngine(private val context: Context) {

    suspend fun loadBitmapFromUri(uri: Uri, maxDimension: Int = 2048): Bitmap? =
        withContext(Dispatchers.IO) {
            try {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, boundsOpts)
                }
                val longest = maxOf(boundsOpts.outWidth, boundsOpts.outHeight).coerceAtLeast(1)
                var sample = 1
                while (longest / sample > maxDimension) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                }
            } catch (_: Exception) {
                null
            }
        }

    suspend fun applyLocalAdjustments(
        source: Bitmap,
        filter: PhotoFilterPreset,
        brightness: Float = 0f,    // -100..100
        contrast: Float = 1f,      // 0.5..1.8
        saturation: Float = 1f     // 0..2
    ): Bitmap = withContext(Dispatchers.Default) {
        val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val matrix = ColorMatrix()

        // 1. Preset matrix
        when (filter) {
            PhotoFilterPreset.ORIGINAL -> Unit
            PhotoFilterPreset.CINEMATIC -> {
                matrix.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.12f, 0f, 0f, 0f, -8f,
                            0f, 1.04f, 0f, 0f, -4f,
                            0f, 0f, 1.18f, 0f, 6f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            PhotoFilterPreset.VIVID -> {
                val sat = ColorMatrix().apply { setSaturation(1.42f) }
                matrix.postConcat(sat)
                matrix.postConcat(contrastMatrix(1.12f, 4f))
            }
            PhotoFilterPreset.WARM_GOLD -> {
                matrix.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.18f, 0.04f, 0f, 0f, 10f,
                            0f, 1.06f, 0f, 0f, 4f,
                            0f, 0f, 0.86f, 0f, -8f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            PhotoFilterPreset.NOIR -> {
                val bw = ColorMatrix().apply { setSaturation(0f) }
                matrix.postConcat(bw)
                matrix.postConcat(contrastMatrix(1.28f, -6f))
            }
            PhotoFilterPreset.COOL_CYBER -> {
                matrix.postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            0.92f, 0f, 0f, 0f, -6f,
                            0f, 1.08f, 0.06f, 0f, 4f,
                            0f, 0.06f, 1.24f, 0f, 14f,
                            0f, 0f, 0f, 1f, 0f
                        )
                    )
                )
            }
            PhotoFilterPreset.PORTRAIT_GLOW -> {
                matrix.postConcat(contrastMatrix(1.06f, 10f))
                val warm = ColorMatrix(
                    floatArrayOf(
                        1.05f, 0f, 0f, 0f, 4f,
                        0f, 1.02f, 0f, 0f, 2f,
                        0f, 0f, 0.98f, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
                matrix.postConcat(warm)
            }
        }

        // 2. User saturation
        if (saturation != 1f) {
            val satM = ColorMatrix().apply { setSaturation(saturation.coerceIn(0f, 2.2f)) }
            matrix.postConcat(satM)
        }

        // 3. User contrast & brightness
        if (contrast != 1f || brightness != 0f) {
            matrix.postConcat(contrastMatrix(contrast.coerceIn(0.4f, 2.0f), brightness.coerceIn(-120f, 120f)))
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(matrix)
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        out
    }

    private fun contrastMatrix(contrast: Float, brightness: Float): ColorMatrix {
        val translate = (-0.5f * contrast + 0.5f) * 255f + brightness
        return ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
    }

    suspend fun cropToAspect(source: Bitmap, preset: CropAspectPreset): Bitmap =
        withContext(Dispatchers.Default) {
            if (preset == CropAspectPreset.FREE || preset.ratioW <= 0f || preset.ratioH <= 0f) {
                return@withContext source
            }
            val targetRatio = preset.ratioW / preset.ratioH
            val srcW = source.width
            val srcH = source.height
            val srcRatio = srcW.toFloat() / srcH.toFloat()

            val cropW: Int
            val cropH: Int
            if (srcRatio > targetRatio) {
                cropH = srcH
                cropW = (srcH * targetRatio).roundToInt().coerceIn(1, srcW)
            } else {
                cropW = srcW
                cropH = (srcW / targetRatio).roundToInt().coerceIn(1, srcH)
            }
            val left = ((srcW - cropW) / 2).coerceAtLeast(0)
            val top = ((srcH - cropH) / 2).coerceAtLeast(0)
            Bitmap.createBitmap(source, left, top, cropW, cropH)
        }

    /**
     * Local HD / 4K upscaling using filtered bicubic scaling + contrast clarity boost.
     */
    suspend fun upscaleBitmap(source: Bitmap, targetLongestEdge: Int = 2160): Bitmap =
        withContext(Dispatchers.Default) {
            val safeCap = targetLongestEdge.coerceIn(1080, 3840)
            val currentLongest = maxOf(source.width, source.height).coerceAtLeast(1)
            val scale = (safeCap.toFloat() / currentLongest.toFloat()).coerceIn(1f, 2.5f)
            val newW = (source.width * scale).roundToInt().coerceAtMost(3840)
            val newH = (source.height * scale).roundToInt().coerceAtMost(3840)
            val scaled = Bitmap.createScaledBitmap(source, newW, newH, true)
            applyLocalAdjustments(
                source = scaled,
                filter = PhotoFilterPreset.ORIGINAL,
                brightness = 2f,
                contrast = 1.07f,
                saturation = 1.05f
            )
        }

    /**
     * Generates a standard printable 4×6 inch (1200×1800 px @ 300 DPI) 8-copy Indian/International
     * Passport Photo Sheet with crisp studio borders from the owner's photo.
     */
    suspend fun createPassportSheet(source: Bitmap, singleCopyOnly: Boolean = false): Bitmap =
        withContext(Dispatchers.Default) {
            val cropped = cropToAspect(source, CropAspectPreset.PASSPORT_35_45)
            // Standard 35x45mm @ 300 DPI -> 413 x 531 px
            val passW = 413
            val passH = 531
            val passportPhoto = Bitmap.createScaledBitmap(cropped, passW, passH, true)
            if (singleCopyOnly) return@withContext passportPhoto

            val sheetW = 1800
            val sheetH = 1200
            val sheet = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(sheet)
            canvas.drawColor(Color.WHITE)

            val cols = 4
            val rows = 2
            val marginX = (sheetW - cols * passW) / (cols + 1)
            val marginY = (sheetH - rows * passH) / (rows + 1)
            val borderPaint = Paint().apply {
                color = Color.LTGRAY
                style = Paint.Style.STROKE
                strokeWidth = 2f
            }

            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val x = marginX + c * (passW + marginX)
                    val y = marginY + r * (passH + marginY)
                    canvas.drawBitmap(passportPhoto, x.toFloat(), y.toFloat(), null)
                    canvas.drawRect(
                        Rect(x, y, x + passW, y + passH),
                        borderPaint
                    )
                }
            }
            sheet
        }

    suspend fun exportToGalleryAndFile(
        bitmap: Bitmap,
        prefix: String = "HarshAI_Photo"
    ): Result<PhotoExportResult> = withContext(Dispatchers.IO) {
        try {
            val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
            val filename = "${prefix}_${System.currentTimeMillis()}.jpg"
            val localFile = File(exportsDir, filename)
            FileOutputStream(localFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, fos)
            }

            var galleryUri: Uri? = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/HarshAI")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { os ->
                        bitmap.compress(Bitmap.CompressFormat.JPEG, 95, os)
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    galleryUri = uri
                }
            }

            Result.success(
                PhotoExportResult(
                    file = localFile,
                    galleryUri = galleryUri,
                    summary = "Exported ${bitmap.width}×${bitmap.height} photo to Gallery (Pictures/HarshAI/$filename)"
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun batchProcessPhotos(
        uris: List<Uri>,
        filter: PhotoFilterPreset,
        cropPreset: CropAspectPreset,
        brightness: Float,
        contrast: Float,
        saturation: Float
    ): Result<List<PhotoExportResult>> = withContext(Dispatchers.IO) {
        try {
            val exported = mutableListOf<PhotoExportResult>()
            uris.take(10).forEachIndexed { index, uri ->
                val bmp = loadBitmapFromUri(uri, maxDimension = 1920) ?: return@forEachIndexed
                val cropped = cropToAspect(bmp, cropPreset)
                val graded = applyLocalAdjustments(cropped, filter, brightness, contrast, saturation)
                val res = exportToGalleryAndFile(graded, prefix = "HarshAI_Batch_${index + 1}").getOrNull()
                if (res != null) exported.add(res)
            }
            if (exported.isEmpty()) {
                Result.failure(IllegalStateException("Could not decode any of the selected photos."))
            } else {
                Result.success(exported)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun downscaleForAiPayload(bitmap: Bitmap, maxDim: Int = 1024): Bitmap {
        val longest = maxOf(bitmap.width, bitmap.height)
        if (longest <= maxDim) return bitmap
        val ratio = min(maxDim.toFloat() / bitmap.width, maxDim.toFloat() / bitmap.height)
        val w = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, w, h, true)
    }
}
