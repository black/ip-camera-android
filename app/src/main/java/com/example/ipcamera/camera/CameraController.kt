package com.example.ipcamera.camera

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.example.ipcamera.motion.MotionMonitor
import com.example.ipcamera.stream.JpegFrameAnalyzer
import com.example.ipcamera.stream.MjpegServer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Binds the camera and keeps it healthy.
 *
 * It watches every frame for a camera that is dark, covered/obstructed (no detail), has stopped
 * delivering frames, or reports a fatal error. When that lasts a couple of seconds and auto-switch
 * is on, it moves to the other camera. The MJPEG server keeps its connections open throughout, so
 * browsers just see a short pause and then frames from the new camera.
 *
 * While running on the non-preferred camera it periodically tries the preferred one again
 * (30 s, then 1, 2, 4… up to 5 min), so it returns once the problem is gone.
 *
 * All methods must be called on the main thread.
 */
class CameraController(
    context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val previewView: PreviewView,
    private val server: MjpegServer,
    private val motion: MotionMonitor,
) {
    enum class Lens(val label: String, val selector: CameraSelector) {
        BACK("Back", CameraSelector.DEFAULT_BACK_CAMERA),
        FRONT("Front", CameraSelector.DEFAULT_FRONT_CAMERA);

        val other: Lens get() = if (this == BACK) FRONT else BACK
    }

    enum class Health(val label: String) {
        STARTING("Starting…"),
        OK("OK"),
        DARK("Too dark"),
        OBSTRUCTED("Covered or blocked"),
        NO_FRAMES("Not sending video"),
        ERROR("Camera error"),
    }

    data class Status(
        val available: List<Lens> = emptyList(),
        val active: Lens? = null,
        val preferred: Lens = Lens.BACK,
        val autoSwitch: Boolean = true,
        val health: Health = Health.STARTING,
        /** Last notable event, e.g. "Back camera covered or blocked – switched to front". */
        val message: String? = null,
    )

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var released = false

    /** Increments on every bind so stats from a previous camera are ignored. */
    private var generation = 0

    @Volatile
    private var lastFrameAt = 0L
    private var boundAt = 0L
    private var wasPaused = false

    private var badKind: Health? = null
    private var badSince = 0L
    private var healthySince = 0L
    private val lensFailedAt = mutableMapOf<Lens, Long>()

    private var retryDelayMs = INITIAL_RETRY_MS
    private var nextRetryAt = 0L
    /** True while trying the preferred camera again after a failover. */
    private var probing = false

    private val tick = object : Runnable {
        override fun run() {
            onTick()
            if (!released) main.postDelayed(this, TICK_MS)
        }
    }

    fun start() {
        val future = ProcessCameraProvider.getInstance(appContext)
        future.addListener({
            if (released) return@addListener
            val p = try {
                future.get()
            } catch (e: Exception) {
                Log.e(TAG, "Camera provider unavailable", e)
                _status.update { it.copy(health = Health.ERROR, message = "Camera unavailable") }
                return@addListener
            }
            provider = p
            val available = Lens.entries.filter { lens ->
                try {
                    p.hasCamera(lens.selector)
                } catch (_: Exception) {
                    false
                }
            }
            val preferred = if (_status.value.preferred in available) {
                _status.value.preferred
            } else {
                available.firstOrNull() ?: Lens.BACK
            }
            _status.update { it.copy(available = available, preferred = preferred) }
            if (available.isEmpty()) {
                _status.update { it.copy(health = Health.ERROR, message = "No camera found") }
                return@addListener
            }
            bind(preferred)
            main.postDelayed(tick, TICK_MS)
        }, ContextCompat.getMainExecutor(appContext))
    }

    fun release() {
        released = true
        main.removeCallbacksAndMessages(null)
        camera?.cameraInfo?.cameraState?.removeObservers(lifecycleOwner)
        provider?.unbindAll()
        analysisExecutor.shutdown()
    }

    /** User picked a camera: make it preferred and switch to it now. */
    fun selectLens(lens: Lens) {
        if (lens !in _status.value.available) return
        probing = false
        retryDelayMs = INITIAL_RETRY_MS
        lensFailedAt.remove(lens)
        _status.update { it.copy(preferred = lens, message = null) }
        if (_status.value.active != lens) bind(lens)
    }

    fun setAutoSwitch(enabled: Boolean) {
        retryDelayMs = INITIAL_RETRY_MS
        nextRetryAt = SystemClock.elapsedRealtime() + retryDelayMs
        _status.update { it.copy(autoSwitch = enabled) }
    }

    // ---------------------------------------------------------------------------------------

    private fun bind(lens: Lens): Boolean {
        val p = provider ?: return false
        generation++
        val gen = generation

        camera?.cameraInfo?.cameraState?.removeObservers(lifecycleOwner)
        camera = null

        val preview = Preview.Builder().build().also {
            it.surfaceProvider = previewView.surfaceProvider
        }
        val analyzer = JpegFrameAnalyzer(server, motion) { stats ->
            lastFrameAt = SystemClock.elapsedRealtime()
            if (stats != null) main.post { onStats(gen, stats) }
        }
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(1280, 720),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                        )
                    )
                    .build()
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .build()
            .also { it.setAnalyzer(analysisExecutor, analyzer) }

        val now = SystemClock.elapsedRealtime()
        boundAt = now
        lastFrameAt = now
        badKind = null
        healthySince = 0L
        motion.resetDetector()
        _status.update { it.copy(active = lens, health = Health.STARTING) }

        return try {
            p.unbindAll()
            val cam = p.bindToLifecycle(lifecycleOwner, lens.selector, preview, analysis)
            camera = cam
            cam.cameraInfo.cameraState.observe(lifecycleOwner) { state ->
                if (gen != generation) return@observe
                val error = state.error ?: return@observe
                Log.w(TAG, "${lens.label} camera error ${error.code} (${error.type})")
                if (error.type == CameraState.ErrorType.CRITICAL) {
                    handleFailure(Health.ERROR)
                }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to bind ${lens.label} camera", e)
            _status.update { it.copy(health = Health.ERROR) }
            main.post { if (gen == generation) handleFailure(Health.ERROR) }
            false
        }
    }

    private fun onStats(gen: Int, stats: FrameStats) {
        if (gen != generation || released) return
        val now = SystemClock.elapsedRealtime()
        if (now - boundAt < WARMUP_MS) return // let exposure settle

        val kind = when {
            stats.mean < DARK_MEAN -> Health.DARK
            stats.stdDev < OBSTRUCTED_STD_DEV -> Health.OBSTRUCTED
            else -> null
        }

        if (kind == null) {
            if (badKind != null || healthySince == 0L) healthySince = now
            badKind = null
            if (_status.value.health != Health.OK) _status.update { it.copy(health = Health.OK) }
            if (probing && now - healthySince >= PROBE_CONFIRM_MS) {
                // Preferred camera is fine again.
                probing = false
                retryDelayMs = INITIAL_RETRY_MS
                val active = _status.value.active
                lensFailedAt.remove(active)
                _status.update { it.copy(message = "${active?.label} camera OK again – switched back") }
            }
            return
        }

        if (badKind != kind) {
            badKind = kind
            badSince = now
            healthySince = 0L
        }
        _status.update { it.copy(health = kind) }
        val needed = if (probing) PROBE_BAD_MS else BAD_FOR_MS
        if (now - badSince >= needed) handleFailure(kind)
    }

    private fun onTick() {
        if (released || provider == null) return
        val now = SystemClock.elapsedRealtime()

        // CameraX closes the camera while the app is in the background; don't treat that as a failure.
        if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            wasPaused = true
            return
        }
        if (wasPaused) {
            wasPaused = false
            boundAt = now
            lastFrameAt = now
            return
        }

        if (now - boundAt >= WARMUP_MS && now - lastFrameAt >= NO_FRAMES_MS) {
            _status.update { it.copy(health = Health.NO_FRAMES) }
            handleFailure(Health.NO_FRAMES)
            return
        }

        // Running on the backup camera: periodically try the preferred one again.
        val s = _status.value
        if (s.autoSwitch && s.active != null && s.active != s.preferred &&
            s.preferred in s.available && now >= nextRetryAt
        ) {
            probing = true
            _status.update { it.copy(message = "Checking ${s.preferred.label.lowercase()} camera again…") }
            bind(s.preferred)
        }
    }

    /** The active camera is unusable: switch to the other one if that makes sense. */
    private fun handleFailure(kind: Health) {
        val s = _status.value
        val active = s.active ?: return
        val now = SystemClock.elapsedRealtime()
        lensFailedAt[active] = now
        badKind = null

        val wasProbe = probing
        probing = false
        if (wasProbe) {
            // Preferred camera is still bad: wait longer before the next try.
            retryDelayMs = (retryDelayMs * 2).coerceAtMost(MAX_RETRY_MS)
        }

        val reason = describe(active, kind)
        if (!s.autoSwitch) {
            _status.update { it.copy(message = reason) }
            if (kind == Health.NO_FRAMES || kind == Health.ERROR) rebindLater(active)
            return
        }

        val target = active.other
        // Within the current retry window: avoids flip-flopping when both cameras are bad,
        // and the window grows each time a retry fails.
        val targetFailedRecently = lensFailedAt[target]?.let { now - it < retryDelayMs } ?: false
        when {
            target !in s.available -> {
                _status.update { it.copy(message = "$reason – no other camera to switch to") }
                if (kind == Health.NO_FRAMES || kind == Health.ERROR) rebindLater(active)
            }
            targetFailedRecently && !wasProbe -> {
                // Both cameras look bad (e.g. dark room). Stay put instead of flip-flopping.
                _status.update { it.copy(message = "Both cameras look blocked or dark") }
                if (kind == Health.NO_FRAMES || kind == Health.ERROR) rebindLater(active)
            }
            else -> {
                nextRetryAt = now + retryDelayMs
                _status.update {
                    it.copy(message = "$reason – switched to ${target.label.lowercase()} camera")
                }
                Log.i(TAG, "Failover ${active.label} -> ${target.label}: $kind")
                bind(target)
            }
        }
    }

    /** Try reopening the same camera after a short wait (used when there's nowhere to switch). */
    private fun rebindLater(lens: Lens) {
        val gen = generation
        main.postDelayed({
            if (!released && gen == generation) bind(lens)
        }, REBIND_DELAY_MS)
    }

    private fun describe(lens: Lens, kind: Health): String = "${lens.label} camera " + when (kind) {
        Health.DARK -> "went dark"
        Health.OBSTRUCTED -> "covered or blocked"
        Health.NO_FRAMES -> "stopped sending video"
        Health.ERROR -> "failed"
        else -> kind.label.lowercase()
    }

    companion object {
        private const val TAG = "CameraController"

        /** Average brightness (0..255) below this counts as dark. */
        private const val DARK_MEAN = 22f
        /** Brightness spread below this means a flat, featureless image (lens covered/blocked). */
        private const val OBSTRUCTED_STD_DEV = 6f

        private const val TICK_MS = 500L
        private const val WARMUP_MS = 2_000L
        private const val BAD_FOR_MS = 2_500L
        private const val PROBE_BAD_MS = 1_500L
        private const val PROBE_CONFIRM_MS = 5_000L
        private const val NO_FRAMES_MS = 3_000L
        private const val REBIND_DELAY_MS = 5_000L
        private const val INITIAL_RETRY_MS = 30_000L
        private const val MAX_RETRY_MS = 5 * 60_000L
    }
}
