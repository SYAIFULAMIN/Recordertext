package com.example.ui.screens

import androidx.compose.ui.graphics.Shadow
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import com.example.ui.components.toneStyles
import com.example.ui.components.addTones
import com.example.data.model.TonedText
import com.example.data.model.Tone
import android.Manifest
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.view.KeyEvent
import android.view.Surface as DisplaySurface
import android.view.View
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.local.VideoProjectEntity
import com.example.data.model.PhrasePacer
import com.example.data.model.VideoPart
import com.example.ui.VideoPhase
import com.example.ui.VideoRecorderState
import com.example.ui.components.visibleSwitchColors

private val PERMISSIONS = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)

/** Naskah besar di atas, dekat kamera depan, supaya mata terlihat menatap penonton. */
@Composable
fun VideoRecorderScreen(
    project: VideoProjectEntity,
    state: VideoRecorderState,
    fontSizeSp: Int,
    isEyeFocus: Boolean,
    onEyeFocusChange: (Boolean) -> Unit,
    showTones: Boolean,
    isBackCamera: Boolean,
    onBackCameraChange: (Boolean) -> Unit,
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
    var isPlaying by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    val hasBothCameras = remember {
        listOf(PackageManager.FEATURE_CAMERA, PackageManager.FEATURE_CAMERA_FRONT).all(context.packageManager::hasSystemFeature)
    }

    BackHandler(onBack = onClose)
    LaunchedEffect(Unit) { if (!isGranted) askPermission.launch(PERMISSIONS) }
    // Kamera mati saat aplikasi ditinggalkan, jadi hitung mundurnya ikut dibatalkan
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (state.phase == VideoPhase.COUNTDOWN) onDiscard() }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val start = { onStart(view.display?.rotation ?: DisplaySurface.ROTATION_0) }
    // Bagian yang sudah direkam hanya bisa direkam ulang lewat layar, supaya klip bagus tidak tertimpa tanpa sengaja
    VolumeKeys(isEnabled = isGranted && cameraError == null && !(isReady && part.clipPath != null)) { isUp ->
        when (state.phase) {
            VideoPhase.READY -> start()
            VideoPhase.RECORDING, VideoPhase.PAUSED -> if (isUp) onFinish() else onTogglePause()
            else -> Unit
        }
    }

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val lens = lensPosition(view, isLandscape)
    // Saat memilih bagian, naskah tampil utuh supaya bisa dibaca dulu. Kamera belakang tidak merekam mata pembaca
    val isFocusing = isEyeFocus && !isBackCamera && state.phase in setOf(VideoPhase.COUNTDOWN, VideoPhase.RECORDING, VideoPhase.PAUSED)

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
                if (!isBackCamera) Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(value = isEyeFocus, role = Role.Switch, onValueChange = onEyeFocusChange)
                        .heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Titik fokus mata", color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
                    Switch(checked = isEyeFocus, onCheckedChange = null, colors = visibleSwitchColors())
                }
                if (part.clipPath != null) SecondaryButton("Putar") { isPlaying = true }
                PrimaryButton(if (part.clipPath != null) "Rekam ulang" else "Rekam") {
                    if (cameraError == null) start()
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
        if (isGranted) Box(modifier, contentAlignment = Alignment.BottomEnd) {
            CameraPreview(project.isLandscape, isBackCamera, Modifier.fillMaxWidth(), onCameraReady) { cameraError = it }
            if (state.phase == VideoPhase.COUNTDOWN) AnimatedContent(
                targetState = state.countdown,
                transitionSpec = { scaleIn(initialScale = 1.6f) + fadeIn() togetherWith fadeOut() },
                contentAlignment = Alignment.Center,
                label = "hitung mundur",
                modifier = Modifier.align(Alignment.Center)
            ) { second ->
                if (second > 0) Text("$second", color = Color.White, style = MaterialTheme.typography.displayLarge.copy(shadow = Shadow(blurRadius = 24f)))
            }
            if (isReady && hasBothCameras) IconButton(
                onClick = { onBackCameraChange(!isBackCamera) },
                colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.6f), contentColor = Color.White),
                modifier = Modifier.padding(4.dp)
            ) {
                Icon(Icons.Rounded.Cameraswitch, contentDescription = if (isBackCamera) "Pakai kamera depan" else "Pakai kamera belakang")
            }
        }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        if (isLandscape) {
            val script = @Composable { modifier: Modifier ->
                Column(modifier = modifier) {
                    if (!isFocusing) header()
                    if (isFocusing) FocusPrompt(part, state.phrase, fontSizeSp, showTones, lens, isLandscape = true, Modifier.weight(1f))
                    else Teleprompter(part, state, fontSizeSp, showTones, Modifier.weight(1f))
                    if (isFocusing) header()
                    PartStrip(parts, state, onSelectPart)
                }
            }
            Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                // Naskah selalu di sisi yang ada kameranya
                if (lens <= 0.5f) script(Modifier.weight(1f))
                Column(
                    modifier = Modifier.width(220.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    camera(Modifier.fillMaxWidth())
                    controls()
                }
                if (lens > 0.5f) script(Modifier.weight(1f))
            }
        } else {
            // Kamera belakang dipakai membidik, jadi gambarnya langsung besar
            var isLarge by remember(isBackCamera) { mutableStateOf(isBackCamera) }
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isFocusing) header()
                if (isFocusing) FocusPrompt(part, state.phrase, fontSizeSp, showTones, lens, isLandscape = false, Modifier.weight(1f))
                else Teleprompter(part, state, fontSizeSp, showTones, Modifier.weight(1f))
                if (isFocusing) header()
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
    if (isPlaying) ClipPlayer(parts, state.partIndex, project.isLandscape) { isPlaying = false }
}

private fun statusText(state: VideoRecorderState, part: VideoPart): String {
    val left = (part.targetMs - state.elapsedMs + 999) / 1000
    return when (state.phase) {
        VideoPhase.READY ->
            if (part.clipPath != null) "Sudah direkam" else "Target ${part.targetMs / 1000} detik, bisa pakai tombol volume"
        VideoPhase.COUNTDOWN -> if (state.countdown > 0) "Mulai dalam ${state.countdown}" else "Menyiapkan kamera, tunggu…"
        VideoPhase.RECORDING -> if (left > 0) "Merekam, sisa $left detik" else "Merekam, berhenti setelah Anda diam"
        VideoPhase.PAUSED -> "Dijeda, sisa ${left.coerceAtLeast(0)} detik"
        VideoPhase.SAVING -> "Menyimpan…"
    }
}

/** Letak lensa depan dari kiri layar, 0 sampai 1. Tanpa data lubang kamera, dianggap di tengah atas. */
private fun lensPosition(view: View, isLandscape: Boolean): Float {
    val hole = if (Build.VERSION.SDK_INT >= 28) view.rootWindowInsets?.displayCutout?.boundingRects?.firstOrNull() else null
    if (hole == null || view.rootView.width == 0) return if (isLandscape) 0f else 0.5f
    return (hole.exactCenterX() / view.rootView.width).coerceIn(0f, 1f)
}

/** Juga dipakai tongsis dan remote Bluetooth, karena biasanya mengirim tombol volume. */
@Composable
private fun VolumeKeys(isEnabled: Boolean, onPress: (isUp: Boolean) -> Unit) {
    val view = LocalView.current
    val enabled by rememberUpdatedState(isEnabled)
    val press by rememberUpdatedState(onPress)
    DisposableEffect(view) {
        val listener = ViewCompat.OnUnhandledKeyEventListenerCompat { _, event ->
            val isVolume = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
            if (isVolume && enabled && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                press(event.keyCode == KeyEvent.KEYCODE_VOLUME_UP)
            }
            isVolume && enabled
        }
        ViewCompat.addOnUnhandledKeyEventListener(view, listener)
        onDispose { ViewCompat.removeOnUnhandledKeyEventListener(view, listener) }
    }
}

/** Beberapa kata saja di satu tempat tetap dekat lensa, supaya mata tidak terlihat mengikuti baris. */
@Composable
private fun FocusPrompt(
    part: VideoPart, index: Int, fontSizeSp: Int, showTones: Boolean, lens: Float, isLandscape: Boolean, modifier: Modifier
) {
    // Ditandai sebelum dipecah, karena naik atau turunnya bergantung pada awal kalimat
    val phrases = remember(part.text, showTones) {
        PhrasePacer.split(if (showTones) Tone.mark(part.text) else Tone.strip(part.text)).map(::TonedText)
    }
    val toneStyles = toneStyles()
    val phrase = { i: Int ->
        buildAnnotatedString {
            phrases.getOrNull(i)?.let {
                append(it.text)
                addTones(it, toneStyles, alpha = if (i == index) 1f else 0.7f)
            }
        }
    }
    val bias = lens * 2 - 1
    val align = if (bias < -0.4f) TextAlign.Start else if (bias > 0.4f) TextAlign.End else TextAlign.Center
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = BiasAlignment(bias, if (isLandscape) 0f else -1f)) {
        Column(horizontalAlignment = BiasAlignment.Horizontal(bias), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.secondary, CircleShape))
            Text(
                text = phrase(index),
                fontSize = (fontSizeSp * 1.25f).sp,
                lineHeight = (fontSizeSp * 1.5f).sp,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = align
            )
            Text(
                text = phrase(index + 1),
                fontSize = fontSizeSp.sp,
                lineHeight = (fontSizeSp * 1.25f).sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = align
            )
        }
    }
}

@Composable
private fun Teleprompter(part: VideoPart, state: VideoRecorderState, fontSizeSp: Int, showTones: Boolean, modifier: Modifier) {
    val scroll = rememberScrollState()
    var layout by remember(part.text) { mutableStateOf<TextLayoutResult?>(null) }
    val toned = remember(part.text, showTones) { TonedText.of(part.text, showTones) }
    val toneStyles = toneStyles()
    val words = remember(toned) { Regex("\\S+").findAll(toned.text).toList() }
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
            append(toned.text)
            addStyle(passed, 0, from)
            addStyle(current, from, until)
            addTones(toned, toneStyles, from)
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
    isBack: Boolean,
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
    LaunchedEffect(owner, orientation, isBack) {
        try {
            val provider = ProcessCameraProvider.awaitInstance(context)
            val selector = listOf(CameraSelector.DEFAULT_FRONT_CAMERA, CameraSelector.DEFAULT_BACK_CAMERA)
                .sortedByDescending { (it == CameraSelector.DEFAULT_BACK_CAMERA) == isBack }.first(provider::hasCamera)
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
