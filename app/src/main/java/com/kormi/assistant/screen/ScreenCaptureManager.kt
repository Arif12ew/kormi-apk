package com.kormi.assistant.screen

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.kormi.assistant.core.ExecutionController
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

object ScreenCaptureManager {
    private var mediaProjection: MediaProjection? = null
    private var pendingCallback: ((Boolean) -> Unit)? = null

    fun hasActiveProjection(): Boolean = mediaProjection != null

    fun requestPermission(context: Context, onResult: (Boolean) -> Unit) {
        if (mediaProjection != null) {
            onResult(true)
            return
        }
        pendingCallback = onResult
        val intent = Intent(context, ScreenCaptureActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    internal fun onProjectionResult(context: Context, resultCode: Int, data: Intent?) {
        if (resultCode != Activity.RESULT_OK || data == null) {
            val cb = pendingCallback
            pendingCallback = null
            cb?.invoke(false)
            return
        }
        val svcIntent = Intent(context, ScreenCaptureService::class.java).apply {
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenCaptureService.EXTRA_DATA, data)
        }
        androidx.core.content.ContextCompat.startForegroundService(context, svcIntent)
    }

    internal fun activateProjectionFromService(context: Context, resultCode: Int, data: Intent?) {
        val cb = pendingCallback
        pendingCallback = null
        if (resultCode != Activity.RESULT_OK || data == null) {
            cb?.invoke(false)
            return
        }
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mgr.getMediaProjection(resultCode, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                mediaProjection = null
            }
        }, Handler(Looper.getMainLooper()))
        mediaProjection = projection
        cb?.invoke(projection != null)
    }

    fun release() {
        try {
            mediaProjection?.stop()
        } catch (_: Exception) {
        }
        mediaProjection = null
    }

    suspend fun captureScreenBase64(context: Context): String? {
        val proj = mediaProjection ?: return null
        if (ExecutionController.isCancelled()) return null

        val metrics = context.resources.displayMetrics
        val width = metrics.widthPixels.coerceAtMost(1080)
        val height = ((metrics.heightPixels.toFloat() / metrics.widthPixels) * width).toInt().coerceAtLeast(1)
        val density = metrics.densityDpi

        return suspendCancellableCoroutine { cont ->
            val handler = Handler(Looper.getMainLooper())
            val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
            var virtualDisplay: VirtualDisplay? = null
            var finished = false

            fun cleanup() {
                try {
                    virtualDisplay?.release()
                } catch (_: Exception) {
                }
                try {
                    reader.close()
                } catch (_: Exception) {
                }
            }

            reader.setOnImageAvailableListener({ imgReader ->
                if (finished) return@setOnImageAvailableListener
                val image = imgReader.acquireLatestImage() ?: return@setOnImageAvailableListener
                finished = true
                try {
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * width
                    val fullBitmap = Bitmap.createBitmap(
                        width + rowPadding / pixelStride,
                        height,
                        Bitmap.Config.ARGB_8888
                    )
                    fullBitmap.copyPixelsFromBuffer(buffer)
                    val cropped = Bitmap.createBitmap(fullBitmap, 0, 0, width, height)
                    fullBitmap.recycle()

                    val baos = ByteArrayOutputStream()
                    cropped.compress(Bitmap.CompressFormat.JPEG, 76, baos)
                    cropped.recycle()
                    val encoded = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
                    cleanup()
                    if (cont.isActive) cont.resume(encoded)
                } catch (_: Exception) {
                    cleanup()
                    if (cont.isActive) cont.resume(null)
                } finally {
                    image.close()
                }
            }, handler)

            virtualDisplay = proj.createVirtualDisplay(
                "KormiScreenCapture",
                width,
                height,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )

            handler.postDelayed({
                if (!finished) {
                    finished = true
                    cleanup()
                    if (cont.isActive) cont.resume(null)
                }
            }, 3500)

            cont.invokeOnCancellation {
                finished = true
                cleanup()
            }
        }
    }
}
