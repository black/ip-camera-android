package com.example.ipcamera.camera

import androidx.camera.core.ImageProxy
import java.nio.ByteBuffer
import kotlin.math.sqrt

/** Helpers for reading a coarse brightness grid out of an RGBA_8888 [ImageProxy]. */
object LumaGrid {

    /**
     * Fills [out] (size [gridW] * [gridH]) with the brightness (0..255) of each grid cell.
     * Each cell is the average of 4 sample pixels, which keeps it cheap but not too noisy.
     */
    fun sample(image: ImageProxy, gridW: Int, gridH: Int, out: IntArray) {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val width = image.width
        val height = image.height

        for (gy in 0 until gridH) {
            val y0 = (gy * height) / gridH
            val y1 = minOf(y0 + (height / gridH) / 2, height - 1)
            for (gx in 0 until gridW) {
                val x0 = (gx * width) / gridW
                val x1 = minOf(x0 + (width / gridW) / 2, width - 1)
                out[gy * gridW + gx] = (
                    luma(buffer, y0 * rowStride + x0 * pixelStride) +
                        luma(buffer, y0 * rowStride + x1 * pixelStride) +
                        luma(buffer, y1 * rowStride + x0 * pixelStride) +
                        luma(buffer, y1 * rowStride + x1 * pixelStride)
                    ) shr 2
            }
        }
    }

    /** Mean brightness and standard deviation (a rough measure of detail) of a grid. */
    fun stats(grid: IntArray): FrameStats {
        var sum = 0L
        for (v in grid) sum += v
        val mean = sum.toDouble() / grid.size
        var variance = 0.0
        for (v in grid) {
            val d = v - mean
            variance += d * d
        }
        return FrameStats(mean.toFloat(), sqrt(variance / grid.size).toFloat())
    }

    private fun luma(buffer: ByteBuffer, index: Int): Int {
        val r = buffer.get(index).toInt() and 0xFF
        val g = buffer.get(index + 1).toInt() and 0xFF
        val b = buffer.get(index + 2).toInt() and 0xFF
        return (r * 77 + g * 150 + b * 29) shr 8
    }
}

/** Brightness summary of one frame: [mean] 0..255, [stdDev] ≈ how much detail/contrast it has. */
data class FrameStats(val mean: Float, val stdDev: Float)
