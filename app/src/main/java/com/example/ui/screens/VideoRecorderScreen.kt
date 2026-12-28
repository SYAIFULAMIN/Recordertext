package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.view.Surface as DisplaySurface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.VideoProjectEntity
import com.example.data.model.VideoPart
import com.example.ui.VideoPhase
import com.example.ui.VideoRecorderState

private val PERMISSIONS = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

/** Naskah besar di atas, dekat kamera depan, supaya mata terlihat menatap penonton. */
@Composable
fun VideoRecorderScreen(
    project: VideoProjectEntity,
    state: VideoRecorderState,
    fontSizeSp: Int,
    onCameraReady: (VideoCapture<Recorder>) -> Unit,
    onClose: () -> Unit,
    onSelectPart: (Int) -> Unit,
    onStart: (rotation: Int) -> Unit,
    onTogglePause: () -> Unit,
    onFinish: () -> Unit,
    onDiscard: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val parts = remember(project.partsJson) { project.parts }
    val part = parts.getOrNull(state.partIndex) ?: return
    val isReady = state.phase == VideoPhase.READY
    var isGranted by remember {
        mutableStateOf(PERMISSIONS.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED })
    }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        isGranted = it.values.all { granted -> granted }
    }
    var playing by remember { mutableStateOf<VideoPart?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) { if (!isGranted) askPermission.launch(PERMISSIONS) }
    // Kamera mati saat aplikasi ditinggalkan, jadi hitung mundurnya ikut dibatalkan
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (state.phase == VideoPhase.COUNTDOWN) onDiscard() }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val header = @Composable {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose, enabled = state.phase != VideoPhase.SAVING) {
                Icon(Icons.Rounded.Close, contentDescription = if (isReady) "Tutup kamera" else "Batalkan rekaman")
            }
            Column {
                Text(
                    text = "Bagian ${state.partIndex + 1} dari ${parts.size}",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = statusText(state, part),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        LinearProgressIndicator(
            progress = { (state.elapsedMs.toFloat() / part.targetMs).coerceIn(0f, 1f) },
            color = MaterialTheme.colorScheme.secondary,
            modifier = Modifier.fillMaxWidth()
        )
    }
    val message = cameraError ?: state.error
    val controls = @Composable {
        when {
            !isGranted -> {
                Text(
                    "Izinkan kamera dan mikrofon untuk merekam. Bila tidak muncul, buka izin aplikasi di pengaturan HP.",
                    color = MaterialTheme.colorScheme.onBackground
                )
                PrimaryButton("Izinkan") { askPermission.launch(PERMISSIONS) }
            }
            isReady -> {
                if (message != null) Text(message, color = MaterialTheme.colorScheme.error)
                if (part.clipPath != null) SecondaryButton("Putar") { playing = part }
                PrimaryButton(if (part.clipPath != null) "Rekam ulang" else "Rekam") {
                    if (cameraError == null) onStart(view.display?.rotation ?: DisplaySurface.ROTATION_0)
                }
            }
            state.phase == VideoPhase.COUNTDOWN -> SecondaryButton("Batal", onDiscard)
            state.phase == VideoPhase.SAVING -> Unit
            else -> {
                SecondaryButton("Ulangi", onDiscard)
                SecondaryButton(if (state.phase == VideoPhase.PAUSED) "Lanjut" else "Jeda", onTogglePause)
                PrimaryButton("Selesai", onFinish)
            }
        }
    }
    val camera = @Composable { modifier: Modifier ->
        if (isGranted) CameraPreview(project.isLandscape, modifier, onCameraReady) { cameraError = it }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        if (LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    header()
                    Teleprompter(part, state, fontSizeSp, Modifier.weight(1f))
                    PartStrip(parts, state, onSelectPart)
                }
                Column(
                    modifier = Modifier.width(220.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    camera(Modifier.fillMaxWidth())
                    controls()
                }
            }
        } else {
            var isLarge by remember { mutableStateOf(false) }
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                header()
                Teleprompter(part, state, fontSizeSp, Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Bottom) {
                    camera(
                        Modifier
                            .animateContentSize()
                            .width(if (isLarge) 190.dp else 116.dp)
                            .clickable(onClickLabel = if (isLarge) "Kecilkan kamera" else "Besarkan kamera") { isLarge = !isLarge }
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) { controls() }
                }
                PartStrip(parts, state, onSelectPart)
            }
        }
    }
    playing?.let { ClipPlayer(listOf(it), project.isLandscape) { playing = null } }
}

private fun statusText(state: VideoRecorderState, part: VideoPart): String {
    val left = (part.targetMs - state.elapsedMs + 999) / 1000
    return when (state.phase) {
        VideoPhase.READY -> if (part.clipPath != null) "Sudah direkam" else "Target ${part.targetMs / 1000} detik"
        VideoPhase.COUNTDOWN -> if (state.countdown > 0) "Mulai dalam ${state.countdown}" else "Menyiapkan kamera, tunggu…"
        VideoPhase.RECORDING -> if (left > 0) "Merekam, sisa $left detik" else "Merekam, berhenti setelah Anda diam"
        VideoPhase.PAUSED -> "Dijeda, sisa ${left.coerceAtLeast(0)} detik"
        VideoPhase.SAVING -> "Menyimpan…"
    }
}

@Composable
private fun Teleprompter(part: VideoPart, state: VideoRecorderState, fontSizeSp: Int, modifier: Modifier) {
    val scroll = rememberScrollState()
    var layout by remember(part.text) { mutableStateOf<TextLayoutResult?>(null) }
    val words = remember(part.text) { Regex("\\S+").findAll(part.text).toList() }
    val isRunning = state.phase == VideoPhase.RECORDING || state.phase == VideoPhase.PAUSED
    val word = (state.elapsedMs * words.size / part.targetMs).toInt().coerceIn(0, words.lastIndex)
    val from = if (isRunning) words[word].range.first else 0
    val until = if (isRunning) words[(word + 2).coerceAtMost(words.lastIndex)].range.last + 1 else 0

    val line = layout?.getLineForOffset(from) ?: 0
    LaunchedEffect(line, part.text) {
        // Baris yang dibaca dijaga di baris kedua dari atas
        scroll.animateScrollTo(layout?.getLineTop((line - 1).coerceAtLeast(0))?.toInt() ?: 0)
    }
    val passed = SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val current = SpanStyle(color = MaterialTheme.colorScheme.secondary)
    Text(
        text = buildAnnotatedString {
            withStyle(passed) { append(part.text.substring(0, from)) }
            withStyle(current) { append(part.text.substring(from, until)) }
            append(part.text.substring(until))
        },
        fontSize = (fontSizeSp * 1.25f).sp,
        lineHeight = (fontSizeSp * 1.75f).sp,
        color = MaterialTheme.colorScheme.onBackground,
        onTextLayout = { layout = it },
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp).verticalScroll(scroll)
    )
}

@Composable
private fun PartStrip(parts: List<VideoPart>, state: VideoRecorderState, onSelect: (Int) -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        parts.forEachIndexed { index, part ->
            val isSelected = index == state.partIndex
            val isRecorded = part.clipPath != null
            Surface(
                selected = isSelected,
                onClick = { onSelect(index) },
                enabled = state.phase == VideoPhase.READY,
                shape = MaterialTheme.shapes.small,
                color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                contentColor = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.widthIn(min = 72.dp).heightIn(min = 48.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text("Bagian ${index + 1}", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = if (isRecorded) "Terekam" else "${part.targetMs / 1000} detik",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun CameraPreview(
    isLandscape: Boolean,
    modifier: Modifier,
    onReady: (VideoCapture<Recorder>) -> Unit,
    onError: (String?) -> Unit
) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val orientation = LocalConfiguration.current.orientation
    val previewView = remember {
        PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    // Diikat ulang setelah layar berputar, supaya arah gambarnya benar
    LaunchedEffect(owner, orientation) {
        try {
            val provider = ProcessCameraProvider.awaitInstance(context)
            val selector = listOf(CameraSelector.DEFAULT_FRONT_CAMERA, CameraSelector.DEFAULT_BACK_CAMERA).first(provider::hasCamera)
            val ratio = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY).build()
            val preview = Preview.Builder().setResolutionSelector(ratio).build()
            preview.surfaceProvider = previewView.surfaceProvider
            // Perekam selalu baru: yang lama bisa macet bila dipakai lagi setelah layar berputar
            val quality = QualitySelector.from(Quality.FHD, FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD))
            val videoCapture = VideoCapture.withOutput(Recorder.Builder().setQualitySelector(quality).build())
            provider.unbindAll()
            provider.bindToLifecycle(owner, selector, preview, videoCapture)
            onReady(videoCapture)
            onError(null)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            onError("Kamera tidak bisa dibuka. Tutup aplikasi lain yang memakai kamera, lalu coba lagi.")
        }
    }
    DisposableEffect(owner) {
        onDispose {
            val future = ProcessCameraProvider.getInstance(context)
            if (future.isDone) future.get().unbindAll()
        }
    }
    AndroidView(
        factory = { previewView },
        modifier = modifier
            .aspectRatio(if (isLandscape) 16f / 9 else 9f / 16)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics { contentDescription = "Tampilan kamera" }
    )
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit) {
    Button(onClick = onClick, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SecondaryButton(text: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(text, color = MaterialTheme.colorScheme.onBackground)
    }
}
