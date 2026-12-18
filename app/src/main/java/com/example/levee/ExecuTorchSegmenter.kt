package com.example.levee

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import org.pytorch.executorch.EValue
import org.pytorch.executorch.Module
import org.pytorch.executorch.Tensor
import kotlin.math.exp

/**
 * ExecuTorch (.pte) backend, e.g. HAUNet3+ exported with the XNNPACK partitioner.
 *
 * Input : float32 NCHW [1, 3, inputSize, inputSize]
 * Output: [1, 1, H, W] (logits or probabilities) or [1, C, H, W] (class scores, class 0 = background)
 *
 * IMPORTANT: [norm] must match the normalisation used during training.
 * If your training used ImageNet mean/std, pass Normalization.IMAGENET (see ModelCatalog).
 */
class ExecuTorchSegmenter(
    context: Context,
    fileName: String,
    private val inputSize: Int = 320,
    private val norm: Normalization = Normalization.ZERO_ONE
) : Segmenter {

    // Module.load needs a real file path, so the asset is copied to internal storage once.
    // NOTE: Module.load() is lazy — the program and the "forward" method (incl. XNNPACK weight
    // packing, which is slow for a ~100 MB model) are only initialised on first use. We force
    // that here so it happens while the UI shows "Preparing…", and so load errors surface now
    // instead of inside "Analyzing…".
    private val module: Module = run {
        val path = AssetUtils.assetFilePath(context, fileName)
        val t0 = SystemClock.elapsedRealtime()
        val threads = bigCoreCount()
        val m = Module.load(path, Module.LOAD_MODE_MMAP, threads)
        val err = m.loadMethod("forward")
        if (err != 0) {
            val logs = runCatching { m.readLogBuffer().joinToString("\n") }.getOrDefault("")
            m.destroy()
            throw IllegalStateException(
                "ExecuTorch could not load 'forward' (error 0x${err.toString(16)}). " +
                    "Was the .pte exported with executorch 0.7.x?\n$logs"
            )
        }
        Log.d(TAG, "Loaded $fileName in ${SystemClock.elapsedRealtime() - t0}ms (threads=$threads)")
        m
    }

    override fun segment(bitmap: Bitmap): SegmentationResult {
        val input = ImageProcessing.toFloatInput(bitmap, inputSize, inputSize, channelsFirst = true, norm)
        val tensor = Tensor.fromBlob(input, longArrayOf(1, 3, inputSize.toLong(), inputSize.toLong()))

        val start = SystemClock.elapsedRealtime()
        Log.d(TAG, "forward() start")
        // If the model has several outputs (deep supervision), the first one is used.
        val outputs = module.forward(EValue.from(tensor))
        if (outputs.isEmpty()) {
            val logs = runCatching { module.readLogBuffer().joinToString("\n") }.getOrDefault("")
            throw IllegalStateException("ExecuTorch forward() returned no outputs.\n$logs")
        }
        val output = outputs[0].toTensor()
        val elapsed = SystemClock.elapsedRealtime() - start

        val shape = output.shape()
        val data = output.dataAsFloatArray
        val h = shape[shape.size - 2].toInt()
        val w = shape[shape.size - 1].toInt()
        val c = if (shape.size == 4) shape[1].toInt() else 1
        val plane = h * w

        val mask = if (c == 1) {
            ImageProcessing.toProbabilities(data.copyOf(plane))
        } else {
            // Softmax over classes; foreground probability = 1 - P(background).
            FloatArray(plane) { i ->
                var maxV = Float.NEGATIVE_INFINITY
                for (k in 0 until c) maxV = maxOf(maxV, data[k * plane + i])
                var sum = 0f
                for (k in 0 until c) sum += exp(data[k * plane + i] - maxV)
                1f - exp(data[i] - maxV) / sum
            }
        }

        Log.d(TAG, "Output shape=${shape.joinToString()} time=${elapsed}ms")
        return ImageProcessing.render(bitmap, mask, w, h, elapsed)
    }

    override fun close() = module.destroy()

    private companion object {
        const val TAG = "ExecuTorchSegmenter"

        /**
         * Number of "big" CPU cores (all cores except the slowest cluster). Using the little
         * cores too makes XNNPACK slower, because every layer waits for the slowest thread.
         * Pixel 6a: 2x X1 + 2x A76 + 4x A55 -> 4.
         */
        fun bigCoreCount(): Int {
            val total = Runtime.getRuntime().availableProcessors()
            val freqs = (0 until total).mapNotNull { cpu ->
                runCatching {
                    java.io.File("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_max_freq")
                        .readText().trim().toLong()
                }.getOrNull()
            }
            if (freqs.size != total || freqs.isEmpty()) return maxOf(1, total / 2)
            val slowest = freqs.min()
            val big = freqs.count { it > slowest }
            return if (big == 0) total else big
        }
    }
}
