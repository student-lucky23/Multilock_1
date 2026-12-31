package com.lucky.multilock

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Sab photos/videos yahin se encrypted save aur read hote hain.
 * Har file ka naam ".enc" par khatam hota hai. File ka naam encryption ka hissa hai,
 * isliye kisi file ko rename mat karna (sirf folder badal sakte hain).
 */
object GalleryStore {
    // Screen band ho jaaye tab bhi encryption poori hoti hai.
    val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private const val ENC = ".enc"

    @Volatile
    private var masterKey: MasterKey? = null

    private fun key(context: Context): MasterKey =
        masterKey ?: synchronized(this) {
            masterKey ?: MasterKey.Builder(context.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
                .also { masterKey = it }
        }

    private fun encFile(context: Context, file: File): EncryptedFile =
        EncryptedFile.Builder(
            context.applicationContext,
            file,
            key(context),
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
        ).build()

    fun dir(context: Context, profileId: String, hidden: Boolean): File {
        val root = File(context.filesDir, "private_photo_vault")
        val base = if (profileId == "main") root else File(root, profileId)
        val d = if (hidden) File(base, "hidden") else base
        if (!d.exists()) d.mkdirs()
        return d
    }

    fun isVideo(file: File): Boolean = file.name.contains(".mp4")

    fun list(context: Context, profileId: String, hidden: Boolean): List<File> =
        dir(context, profileId, hidden).listFiles()
            ?.filter { it.isFile && it.name.endsWith(ENC) && it.length() > 0L }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    /** Purani (bina encryption wali) photos ko encrypt karke asli file hata deta hai. */
    fun migratePlaintext(context: Context, profileId: String) {
        for (hidden in listOf(false, true)) {
            dir(context, profileId, hidden).listFiles()?.forEach { f ->
                if (f.isFile && !f.name.endsWith(ENC) && f.length() > 0L) {
                    val target = File(f.parentFile, f.name + ENC)
                    try {
                        if (target.exists()) target.delete()
                        encFile(context, target).openFileOutput().use { out ->
                            f.inputStream().use { it.copyTo(out) }
                        }
                        target.setLastModified(f.lastModified())
                        f.delete()
                    } catch (e: Exception) {
                        target.delete()
                    }
                }
            }
        }
    }

    fun newTemp(context: Context, ext: String): File =
        File(context.cacheDir, "cap_${System.currentTimeMillis()}.$ext")

    fun cleanTemp(context: Context) {
        context.cacheDir.listFiles()
            ?.filter { it.name.startsWith("cap_") || it.name.startsWith("play_") }
            ?.forEach { it.delete() }
    }

    /** Camera ki temporary file ko encrypt karke gallery me rakhta hai, phir temporary file hata deta hai. */
    fun savePlainAsync(
        context: Context,
        profileId: String,
        plain: File,
        finalName: String,
        onDone: (Boolean) -> Unit
    ) {
        val app = context.applicationContext
        ioScope.launch {
            val target = File(dir(app, profileId, false), finalName + ENC)
            val ok = try {
                encFile(app, target).openFileOutput().use { out ->
                    plain.inputStream().use { it.copyTo(out) }
                }
                true
            } catch (e: Exception) {
                target.delete()
                false
            }
            plain.delete()
            Handler(Looper.getMainLooper()).post { onDone(ok) }
        }
    }

    /** Phone se chuni hui photos/videos ko seedha encrypt karke import karta hai. Kamyab Uris wapas deta hai. */
    fun importUris(context: Context, profileId: String, uris: List<Uri>): List<Uri> {
        val app = context.applicationContext
        val d = dir(app, profileId, false)
        val done = mutableListOf<Uri>()
        uris.forEach { uri ->
            val video = app.contentResolver.getType(uri)?.startsWith("video") == true
            val name = (if (video) "VID_${UUID.randomUUID()}.mp4" else "VAULT_${UUID.randomUUID()}.jpg") + ENC
            val target = File(d, name)
            try {
                app.contentResolver.openInputStream(uri)?.use { input ->
                    encFile(app, target).openFileOutput().use { out -> input.copyTo(out) }
                    done += uri
                }
            } catch (e: Exception) {
                target.delete()
            }
        }
        return done
    }

    fun move(context: Context, profileId: String, files: List<File>, toHidden: Boolean) {
        val dest = dir(context, profileId, toHidden)
        files.forEach { f ->
            val target = File(dest, f.name) // naam wahi rehna chahiye
            if (target.exists()) return@forEach
            if (!f.renameTo(target)) {
                f.copyTo(target)
                f.delete()
            }
        }
    }

    fun delete(files: List<File>) {
        files.forEach { it.delete() }
    }

    private fun readBytes(context: Context, file: File): ByteArray? = try {
        encFile(context, file).openFileInput().use { it.readBytes() }
    } catch (e: Exception) {
        null
    }

    /** Photo decrypt karke aisa chhota karta hai ki lambi side maxSide se zyada na ho, aur sahi ghumata hai. */
    fun decodeMaxSide(context: Context, file: File, maxSide: Int): ImageBitmap? {
        return try {
            val bytes = readBytes(context, file) ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxSide) sample *= 2

            val bmp = BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }
            ) ?: return null

            val rotation = try {
                when (
                    ExifInterface(ByteArrayInputStream(bytes))
                        .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                ) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } catch (_: Exception) {
                0f
            }

            val result = if (rotation != 0f) {
                Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation) }, true)
            } else {
                bmp
            }
            result.asImageBitmap()
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private val thumbs = LruCache<String, ImageBitmap>(150)

    fun thumb(context: Context, file: File): ImageBitmap? {
        val k = file.absolutePath + file.lastModified()
        thumbs.get(k)?.let { return it }
        val t = decodeMaxSide(context, file, 480) ?: return null
        thumbs.put(k, t)
        return t
    }

    fun clearThumbs() {
        thumbs.evictAll()
    }

    /** Video chalane ke liye thodi der ke liye decrypt karke cache me rakhta hai. */
    fun decryptToCache(context: Context, file: File): File? = try {
        val out = File(context.cacheDir, "play_${System.currentTimeMillis()}.mp4")
        encFile(context, file).openFileInput().use { input ->
            out.outputStream().use { input.copyTo(it) }
        }
        out
    } catch (e: Exception) {
        null
    }
}