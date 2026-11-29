package com.example.ipcamera.motion

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Owns motion-detection settings and state, and saves a JPEG each time motion is detected
 * (at most once per [cooldownMs] while motion continues).
 *
 * Photos go to the phone gallery under Pictures/IPCamera (Android 10+), or to the app's own
 * Pictures folder on older versions so no storage permission is needed.
 */
class MotionMonitor(context: Context) {

    data class State(
        val enabled: Boolean = false,
        val sensitivity: MotionDetector.Sensitivity = MotionDetector.Sensitivity.MEDIUM,
        /** True for a few seconds after the last detected motion. */
        val motionNow: Boolean = false,
        val lastMotionAt: Long? = null,
        val savedCount: Int = 0,
        val lastSavedName: String? = null,
    )

    private val appContext = context.applicationContext
    private val detector = MotionDetector()
    private val saveExecutor = Executors.newSingleThreadExecutor()

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    val isEnabled: Boolean get() = _state.value.enabled

    var cooldownMs = 3_000L
    private var lastSavedAt = 0L
    private var lastMotionElapsed = 0L
    private var lastCheckAt = 0L

    fun setEnabled(enabled: Boolean) {
        if (enabled) detector.reset()
        _state.update { it.copy(enabled = enabled, motionNow = false) }
    }

    /** Forget the previous frame, e.g. after switching cameras, so the new view isn't "motion". */
    fun resetDetector() {
        detector.reset()
    }

    fun setSensitivity(sensitivity: MotionDetector.Sensitivity) {
        detector.sensitivity = sensitivity
        _state.update { it.copy(sensitivity = sensitivity) }
    }

    /** Throttles detection to ~[CHECKS_PER_SECOND]; returns true if this frame should be checked. */
    fun shouldCheck(now: Long = SystemClock.elapsedRealtime()): Boolean {
        if (!isEnabled) return false
        if (now - lastCheckAt < 1000L / CHECKS_PER_SECOND) return false
        lastCheckAt = now
        return true
    }

    /**
     * Runs detection on the analysis thread. Returns true when a frame should be saved now
     * (motion detected and the cooldown has passed); the caller then passes the JPEG to [save].
     */
    fun detect(image: androidx.camera.core.ImageProxy): Boolean {
        val now = SystemClock.elapsedRealtime()
        val motion = detector.process(image)
        if (motion) {
            lastMotionElapsed = now
            _state.update { it.copy(motionNow = true, lastMotionAt = System.currentTimeMillis()) }
        } else if (_state.value.motionNow && now - lastMotionElapsed > MOTION_HOLD_MS) {
            _state.update { it.copy(motionNow = false) }
        }
        if (motion && now - lastSavedAt >= cooldownMs) {
            lastSavedAt = now
            return true
        }
        return false
    }

    fun save(jpeg: ByteArray) {
        saveExecutor.execute {
            val name = "motion_" +
                SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".jpg"
            try {
                writeJpeg(name, jpeg)
                _state.update { it.copy(savedCount = it.savedCount + 1, lastSavedName = name) }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save $name", e)
            }
        }
    }

    private fun writeJpeg(name: String, jpeg: ByteArray) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appContext.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore insert returned null")
            try {
                resolver.openOutputStream(uri)?.use { it.write(jpeg) }
                    ?: error("Could not open output stream")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
        } else {
            val dir = File(appContext.getExternalFilesDir(Environment.DIRECTORY_PICTURES), ALBUM)
            dir.mkdirs()
            File(dir, name).writeBytes(jpeg)
        }
    }

    fun shutdown() {
        saveExecutor.shutdown()
    }

    companion object {
        const val ALBUM = "IPCamera"
        private const val TAG = "MotionMonitor"
        private const val CHECKS_PER_SECOND = 5
        private const val MOTION_HOLD_MS = 2_000L
    }
}
