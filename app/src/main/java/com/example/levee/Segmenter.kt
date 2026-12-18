package com.example.levee

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

data class SegmentationResult(
    /** Original image, resized to the same size as [overlayBitmap] (for before/after view). */
    val baseBitmap: Bitmap,
    val overlayBitmap: Bitmap,
    val coveragePercent: Float,
    val inferenceMs: Long
)

/** Common interface for every model backend (TFLite, ExecuTorch, ...). */
interface Segmenter : AutoCloseable {
    fun segment(bitmap: Bitmap): SegmentationResult
}

object SegmenterFactory {
    fun create(context: Context, spec: ModelSpec): Segmenter = when (spec.engine) {
        Engine.TFLITE -> TfliteSegmenter(context, spec.fileName)
        Engine.EXECUTORCH -> ExecuTorchSegmenter(context, spec.fileName, spec.inputSize)
    }
}

/** Per-channel normalisation: value = (pixel / 255 - mean) / std. */
data class Normalization(val mean: FloatArray, val std: FloatArray) {
    companion object {
        /** Plain 0..1 scaling (what the TFLite models use). */
        val ZERO_ONE = Normalization(floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 1f, 1f))
        val IMAGENET = Normalization(
            floatArrayOf(0.485f, 0.456f, 0.406f),
            floatArrayOf(0.229f, 0.224f, 0.225f)
        )
    }
}

object ImageProcessing {
    private const val THRESHOLD = 0.5f
    private const val MAX_DISPLAY_SIDE = 1024
    private const val OVERLAY_ALPHA = 0.55f
    private val OVERLAY_COLOR = Color.rgb(255, 59, 48)

    fun ensureArgb(bitmap: Bitmap): Bitmap =
        if (bitmap.config == Bitmap.Config.ARGB_8888) bitmap
        else bitmap.copy(Bitmap.Config.ARGB_8888, false)

    /**
     * Resizes and converts a bitmap to a float array.
     * channelsFirst = true  -> NCHW (PyTorch / ExecuTorch)
     * channelsFirst = false -> NHWC (TensorFlow Lite)
     */
    fun toFloatInput(
        bitmap: Bitmap,
        width: Int,
        height: Int,
        channelsFirst: Boolean,
        norm: Normalization
    ): FloatArray {
        val resized = Bitmap.createScaledBitmap(ensureArgb(bitmap), width, height, true)
        val pixels = IntArray(width * height)
        resized.getPixels(pixels, 0, width, 0, 0, width, height)

        val plane = width * height
        val out = FloatArray(plane * 3)
        for (i in 0 until plane) {
            val p = pixels[i]
            val r = (Color.red(p) / 255f - norm.mean[0]) / norm.std[0]
            val g = (Color.green(p) / 255f - norm.mean[1]) / norm.std[1]
            val b = (Color.blue(p) / 255f - norm.mean[2]) / norm.std[2]
            if (channelsFirst) {
                out[i] = r; out[plane + i] = g; out[2 * plane + i] = b
            } else {
                out[i * 3] = r; out[i * 3 + 1] = g; out[i * 3 + 2] = b
            }
        }
        return out
    }

    /** Applies sigmoid in place if the values look like logits (outside 0..1). */
    fun toProbabilities(values: FloatArray): FloatArray {
        val isLogits = values.any { it < 0f || it > 1f }
        if (isLogits) for (i in values.indices) values[i] = 1f / (1f + exp(-values[i]))
        return values
    }

    /**
     * Draws the mask on top of the original image (at display resolution, up to 1024 px)
     * and computes the share of positive pixels.
     */
    fun render(
        original: Bitmap,
        mask: FloatArray,
        maskWidth: Int,
        maskHeight: Int,
        inferenceMs: Long
    ): SegmentationResult {
        val src = ensureArgb(original)
        val scale = minOf(1f, MAX_DISPLAY_SIDE.toFloat() / max(src.width, src.height))
        val w = max(1, (src.width * scale).roundToInt())
        val h = max(1, (src.height * scale).roundToInt())
        val base = if (w == src.width && h == src.height) src
        else Bitmap.createScaledBitmap(src, w, h, true)

        val pixels = IntArray(w * h)
        base.getPixels(pixels, 0, w, 0, 0, w, h)

        val oR = Color.red(OVERLAY_COLOR)
        val oG = Color.green(OVERLAY_COLOR)
        val oB = Color.blue(OVERLAY_COLOR)
        for (y in 0 until h) {
            val my = (y * maskHeight / h).coerceAtMost(maskHeight - 1)
            for (x in 0 until w) {
                val mx = (x * maskWidth / w).coerceAtMost(maskWidth - 1)
                if (mask[my * maskWidth + mx] > THRESHOLD) {
                    val i = y * w + x
                    val p = pixels[i]
                    pixels[i] = Color.rgb(
                        (Color.red(p) * (1 - OVERLAY_ALPHA) + oR * OVERLAY_ALPHA).toInt(),
                        (Color.green(p) * (1 - OVERLAY_ALPHA) + oG * OVERLAY_ALPHA).toInt(),
                        (Color.blue(p) * (1 - OVERLAY_ALPHA) + oB * OVERLAY_ALPHA).toInt()
                    )
                }
            }
        }
        val overlay = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)

        val positive = mask.count { it > THRESHOLD }
        val coverage = positive * 100f / mask.size

        return SegmentationResult(base, overlay, coverage, inferenceMs)
    }
}
