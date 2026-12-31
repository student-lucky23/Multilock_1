package com.lucky.multilock

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LifecycleEventEffect
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val FLASH_OFF = 0
private const val FLASH_AUTO = 1
private const val FLASH_ON = 2

private enum class CamMode { PHOTO, VIDEO }

private fun cameraOwner(context: Context): LifecycleOwner? {
    var c: Context? = context
    while (c is ContextWrapper) {
        if (c is LifecycleOwner) return c
        c = c.baseContext
    }
    return null
}

private fun formatTime(seconds: Int): String = "%02d:%02d".format(seconds / 60, seconds % 60)

/**
 * Profile ka apna camera. Photo/video temporary file me banta hai, turant encrypt hokar
 * us profile ki gallery me chala jaata hai. Phone ki asli gallery me kuch nahi jaata.
 */
@SuppressLint("MissingPermission")
@Composable
fun PrivateCameraScreen(
    profileId: String,
    onClose: () -> Unit,
    onOpenGallery: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = remember { cameraOwner(context) }
    val scope = rememberCoroutineScope()
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }

    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudio by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }
    val audioLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasAudio = granted }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasPermission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        hasAudio = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
    }

    LaunchedEffect(Unit) {
        if (!hasPermission) {
            RelockGuard.suppress = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flashMode by remember { mutableIntStateOf(FLASH_OFF) }
    var mode by remember { mutableStateOf(CamMode.PHOTO) }
    var timerSeconds by remember { mutableIntStateOf(0) }
    var countdown by remember { mutableStateOf<Int?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var hasFlash by remember { mutableStateOf(false) }
    var videoSupported by remember { mutableStateOf(true) }
    var zoomRatio by remember { mutableFloatStateOf(1f) }
    var focusPoint by remember { mutableStateOf<Offset?>(null) }
    var shots by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    var isRecording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }
    var countdownJob by remember { mutableStateOf<Job?>(null) }
    val recordingHolder = remember { arrayOfNulls<Recording>(1) }

    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .build()
    }
    val videoCapture = remember {
        val recorder = Recorder.Builder()
            .setQualitySelector(
                QualitySelector.from(
                    Quality.FHD,
                    FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)
                )
            )
            .build()
        VideoCapture.withOutput(recorder)
    }
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }

    BackHandler {
        recordingHolder[0]?.stop()
        onClose()
    }

    // Screen se bahar jaate hi chalti recording band ho jaati hai (aur save hoti hai).
    DisposableEffect(Unit) { onDispose { recordingHolder[0]?.stop() } }

    LaunchedEffect(camera) { zoomRatio = 1f }

    // Flash: Auto = andhere me photo ke time. On = torch (light lagatar jalti hai).
    LaunchedEffect(camera, flashMode) {
        val cam = camera ?: return@LaunchedEffect
        val flashUnit = cam.cameraInfo.hasFlashUnit()
        hasFlash = flashUnit
        imageCapture.flashMode =
            if (flashMode == FLASH_AUTO && flashUnit) ImageCapture.FLASH_MODE_AUTO
            else ImageCapture.FLASH_MODE_OFF
        cam.cameraControl.enableTorch(flashMode == FLASH_ON && flashUnit)
    }

    LaunchedEffect(focusPoint) {
        if (focusPoint != null) {
            delay(900)
            focusPoint = null
        }
    }

    DisposableEffect(hasPermission, lensFacing) {
        var provider: ProcessCameraProvider? = null
        if (hasPermission && lifecycleOwner != null) {
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
                try {
                    provider?.unbindAll()
                    camera = try {
                        val c = provider?.bindToLifecycle(
                            lifecycleOwner, selector, preview, imageCapture, videoCapture
                        )
                        videoSupported = true
                        c
                    } catch (e: Exception) {
                        // Kuch purane phones photo+video ek saath nahi chala paate.
                        provider?.unbindAll()
                        videoSupported = false
                        provider?.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
                    }
                } catch (e: Exception) {
                    Toast.makeText(context, "Camera error: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }, mainExecutor)
        }
        onDispose {
            provider?.unbindAll()
            camera = null
        }
    }

    fun takePhoto() {
        if (saving) return
        saving = true
        val temp = GalleryStore.newTemp(context, "jpg")
        imageCapture.takePicture(
            ImageCapture.OutputFileOptions.Builder(temp).build(),
            mainExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    GalleryStore.savePlainAsync(
                        context, profileId, temp, "CAM_${System.currentTimeMillis()}.jpg"
                    ) { ok ->
                        saving = false
                        if (ok) shots++
                        else Toast.makeText(context, "Could not save photo", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    saving = false
                    temp.delete()
                    Toast.makeText(context, "Could not save photo", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    fun startRecording() {
        if (isRecording) return
        val temp = GalleryStore.newTemp(context, "mp4")
        var pending = videoCapture.output.prepareRecording(
            context, FileOutputOptions.Builder(temp).build()
        )
        if (hasAudio) pending = pending.withAudioEnabled()
        isRecording = true
        recordSeconds = 0
        recordingHolder[0] = pending.start(mainExecutor) { event ->
            when (event) {
                is VideoRecordEvent.Status -> {
                    recordSeconds = (event.recordingStats.recordedDurationNanos / 1_000_000_000L).toInt()
                }
                is VideoRecordEvent.Finalize -> {
                    isRecording = false
                    recordSeconds = 0
                    recordingHolder[0] = null
                    if (!event.hasError()) {
                        GalleryStore.savePlainAsync(
                            context, profileId, temp, "VID_${System.currentTimeMillis()}.mp4"
                        ) { ok -> if (ok) shots++ }
                    } else {
                        temp.delete()
                        Toast.makeText(context, "Recording failed", Toast.LENGTH_SHORT).show()
                    }
                }
                else -> Unit
            }
        }
    }

    fun startCountdown(action: () -> Unit) {
        countdownJob = scope.launch {
            for (i in timerSeconds downTo 1) {
                countdown = i
                delay(1000)
            }
            countdown = null
            action()
        }
    }

    fun onShutter() {
        if (countdown != null) {
            countdownJob?.cancel()
            countdown = null
            return
        }
        when (mode) {
            CamMode.PHOTO -> if (timerSeconds > 0) startCountdown { takePhoto() } else takePhoto()
            CamMode.VIDEO -> {
                if (isRecording) {
                    recordingHolder[0]?.stop()
                } else if (timerSeconds > 0) {
                    startCountdown { startRecording() }
                } else {
                    startRecording()
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (hasPermission) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

            // Tap = focus, do ungliyon se pinch = zoom.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = { tap ->
                            val cam = camera
                            if (cam != null) {
                                val point = previewView.meteringPointFactory.createPoint(tap.x, tap.y)
                                cam.cameraControl.startFocusAndMetering(
                                    FocusMeteringAction.Builder(
                                        point,
                                        FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE
                                    ).setAutoCancelDuration(3, TimeUnit.SECONDS).build()
                                )
                                focusPoint = tap
                            }
                        })
                    }
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ ->
                            val cam = camera ?: return@detectTransformGestures
                            val zs = cam.cameraInfo.zoomState.value
                            val minZ = zs?.minZoomRatio ?: 1f
                            val maxZ = zs?.maxZoomRatio ?: 1f
                            zoomRatio = (zoomRatio * zoom).coerceIn(minZ, maxZ)
                            cam.cameraControl.setZoomRatio(zoomRatio)
                        }
                    }
            )

            focusPoint?.let { fp ->
                Box(
                    modifier = Modifier
                        .offset { IntOffset((fp.x - 36.dp.toPx()).toInt(), (fp.y - 36.dp.toPx()).toInt()) }
                        .size(72.dp)
                        .border(2.dp, Color.White, CircleShape)
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("Camera permission is needed", color = Color.White, fontSize = 16.sp)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "If 'Allow camera' does nothing, Android has blocked the pop-up. Open app settings and turn on Camera.",
                    color = Color.LightGray,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(onClick = {
                    RelockGuard.suppress = true
                    permissionLauncher.launch(Manifest.permission.CAMERA)
                }) { Text("Allow camera") }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(onClick = {
                    RelockGuard.suppress = true
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                }) { Text("Open app settings", color = Color.White) }
            }
        }

        // Countdown ka bada number
        countdown?.let {
            Text(
                text = it.toString(),
                color = Color.White,
                fontSize = 96.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Upar: band karo, timer, flash
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = {
                recordingHolder[0]?.stop()
                onClose()
            }) { Text("✕ Close", color = Color.White) }

            TextButton(
                enabled = !isRecording && countdown == null,
                onClick = {
                    timerSeconds = when (timerSeconds) {
                        0 -> 3
                        3 -> 10
                        else -> 0
                    }
                }
            ) {
                Text(
                    if (timerSeconds == 0) "Timer off" else "Timer ${timerSeconds}s",
                    color = Color.White
                )
            }

            TextButton(
                enabled = hasFlash,
                onClick = {
                    flashMode = when (flashMode) {
                        FLASH_OFF -> FLASH_AUTO
                        FLASH_AUTO -> FLASH_ON
                        else -> FLASH_OFF
                    }
                }
            ) {
                Text(
                    if (!hasFlash) {
                        "No flash"
                    } else {
                        when (flashMode) {
                            FLASH_ON -> "Flash on"
                            FLASH_AUTO -> "Flash auto"
                            else -> "Flash off"
                        }
                    },
                    color = if (hasFlash) Color.White else Color.Gray
                )
            }
        }

        // Neeche: zoom label, recording time, mode, aur shutter ki row
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (zoomRatio > 1.05f) {
                Text("%.1fx".format(zoomRatio), color = Color.White, fontSize = 14.sp)
            }
            if (isRecording) {
                Text("● ${formatTime(recordSeconds)}", color = Color(0xFFFF4D4D), fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }

            Row {
                TextButton(
                    enabled = !isRecording && countdown == null,
                    onClick = { mode = CamMode.PHOTO }
                ) {
                    Text(
                        "PHOTO",
                        color = if (mode == CamMode.PHOTO) Color(0xFF00D9FF) else Color.White,
                        fontWeight = FontWeight.Bold
                    )
                }
                TextButton(
                    enabled = videoSupported && !isRecording && countdown == null,
                    onClick = {
                        mode = CamMode.VIDEO
                        if (!hasAudio) {
                            RelockGuard.suppress = true
                            audioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    }
                ) {
                    Text(
                        "VIDEO",
                        color = when {
                            !videoSupported -> Color.Gray
                            mode == CamMode.VIDEO -> Color(0xFF00D9FF)
                            else -> Color.White
                        },
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    TextButton(
                        enabled = !isRecording,
                        onClick = onOpenGallery
                    ) {
                        Text(
                            if (shots > 0) "Gallery ($shots new)" else "Gallery",
                            color = Color.White
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .border(4.dp, Color.White, CircleShape)
                        .clip(CircleShape)
                        .clickable(enabled = hasPermission && !saving) { onShutter() },
                    contentAlignment = Alignment.Center
                ) {
                    val inner = when {
                        isRecording -> Color.Red
                        mode == CamMode.VIDEO -> Color.Red
                        else -> Color.White
                    }
                    Box(
                        modifier = Modifier
                            .size(if (isRecording) 30.dp else 62.dp)
                            .clip(if (isRecording) RoundedCornerShape(6.dp) else CircleShape)
                            .background(inner.copy(alpha = if (saving) 0.5f else 1f))
                    )
                }

                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    TextButton(
                        enabled = !isRecording,
                        onClick = {
                            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                                CameraSelector.LENS_FACING_FRONT
                            } else {
                                CameraSelector.LENS_FACING_BACK
                            }
                        }
                    ) { Text("Flip", color = Color.White) }
                }
            }
        }
    }
}