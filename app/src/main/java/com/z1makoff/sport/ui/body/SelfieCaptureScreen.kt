package com.z1makoff.sport.ui.body

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.z1makoff.sport.body.BodyDao
import com.z1makoff.sport.body.SelfieEntity
import com.z1makoff.sport.body.SelfieStore
import com.z1makoff.sport.core.SELFIE_RECORD_MS
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

private enum class Phase { Ready, Countdown, Recording, Review }

/**
 * Today's 1-second selfie: front camera, a faint ghost of the last selfie to line your face up
 * the same way every day, 3-2-1 countdown, then a short clip you can keep or retake.
 * The clip stays inside the app (not in the gallery).
 */
@Composable
fun SelfieCaptureScreen(body: BodyDao, onDone: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val today = remember { LocalDate.now() }

    var hasPermission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        hasPermission = it
        asked = true
    }
    LaunchedEffect(Unit) { if (!hasPermission) permission.launch(Manifest.permission.CAMERA) }

    var phase by remember { mutableStateOf(Phase.Ready) }
    var count by remember { mutableIntStateOf(3) }
    var error by remember { mutableStateOf<String?>(null) }
    var showGhost by remember { mutableStateOf(true) }
    var recording by remember { mutableStateOf<Recording?>(null) }

    // The most recent earlier selfie, drawn faintly over the camera so the framing matches.
    val ghost = remember {
        (1L..60L).asSequence()
            .map { SelfieStore.thumb(context, today.minusDays(it)) }
            .firstOrNull { it.exists() }
            ?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }
    }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val videoCapture = remember {
        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
            .build()
        VideoCapture.Builder(recorder).setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY).build()
    }

    DisposableEffect(hasPermission, lifecycleOwner) {
        var provider: ProcessCameraProvider? = null
        if (hasPermission) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    val p = future.get()
                    provider = p
                    val preview = Preview.Builder().build()
                    preview.setSurfaceProvider(previewView.surfaceProvider)
                    val selector = if (p.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) CameraSelector.DEFAULT_FRONT_CAMERA
                    else CameraSelector.DEFAULT_BACK_CAMERA
                    p.unbindAll()
                    p.bindToLifecycle(lifecycleOwner, selector, preview, videoCapture)
                } catch (e: Exception) {
                    error = "Камера недоступна: ${e.message}"
                }
            }, ContextCompat.getMainExecutor(context))
        }
        onDispose {
            recording?.stop()
            provider?.unbindAll()
        }
    }

    fun record() {
        val draft = SelfieStore.draft(context)
        draft.delete()
        phase = Phase.Recording
        try {
            recording = videoCapture.output
                .prepareRecording(context, FileOutputOptions.Builder(draft).build())
                .start(ContextCompat.getMainExecutor(context)) { ev ->
                    if (ev is VideoRecordEvent.Finalize) {
                        recording = null
                        val ok = (!ev.hasError() || ev.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED) &&
                            draft.exists() && draft.length() > 0
                        if (ok) {
                            phase = Phase.Review
                        } else {
                            error = "Не получилось записать, попробуй ещё раз"
                            phase = Phase.Ready
                        }
                    }
                }
            scope.launch {
                delay(SELFIE_RECORD_MS)
                recording?.stop()
            }
        } catch (e: Exception) {
            error = "Не получилось записать: ${e.message}"
            phase = Phase.Ready
        }
    }

    LaunchedEffect(phase) {
        if (phase == Phase.Countdown) {
            for (n in 3 downTo 1) { count = n; delay(800) }
            record()
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (!hasPermission) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Нужен доступ к камере", color = Color.White, style = MaterialTheme.typography.titleLarge)
                Text(
                    "Видео хранятся только внутри приложения и не попадают в галерею.",
                    color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center,
                )
                Button(onClick = { permission.launch(Manifest.permission.CAMERA) }) { Text(if (asked) "Разрешить ещё раз" else "Разрешить") }
                OutlinedButton(onClick = onDone) { Text("Назад") }
            }
            return@Box
        }

        if (phase == Phase.Review) {
            ReviewPlayer(SelfieStore.draft(context).absolutePath, Modifier.fillMaxSize())
        } else {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            if (ghost != null && showGhost && phase != Phase.Recording) {
                Image(ghost, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.28f))
            }
        }

        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onDone) { Icon(Icons.Default.Close, contentDescription = "Закрыть", tint = Color.White) }
            Text("Селфи дня", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (ghost != null && phase == Phase.Ready) {
                FilterChip(selected = showGhost, onClick = { showGhost = !showGhost }, label = { Text("Контур вчера") })
            }
        }

        when (phase) {
            Phase.Countdown -> Text(
                "$count", color = Color.White, fontSize = 120.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center),
            )
            Phase.Recording -> Box(
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp)
                    .size(18.dp).background(Color.Red, CircleShape),
            )
            else -> {}
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center) }
            when (phase) {
                Phase.Ready -> {
                    Text(
                        "Держи телефон так же, как вчера. После отсчёта запишется 1 секунда.",
                        color = Color.White.copy(alpha = 0.8f), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Box(
                        Modifier.size(76.dp).border(4.dp, Color.White, CircleShape).padding(8.dp)
                            .background(Color.Red, CircleShape)
                            .clickable { error = null; phase = Phase.Countdown },
                    )
                }
                Phase.Review -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(onClick = { phase = Phase.Ready }) { Text("Переснять") }
                    Button(onClick = {
                        scope.launch {
                            if (SelfieStore.keepDraft(context, today)) {
                                body.upsertSelfie(SelfieEntity(today.toString(), System.currentTimeMillis()))
                                onDone()
                            } else {
                                error = "Не удалось сохранить"
                                phase = Phase.Ready
                            }
                        }
                    }) { Text("Сохранить", fontWeight = FontWeight.SemiBold) }
                }
                else -> {}
            }
        }
    }
}

/** Plays a clip in a loop, without sound. */
@Composable
fun ReviewPlayer(path: String, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx ->
            VideoView(ctx).apply {
                setOnPreparedListener { mp ->
                    mp.isLooping = true
                    mp.setVolume(0f, 0f)
                    start()
                }
            }
        },
        update = { v ->
            if (v.tag != path) {
                v.tag = path
                v.setVideoPath(path)
            }
        },
        onRelease = { it.stopPlayback() },
        modifier = modifier,
    )
}
