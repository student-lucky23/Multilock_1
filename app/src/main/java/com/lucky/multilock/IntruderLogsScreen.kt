
package com.lucky.multilock

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class IntruderLogItem(
    val file: File,
    val formattedTime: String,
    val bitmap: ImageBitmap?
)

@Composable
fun IntruderLogsScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var logs by remember { mutableStateOf<List<IntruderLogItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        logs = loadIntruderLogs(context)
        isLoading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF101820))
            .statusBarsPadding()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(onClick = onBack) {
                Text("← Back", color = Color(0xFF00D9FF), fontSize = 16.sp)
            }
            Text(
                text = "Intruder Logs",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            if (logs.isNotEmpty()) {
                TextButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            IntruderCameraManager.clearAllPhotos(context)
                            withContext(Dispatchers.Main) {
                                logs = emptyList()
                            }
                        }
                    }
                ) {
                    Text("Clear", color = Color(0xFFFF6B6B), fontSize = 14.sp)
                }
            } else {
                Spacer(modifier = Modifier.width(60.dp))
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFF00D9FF))
            }
        } else if (logs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No intruder attempts detected yet.",
                    color = Color.LightGray,
                    fontSize = 15.sp
                )
            }
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(logs, key = { it.file.name }) { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E2A38)),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Wrong PIN Attempt • ${item.formattedTime}",
                                color = Color(0xFFFF6B6B),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (item.bitmap != null) {
                                Image(
                                    bitmap = item.bitmap,
                                    contentDescription = "Intruder Photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(220.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private suspend fun loadIntruderLogs(context: android.content.Context): List<IntruderLogItem> =
    withContext(Dispatchers.IO) {
        val formatter = SimpleDateFormat("dd MMM yyyy, hh:mm:ss a", Locale.getDefault())
        IntruderCameraManager.getIntruderPhotos(context).map { file ->
            val bmp = BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
            IntruderLogItem(
                file = file,
                formattedTime = formatter.format(Date(file.lastModified())),
                bitmap = bmp
            )
        }
    }
