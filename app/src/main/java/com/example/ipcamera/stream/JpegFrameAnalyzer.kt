package com.example.ipcamera.stream

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import java.io.ByteArrayOutputStream

/**
 * CameraX analyzer that turns camera frames into upright JPEGs and hands them to [MjpegServer].
 * Frames are only encoded while at least one browser is connected.
 */
class JpegFrameAnalyzer(
    private val server: MjpegServer,
    private val jpegQuality: Int = 75,
    maxFps: Int = 20,
) : ImageAnalysis.Analyzer {

    private val minFrameIntervalMs = 1000L / maxFps
    private var lastFrameAt = 0L
    private val buffer = ByteArrayOutputStream(256 * 1024)

    override fun analyze(image: ImageProxy) {
        image.use { proxy ->
            if (!server.hasClients) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastFrameAt < minFrameIntervalMs) return
            lastFrameAt = now

            val raw = proxy.toBitmap()
            val rotation = proxy.imageInfo.rotationDegrees
            val bitmap = if (rotation != 0) {
                val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
                    .also { raw.recycle() }
            } else {
                raw
            }

            buffer.reset()
            bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, buffer)
            bitmap.recycle()
            server.pushFrame(buffer.toByteArray())
        }
    }
}
