package com.sameerasw.canvas.fork.projects

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import androidx.core.graphics.scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Page photos, kept in app storage (`filesDir/photos/`) so Seedvault backups carry them and a
 * restore brings them back. Pages store only the file name, never an absolute path, because the
 * path differs on another phone or profile.
 *
 * Photos are normalized on the way in: upright (EXIF orientation applied) and at most
 * [MAX_SIDE] pixels on the long side, which keeps them sharp for annotating while a page
 * stays light to load and back up.
 */
object PhotoStore {
    private const val TAG = "PhotoStore"
    private const val DIR = "photos"
    private const val CAMERA_DIR = "camera"
    const val MAX_SIDE = 2560

    fun dir(context: Context): File = File(context.filesDir, DIR).apply { mkdirs() }

    fun file(context: Context, name: String): File = File(dir(context), name)

    /** A `file://` URI string for the page renderer, or null if the photo is missing. */
    fun uriString(context: Context, name: String?): String? {
        if (name.isNullOrEmpty()) return null
        val f = file(context, name)
        return if (f.exists()) Uri.fromFile(f).toString() else null
    }

    /** A fresh file for the camera app to write into, shared through the app's FileProvider. */
    fun newCameraTarget(context: Context): Uri {
        val dir = File(context.cacheDir, CAMERA_DIR).apply { mkdirs() }
        val f = File(dir, "capture_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
    }

    /**
     * Removes leftover camera captures older than [olderThan]. Recent ones stay: the app may have
     * been closed while the camera was open, and the result arrives in the new process.
     */
    fun clearCameraCache(context: Context, olderThan: Long) {
        File(context.cacheDir, CAMERA_DIR).listFiles()?.forEach { if (it.lastModified() < olderThan) it.delete() }
    }

    /** Deletes a capture made with [newCameraTarget] once it has been imported; ignores other URIs. */
    fun deleteCameraCapture(context: Context, uri: Uri) {
        if (uri.authority != context.packageName + ".fileprovider") return
        val name = uri.lastPathSegment ?: return
        if (!name.startsWith("capture_")) return
        File(File(context.cacheDir, CAMERA_DIR), name).delete()
    }

    /**
     * Copies the image at [uri] (photo picker, camera capture, a restored file) into app storage,
     * upright and size-capped. Returns the new file name, or null if it could not be read.
     */
    suspend fun importFrom(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return@withContext null

            val orientation = try {
                resolver.openInputStream(uri)?.use {
                    ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
                } ?: ExifInterface.ORIENTATION_NORMAL
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }

            val upright = applyOrientation(decoded, orientation)
            val longSide = max(upright.width, upright.height)
            val sized = if (longSide > MAX_SIDE) {
                val f = MAX_SIDE.toFloat() / longSide
                upright.scale((upright.width * f).roundToInt(), (upright.height * f).roundToInt())
            } else upright

            val name = "photo_${UUID.randomUUID()}.jpg"
            val tmp = File(dir(context), "$name.tmp")
            tmp.outputStream().use { sized.compress(Bitmap.CompressFormat.JPEG, 92, it) }
            if (!tmp.renameTo(file(context, name))) {
                tmp.delete()
                return@withContext null
            }
            if (sized !== upright) sized.recycle()
            if (upright !== decoded) upright.recycle()
            decoded.recycle()
            name
        } catch (e: Exception) {
            Log.w(TAG, "Could not import photo", e)
            null
        } catch (e: OutOfMemoryError) {
            Log.w(TAG, "Photo too large to import", e)
            null
        }
    }

    private fun applyOrientation(src: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { m.postRotate(90f); m.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { m.postRotate(270f); m.postScale(-1f, 1f) }
            else -> return src
        }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    /** Pixel size of a stored photo without decoding it, or null if it is missing. */
    fun size(context: Context, name: String): Pair<Int, Int>? {
        val f = file(context, name)
        if (!f.exists()) return null
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, o)
        return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
    }

    /**
     * How large to decode each photo when [count] photos are shown at once, so they fit in memory
     * together (0 = full size). Stored photos are at most [MAX_SIDE] pixels.
     */
    fun budgetSide(count: Int): Int = when {
        count <= 1 -> 0
        count <= 3 -> 1280
        count <= 10 -> 800
        else -> 512
    }

    /** Decodes a stored photo at no more than about [maxSide] pixels on its long side (full size when 0). */
    fun decode(context: Context, name: String, maxSide: Int = 0): Bitmap? = try {
        val f = file(context, name)
        if (!f.exists()) null else {
            var sample = 1
            if (maxSide > 0) {
                val (w, h) = size(context, name) ?: (0 to 0)
                while (max(w, h) / sample > maxSide) sample *= 2
            }
            BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    } catch (e: OutOfMemoryError) {
        Log.w(TAG, "Photo too large to decode", e)
        null
    }

    /**
     * Deletes photos no page refers to. Runs once at startup (before any undo history exists) and
     * only touches files older than [olderThan], so a photo added meanwhile is never removed.
     */
    suspend fun collectGarbage(context: Context, referenced: Set<String>, olderThan: Long) = withContext(Dispatchers.IO) {
        dir(context).listFiles()?.forEach { f ->
            val stale = f.name.endsWith(".tmp") || f.name !in referenced
            if (stale && f.lastModified() < olderThan) f.delete()
        }
    }
}
