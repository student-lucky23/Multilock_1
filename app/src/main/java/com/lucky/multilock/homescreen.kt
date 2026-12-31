package com.lucky.multilock

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ClockTheme(val title: String) {
    STANDARD("Standard"),
    NEON_CYBER("Cyber Neon"),
    MINIMAL_STACKED("Minimal Stacked"),
    BOLD_DIGITAL("Bold Digital")
}

@Composable
fun HomeScreen(
    profile: Profile,
    onOpenPage: (LauncherPage) -> Unit,
    onLock: () -> Unit
) {
    val context = LocalContext.current
    val isMain = profile == Profile.MAIN
    val prefs = remember { context.getSharedPreferences("multilock_ui_settings", Context.MODE_PRIVATE) }
    
    var themeIndex by remember {
        mutableIntStateOf(prefs.getInt("clock_theme_index", 0))
    }
    val currentTheme = ClockTheme.entries[themeIndex % ClockTheme.entries.size]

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
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            // Top action bar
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

            if (isMain) {
                HomeSetupCard()
            }

            Spacer(modifier = Modifier.weight(0.3f))

            // Clock Widget with Tap to Switch Theme
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        val next = (themeIndex + 1) % ClockTheme.entries.size
                        themeIndex = next
                        prefs.edit().putInt("clock_theme_index", next).apply()
                    },
                contentAlignment = Alignment.Center
            ) {
                AdvancedHomeClock(theme = currentTheme)
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Swipe indicator
            Text(
                text = "Swipe left for apps ›",
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 13.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            )

            Spacer(modifier = Modifier.weight(1f))

            // Dock: Notes, Gallery, Camera
            HomeDock(onOpenPage = onOpenPage)
        }
    }
}

@Composable
fun AdvancedHomeClock(theme: ClockTheme) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }

    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(1000L)
        }
    }

    val timeFormat = android.text.format.DateFormat.getTimeFormat(context)
    val timeStr = timeFormat.format(now)
    val dateStr = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        when (theme) {
            ClockTheme.STANDARD -> {
                LockClock(modifier = Modifier.fillMaxWidth())
            }
            ClockTheme.NEON_CYBER -> {
                Text(
                    text = timeStr,
                    style = TextStyle(
                        color = Color(0xFF00D9FF),
                        fontSize = 56.sp,
                        fontWeight = FontWeight.Bold,
                        shadow = Shadow(color = Color(0xFF00D9FF), blurRadius = 16f)
                    )
                )
                Text(
                    text = dateStr.uppercase(),
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 2.sp
                )
            }
            ClockTheme.MINIMAL_STACKED -> {
                val hourStr = SimpleDateFormat("HH", Locale.getDefault()).format(now)
                val minStr = SimpleDateFormat("mm", Locale.getDefault()).format(now)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = hourStr,
                        color = Color.White,
                        fontSize = 64.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = 56.sp
                    )
                    Text(
                        text = minStr,
                        color = Color(0xFF00D9FF),
                        fontSize = 64.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = 56.sp
                    )
                    Text(
                        text = dateStr,
                        color = Color.LightGray,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            ClockTheme.BOLD_DIGITAL -> {
                Surface(
                    color = Color.Black.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = timeStr,
                            color = Color.White,
                            fontSize = 48.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = dateStr,
                            color = Color(0xFF00D9FF),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HomeDock(onOpenPage: (LauncherPage) -> Unit) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            DockButton("Notes") { onOpenPage(LauncherPage.NOTES) }
            DockButton("Gallery") { onOpenPage(LauncherPage.PHOTOS) }
            DockButton("Camera") { onOpenPage(LauncherPage.CAMERA) }
        }
    }
}

@Composable
private fun RowScope.DockButton(text: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.weight(1f),
        contentPadding = PaddingValues(horizontal = 4.dp)
    ) {
        Text(text, fontSize = 13.sp, maxLines = 1)
    }
}
