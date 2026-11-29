package com.example.ipcamera.stream

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.ipcamera.camera.FrameStats
import com.example.ipcamera.camera.LumaGrid
import com.example.ipcamera.motion.MotionMonitor
import java.io.ByteArrayOutputStream

/**
 * CameraX analyzer that runs motion detection and turns camera frames into upright JPEGs.
 * JPEGs go to [MjpegServer] while a browser is connected, and to [MotionMonitor] when motion
 * should be saved. Frames are only encoded when one of those needs them.
 *
 * [onFrame] is called on the analysis thread for every frame, with brightness stats a few times
 * per second (null otherwise), so the camera health check can spot dark/covered/dead cameras.
 */
class JpegFrameAnalyzer(
    private val server: MjpegServer,
    private val motion: MotionMonitor,
    private val jpegQuality: Int = 75,
    private val saveQuality: Int = 90,
    maxFps: Int = 20,
    private val onFrame: (FrameStats?) -> Unit = {},
) : ImageAnalysis.Analyzer {

    private val healthGrid = IntArray(HEALTH_GRID_W * HEALTH_GRID_H)
    private var lastHealthAt = 0L

    private val minFrameIntervalMs = 1000L / maxFps
    private var lastFrameAt = 0L
    private val buffer = ByteArrayOutputStream(256 * 1024)

    override fun analyze(image: ImageProxy) {
        image.use { proxy ->
            val now = SystemClock.elapsedRealtime()

            var stats: FrameStats? = null
            if (now - lastHealthAt >= HEALTH_INTERVAL_MS) {
                lastHealthAt = now
                LumaGrid.sample(proxy, HEALTH_GRID_W, HEALTH_GRID_H, healthGrid)
                stats = LumaGrid.stats(healthGrid)
            }
            onFrame(stats)

            val saveMotion = motion.shouldCheck(now) && motion.detect(proxy)
            val stream = server.hasClients && now - lastFrameAt >= minFrameIntervalMs
            if (!saveMotion && !stream) return
            if (stream) lastFrameAt = now

            val bitmap = uprightBitmap(proxy)
            if (saveMotion) {
                motion.save(encode(bitmap, saveQuality))
            }
            if (stream) {
                server.pushFrame(encode(bitmap, jpegQuality))
            }
            bitmap.recycle()
        }
    }

    private fun uprightBitmap(proxy: ImageProxy): Bitmap {
        val raw = proxy.toBitmap()
        val rotation = proxy.imageInfo.rotationDegrees
        if (rotation == 0) return raw
        val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            .also { raw.recycle() }
    }

    private fun encode(bitmap: Bitmap, quality: Int): ByteArray {
        buffer.reset()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, buffer)
        return buffer.toByteArray()
    }

    private companion object {
        const val HEALTH_GRID_W = 32
        const val HEALTH_GRID_H = 24
        const val HEALTH_INTERVAL_MS = 250L
    }
}
