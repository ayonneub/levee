package com.example.levee

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.levee.ui.theme.ExtentHigh
import com.example.levee.ui.theme.ExtentLow
import com.example.levee.ui.theme.ExtentMid
import com.example.levee.ui.theme.ExtentNone
import com.example.levee.ui.theme.LeveeTeal
import com.example.levee.ui.theme.LeveeTheme
import com.example.levee.ui.theme.RiverBlue
import com.example.levee.ui.theme.RiverNavy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LeveeTheme {
                LeveeApp()
            }
        }
    }
}

private const val TAG = "LeveeApp"

@Composable
fun LeveeApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selected by remember { mutableStateOf(ModelCatalog.default) }
    var segmenter by remember { mutableStateOf<Segmenter?>(null) }
    var loadedSpec by remember { mutableStateOf<ModelSpec?>(null) }
    var isLoadingModel by remember { mutableStateOf(false) }
    var isRunning by remember { mutableStateOf(false) }
    var inputBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var result by remember { mutableStateOf<SegmentationResult?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    fun loadModel(spec: ModelSpec) {
        selected = spec
        result = null
        message = null
        isLoadingModel = true
        val old = segmenter
        segmenter = null
        loadedSpec = null
        scope.launch {
            try {
                val created = withContext(Dispatchers.IO) {
                    old?.close()
                    SegmenterFactory.create(context, spec)
                }
                // If the user picked another model meanwhile, discard this one.
                if (selected == spec) {
                    segmenter = created
                    loadedSpec = spec
                } else {
                    created.close()
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Model load failed", e)
                if (selected == spec) message = "Could not load ${spec.title}: ${e.message}"
            } finally {
                if (selected == spec) isLoadingModel = false
            }
        }
    }

    fun runDetection() {
        val s = segmenter ?: return
        val img = inputBitmap ?: return
        scope.launch {
            isRunning = true
            message = null
            try {
                result = withContext(Dispatchers.Default) { s.segment(img) }
            } catch (e: Throwable) {
                Log.e(TAG, "Detection failed", e)
                message = "Detection failed: ${e.message}"
            } finally {
                isRunning = false
            }
        }
    }

    LaunchedEffect(Unit) { loadModel(selected) }
    DisposableEffect(Unit) { onDispose { segmenter?.close() } }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val bmp = uriToBitmap(context, uri)
            if (bmp != null) {
                inputBitmap = bmp; result = null; message = null
            } else {
                message = "Could not open that image."
            }
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) {
            inputBitmap = bmp; result = null; message = null
        }
    }

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = padding.calculateBottomPadding() + 24.dp)
        ) {
            HeroHeader(loadedSpec = loadedSpec, loadingSpec = selected.takeIf { isLoadingModel })

            Column(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .offset(y = (-28).dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                SectionCard(step = "1", title = "Choose a defect model") {
                    ModelPicker(
                        models = ModelCatalog.all,
                        selected = selected,
                        enabled = !isRunning,
                        onSelect = { if (it != selected || segmenter == null) loadModel(it) }
                    )
                }

                SectionCard(step = "2", title = "Add an image") {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FilledTonalButton(
                            onClick = { cameraLauncher.launch(null) },
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(painterResource(R.drawable.ic_camera), contentDescription = null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Camera")
                        }
                        FilledTonalButton(
                            onClick = { galleryLauncher.launch("image/*") },
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(painterResource(R.drawable.ic_gallery), contentDescription = null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Gallery")
                        }
                    }
                    Spacer(Modifier.height(14.dp))

                    val r = result
                    val img = inputBitmap
                    when {
                        r != null -> {
                            CompareImage(before = r.baseBitmap, after = r.overlayBitmap)
                            Text(
                                "Drag across the image to compare original and detection",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                        img != null -> Image(
                            bitmap = img.asImageBitmap(),
                            contentDescription = "Selected image",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio((img.width.toFloat() / img.height).coerceIn(0.6f, 2f))
                                .clip(RoundedCornerShape(16.dp))
                        )
                        else -> EmptyImagePlaceholder(onClick = { galleryLauncher.launch("image/*") })
                    }
                }

                RunButton(
                    isRunning = isRunning,
                    enabled = segmenter != null && inputBitmap != null && !isRunning && !isLoadingModel,
                    hint = when {
                        isLoadingModel -> "Preparing ${selected.title}…"
                        segmenter == null -> "Select a model to load it"
                        inputBitmap == null -> "Add an image to start"
                        else -> null
                    },
                    onClick = ::runDetection
                )

                message?.let { ErrorBanner(it) }

                AnimatedVisibility(
                    visible = result != null,
                    enter = fadeIn() + slideInVertically { it / 3 }
                ) {
                    result?.let { ResultCard(it, loadedSpec) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Components
// ---------------------------------------------------------------------------------------------

@Composable
private fun HeroHeader(loadedSpec: ModelSpec?, loadingSpec: ModelSpec?) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.linearGradient(listOf(RiverNavy, RiverBlue, LeveeTeal)))
            .statusBarsPadding()
            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 52.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                "Levee Inspector",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Text(
                "On-device AI detection of levee defects",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f)
            )
            Spacer(Modifier.height(8.dp))
            Surface(shape = CircleShape, color = Color.White.copy(alpha = 0.16f)) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (loadingSpec != null) {
                        CircularProgressIndicator(Modifier.size(12.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Loading ${loadingSpec.title}…", color = Color.White, style = MaterialTheme.typography.labelMedium)
                    } else {
                        Box(
                            Modifier
                                .size(8.dp)
                                .background(if (loadedSpec != null) Color(0xFF6EF0A0) else Color(0xFFFFB4A9), CircleShape)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (loadedSpec != null) "Ready · ${loadedSpec.title}" else "No model loaded",
                            color = Color.White,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(step: String, title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 3.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(18.dp).animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(26.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(step, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Spacer(Modifier.width(10.dp))
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun ModelPicker(
    models: List<ModelSpec>,
    selected: ModelSpec,
    enabled: Boolean,
    onSelect: (ModelSpec) -> Unit
) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        models.forEach { spec ->
            val isSelected = spec == selected
            Surface(
                onClick = { onSelect(spec) },
                enabled = enabled,
                shape = RoundedCornerShape(18.dp),
                color = if (isSelected) spec.accent.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(if (isSelected) 2.dp else 1.dp,
                    if (isSelected) spec.accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                modifier = Modifier.width(148.dp)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(34.dp).background(spec.accent, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(spec.title.take(1), color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.weight(1f))
                        if (isSelected) Text("✓", color = spec.accent, fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.titleMedium)
                    }
                    Text(spec.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(spec.description, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                        minLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun EmptyImagePlaceholder(onClick: () -> Unit) {
    val outline = MaterialTheme.colorScheme.outline
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(200.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .drawBehind {
                drawRoundRect(
                    color = outline,
                    style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f))),
                    cornerRadius = CornerRadius(16.dp.toPx())
                )
            }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_gallery), null, Modifier.size(40.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text("No image yet", fontWeight = FontWeight.Medium)
            Text("Take a photo or pick one from your gallery",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Before/after view: the detection overlay is revealed up to a draggable divider. */
@Composable
private fun CompareImage(before: Bitmap, after: Bitmap) {
    var fraction by remember(after) { mutableFloatStateOf(0.5f) }
    val beforeImg = remember(before) { before.asImageBitmap() }
    val afterImg = remember(after) { after.asImageBitmap() }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(before.width.toFloat() / before.height)
            .clip(RoundedCornerShape(16.dp))
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    fraction = (change.position.x / size.width).coerceIn(0f, 1f)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { fraction = (it.x / size.width).coerceIn(0f, 1f) }
            }
    ) {
        Image(beforeImg, "Original image", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Image(
            afterImg, "Detection overlay",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    clipRect(right = size.width * fraction) { this@drawWithContent.drawContent() }
                }
        )
        Canvas(Modifier.fillMaxSize()) {
            val x = size.width * fraction
            drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 3.dp.toPx(), StrokeCap.Round)
            drawCircle(Color.White, 13.dp.toPx(), Offset(x, size.height / 2))
            drawCircle(RiverBlue, 5.dp.toPx(), Offset(x, size.height / 2))
        }
        ImageTag("Detection", Modifier.align(Alignment.TopStart))
        ImageTag("Original", Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun ImageTag(text: String, modifier: Modifier) {
    Surface(shape = CircleShape, color = Color.Black.copy(alpha = 0.55f), modifier = modifier.padding(10.dp)) {
        Text(text, color = Color.White, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

@Composable
private fun RunButton(isRunning: Boolean, enabled: Boolean, hint: String?, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = onClick,
            enabled = enabled,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().height(58.dp)
        ) {
            if (isRunning) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(12.dp))
                Text("Analyzing…", style = MaterialTheme.typography.titleMedium)
            } else {
                Text("Run detection", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            }
        }
        if (hint != null && !isRunning) {
            Text(hint, style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
private fun ErrorBanner(text: String) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text, color = MaterialTheme.colorScheme.onErrorContainer,
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(14.dp))
    }
}

private fun extentOf(coverage: Float): Pair<String, Color> = when {
    coverage < 0.5f -> "Nothing detected" to ExtentNone
    coverage < 5f -> "Localized" to ExtentLow
    coverage < 15f -> "Moderate" to ExtentMid
    else -> "Extensive" to ExtentHigh
}

@Composable
private fun ResultCard(result: SegmentationResult, spec: ModelSpec?) {
    val (label, color) = extentOf(result.coveragePercent)
    SectionCard(step = "3", title = "Result") {
        Row(verticalAlignment = Alignment.Bottom) {
            Text("%.1f%%".format(result.coveragePercent),
                style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text("of image area flagged", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 6.dp))
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { (result.coveragePercent / 100f).coerceIn(0f, 1f) },
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            strokeCap = StrokeCap.Round,
            modifier = Modifier.fillMaxWidth().height(8.dp)
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill(label, color)
            spec?.let { Pill(it.title, it.accent) }
            Pill("${result.inferenceMs} ms", MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun Pill(text: String, color: Color) {
    Surface(shape = CircleShape, color = color.copy(alpha = 0.14f)) {
        Text(text, color = color, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp))
    }
}

// ---------------------------------------------------------------------------------------------

/** Decodes an image (EXIF-rotated) and downscales it so huge photos don't cause OOM. */
private fun uriToBitmap(context: Context, uri: Uri, maxSide: Int = 1600): Bitmap? = try {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > maxSide) {
                val s = maxSide.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * s).toInt().coerceAtLeast(1),
                    (info.size.height * s).toInt().coerceAtLeast(1)
                )
            }
        }
    } else {
        @Suppress("DEPRECATION")
        val bmp = MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
        val longest = max(bmp.width, bmp.height)
        if (longest > maxSide) {
            val s = maxSide.toFloat() / longest
            Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt(), (bmp.height * s).toInt(), true)
        } else bmp
    }
} catch (e: Exception) {
    Log.e(TAG, "Failed to decode image", e)
    null
}
