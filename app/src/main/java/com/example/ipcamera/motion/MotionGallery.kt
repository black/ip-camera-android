package com.example.ipcamera.motion

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** One photo saved by motion detection. */
data class SavedFrame(
    val uri: Uri,
    val name: String,
    /** Milliseconds since epoch when it was taken. */
    val takenAt: Long,
    val sizeBytes: Long,
    /** Set for photos stored as plain files (Android 9 and older). */
    val file: File? = null,
)

/**
 * Lists, loads and deletes the photos saved by [MotionMonitor]
 * (Pictures/IPCamera in the gallery on Android 10+, the app's own Pictures folder before that).
 */
class MotionGallery(context: Context) {

    private val appContext = context.applicationContext

    suspend fun list(): List<SavedFrame> = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) listMediaStore() else listFiles()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to list saved frames", e)
            emptyList()
        }
    }

    private fun listMediaStore(): List<SavedFrame> {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.SIZE,
        )
        val selection = "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? AND " +
            "${MediaStore.Images.Media.DISPLAY_NAME} LIKE ?"
        val args = arrayOf("${Environment.DIRECTORY_PICTURES}/${MotionMonitor.ALBUM}/%", "motion_%")
        val result = mutableListOf<SavedFrame>()
        appContext.contentResolver.query(
            collection, projection, selection, args,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
            val dateCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
            while (c.moveToNext()) {
                val name = c.getString(nameCol)
                result += SavedFrame(
                    uri = ContentUris.withAppendedId(collection, c.getLong(idCol)),
                    name = name,
                    takenAt = timeFromName(name) ?: (c.getLong(dateCol) * 1000),
                    sizeBytes = c.getLong(sizeCol),
                )
            }
        }
        return result.sortedByDescending { it.takenAt }
    }

    private fun listFiles(): List<SavedFrame> {
        val dir = File(appContext.getExternalFilesDir(Environment.DIRECTORY_PICTURES), MotionMonitor.ALBUM)
        return dir.listFiles { f -> f.isFile && f.name.startsWith("motion_") }
            .orEmpty()
            .map { f ->
                SavedFrame(
                    uri = Uri.fromFile(f),
                    name = f.name,
                    takenAt = timeFromName(f.name) ?: f.lastModified(),
                    sizeBytes = f.length(),
                    file = f,
                )
            }
            .sortedByDescending { it.takenAt }
    }

    suspend fun delete(frame: SavedFrame): Boolean = withContext(Dispatchers.IO) {
        try {
            val deleted = frame.file?.delete()
                ?: (appContext.contentResolver.delete(frame.uri, null, null) > 0)
            if (deleted) cache.remove(cacheKey(frame, THUMB_SIZE))
            deleted
        } catch (e: Exception) {
            Log.e(TAG, "Failed to delete ${frame.name}", e)
            false
        }
    }

    /** Small square-ish thumbnail for the grid (cached). */
    suspend fun thumbnail(frame: SavedFrame): Bitmap? = load(frame, THUMB_SIZE, useCache = true)

    /** Screen-sized image for the full preview. */
    suspend fun fullImage(frame: SavedFrame): Bitmap? = load(frame, FULL_SIZE, useCache = false)

    private suspend fun load(frame: SavedFrame, maxSize: Int, useCache: Boolean): Bitmap? {
        val key = cacheKey(frame, maxSize)
        if (useCache) cache.get(key)?.let { return it }
        val bitmap = withContext(Dispatchers.IO) {
            try {
                if (maxSize == THUMB_SIZE && frame.file == null &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                ) {
                    appContext.contentResolver.loadThumbnail(frame.uri, Size(maxSize, maxSize), null)
                } else {
                    decodeSampled(frame.uri, maxSize)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load ${frame.name}", e)
                null
            }
        }
        if (useCache && bitmap != null) cache.put(key, bitmap)
        return bitmap
    }

    private fun decodeSampled(uri: Uri, maxSize: Int): Bitmap? {
        val resolver = appContext.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSize || bounds.outHeight / (sample * 2) >= maxSize) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun cacheKey(frame: SavedFrame, size: Int) = "${frame.uri}#$size"

    companion object {
        private const val TAG = "MotionGallery"
        private const val THUMB_SIZE = 320
        private const val FULL_SIZE = 2048

        /** Thumbnails shared across screens; sized in KB. */
        private val cache = object : LruCache<String, Bitmap>(24 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
        }

        private val NAME_TIME = Regex("""motion_(\d{8})_(\d{6})(?:_(\d{3}))?""")

        /** Parses the time out of names like motion_20261129_160312_045.jpg. */
        private fun timeFromName(name: String): Long? {
            val m = NAME_TIME.find(name) ?: return null
            return try {
                val fmt = java.text.SimpleDateFormat("yyyyMMddHHmmss", java.util.Locale.US)
                val base = fmt.parse(m.groupValues[1] + m.groupValues[2])?.time ?: return null
                base + (m.groupValues[3].toLongOrNull() ?: 0L)
            } catch (_: Exception) {
                null
            }
        }
    }
}
