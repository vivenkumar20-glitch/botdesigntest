package com.vaultguard.applocker.core.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.vaultguard.applocker.core.crypto.KeystoreCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import kotlin.coroutines.resume

/**
 * Silent CameraX front-camera intruder capture (no Preview use case).
 * Writes AES-256-GCM encrypted JPEGs to app-private filesDir/intruders/.
 */
class SelfieCaptureManager(
    private val context: Context,
    private val cryptoManager: KeystoreCryptoManager
) {
    private val captureExecutor = Executors.newSingleThreadExecutor()

    private val intruderDir: File
        get() = File(context.filesDir, "intruders").apply { mkdirs() }

    suspend fun captureEncryptedSelfie(lifecycleOwner: LifecycleOwner): String? {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPermission) return null

        val cameraProvider = withContext(Dispatchers.Main) {
            awaitCameraProvider()
        } ?: return null

        val selector = CameraSelector.DEFAULT_FRONT_CAMERA
        val hasFront = withContext(Dispatchers.Main) {
            runCatching { cameraProvider.hasCamera(selector) }.getOrDefault(false)
        }
        if (!hasFront) return null

        val imageCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()

        val jpegBytes = try {
            withContext(Dispatchers.Main) {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, imageCapture)
            }
            captureBytes(imageCapture)
        } catch (_: Exception) {
            null
        } finally {
            withContext(Dispatchers.Main) {
                runCatching { cameraProvider.unbind(imageCapture) }
            }
        } ?: return null

        return withContext(Dispatchers.IO) {
            val targetFile = File(intruderDir, "intruder_${System.currentTimeMillis()}.enc")
            try {
                cryptoManager.writeEncryptedFile(targetFile, jpegBytes)
                targetFile.absolutePath
            } catch (_: Exception) {
                null
            } finally {
                jpegBytes.fill(0)
            }
        }
    }

    private suspend fun awaitCameraProvider(): ProcessCameraProvider? =
        suspendCancellableCoroutine { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener(
                {
                    if (cont.isActive) {
                        val provider = runCatching { future.get() }.getOrNull()
                        cont.resume(provider)
                    }
                },
                ContextCompat.getMainExecutor(context)
            )
        }

    private suspend fun captureBytes(imageCapture: ImageCapture): ByteArray? =
        suspendCancellableCoroutine { cont ->
            imageCapture.takePicture(
                captureExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val bytes = try {
                            imageProxyToRotatedJpeg(image)
                        } catch (_: Exception) {
                            null
                        } finally {
                            image.close()
                        }
                        if (cont.isActive) cont.resume(bytes)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            )
        }

    private fun imageProxyToRotatedJpeg(image: ImageProxy): ByteArray? {
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer
        val raw = ByteArray(buffer.remaining())
        buffer.get(raw)
        val decoded = BitmapFactory.decodeByteArray(raw, 0, raw.size)
        raw.fill(0)
        if (decoded == null) return null

        val rotation = image.imageInfo.rotationDegrees.toFloat()
        val matrix = Matrix().apply {
            if (rotation != 0f) postRotate(rotation)
            // Mirror front-facing capture naturally.
            postScale(-1f, 1f)
        }
        val transformed = Bitmap.createBitmap(
            decoded, 0, 0, decoded.width, decoded.height, matrix, true
        )
        if (transformed !== decoded) decoded.recycle()

        val output = ByteArrayOutputStream()
        transformed.compress(Bitmap.CompressFormat.JPEG, 78, output)
        transformed.recycle()
        return output.toByteArray()
    }
}
