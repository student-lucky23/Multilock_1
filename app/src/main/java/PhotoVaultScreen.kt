
package com.lucky.multilock

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class PrivatePhotoItem(
    val file: File,
    val thumbnail: ImageBitmap?
)

fun createPrivateCameraUri(context: Context, profileId: String = "main"): Pair<Uri, File> {
    val dir = getPrivateVaultDir(context, profileId)
    val photoFile = File(dir, "CAM_HD_${System.currentTimeMillis()}.jpg")
    val uri = FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        photoFile
    )
    return Pair(uri, photoFile)
}

@Composable
fun PhotoVaultScreen(
    onBack: () -> Unit,
    autoLaunchCamera: Boolean = false,
    profileId: String = "main"
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var photos by remember { mutableStateOf<List<PrivatePhotoItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var selectedFullPhoto by remember { mutableStateOf<PrivatePhotoItem?>(null) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 20)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            isLoading = true
            scope.launch {
                importUrisToPrivateVault(context, uris, profileId)
                photos = loadPrivatePhotos(context, profileId)
                isLoading = false
                Toast.makeText(
                    context,
                    "${uris.size} photo(s) moved to Private Gallery!",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    // Full-Resolution HD Secure Camera Launcher (Seedha Private Folder mein save hota hai)
    val hdCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture()
    ) { success: Boolean ->
        val file = pendingCameraFile
        if (success && file != null && file.exists() && file.length() > 0L) {
            isLoading = true
            scope.launch {
                photos = loadPrivatePhotos(context, profileId)
                isLoading = false
                Toast.makeText(
                    context,
                    "Saved directly to MultiLock Gallery (Hidden from Main Gallery)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        } else {
            file?.delete()
        }
        pendingCameraFile = null
    }

    fun launchSecureCamera() {
        try {
            val (uri, file) = createPrivateCameraUri(context, profileId)
            pendingCameraFile = file
            RelockGuard.suppress = true
            hdCameraLauncher.launch(uri)
        } catch (e: Exception) {
            Toast.makeText(context, "Camera error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        photos = loadPrivatePhotos(context, profileId)
        isLoading = false
        if (autoLaunchCamera) {
            launchSecureCamera()
        }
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
                text = "Private Gallery (${photos.size})",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.width(50.dp))
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Prominent Camera & Import Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { launchSecureCamera() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF00D9FF),
                    contentColor = Color.Black
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1.2f)
                    .height(50.dp)
            ) {
                Text("Click Private Photo", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }

            Button(
                onClick = {
                    galleryPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF263746),
                    contentColor = Color(0xFF00D9FF)
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
            ) {
                Text("+ Hide Photos", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFF00D9FF))
            }
        } else if (photos.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "No Private Photos Yet",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Tap 'Click Private Photo' above.\nPhotos stay inside MultiLock & never appear in Main Gallery.",
                        color = Color.LightGray,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(photos, key = { it.file.name }) { item ->
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF1E2A38))
                            .clickable { selectedFullPhoto = item }
                    ) {
                        if (item.thumbnail != null) {
                            Image(
                                bitmap = item.thumbnail,
                                contentDescription = "Private Photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }
        }
    }

    if (selectedFullPhoto != null) {
        val currentPhoto = selectedFullPhoto!!
        Dialog(onDismissRequest = { selectedFullPhoto = null }) {
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF1E2A38)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (currentPhoto.thumbnail != null) {
                        Image(
                            bitmap = currentPhoto.thumbnail,
                            contentDescription = "Full Private Photo",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 400.dp)
                                .clip(RoundedCornerShape(10.dp))
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    currentPhoto.file.delete()
                                    val updated = loadPrivatePhotos(context, profileId)
                                    withContext(Dispatchers.Main) {
                                        photos = updated
                                        selectedFullPhoto = null
                                        Toast.makeText(context, "Photo deleted", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        ) {
                            Text("Delete", color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = { selectedFullPhoto = null },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF00D9FF),
                                contentColor = Color.Black
                            )
                        ) {
                            Text("Close", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

private fun getPrivateVaultDir(context: Context, profileId: String = "main"): File {
    val root = File(context.filesDir, "private_photo_vault")
    val dir = if (profileId == "main") root else File(root, profileId)
    if (!dir.exists()) dir.mkdirs()
    return dir
}

private suspend fun importUrisToPrivateVault(context: Context, uris: List<Uri>, profileId: String = "main") =
    withContext(Dispatchers.IO) {
        val dir = getPrivateVaultDir(context, profileId)
        uris.forEach { uri ->
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val destFile = File(dir, "VAULT_${UUID.randomUUID()}.jpg")
                    FileOutputStream(destFile).use { output ->
                        input.copyTo(output)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

private suspend fun loadPrivatePhotos(context: Context, profileId: String = "main"): List<PrivatePhotoItem> =
    withContext(Dispatchers.IO) {
        val dir = getPrivateVaultDir(context, profileId)
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: emptyList()
        files.map { file ->
            val options = BitmapFactory.Options().apply { inSampleSize = 2 }
            val bmp = BitmapFactory.decodeFile(file.absolutePath, options)?.asImageBitmap()
            PrivatePhotoItem(file = file, thumbnail = bmp)
        }
    }
