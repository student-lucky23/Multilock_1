package com.lucky.multilock

import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val BgColor = Color(0xFF101820)
private val CardCol = Color(0xFF1E2A38)
private val AccentCol = Color(0xFF00D9FF)

private enum class GalleryTab { PHOTOS, HIDDEN }

private fun galleryActivity(context: Context): FragmentActivity? {
    var c: Context? = context
    while (c is ContextWrapper) {
        if (c is FragmentActivity) return c
        c = c.baseContext
    }
    return null
}

private fun galleryFingerprint(activity: FragmentActivity, onSuccess: () -> Unit) {
    RelockGuard.suppress = true
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }

            override fun onAuthenticationFailed() {
                Toast.makeText(activity, "Fingerprint not matched", Toast.LENGTH_SHORT).show()
            }
        }
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Unlock hidden photos")
        .setNegativeButtonText("Cancel")
        .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        .build()
    prompt.authenticate(info)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PrivateGalleryScreen(
    onBack: () -> Unit,
    profileId: String,
    autoLaunchCamera: Boolean = false, // ab use nahi hota; purane code se compatible rakhne ke liye
    onOpenCamera: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val securityManager = remember { SecurityManager(context) }
    val activity = remember { galleryActivity(context) }
    val uiPrefs = remember {
        context.getSharedPreferences("multilock_ui_settings", Context.MODE_PRIVATE)
    }
    val fingerprintAvailable = remember {
        BiometricManager.from(context)
            .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                BiometricManager.BIOMETRIC_SUCCESS
    }

    var tab by remember { mutableStateOf(GalleryTab.PHOTOS) }
    var photos by remember { mutableStateOf<List<File>>(emptyList()) }
    var hiddenPhotos by remember { mutableStateOf<List<File>>(emptyList()) }
    var hiddenUnlocked by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var viewingIndex by remember { mutableStateOf<Int?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pin by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var deleteOriginals by remember {
        mutableStateOf(uiPrefs.getBoolean("delete_originals", false))
    }

    suspend fun refreshLists() {
        val normal = withContext(Dispatchers.IO) { GalleryStore.list(context, profileId, false) }
        val hidden = withContext(Dispatchers.IO) { GalleryStore.list(context, profileId, true) }
        photos = normal
        hiddenPhotos = hidden
    }

    fun reload() {
        scope.launch { refreshLists() }
    }

    fun indexAfterRemoval(old: Int): Int? {
        val size = if (tab == GalleryTab.PHOTOS) photos.size else hiddenPhotos.size
        return if (size == 0) null else old.coerceAtMost(size - 1)
    }

    fun switchTab(newTab: GalleryTab) {
        tab = newTab
        selected = emptySet()
        viewingIndex = null
        // Hidden se bahar aate hi dobara lock.
        if (newTab == GalleryTab.PHOTOS) {
            hiddenUnlocked = false
            pin = ""
            pinError = null
        }
    }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { }

    // Original photos phone ki gallery se delete karne ki request (Android khud confirmation dikhata hai).
    fun requestDeleteOriginals(uris: List<Uri>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val sender = MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
                RelockGuard.suppress = true
                deleteLauncher.launch(IntentSenderRequest.Builder(sender).build())
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    "Could not delete the originals. Delete them from your phone gallery.",
                    Toast.LENGTH_LONG
                ).show()
            }
        } else {
            Toast.makeText(
                context,
                "Android 9/10 cannot delete originals automatically. Delete them from your phone gallery.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    val pickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    GalleryStore.importUris(context, profileId, uris)
                }
                refreshLists()
                Toast.makeText(context, "${imported.size} item(s) added", Toast.LENGTH_SHORT).show()
                if (deleteOriginals && imported.isNotEmpty()) requestDeleteOriginals(imported)
            }
        }
    }

    fun tryUnlock() {
        if (pin.length != 6 || busy) return
        busy = true
        scope.launch {
            val id = securityManager.verifyAnyPin(pin)
            busy = false
            if (id == profileId) {
                hiddenUnlocked = true
                pin = ""
                pinError = null
            } else {
                val wait = securityManager.getRemainingLockoutTimeSeconds()
                pinError = if (wait > 0) "Too many attempts. Try again in $wait seconds." else "Wrong PIN"
                pin = ""
            }
        }
    }

    LaunchedEffect(Unit) {
        // Purani bina-encryption wali photos pehle encrypt ho jaati hain.
        withContext(Dispatchers.IO) { GalleryStore.migratePlaintext(context, profileId) }
        refreshLists()
    }

    // Gallery band hote hi memory me rakhe thumbnails hata do.
    DisposableEffect(Unit) { onDispose { GalleryStore.clearThumbs() } }

    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }
    BackHandler(enabled = viewingIndex != null) { viewingIndex = null }

    val currentList = if (tab == GalleryTab.PHOTOS) photos else hiddenPhotos
    val selectedFiles = currentList.filter { it.absolutePath in selected }
    val selectionMode = selected.isNotEmpty()

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(BgColor)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(16.dp)
        ) {
            if (selectionMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { selected = emptySet() }) { Text("Cancel", color = Color.Gray) }
                    Text(
                        "${selected.size} selected",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center
                    )
                    TextButton(onClick = {
                        val files = selectedFiles
                        val toHidden = tab == GalleryTab.PHOTOS
                        selected = emptySet()
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                GalleryStore.move(context, profileId, files, toHidden)
                            }
                            refreshLists()
                            Toast.makeText(
                                context,
                                if (toHidden) "${files.size} item(s) hidden" else "${files.size} item(s) unhidden",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }) {
                        Text(if (tab == GalleryTab.PHOTOS) "Hide" else "Unhide", color = AccentCol)
                    }
                    TextButton(onClick = { confirmDelete = true }) {
                        Text("Delete", color = Color(0xFFFF6B6B))
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = onBack) {
                        Text("← Back", color = AccentCol, fontSize = 16.sp)
                    }
                    Text("Gallery", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.width(60.dp))
                }
            }

            TabRow(
                selectedTabIndex = if (tab == GalleryTab.PHOTOS) 0 else 1,
                containerColor = Color.Transparent,
                contentColor = AccentCol
            ) {
                Tab(
                    selected = tab == GalleryTab.PHOTOS,
                    onClick = { switchTab(GalleryTab.PHOTOS) },
                    text = { Text("Photos (${photos.size})") }
                )
                Tab(
                    selected = tab == GalleryTab.HIDDEN,
                    onClick = { switchTab(GalleryTab.HIDDEN) },
                    text = { Text("Hidden") },
                    icon = { Icon(Icons.Filled.Lock, contentDescription = null) }
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (tab == GalleryTab.PHOTOS) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = { onOpenCamera() },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCol, contentColor = Color.Black),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) { Text("Camera", fontWeight = FontWeight.Bold) }

                    Button(
                        onClick = {
                            RelockGuard.suppress = true
                            pickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                            )
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF263746),
                            contentColor = AccentCol
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) { Text("+ Import", fontWeight = FontWeight.Bold) }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = deleteOriginals,
                        onCheckedChange = {
                            deleteOriginals = it
                            uiPrefs.edit().putBoolean("delete_originals", it).apply()
                        }
                    )
                    Text(
                        "Delete originals from phone gallery after import",
                        color = Color.LightGray,
                        fontSize = 12.sp
                    )
                }
                PhotoGrid(
                    files = photos,
                    selected = selected,
                    emptyText = "Nothing here yet.\nUse Camera or + Import.\nEverything stays encrypted inside this gallery.",
                    onClick = { f ->
                        if (selectionMode) selected = toggle(selected, f)
                        else viewingIndex = photos.indexOf(f).takeIf { it >= 0 }
                    },
                    onLongClick = { f -> selected = toggle(selected, f) }
                )
            } else if (!hiddenUnlocked) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = null,
                        tint = AccentCol,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("Hidden items are locked", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Enter your PIN or use your fingerprint", color = Color.LightGray, fontSize = 13.sp)
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                        label = { Text("PIN", color = Color.Gray) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AccentCol,
                            unfocusedBorderColor = Color.Gray,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                    pinError?.let {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(it, color = Color(0xFFFF6B6B), fontSize = 12.sp)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        enabled = pin.length == 6 && !busy,
                        onClick = { tryUnlock() },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCol, contentColor = Color.Black)
                    ) { Text("Unlock", fontWeight = FontWeight.Bold) }
                    if (fingerprintAvailable && activity != null) {
                        OutlinedButton(
                            onClick = { galleryFingerprint(activity) { hiddenUnlocked = true } },
                            modifier = Modifier.padding(top = 8.dp)
                        ) { Text("Use fingerprint", color = AccentCol) }
                    }
                }
            } else {
                PhotoGrid(
                    files = hiddenPhotos,
                    selected = selected,
                    emptyText = "No hidden items.\nIn the Photos tab, long-press an item and tap Hide.",
                    onClick = { f ->
                        if (selectionMode) selected = toggle(selected, f)
                        else viewingIndex = hiddenPhotos.indexOf(f).takeIf { it >= 0 }
                    },
                    onLongClick = { f -> selected = toggle(selected, f) }
                )
            }
        }

        viewingIndex?.let { idx ->
            FullScreenViewer(
                files = currentList,
                index = idx,
                hideLabel = if (tab == GalleryTab.PHOTOS) "Hide" else "Unhide",
                onIndexChange = { viewingIndex = it },
                onClose = { viewingIndex = null },
                onHideToggle = { f ->
                    val toHidden = tab == GalleryTab.PHOTOS
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            GalleryStore.move(context, profileId, listOf(f), toHidden)
                        }
                        refreshLists()
                        viewingIndex = indexAfterRemoval(idx)
                    }
                },
                onDelete = { f ->
                    scope.launch {
                        withContext(Dispatchers.IO) { GalleryStore.delete(listOf(f)) }
                        refreshLists()
                        viewingIndex = indexAfterRemoval(idx)
                    }
                }
            )
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = CardCol,
            title = { Text("Delete ${selected.size} item(s)?", color = Color.White) },
            text = { Text("This cannot be undone.", color = Color.LightGray) },
            confirmButton = {
                TextButton(onClick = {
                    val files = selectedFiles
                    confirmDelete = false
                    selected = emptySet()
                    scope.launch {
                        withContext(Dispatchers.IO) { GalleryStore.delete(files) }
                        reload()
                    }
                }) { Text("Delete", color = Color(0xFFFF6B6B)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel", color = Color.Gray) }
            }
        )
    }
}

private fun toggle(set: Set<String>, file: File): Set<String> =
    if (file.absolutePath in set) set - file.absolutePath else set + file.absolutePath

/** Video chalane ke liye: thodi der ke liye decrypt karke chalata hai, band hote hi temporary file hata deta hai. */
@Composable
private fun VideoPlayer(file: File, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var temp by remember(file.absolutePath) { mutableStateOf<File?>(null) }
    var failed by remember(file.absolutePath) { mutableStateOf(false) }
    val holder = remember(file.absolutePath) { arrayOfNulls<File>(1) }

    LaunchedEffect(file.absolutePath) {
        val t = withContext(Dispatchers.IO) { GalleryStore.decryptToCache(context, file) }
        holder[0] = t
        if (t == null) failed = true else temp = t
    }
    DisposableEffect(file.absolutePath) { onDispose { holder[0]?.delete() } }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        val t = temp
        when {
            failed -> Text("Could not play this video", color = Color.White)
            t == null -> CircularProgressIndicator(color = AccentCol)
            else -> AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    VideoView(ctx).apply {
                        val controller = MediaController(ctx)
                        controller.setAnchorView(this)
                        setMediaController(controller)
                        setVideoPath(t.absolutePath)
                        setOnPreparedListener { start() }
                    }
                }
            )
        }
    }
}

/** Poori screen ka viewer: pinch/double-tap zoom (zoom par badi saaf photo), video player, ‹ › navigation. */
@Composable
private fun FullScreenViewer(
    files: List<File>,
    index: Int,
    hideLabel: String,
    onIndexChange: (Int) -> Unit,
    onClose: () -> Unit,
    onHideToggle: (File) -> Unit,
    onDelete: (File) -> Unit
) {
    val context = LocalContext.current
    val file = files.getOrNull(index)
    if (file == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val isVideo = GalleryStore.isVideo(file)

    var scale by remember(file.absolutePath) { mutableFloatStateOf(1f) }
    var offset by remember(file.absolutePath) { mutableStateOf(Offset.Zero) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var wantSharp by remember(file.absolutePath) { mutableStateOf(false) }

    val base by produceState<ImageBitmap?>(null, file.absolutePath) {
        value = if (isVideo) null else withContext(Dispatchers.IO) {
            GalleryStore.decodeMaxSide(context, file, 1600)
        }
    }
    val sharp by produceState<ImageBitmap?>(null, file.absolutePath, wantSharp) {
        value = if (wantSharp && !isVideo) withContext(Dispatchers.IO) {
            GalleryStore.decodeMaxSide(context, file, 4096)
        } else null
    }
    val shown = sharp ?: base
    val currentImage by rememberUpdatedState(shown)

    fun clampOffset(o: Offset, s: Float): Offset {
        val img = currentImage ?: return o
        if (boxSize.width == 0 || boxSize.height == 0) return o
        val ratio = minOf(
            boxSize.width.toFloat() / img.width,
            boxSize.height.toFloat() / img.height
        )
        val maxX = maxOf(0f, (img.width * ratio * s - boxSize.width) / 2f)
        val maxY = maxOf(0f, (img.height * ratio * s - boxSize.height) / 2f)
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    fun zoomAbout(center: Offset, pan: Offset, zoom: Float) {
        val newScale = (scale * zoom).coerceIn(1f, 6f)
        val z = newScale / scale
        val c = center - Offset(boxSize.width / 2f, boxSize.height / 2f)
        offset = if (newScale <= 1f) {
            Offset.Zero
        } else {
            clampOffset(offset * z + c * (1f - z) + pan, newScale)
        }
        scale = newScale
        if (newScale > 1.05f) wantSharp = true
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (isVideo) {
            VideoPlayer(
                file = file,
                modifier = Modifier.fillMaxSize().padding(top = 56.dp, bottom = 56.dp)
            )
        } else {
            val bmp = shown
            if (bmp != null) {
                Image(
                    bitmap = bmp,
                    contentDescription = "Photo",
                    contentScale = ContentScale.Fit,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { boxSize = it }
                        .pointerInput(file.absolutePath) {
                            detectTapGestures(onDoubleTap = { tap ->
                                if (scale > 1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    zoomAbout(tap, Offset.Zero, 3f)
                                }
                            })
                        }
                        .pointerInput(file.absolutePath) {
                            detectTransformGestures { centroid, pan, zoom, _ ->
                                zoomAbout(centroid, pan, zoom)
                            }
                        }
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y
                        )
                )
            } else {
                CircularProgressIndicator(
                    color = AccentCol,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .background(Color.Black.copy(alpha = 0.45f))
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onClose) { Text("✕ Close", color = Color.White) }
            Text("${index + 1} / ${files.size}", color = Color.White, fontSize = 14.sp)
            Spacer(modifier = Modifier.width(72.dp))
        }

        if (index > 0) {
            TextButton(
                onClick = { onIndexChange(index - 1) },
                modifier = Modifier.align(Alignment.CenterStart)
            ) { Text("‹", color = Color.White, fontSize = 40.sp) }
        }
        if (index < files.size - 1) {
            TextButton(
                onClick = { onIndexChange(index + 1) },
                modifier = Modifier.align(Alignment.CenterEnd)
            ) { Text("›", color = Color.White, fontSize = 40.sp) }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Color.Black.copy(alpha = 0.45f))
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            TextButton(onClick = { onHideToggle(file) }) {
                Text(hideLabel, color = AccentCol, fontWeight = FontWeight.Bold)
            }
            TextButton(onClick = { onDelete(file) }) {
                Text("Delete", color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoGrid(
    files: List<File>,
    selected: Set<String>,
    emptyText: String,
    onClick: (File) -> Unit,
    onLongClick: (File) -> Unit
) {
    val context = LocalContext.current

    if (files.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = emptyText,
                color = Color.LightGray,
                fontSize = 13.sp,
                textAlign = TextAlign.Center
            )
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(files, key = { it.absolutePath }) { file ->
            val isVideo = GalleryStore.isVideo(file)
            val thumb by produceState<ImageBitmap?>(null, file.absolutePath, file.lastModified()) {
                value = if (isVideo) null else withContext(Dispatchers.IO) {
                    GalleryStore.thumb(context, file)
                }
            }
            Box(
                modifier = Modifier
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(CardCol)
                    .combinedClickable(
                        onClick = { onClick(file) },
                        onLongClick = { onLongClick(file) }
                    )
            ) {
                thumb?.let {
                    Image(
                        bitmap = it,
                        contentDescription = "Photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                if (isVideo) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("▶", color = Color.White, fontSize = 30.sp)
                        Text("VIDEO", color = Color.LightGray, fontSize = 10.sp)
                    }
                }
                if (file.absolutePath in selected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(AccentCol.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("✓", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}