package com.example.levee

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** TensorFlow Lite backend. Expects NHWC float input [1,H,W,3] and output [1,H,W,C]. */
class TfliteSegmenter(
    context: Context,
    private val modelName: String,
    private val norm: Normalization = Normalization.ZERO_ONE
) : Segmenter {

    private val interpreter = Interpreter(
        loadModelFile(context),
        Interpreter.Options().setNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
    )

    private val inputHeight: Int
    private val inputWidth: Int
    private val outputHeight: Int
    private val outputWidth: Int
    private val outputChannels: Int

    init {
        interpreter.allocateTensors()
        val inShape = interpreter.getInputTensor(0).shape()
        inputHeight = inShape[1]
        inputWidth = inShape[2]

        var outShape = interpreter.getOutputTensor(0).shape()
        // Some select-TF-ops models (burrow, rutting) report a placeholder output shape [1,1,1,1]
        // and the Java API never refreshes it. Their real output is a full-resolution mask
        // ([1,H,W,1], same H/W as the input), so fall back to that.
        if (outShape.size < 3 || outShape[1] <= 1 || outShape[2] <= 1) {
            Log.w(TAG, "$modelName reports placeholder output ${outShape.joinToString()}; assuming [1,$inputHeight,$inputWidth,1]")
            outShape = intArrayOf(1, inputHeight, inputWidth, 1)
        }
        outputHeight = outShape[1]
        outputWidth = outShape[2]
        outputChannels = if (outShape.size >= 4) outShape[3] else 1

        Log.d(TAG, "Loaded $modelName in=${inShape.joinToString()} out=${outShape.joinToString()}")
    }

    private fun loadModelFile(context: Context): ByteBuffer {
        val fd = context.assets.openFd(modelName)
        FileInputStream(fd.fileDescriptor).use { stream ->
            return stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
        }
    }

    override fun segment(bitmap: Bitmap): SegmentationResult {
        val input = ImageProcessing.toFloatInput(bitmap, inputWidth, inputHeight, channelsFirst = false, norm)
        val inputBuffer = ByteBuffer.allocateDirect(input.size * 4).order(ByteOrder.nativeOrder())
        inputBuffer.asFloatBuffer().put(input)

        val outSize = outputHeight * outputWidth * outputChannels
        val outputBuffer = ByteBuffer.allocateDirect(outSize * 4).order(ByteOrder.nativeOrder())

        val start = SystemClock.elapsedRealtime()
        interpreter.run(inputBuffer, outputBuffer)
        val elapsed = SystemClock.elapsedRealtime() - start

        outputBuffer.rewind()
        val raw = FloatArray(outSize)
        outputBuffer.asFloatBuffer().get(raw)

        // Single-channel -> foreground probability; multi-channel -> last channel.
        val plane = outputHeight * outputWidth
        val mask = if (outputChannels == 1) raw
        else FloatArray(plane) { raw[it * outputChannels + outputChannels - 1] }

        return ImageProcessing.render(bitmap, ImageProcessing.toProbabilities(mask), outputWidth, outputHeight, elapsed)
    }

    override fun close() = interpreter.close()

    private companion object {
        const val TAG = "TfliteSegmenter"
    }
}
