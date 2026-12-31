package com.lucky.multilock

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.*
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object IntruderCameraManager {

    fun captureIntruderSelfie(context: Context) {
        val appContext = context.applicationContext
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val cameraThread = HandlerThread("IntruderCameraThread").apply { start() }
        val backgroundHandler = Handler(cameraThread.looper)

        backgroundHandler.post {
            try {
                val manager = appContext.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                val frontCameraId = manager.cameraIdList.firstOrNull { id ->
                    val chars = manager.getCameraCharacteristics(id)
                    chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT
                } ?: return@post

                val imageReader = ImageReader.newInstance(640, 480, ImageFormat.JPEG, 1)
                imageReader.setOnImageAvailableListener({ reader ->
                    val image = reader.acquireLatestImage()
                    if (image != null) {
                        try {
                            val buffer = image.planes[0].buffer
                            val bytes = ByteArray(buffer.remaining())
                            buffer.get(bytes)
                            savePhotoToPrivateStorage(appContext, bytes)
                        } finally {
                            image.close()
                        }
                    }
                }, backgroundHandler)

                manager.openCamera(frontCameraId, object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        try {
                            val captureBuilder = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                addTarget(imageReader.surface)
                                set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
                                set(CaptureRequest.JPEG_ORIENTATION, 270)
                            }

                            @Suppress("DEPRECATION")
                            camera.createCaptureSession(
                                listOf(imageReader.surface),
                                object : CameraCaptureSession.StateCallback() {
                                    override fun onConfigured(session: CameraCaptureSession) {
                                        try {
                                            session.capture(
                                                captureBuilder.build(),
                                                object : CameraCaptureSession.CaptureCallback() {
                                                    override fun onCaptureCompleted(
                                                        session: CameraCaptureSession,
                                                        request: CaptureRequest,
                                                        result: TotalCaptureResult
                                                    ) {
                                                        camera.close()
                                                        imageReader.close()
                                                        cameraThread.quitSafely()
                                                    }
                                                },
                                                backgroundHandler
                                            )
                                        } catch (_: Exception) {
                                            camera.close()
                                            imageReader.close()
                                            cameraThread.quitSafely()
                                        }
                                    }

                                    override fun onConfigureFailed(session: CameraCaptureSession) {
                                        camera.close()
                                        imageReader.close()
                                        cameraThread.quitSafely()
                                    }
                                },
                                backgroundHandler
                            )
                        } catch (_: Exception) {
                            camera.close()
                            imageReader.close()
                            cameraThread.quitSafely()
                        }
                    }

                    override fun onDisconnected(camera: CameraDevice) {
                        camera.close()
                        imageReader.close()
                        cameraThread.quitSafely()
                    }

                    override fun onError(camera: CameraDevice, error: Int) {
                        camera.close()
                        imageReader.close()
                        cameraThread.quitSafely()
                    }
                }, backgroundHandler)
            } catch (_: Exception) {
                cameraThread.quitSafely()
            }
        }
    }

    private fun savePhotoToPrivateStorage(context: Context, jpegBytes: ByteArray) {
        val dir = File(context.filesDir, "intruders")
        if (!dir.exists()) dir.mkdirs()

        val timestamp = SimpleDateFormat("dd_MMM_yyyy_hh_mm_ss_a", Locale.getDefault()).format(Date())
        val photoFile = File(dir, "INTRUDER_$timestamp.jpg")
        FileOutputStream(photoFile).use { out ->
            out.write(jpegBytes)
        }
    }

    fun getIntruderPhotos(context: Context): List<File> {
        val dir = File(context.filesDir, "intruders")
        if (!dir.exists()) return emptyList()
        return dir.listFiles()?.sortedByDescending { it.lastModified() } ?: emptyList()
    }

    fun clearAllPhotos(context: Context) {
        val dir = File(context.filesDir, "intruders")
        dir.listFiles()?.forEach { it.delete() }
    }
}

