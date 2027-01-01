package com.lucky.multilock

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.os.UserHandle
import android.content.Context
import android.content.IntentFilter
import android.os.PowerManager
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.zIndex
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.lucky.multilock.ui.theme.MultilockTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

enum class Profile(val id: String) {
    MAIN("main"),
    PROFILE1("profile1"),
    PROFILE2("profile2"),
    PROFILE3("profile3"),
    DECOY("decoy")
}

enum class LauncherPage {
    APPS, NOTES, PHOTOS, CAMERA, APP_LOCK, INTRUDERS, SETTINGS, PROFILE_APPS
}

private val PROFILE1_PAGES = setOf(
    LauncherPage.APPS,
    LauncherPage.NOTES,
    LauncherPage.PHOTOS,
    LauncherPage.CAMERA
)

data class AppEntry(
    val label: String,
    val packageName: String,
    val icon: ImageBitmap,
    // Sirf Work Profile wali copy ke liye.
    val component: ComponentName? = null,
    val user: UserHandle? = null
)

/**
 * Apps ki list aur Profile 1 ke apps ek baar taiyaar karke yaad rakhta hai.
 * Isse PIN dalte hi home screen turant dikhti hai.
 */
object AppCache {
    @Volatile
    var apps: List<AppEntry> = emptyList()

    @Volatile
    var profile1Apps: Set<String> = emptySet()

    @Volatile
    private var packagesSeen: Set<String> = emptySet()

    suspend fun preload(context: Context) = withContext(Dispatchers.Default) {
        profile1Apps = HashSet(
            profileAppsPrefs(context).getStringSet("profile1_apps", emptySet()) ?: emptySet()
        )
        refreshApps(context, force = false)
    }

    suspend fun refreshApps(context: Context, force: Boolean): List<AppEntry> =
        withContext(Dispatchers.Default) {
            val pm = context.packageManager
            val current = pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
            ).map { it.activityInfo.packageName }.toSet()

            // Koi app install/uninstall nahi hua to purani list hi kaafi hai.
            if (!force && apps.isNotEmpty() && current == packagesSeen) {
                return@withContext apps
            }
            val fresh = loadApps(context)
            packagesSeen = current
            apps = fresh
            fresh
        }
}

/** Shake mile to LauncherRoot ko batata hai ki turant lock karo. */
object PanicBus {
    private val _events = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val events: SharedFlow<Unit> = _events
    fun trigger() {
        _events.tryEmit(Unit)
    }
}

class MainActivity : FragmentActivity(), SensorEventListener {
    private var shakeCount = 0
    private var firstShakeTime = 0L
    private var lastShakeTime = 0L

    private lateinit var sensorPanicManager: SensorPanicManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sensorPanicManager = SensorPanicManager(this)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        registerScreenOffReceiver()
        setContent {
            MultilockTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Transparent
                ) {
                    LauncherRoot()
                }
            }
        }
    }

    // Screen band: turant lock, chahe koi doosra app khula ho.
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            PanicBus.trigger()
            showHomeAfterScreenOff(context)
        }
    }

    private fun registerScreenOffReceiver() {
        ContextCompat.registerReceiver(
            this,
            screenOffReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onDestroy() {
        unregisterReceiver(screenOffReceiver)
        super.onDestroy()
    }

    // MultiLock khula ho aur Home dabe to apps wale page par lauto.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) HomeBus.press()
    }

    override fun onResume() {
        super.onResume()
        // FEATURE 3: Flip-to-Hide & Proximity Sensor Panic Lock
        if (::sensorPanicManager.isInitialized) {
            sensorPanicManager.startListening()
        }
        val enabled = getSharedPreferences("multilock_ui_settings", MODE_PRIVATE)
            .getBoolean("panic_shake", true)
        if (enabled) {
            val sm = getSystemService(SENSOR_SERVICE) as SensorManager
            sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let {
                sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
        }
    }

    override fun onPause() {
        super.onPause()
        if (::sensorPanicManager.isInitialized) {
            sensorPanicManager.stopListening()
        }
        (getSystemService(SENSOR_SERVICE) as SensorManager).unregisterListener(this)
    }

    // Phone ko 1.5 second me 3 baar zor se hilao to turant lock.
    override fun onSensorChanged(event: SensorEvent) {
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val gForce = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
        if (gForce > 2.7f) {
            val now = System.currentTimeMillis()
            if (now - lastShakeTime < 350) return
            if (shakeCount == 0 || now - firstShakeTime > 1500) {
                shakeCount = 0
                firstShakeTime = now
            }
            lastShakeTime = now
            shakeCount++
            if (shakeCount >= 3) {
                shakeCount = 0
                PanicBus.trigger()
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

@Composable

fun LauncherRoot() {
    val context = LocalContext.current
    var profile by remember { mutableStateOf<Profile?>(null) }
    var page by remember { mutableStateOf(LauncherPage.APPS) }
    var apps by remember { mutableStateOf(AppCache.apps) }

    // REQUIREMENT 4: Multi-Page Home Screen Launcher Pages
    val totalHomePages = remember { MultiPageHomeLayoutManager.getPageCount(context) }
    val pagerState = rememberPagerState { totalHomePages }
    val coroutineScope = rememberCoroutineScope()

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { }

    // REQUIREMENT 3: Default Home Launcher Role Notification Prompt
    LaunchedEffect(Unit) {
        if (!isDefaultHome(context)) {
            HomeRoleNotificationManager.showDefaultHomeNotification(context)
        }
    }

    // Panic: phone 3 baar hilane par turant lock.
    LaunchedEffect(Unit) {
        PanicBus.events.collect {
            profile = null
            page = LauncherPage.APPS
            pagerState.scrollToPage(0)
        }
    }
    LaunchedEffect(Unit) {
        HomeBus.events.collect {
            page = LauncherPage.APPS
            coroutineScope.launch {
                pagerState.animateScrollToPage(0)
            }
        }
    }
    // Purani temporary files (agar koi reh gayi ho) hata do.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { GalleryStore.cleanTemp(context) }
    }
    // App shuru hote hi (lock screen dikhte waqt) apps taiyaar kar lo.
    LaunchedEffect(Unit) {
        AppCache.preload(context)
        apps = AppCache.apps
    }

    BackHandler(enabled = profile != null) {
        if (profile != null) {
            if (page != LauncherPage.APPS) {
                page = when (page) {
                    LauncherPage.PROFILE_APPS,
                    LauncherPage.APP_LOCK,
                    LauncherPage.INTRUDERS -> LauncherPage.SETTINGS
                    else -> LauncherPage.APPS
                }
            } else if (pagerState.currentPage != 0) {
                coroutineScope.launch {
                    pagerState.animateScrollToPage(0)
                }
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        val screenOn = context.getSystemService(PowerManager::class.java).isInteractive
        val lockOnLeave = context
            .getSharedPreferences("multilock_ui_settings", Context.MODE_PRIVATE)
            .getBoolean("lock_on_leave", false)
        if (!screenOn || (lockOnLeave && !RelockGuard.suppress)) {
            profile = null
            page = LauncherPage.APPS
        } else if (!RelockGuard.suppress) {
            // Profile khula rahe, par private page (notes, gallery) band ho jaye.
            page = LauncherPage.APPS
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { RelockGuard.suppress = false }

    LaunchedEffect(profile) {
        if (profile != null) {
            pagerState.scrollToPage(0)
            apps = AppCache.refreshApps(context, force = false)

            val needed = buildList {
                add(Manifest.permission.CAMERA)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }.filter {
                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
            }
            if (needed.isNotEmpty()) {
                RelockGuard.suppress = true
                permissionLauncher.launch(needed.toTypedArray())
            }
        }
    }

    val current = profile
    if (current == null) {
        LockScreen(
            showFingerprint = false,
            onProfileUnlocked = { id ->
                page = LauncherPage.APPS
                profile = when (id) {
                    SecurityManager.PROFILE_1 -> Profile.PROFILE1
                    SecurityManager.PROFILE_2 -> Profile.PROFILE2
                    SecurityManager.PROFILE_3 -> Profile.PROFILE3
                    SecurityManager.PROFILE_DECOY -> Profile.DECOY
                    else -> Profile.MAIN
                }
            }
        )
        return
    }

    val safePage = if (current == Profile.MAIN || page in PROFILE1_PAGES) page else LauncherPage.APPS

    if (safePage == LauncherPage.APPS) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { pageIndex ->
            when (pageIndex) {
                0 -> HomeScreen(
                    profile = current,
                    onOpenPage = { page = it },
                    onLock = { profile = null }
                )
                1 -> LauncherScreen(
                    profile = current,
                    apps = apps,
                    onOpenPage = { page = it },
                    onLock = { profile = null }
                )
            }
        }
    } else {
        Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF101820)) {
            when (safePage) {
                LauncherPage.NOTES -> VaultScreen(
                    onBackClick = { page = LauncherPage.APPS },
                    profileId = current.id
                )
                LauncherPage.PHOTOS -> PrivateGalleryScreen(
                    onBack = { page = LauncherPage.APPS },
                    profileId = current.id,
                    onOpenCamera = { page = LauncherPage.CAMERA }
                )
                LauncherPage.CAMERA -> PrivateCameraScreen(
                    profileId = current.id,
                    onClose = { page = LauncherPage.APPS },
                    onOpenGallery = { page = LauncherPage.PHOTOS }
                )
                LauncherPage.APP_LOCK -> AppLockerScreen(onBackClick = { page = LauncherPage.SETTINGS })
                LauncherPage.INTRUDERS -> IntruderLogsScreen(onBack = { page = LauncherPage.SETTINGS })
                LauncherPage.SETTINGS -> SettingsScreen(
                    onBack = { page = LauncherPage.APPS },
                    onChooseProfileApps = { page = LauncherPage.PROFILE_APPS },
                    onOpenAppLock = { page = LauncherPage.APP_LOCK },
                    onOpenIntruders = { page = LauncherPage.INTRUDERS }
                )
                LauncherPage.PROFILE_APPS -> CloneAppsScreen(
                    onBack = { page = LauncherPage.SETTINGS }
                )
                LauncherPage.APPS -> Unit
            }
        }
    }
}

fun loadApps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .asSequence()
        .filter { it.activityInfo.packageName != context.packageName }
        .map {
            AppEntry(
                label = it.loadLabel(pm).toString(),
                packageName = it.activityInfo.packageName,
                icon = it.loadIcon(pm).toBitmap(128, 128).asImageBitmap()
            )
        }
        .sortedBy { it.label.lowercase() }
        .toList()
}

fun getProfileInternalApps(context: Context): List<AppEntry> {
    val pm = context.packageManager
    val defaultIcon = context.applicationInfo.loadIcon(pm).toBitmap(128, 128).asImageBitmap()
    return listOf(
        AppEntry(label = "Private Gallery", packageName = "com.lucky.multilock.photos", icon = defaultIcon),
        AppEntry(label = "Private Camera", packageName = "com.lucky.multilock.camera", icon = defaultIcon),
        AppEntry(label = "Secret Notes", packageName = "com.lucky.multilock.notes", icon = defaultIcon)
    )
}

/** Phone ke asli camera apps. Inki photos phone ki asli gallery me jaati hain, isliye Profile 1 me nahi dikhaye jaate. */
internal fun cameraPackages(context: Context): Set<String> =
    context.packageManager
        .queryIntentActivities(Intent(MediaStore.ACTION_IMAGE_CAPTURE), 0)
        .map { it.activityInfo.packageName }
        .toSet()

internal fun profileAppsPrefs(context: Context): SharedPreferences {
    val appContext = context.applicationContext
    val masterKey = MasterKey.Builder(appContext)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()
    val prefs = EncryptedSharedPreferences.create(
        appContext,
        "secure_multilock_profile_apps",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    val old = appContext.getSharedPreferences("profile_apps", Context.MODE_PRIVATE)
    if (!prefs.contains("profile1_apps") && old.contains("p1")) {
        prefs.edit()
            .putStringSet("profile1_apps", old.getStringSet("p1", emptySet()) ?: emptySet())
            .apply()
    }
    if (old.contains("p1")) old.edit().clear().apply()

    return prefs
}

@Composable
fun LauncherScreen(
    profile: Profile,
    apps: List<AppEntry>,
    onOpenPage: (LauncherPage) -> Unit,
    onLock: () -> Unit
) {
    val context = LocalContext.current
    val isMain = profile == Profile.MAIN
    // Profile 1 me sirf Work Profile ki nayi copies; Main ke apps kabhi nahi.
    var workApps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var reload by remember { mutableStateOf(0) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { reload++ }
    LaunchedEffect(profile, reload) {
        if (!isMain) {
            val allowedPackages = InternalProfileIsolationManager.getProfileApps(context, profile.id)
            val profile1Legacy = profileAppsPrefs(context).getStringSet("profile1_apps", emptySet()) ?: emptySet()
            val combinedAllowed = allowedPackages + profile1Legacy

            val profileSpecificApps = if (combinedAllowed.isNotEmpty()) {
                apps.filter { it.packageName in combinedAllowed }
            } else {
                withContext(Dispatchers.IO) { loadWorkApps(context) }
            }
            val internalApps = getProfileInternalApps(context)
            workApps = internalApps + profileSpecificApps
        }
    }
    val shown = if (isMain) apps else workApps.orEmpty()
    val filteredApps = remember(shown, searchQuery, selectedCategory) {
        val searchFiltered = if (searchQuery.isBlank()) shown
        else shown.filter { it.label.contains(searchQuery, ignoreCase = true) }

        when (selectedCategory) {
            "Social" -> searchFiltered.filter { app ->
                val pkg = app.packageName.lowercase()
                val label = app.label.lowercase()
                listOf("whatsapp", "telegram", "facebook", "insta", "twitter", "snapchat", "tiktok", "social", "message", "chat", "meet", "mail").any { it in pkg || it in label }
            }
            "Tools" -> searchFiltered.filter { app ->
                val pkg = app.packageName.lowercase()
                val label = app.label.lowercase()
                listOf("tool", "calc", "clock", "calendar", "file", "setting", "phone", "contact", "drive", "keep").any { it in pkg || it in label }
            }
            "Media" -> searchFiltered.filter { app ->
                val pkg = app.packageName.lowercase()
                val label = app.label.lowercase()
                listOf("media", "music", "photo", "gallery", "video", "play", "youtube", "spotify", "tv", "stream").any { it in pkg || it in label }
            }
            else -> searchFiltered
        }
    }

    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val configuredSize = IconSizePreferenceManager.getIconSize(context)
    val iconSize = configuredSize.sizeDp.dp
    val columns = (screenWidthDp / (configuredSize.sizeDp + 28)).coerceIn(3, 10)

    val labelStyle = TextStyle(
        color = Color.White,
        fontSize = 12.sp,
        shadow = Shadow(color = Color.Black, blurRadius = 6f)
    )

    val savedOrder = remember(profile, reload) {
        MultiPageHomeLayoutManager.getCustomAppOrder(context, profile.id)
    }

    val customOrderedApps = remember(filteredApps, savedOrder) {
        if (savedOrder.isEmpty()) {
            filteredApps
        } else {
            val appMap = filteredApps.associateBy { it.packageName }
            val orderedList = mutableListOf<AppEntry>()
            for (pkg in savedOrder) {
                appMap[pkg]?.let { orderedList.add(it) }
            }
            for (app in filteredApps) {
                if (app.packageName !in savedOrder) {
                    orderedList.add(app)
                }
            }
            orderedList
        }
    }

    var appList by remember(customOrderedApps) { mutableStateOf(customOrderedApps.toMutableList()) }
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Black.copy(alpha = 0.50f),
                        Color.Black.copy(alpha = 0.12f),
                        Color.Black.copy(alpha = 0.45f)
                    )
                )
            )
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { PanicBus.trigger() })
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (isMain) {
                    IconButton(onClick = { onOpenPage(LauncherPage.SETTINGS) }) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = "Settings",
                            tint = Color.White
                        )
                    }
                }
                IconButton(onClick = onLock) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "Lock",
                        tint = Color.White
                    )
                }
            }

            if (isMain) HomeSetupCard()

            // Search Bar for fast launcher search
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                placeholder = { Text("Search apps...", color = Color.Gray, fontSize = 14.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "Search",
                        tint = Color.LightGray
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Clear",
                                tint = Color.LightGray
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Black.copy(alpha = 0.45f),
                    unfocusedContainerColor = Color.Black.copy(alpha = 0.25f),
                    focusedBorderColor = Color(0xFF00D9FF),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.2f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                )
            )

            // Category Filter Chips
            val categories = listOf("All", "Social", "Tools", "Media")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (cat in categories) {
                    val isSelected = cat == selectedCategory
                    Surface(
                        onClick = { selectedCategory = cat },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) Color(0xFF00D9FF) else Color.White.copy(alpha = 0.15f),
                        contentColor = if (isSelected) Color.Black else Color.White
                    ) {
                        Text(
                            text = cat,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (!isMain && workApps?.isEmpty() == true) {
                Text("No apps yet", style = labelStyle, modifier = Modifier.padding(top = 8.dp))
            } else if (filteredApps.isEmpty() && searchQuery.isNotEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No matching apps found", color = Color.LightGray, fontSize = 14.sp)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.weight(1f)
                ) {
                    itemsIndexed(appList, key = { index, app -> app.packageName }) { index, app ->
                        val isDragging = draggingIndex == index
                        Column(
                            modifier = Modifier
                                .zIndex(if (isDragging) 10f else 1f)
                                .graphicsLayer {
                                    if (isDragging) {
                                        translationX = dragOffset.x
                                        translationY = dragOffset.y
                                        scaleX = 1.22f
                                        scaleY = 1.22f
                                    }
                                }
                                .pointerInput(app.packageName) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = {
                                            draggingIndex = index
                                            dragOffset = Offset.Zero
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffset += dragAmount
                                        },
                                        onDragEnd = {
                                            val density = context.resources.displayMetrics.density
                                            val cellWidth = (screenWidthDp * density) / columns
                                            val cellHeight = 96f * density

                                            val colDelta = (dragOffset.x / cellWidth).toInt()
                                            val rowDelta = (dragOffset.y / cellHeight).toInt()
                                            val targetIndex = (index + rowDelta * columns + colDelta).coerceIn(0, appList.lastIndex)

                                            if (targetIndex != index) {
                                                val mutable = appList.toMutableList()
                                                val moved = mutable.removeAt(index)
                                                mutable.add(targetIndex, moved)
                                                appList = mutable
                                                MultiPageHomeLayoutManager.saveCustomAppOrder(context, profile.id, mutable.map { it.packageName })
                                            }

                                            draggingIndex = null
                                            dragOffset = Offset.Zero
                                        },
                                        onDragCancel = {
                                            draggingIndex = null
                                            dragOffset = Offset.Zero
                                        }
                                    )
                                }
                                .clickable {
                                    when (app.packageName) {
                                        "com.lucky.multilock.photos" -> onOpenPage(LauncherPage.PHOTOS)
                                        "com.lucky.multilock.camera" -> onOpenPage(LauncherPage.CAMERA)
                                        "com.lucky.multilock.notes" -> onOpenPage(LauncherPage.NOTES)
                                        else -> {
                                            if (isMain) {
                                                context.packageManager
                                                    .getLaunchIntentForPackage(app.packageName)
                                                    ?.let { context.startActivity(it) }
                                            } else {
                                                openWorkApp(context, app)
                                            }
                                        }
                                    }
                                }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Image(
                                bitmap = app.icon,
                                contentDescription = app.label,
                                modifier = Modifier.size(iconSize)
                            )
                            Text(
                                app.label,
                                style = labelStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}