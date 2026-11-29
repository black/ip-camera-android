package com.example.ipcamera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Size
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ipcamera.motion.MotionDetector
import com.example.ipcamera.motion.MotionMonitor
import com.example.ipcamera.stream.JpegFrameAnalyzer
import com.example.ipcamera.stream.MjpegServer
import com.example.ipcamera.stream.NetworkUtils
import com.example.ipcamera.ui.theme.IPCameraTheme
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {

    // Lives as long as the activity; orientation changes don't recreate it (see manifest).
    private val server = MjpegServer(MjpegServer.DEFAULT_PORT)
    private val motion by lazy { MotionMonitor(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            IPCameraTheme {
                IpCameraApp(server, motion)
            }
        }
    }

    override fun onDestroy() {
        server.stop()
        motion.shutdown()
        super.onDestroy()
    }
}

@Composable
fun IpCameraApp(server: MjpegServer, motion: MotionMonitor) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasPermission) launcher.launch(Manifest.permission.CAMERA)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (hasPermission) {
            CameraStreamScreen(server, motion)
        } else {
            PermissionScreen(onRequest = { launcher.launch(Manifest.permission.CAMERA) })
        }
    }
}

@Composable
private fun PermissionScreen(onRequest: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "Camera access is needed to stream video.",
            color = Color.White,
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.size(16.dp))
        Button(onClick = onRequest) { Text("Grant camera permission") }
    }
}

@Composable
private fun CameraStreamScreen(server: MjpegServer, motion: MotionMonitor) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current

    var streaming by remember { mutableStateOf(server.isRunning) }
    var ipAddresses by remember { mutableStateOf(NetworkUtils.localIpv4Addresses()) }
    val clients by server.clientCount.collectAsState()
    val motionState by motion.state.collectAsState()

    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }

    // Bind the back camera: one use case for the on-screen preview, one for the network stream.
    DisposableEffect(lifecycleOwner) {
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val providerFuture = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null

        providerFuture.addListener({
            val cameraProvider = providerFuture.get()
            provider = cameraProvider

            val preview = Preview.Builder().build().also {
                it.surfaceProvider = previewView.surfaceProvider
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
                .also { it.setAnalyzer(analysisExecutor, JpegFrameAnalyzer(server, motion)) }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    analysis
                )
            } catch (e: Exception) {
                Toast.makeText(context, "Camera error: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            provider?.unbindAll()
            analysisExecutor.shutdown()
        }
    }

    // Keep the screen on while streaming or watching for motion so the camera keeps running.
    val keepAwake = streaming || motionState.enabled
    DisposableEffect(keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { view.keepScreenOn = false }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        if (motionState.enabled && motionState.motionNow) {
            MotionBadge(
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 16.dp)
            )
        }

        StatusCard(
            streaming = streaming,
            clients = clients,
            urls = ipAddresses.map { "http://$it:${MjpegServer.DEFAULT_PORT}" },
            onToggle = {
                if (streaming) {
                    server.stop()
                    streaming = false
                } else {
                    try {
                        server.start()
                        streaming = true
                        ipAddresses = NetworkUtils.localIpv4Addresses()
                    } catch (e: Exception) {
                        Toast.makeText(
                            context,
                            "Could not start server: ${e.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            },
            onRefresh = { ipAddresses = NetworkUtils.localIpv4Addresses() },
            motionState = motionState,
            onMotionEnabled = motion::setEnabled,
            onSensitivity = motion::setSensitivity,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp)
        )
    }
}

@Composable
private fun StatusCard(
    streaming: Boolean,
    clients: Int,
    urls: List<String>,
    onToggle: () -> Unit,
    onRefresh: () -> Unit,
    motionState: MotionMonitor.State,
    onMotionEnabled: (Boolean) -> Unit,
    onSensitivity: (MotionDetector.Sensitivity) -> Unit,
    modifier: Modifier = Modifier,
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = Color(0xCC111114)),
        shape = MaterialTheme.shapes.large
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(10.dp)
                        .background(
                            if (streaming) Color(0xFFE5484D) else Color(0xFF6B6B70),
                            CircleShape
                        )
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (streaming) "LIVE" else "Stopped",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.weight(1f))
                if (streaming) {
                    Text(
                        text = "$clients viewer${if (clients == 1) "" else "s"}",
                        color = Color(0xFFB4B4B8),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(Modifier.width(4.dp))
                }
                TextButton(
                    onClick = onRefresh,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                ) { Text("Refresh", color = Color(0xFFB4B4B8)) }
            }

            Spacer(Modifier.size(8.dp))

            if (urls.isEmpty()) {
                Text(
                    "No local network found. Connect to Wi‑Fi or turn on the hotspot.",
                    color = Color(0xFFFFB86B),
                    style = MaterialTheme.typography.bodyMedium
                )
            } else {
                Text(
                    if (streaming) "Open in any browser on the same network:" else "Stream address:",
                    color = Color(0xFFB4B4B8),
                    style = MaterialTheme.typography.bodySmall
                )
                urls.forEach { url ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    ) {
                        SelectionContainer(Modifier.weight(1f)) {
                            Text(
                                text = url,
                                color = Color.White,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(url))
                                Toast.makeText(context, "Address copied", Toast.LENGTH_SHORT).show()
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            modifier = Modifier.height(32.dp)
                        ) { Text("Copy", color = Color.White, style = MaterialTheme.typography.labelMedium) }
                    }
                }
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 12.dp),
                color = Color(0x33FFFFFF)
            )

            MotionSection(motionState, onMotionEnabled, onSensitivity)

            Spacer(Modifier.size(16.dp))

            Button(
                onClick = onToggle,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                colors = if (streaming) {
                    ButtonDefaults.buttonColors(containerColor = Color(0xFFE5484D), contentColor = Color.White)
                } else {
                    ButtonDefaults.buttonColors()
                }
            ) {
                Text(if (streaming) "Stop streaming" else "Start streaming", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun MotionSection(
    state: MotionMonitor.State,
    onEnabled: (Boolean) -> Unit,
    onSensitivity: (MotionDetector.Sensitivity) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Motion detection", color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(
                text = when {
                    !state.enabled -> "Save a photo when something moves"
                    state.savedCount == 0 -> "Watching… photos go to Pictures/${MotionMonitor.ALBUM}"
                    else -> "${state.savedCount} photo${if (state.savedCount == 1) "" else "s"} saved" +
                        (state.lastMotionAt?.let {
                            " · last " + DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(it))
                        } ?: "")
                },
                color = Color(0xFFB4B4B8),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = state.enabled, onCheckedChange = onEnabled)
    }

    if (state.enabled) {
        Spacer(Modifier.size(8.dp))
        val options = MotionDetector.Sensitivity.entries
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = state.sensitivity == option,
                    onClick = { onSensitivity(option) },
                    shape = SegmentedButtonDefaults.itemShape(index, options.size),
                    colors = SegmentedButtonDefaults.colors(
                        inactiveContainerColor = Color.Transparent,
                        inactiveContentColor = Color.White,
                    ),
                    label = { Text(option.label) }
                )
            }
        }
    }
}

@Composable
private fun MotionBadge(modifier: Modifier = Modifier) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .background(Color(0xE6E5484D), MaterialTheme.shapes.extraLarge)
            .padding(horizontal = 14.dp, vertical = 6.dp)
    ) {
        Box(
            Modifier
                .size(8.dp)
                .background(Color.White, CircleShape)
        )
        Spacer(Modifier.width(8.dp))
        Text("Motion detected", color = Color.White, fontWeight = FontWeight.SemiBold)
    }
}
