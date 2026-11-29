package com.example.ipcamera.ui

import android.content.Intent
import android.graphics.Bitmap
import android.text.format.DateUtils
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.ipcamera.motion.MotionGallery
import com.example.ipcamera.motion.SavedFrame
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

private val Background = Color(0xFF0B0B0C)
private val Surface = Color(0xFF17171A)
private val Muted = Color(0xFFB4B4B8)

/**
 * Full-screen browser for photos saved by motion detection: a grid grouped by day,
 * and a swipeable, zoomable preview with share and delete.
 *
 * [refreshKey] should change whenever a new photo is saved so the list stays current.
 */
@Composable
fun GalleryScreen(
    gallery: MotionGallery,
    refreshKey: Any?,
    onClose: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var frames by remember { mutableStateOf<List<SavedFrame>?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var previewIndex by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(refreshKey, reload) {
        frames = gallery.list()
    }

    BackHandler {
        if (previewIndex != null) previewIndex = null else onClose()
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Background)
            .pointerInput(Unit) {} // swallow touches so the camera screen below doesn't get them
    ) {
        Column(Modifier.fillMaxSize()) {
            GalleryTopBar(
                title = "Motion photos",
                subtitle = frames?.let { "${it.size} photo${if (it.size == 1) "" else "s"}" },
                onBack = onClose,
            )

            val list = frames
            when {
                list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                list.isEmpty() -> EmptyGallery()
                else -> FrameGrid(list, gallery, onOpen = { previewIndex = it })
            }
        }

        val list = frames
        val index = previewIndex
        if (list != null && index != null && list.isNotEmpty()) {
            FramePreview(
                frames = list,
                initialIndex = index.coerceIn(0, list.lastIndex),
                gallery = gallery,
                onClose = { previewIndex = null },
                onDelete = { frame, currentIndex ->
                    scope.launch {
                        if (gallery.delete(frame)) {
                            val updated = list - frame
                            frames = updated
                            previewIndex = if (updated.isEmpty()) {
                                null
                            } else {
                                currentIndex.coerceAtMost(updated.lastIndex)
                            }
                        } else {
                            Toast.makeText(context, "Couldn't delete photo", Toast.LENGTH_SHORT).show()
                            reload++
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun GalleryTopBar(
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(64.dp)
            .padding(horizontal = 4.dp)
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
        }
        Column(
            Modifier
                .weight(1f)
                .padding(start = 4.dp)
        ) {
            Text(
                title,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            if (subtitle != null) {
                Text(subtitle, color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
        }
        actions()
    }
}

@Composable
private fun EmptyGallery() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "No motion photos yet",
            color = Color.White,
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.size(8.dp))
        Text(
            "Turn on motion detection and photos will appear here when something moves.",
            color = Muted,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun FrameGrid(
    frames: List<SavedFrame>,
    gallery: MotionGallery,
    onOpen: (Int) -> Unit,
) {
    // Group by day, newest first, keeping each photo's index in the flat list for the preview.
    val groups = remember(frames) {
        frames.withIndex().groupBy { dayStart(it.value.takenAt) }.toList()
    }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 110.dp),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .fillMaxSize()
            .navigationBarsPadding()
    ) {
        groups.forEach { (day, items) ->
            item(key = "header_$day", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "${dayLabel(day)} · ${items.size}",
                    color = Muted,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp, start = 4.dp)
                )
            }
            items(items, key = { it.value.uri.toString() }) { (index, frame) ->
                Thumbnail(frame, gallery, onClick = { onOpen(index) })
            }
        }
    }
}

@Composable
private fun Thumbnail(frame: SavedFrame, gallery: MotionGallery, onClick: () -> Unit) {
    val bitmap by produceState<Bitmap?>(null, frame.uri) { value = gallery.thumbnail(frame) }
    Box(
        Modifier
            .aspectRatio(3f / 4f)
            .clip(RoundedCornerShape(6.dp))
            .background(Surface)
            .clickable(onClick = onClick)
    ) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = "Motion photo at ${timeLabel(frame.takenAt)}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Text(
            text = timeLabel(frame.takenAt),
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xAA000000))))
                .padding(horizontal = 6.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun FramePreview(
    frames: List<SavedFrame>,
    initialIndex: Int,
    gallery: MotionGallery,
    onClose: () -> Unit,
    onDelete: (SavedFrame, Int) -> Unit,
) {
    val context = LocalContext.current
    val pagerState = rememberPagerState(initialPage = initialIndex) { frames.size }
    var confirmDelete by remember { mutableStateOf<SavedFrame?>(null) }

    // Keep the pager in range after a delete shrinks the list.
    LaunchedEffect(frames.size) {
        if (pagerState.currentPage > frames.lastIndex) pagerState.scrollToPage(frames.lastIndex)
    }

    val current = frames.getOrNull(pagerState.currentPage)

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {}
    ) {
        HorizontalPager(
            state = pagerState,
            key = { frames[it].uri.toString() },
            modifier = Modifier.fillMaxSize()
        ) { page ->
            ZoomableFrame(frames[page], gallery)
        }

        Box(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
        ) {
            GalleryTopBar(
                title = current?.let { dateTimeLabel(it.takenAt) } ?: "",
                subtitle = current?.let {
                    "${pagerState.currentPage + 1} of ${frames.size} · " +
                        Formatter.formatShortFileSize(context, it.sizeBytes)
                },
                onBack = onClose,
                actions = {
                    if (current != null && current.file == null) {
                        IconButton(onClick = { share(context, current) }) {
                            Icon(Icons.Filled.Share, contentDescription = "Share", tint = Color.White)
                        }
                    }
                    if (current != null) {
                        IconButton(onClick = { confirmDelete = current }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = Color.White)
                        }
                    }
                }
            )
        }
    }

    confirmDelete?.let { frame ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete photo?") },
            text = { Text("The photo from ${dateTimeLabel(frame.takenAt)} will be removed from your phone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    onDelete(frame, pagerState.currentPage)
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("Cancel") }
            }
        )
    }
}

/** Full image with pinch-to-zoom, pan while zoomed, and double-tap to zoom in/out. */
@Composable
private fun ZoomableFrame(frame: SavedFrame, gallery: MotionGallery) {
    val bitmap by produceState<Bitmap?>(null, frame.uri) { value = gallery.fullImage(frame) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    fun clamp(o: Offset, s: Float): Offset {
        val maxX = (s - 1f) * size.width / 2f
        val maxY = (s - 1f) * size.height / 2f
        return Offset(o.x.coerceIn(-maxX, maxX), o.y.coerceIn(-maxY, maxY))
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { size = it }
            .pointerInput(frame.uri) {
                detectTapGestures(onDoubleTap = { tap ->
                    if (scale > 1f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        scale = 2.5f
                        // Zoom towards the tapped point.
                        val center = Offset(size.width / 2f, size.height / 2f)
                        offset = clamp((center - tap) * 1.5f, scale)
                    }
                })
            }
            .pointerInput(frame.uri) {
                // Only consume gestures while pinching or zoomed, so single-finger swipes
                // still page between photos at normal size.
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val pinching = event.changes.count { it.pressed } > 1
                        if (pinching || scale > 1f) {
                            val newScale = (scale * event.calculateZoom()).coerceIn(1f, 5f)
                            offset = if (newScale <= 1f) Offset.Zero else clamp(offset + event.calculatePan(), newScale)
                            scale = newScale
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
    ) {
        val bmp = bitmap
        if (bmp == null) {
            CircularProgressIndicator()
        } else {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Motion photo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        }
    }
}

private fun share(context: android.content.Context, frame: SavedFrame) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, frame.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Share motion photo"))
}

private fun dayStart(time: Long): Long = Calendar.getInstance().run {
    timeInMillis = time
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
    timeInMillis
}

private fun dayLabel(dayStart: Long): String {
    val today = dayStart(System.currentTimeMillis())
    return when (dayStart) {
        today -> "Today"
        today - DateUtils.DAY_IN_MILLIS -> "Yesterday"
        else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(dayStart))
    }
}

private fun timeLabel(time: Long): String =
    DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(time))

private fun dateTimeLabel(time: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(Date(time))

