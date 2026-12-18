package com.example.levee

import androidx.compose.ui.graphics.Color

enum class Engine(val label: String) {
    TFLITE("TFLite"),
    EXECUTORCH("ExecuTorch · XNNPACK")
}

data class ModelSpec(
    val fileName: String,
    val title: String,
    val description: String,
    val engine: Engine,
    val accent: Color,
    val inputSize: Int = 320
)

object ModelCatalog {
    val all = listOf(
        ModelSpec(
            fileName = "haunet3plus_320_fp32_xnnpack.pte",
            title = "Sinkhole",
            description = "Ground collapse and depressions",
            engine = Engine.EXECUTORCH,
            accent = Color(0xFF7C4DFF),
            inputSize = 320
        ),
        ModelSpec("sandboil_best_model.tflite", "Sand Boil", "Seepage boils near the toe", Engine.TFLITE, Color(0xFFE0A030)),
        ModelSpec("crack_best_model_select_tf_ops.tflite", "Crack", "Surface cracking", Engine.TFLITE, Color(0xFFE5533D)),
        ModelSpec("burrow_best_model_select_tf_ops.tflite", "Burrow", "Animal burrow holes", Engine.TFLITE, Color(0xFF8D6E63)),
        ModelSpec("rutting_best_model_select_tf_ops.tflite", "Rutting", "Vehicle ruts on crown/slope", Engine.TFLITE, Color(0xFF26A69A)),
        ModelSpec("encroachment_best_model_select_tf_ops.tflite", "Encroachment", "Vegetation / structures", Engine.TFLITE, Color(0xFF43A047))
    )

    val default = all[1]
}
