package com.example.ipcamera.ui

import android.widget.Toast
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MotionPhotosOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ipcamera.camera.CameraController
import com.example.ipcamera.motion.MotionDetector
import com.example.ipcamera.motion.MotionGallery
import com.example.ipcamera.motion.MotionMonitor
import com.example.ipcamera.stream.MjpegServer
import com.example.ipcamera.stream.NetworkUtils
import kotlinx.coroutines.delay

private val Scrim = Color(0x99000000)
private val Live = Color(0xFFE5484D)
private val Accent = Color(0xFFFFB86B)
private val MutedText = Color(0xFFB4B4B8)

/** A short message shown at the top of the screen; [id] restarts the timer for repeated text. */
private data class Notice(val text: String, val id: Long = System.nanoTime())

@Composable
fun CameraStreamScreen(server: MjpegServer, motion: MotionMonitor) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current
    val clipboard = LocalClipboardManager.current

    var streaming by remember { mutableStateOf(server.isRunning) }
    var ipAddresses by remember { mutableStateOf(NetworkUtils.localIpv4Addresses()) }
    val clients by server.clientCount.collectAsState()
    val motionState by motion.state.collectAsState()
    val gallery = remember { MotionGallery(context) }
    var showGallery by remember { mutableStateOf(false) }

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    // Binds the camera and fails over to the other one if it goes dark, is covered or dies.
    val controller = remember(lifecycleOwner) {
        CameraController(context, lifecycleOwner, previewView, server, motion)
    }
    DisposableEffect(controller) {
        controller.start()
        onDispose { controller.release() }
    }
    val cameraStatus by controller.status.collectAsState()

    var notice by remember { mutableStateOf<Notice?>(null) }
    LaunchedEffect(cameraStatus.message) {
        cameraStatus.message?.let { notice = Notice(it) }
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(4_000)
            notice = null
        }
    }

    // Keep the screen on while streaming or watching for motion so the camera keeps running.
    val keepAwake = streaming || motionState.enabled
    DisposableEffect(keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }

    val url = ipAddresses.firstOrNull()?.let { "http://$it:${MjpegServer.DEFAULT_PORT}" }

    fun toggleStreaming() {
        if (streaming) {
            server.stop()
            streaming = false
            notice = Notice("Streaming stopped")
        } else {
            try {
                server.start()
                streaming = true
                ipAddresses = NetworkUtils.localIpv4Addresses()
                notice = Notice("Streaming started")
            } catch (e: Exception) {
                Toast.makeText(context, "Could not start server: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        // ---- Top: status on the left, quick toggles on the right ----
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            StatusPill(streaming, clients, cameraStatus)
            Spacer(Modifier.weight(1f))
            ToggleIcon(
                icon = Icons.Filled.Autorenew,
                checked = cameraStatus.autoSwitch,
                description = "Auto-switch camera",
                onToggle = {
                    controller.setAutoSwitch(it)
                    notice = Notice(if (it) "Auto camera switch on" else "Auto camera switch off")
                }
            )
            Spacer(Modifier.width(8.dp))
            ToggleIcon(
                icon = Icons.Filled.MotionPhotosOn,
                checked = motionState.enabled,
                description = "Motion detection",
                onToggle = {
                    motion.setEnabled(it)
                    notice = Notice(if (it) "Motion detection on" else "Motion detection off")
                }
            )
        }

        // ---- Under the top bar: motion badge and notices ----
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 72.dp, start = 16.dp, end = 16.dp)
        ) {
            if (motionState.enabled && motionState.motionNow) MotionBadge()
            notice?.let { NoticePill(it.text) }
        }

        // ---- Bottom: address, sensitivity, main controls ----
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 20.dp)
        ) {
            if (motionState.enabled) {
                SensitivitySelector(motionState.sensitivity, motion::setSensitivity)
            }

            AddressPill(
                url = url,
                onCopy = {
                    url?.let {
                        clipboard.setText(AnnotatedString(it))
                        notice = Notice("Address copied")
                    }
                },
                onRefresh = {
                    ipAddresses = NetworkUtils.localIpv4Addresses()
                    notice = Notice(if (ipAddresses.isEmpty()) "No network found" else "Address updated")
                }
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth()
            ) {
                RoundIconButton(
                    icon = Icons.Filled.PhotoLibrary,
                    description = "Motion photos",
                    badge = motionState.savedCount.takeIf { it > 0 },
                    onClick = { showGallery = true }
                )
                StreamButton(streaming = streaming, onClick = ::toggleStreaming)
                RoundIconButton(
                    icon = Icons.Filled.Cameraswitch,
                    description = "Switch camera",
                    enabled = cameraStatus.available.size > 1,
                    onClick = { cameraStatus.active?.let { controller.selectLens(it.other) } }
                )
            }
        }

        // Drawn on top of the camera so streaming and motion detection keep running.
        if (showGallery) {
            GalleryScreen(
                gallery = gallery,
                refreshKey = motionState.savedCount,
                onClose = { showGallery = false },
            )
        }
    }
}

@Composable
private fun StatusPill(streaming: Boolean, clients: Int, camera: CameraController.Status) {
    val problem = camera.health != CameraController.Health.OK &&
        camera.health != CameraController.Health.STARTING
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(Scrim)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Box(
            Modifier
                .size(8.dp)
                .background(if (streaming) Live else Color(0xFF8A8A90), CircleShape)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            if (streaming) "LIVE" else "OFF",
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold
        )
        if (streaming) {
            Spacer(Modifier.width(10.dp))
            Icon(Icons.Filled.Visibility, "Viewers", tint = Color.White, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("$clients", color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
        if (problem) {
            Spacer(Modifier.width(10.dp))
            Icon(
                Icons.Filled.Warning,
                contentDescription = "${camera.active?.label} camera: ${camera.health.label}",
                tint = Accent,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun ToggleIcon(
    icon: ImageVector,
    checked: Boolean,
    description: String,
    onToggle: (Boolean) -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (checked) Accent else Scrim)
            .clickable(role = Role.Switch) { onToggle(!checked) }
            .semantics { contentDescription = "$description ${if (checked) "on" else "off"}" }
    ) {
        Icon(icon, contentDescription = null, tint = if (checked) Color(0xFF2A1A05) else Color.White)
    }
}

@Composable
private fun RoundIconButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    badge: Int? = null,
    size: Dp = 52.dp,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Scrim)
    ) {
        IconButton(onClick = onClick, enabled = enabled) {
            BadgedBox(badge = {
                if (badge != null) Badge { Text(if (badge > 99) "99+" else "$badge") }
            }) {
                Icon(
                    icon,
                    contentDescription = description,
                    tint = if (enabled) Color.White else Color(0x66FFFFFF)
                )
            }
        }
    }
}

/** Big shutter-style button: white ring with a camera icon when off, red with stop when live. */
@Composable
private fun StreamButton(streaming: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(76.dp)
            .border(4.dp, Color.White, CircleShape)
            .padding(7.dp)
            .clip(CircleShape)
            .background(if (streaming) Live else Color.White)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = if (streaming) "Stop streaming" else "Start streaming" }
    ) {
        Icon(
            if (streaming) Icons.Filled.Stop else Icons.Filled.Videocam,
            contentDescription = null,
            tint = if (streaming) Color.White else Color(0xFF111114),
            modifier = Modifier.size(30.dp)
        )
    }
}

@Composable
private fun AddressPill(url: String?, onCopy: () -> Unit, onRefresh: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .widthIn(max = 420.dp)
            .clip(CircleShape)
            .background(Scrim)
            .padding(start = 16.dp, end = 4.dp)
            .height(48.dp)
    ) {
        Icon(
            if (url != null) Icons.Filled.Link else Icons.Filled.WifiOff,
            contentDescription = null,
            tint = if (url != null) MutedText else Accent,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(8.dp))
        SelectionContainer(Modifier.weight(1f, fill = false)) {
            Text(
                text = url ?: "Connect to Wi‑Fi or hotspot",
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (url != null) {
            IconButton(onClick = onCopy) {
                Icon(Icons.Filled.ContentCopy, "Copy address", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        } else {
            Spacer(Modifier.width(8.dp))
        }
        IconButton(onClick = onRefresh) {
            Icon(Icons.Filled.Refresh, "Refresh address", tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
private fun SensitivitySelector(
    selected: MotionDetector.Sensitivity,
    onSelect: (MotionDetector.Sensitivity) -> Unit,
) {
    val options = MotionDetector.Sensitivity.entries
    SingleChoiceSegmentedButtonRow(
        Modifier
            .width(260.dp)
            .clip(CircleShape)
            .background(Scrim)
    ) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = selected == option,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                icon = {},
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = Accent,
                    activeContentColor = Color(0xFF2A1A05),
                    inactiveContainerColor = Color.Transparent,
                    inactiveContentColor = Color.White,
                ),
                label = { Text(option.label, style = MaterialTheme.typography.labelMedium) }
            )
        }
    }
}

@Composable
private fun MotionBadge() {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(CircleShape)
            .background(Color(0xE6E5484D))
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Icon(Icons.Filled.MotionPhotosOn, null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text("Motion", color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun NoticePill(text: String) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier
            .clip(MaterialTheme.shapes.extraLarge)
            .background(Color(0xE6202024))
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}
