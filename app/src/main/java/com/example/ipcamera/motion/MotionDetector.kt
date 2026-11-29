package com.example.ipcamera.motion

import androidx.camera.core.ImageProxy
import com.example.ipcamera.camera.LumaGrid
import kotlin.math.abs

/**
 * Lightweight frame-differencing motion detector.
 *
 * Each frame is shrunk to a small grayscale grid, compared with the previous grid, and the share
 * of cells whose brightness changed noticeably is measured. Motion is reported only when that
 * share passes the sensitivity threshold on two checks in a row, which filters out sensor noise.
 */
class MotionDetector {

    enum class Sensitivity(val label: String, val changedFraction: Float) {
        LOW("Low", 0.04f),
        MEDIUM("Medium", 0.015f),
        HIGH("High", 0.005f),
    }

    @Volatile
    var sensitivity: Sensitivity = Sensitivity.MEDIUM

    private var previous: IntArray? = null
    private var current = IntArray(GRID_W * GRID_H)
    private var consecutiveHits = 0
    private var framesSeen = 0

    /** Share of the grid that changed in the last check (0..1), for display/debugging. */
    @Volatile
    var lastChangedFraction = 0f
        private set

    @Volatile
    private var resetRequested = false

    /** Safe to call from any thread; takes effect on the next processed frame. */
    fun reset() {
        resetRequested = true
    }

    /**
     * Analyses an RGBA_8888 frame. Must be called before the [ImageProxy] is closed.
     * Returns true when motion is detected.
     */
    fun process(image: ImageProxy): Boolean {
        if (resetRequested) {
            resetRequested = false
            previous = null
            consecutiveHits = 0
            framesSeen = 0
            lastChangedFraction = 0f
        }
        val grid = current
        LumaGrid.sample(image, GRID_W, GRID_H, grid)

        val prev = previous
        // Swap buffers so the next frame compares against this one.
        current = prev ?: IntArray(GRID_W * GRID_H)
        previous = grid
        framesSeen++

        if (prev == null || framesSeen <= WARMUP_FRAMES) {
            // Let auto-exposure / focus settle after the camera starts.
            consecutiveHits = 0
            return false
        }

        var changed = 0
        for (i in grid.indices) {
            if (abs(grid[i] - prev[i]) > PIXEL_DIFF_THRESHOLD) changed++
        }
        val fraction = changed.toFloat() / grid.size
        lastChangedFraction = fraction

        consecutiveHits = if (fraction >= sensitivity.changedFraction) consecutiveHits + 1 else 0
        return consecutiveHits >= REQUIRED_CONSECUTIVE_HITS
    }

    companion object {
        private const val GRID_W = 80
        private const val GRID_H = 60
        private const val PIXEL_DIFF_THRESHOLD = 28
        private const val REQUIRED_CONSECUTIVE_HITS = 2
        private const val WARMUP_FRAMES = 5
    }
}
