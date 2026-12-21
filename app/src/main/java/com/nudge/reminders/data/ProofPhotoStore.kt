package com.nudge.reminders.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Private app-internal storage for verified proof photos.
 * Photos live exclusively under app filesDir/proof_history and are never exposed to the public gallery.
 */
object ProofPhotoStore {

    private const val HISTORY_DIR_NAME = "proof_history"
    private const val CACHE_PROOFS_DIR_NAME = "proofs"
    private const val MAX_DIM_PX = 1024
    private const val JPEG_QUALITY = 82
    private val INVALID_ID_CHARS = Regex("[^A-Za-z0-9_-]")

    private fun historyDir(context: Context): File =
        File(context.applicationContext.filesDir, HISTORY_DIR_NAME)

    /**
     * Downsamples, EXIF-orients, and compresses [sourcePath] into app-private `proof_history/`
     * at 82% JPEG quality (max dimension 1024px) via atomic temp-file rename.
     * Deletes [sourcePath] only when it resides inside `cacheDir/proofs/`.
     * Returns the saved file's absolute path, or null on any failure.
     */
    fun saveVerifiedPhoto(context: Context, reminderId: String, sourcePath: String): String? {
        if (sourcePath.isBlank()) return null
        val sourceFile = File(sourcePath)
        if (!sourceFile.exists() || !sourceFile.isFile || sourceFile.length() <= 0L) return null

        var decoded: Bitmap? = null
        var oriented: Bitmap? = null
        var tempFile: File? = null

        return try {
            val boundsOpts = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeFile(sourceFile.absolutePath, boundsOpts)
            val rawWidth = boundsOpts.outWidth
            val rawHeight = boundsOpts.outHeight
            if (rawWidth <= 0 || rawHeight <= 0) return null

            var sampleSize = 1
            while ((rawWidth / sampleSize) > MAX_DIM_PX || (rawHeight / sampleSize) > MAX_DIM_PX) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decodedBitmap = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOpts) ?: return null
            decoded = decodedBitmap

            val orientation = try {
                ExifInterface(sourceFile.absolutePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } catch (_: Exception) {
                ExifInterface.ORIENTATION_NORMAL
            }

            val matrix = Matrix()
            val needsTransform = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> {
                    matrix.postRotate(90f)
                    true
                }
                ExifInterface.ORIENTATION_ROTATE_180 -> {
                    matrix.postRotate(180f)
                    true
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> {
                    matrix.postRotate(270f)
                    true
                }
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> {
                    matrix.postScale(-1f, 1f)
                    true
                }
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                    matrix.postScale(1f, -1f)
                    true
                }
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.postRotate(90f)
                    matrix.postScale(-1f, 1f)
                    true
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.postRotate(270f)
                    matrix.postScale(-1f, 1f)
                    true
                }
                else -> false
            }

            val bitmapToSave: Bitmap = if (needsTransform) {
                Bitmap.createBitmap(
                    decodedBitmap,
                    0,
                    0,
                    decodedBitmap.width,
                    decodedBitmap.height,
                    matrix,
                    true
                )
            } else {
                decodedBitmap
            }
            oriented = bitmapToSave

            val dir = historyDir(context)
            if (!dir.exists() && !dir.mkdirs()) return null

            val sanitizedId = reminderId
                .replace(INVALID_ID_CHARS, "_")
                .trim('_')
                .take(48)
                .ifEmpty { "item" }
            val baseName = "proof_${sanitizedId}_${System.currentTimeMillis()}"
            var targetFile = File(dir, "$baseName.jpg")
            var suffix = 1
            while (targetFile.exists()) {
                targetFile = File(dir, "${baseName}_$suffix.jpg")
                suffix++
            }
            val tmp = File(dir, ".${targetFile.name}.tmp")
            tempFile = tmp

            var compressed = false
            FileOutputStream(tmp).use { fos ->
                compressed = bitmapToSave.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
                fos.flush()
                try {
                    fos.fd.sync()
                } catch (_: Exception) {
                    // Best-effort fsync.
                }
            }

            if (!compressed || !tmp.exists() || tmp.length() <= 0L) {
                runCatching { tmp.delete() }
                tempFile = null
                return null
            }

            if (!tmp.renameTo(targetFile)) {
                try {
                    Files.move(
                        tmp.toPath(),
                        targetFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING
                    )
                } catch (_: Exception) {
                    runCatching { tmp.delete() }
                    tempFile = null
                    return null
                }
            }
            tempFile = null

            deleteIfInCacheProofs(context, sourceFile)
            targetFile.absolutePath
        } catch (_: OutOfMemoryError) {
            runCatching { tempFile?.delete() }
            null
        } catch (_: Exception) {
            runCatching { tempFile?.delete() }
            null
        } finally {
            val orientedRef = oriented
            val decodedRef = decoded
            if (orientedRef != null && orientedRef !== decodedRef && !orientedRef.isRecycled) {
                orientedRef.recycle()
            }
            if (decodedRef != null && !decodedRef.isRecycled) {
                decodedRef.recycle()
            }
        }
    }

    /**
     * Returns `(fileCount, totalBytes)` for `.jpg` files stored in `proof_history/`.
     */
    fun historyStats(context: Context): Pair<Int, Long> {
        return try {
            val dir = historyDir(context)
            if (!dir.exists() || !dir.isDirectory) return 0 to 0L
            var count = 0
            var totalBytes = 0L
            dir.listFiles().orEmpty().forEach { file ->
                if (file.isFile && file.name.endsWith(".jpg", ignoreCase = true)) {
                    count++
                    totalBytes += file.length().coerceAtLeast(0L)
                }
            }
            count to totalBytes
        } catch (_: Exception) {
            0 to 0L
        }
    }

    /**
     * Safely deletes a saved proof photo only if [path] is non-blank and resolves directly
     * inside a `proof_history` directory.
     */
    fun deletePhoto(path: String?) {
        if (path.isNullOrBlank()) return
        try {
            val file = File(path).canonicalFile
            val parent = file.parentFile ?: return
            if (parent.name == HISTORY_DIR_NAME && file.isFile) {
                file.delete()
            }
        } catch (_: Exception) {
            // Best-effort safe deletion.
        }
    }

    /**
     * Deletes all files inside `proof_history/` and returns the number of files deleted.
     */
    fun clearAll(context: Context): Int {
        return try {
            val dir = historyDir(context)
            if (!dir.exists() || !dir.isDirectory) return 0
            var deleted = 0
            dir.listFiles().orEmpty().forEach { file ->
                if (file.isFile && file.delete()) {
                    deleted++
                }
            }
            deleted
        } catch (_: Exception) {
            0
        }
    }

    /**
     * Deletes orphaned `.jpg` files in `filesDir/proof_history` that are not listed in
     * [referencedPaths] and are older than [minAgeMillis]. Returns the number of files deleted.
     */
    fun pruneUnreferenced(
        context: Context,
        referencedPaths: Set<String>,
        minAgeMillis: Long = 60_000L
    ): Int {
        return try {
            val dir = historyDir(context)
            if (!dir.exists() || !dir.isDirectory) return 0

            val normalizedReferenced = HashSet<String>(referencedPaths.size * 2)
            for (raw in referencedPaths) {
                if (raw.isBlank()) continue
                normalizedReferenced.add(raw)
                try {
                    normalizedReferenced.add(File(raw).canonicalPath)
                } catch (_: Exception) {
                    // Keep raw path fallback.
                }
            }

            val safeMinAge = minAgeMillis.coerceAtLeast(0L)
            val now = System.currentTimeMillis()
            var deleted = 0

            for (file in dir.listFiles().orEmpty()) {
                if (!file.isFile || !file.name.endsWith(".jpg", ignoreCase = true)) continue
                if (safeMinAge > 0L) {
                    val lastMod = file.lastModified()
                    if (lastMod <= 0L || now - lastMod < safeMinAge) continue
                }
                val absPath = file.absolutePath
                val canonPath = try {
                    file.canonicalPath
                } catch (_: Exception) {
                    absPath
                }
                if (absPath in normalizedReferenced || canonPath in normalizedReferenced) {
                    continue
                }
                if (file.delete()) {
                    deleted++
                }
            }
            deleted
        } catch (_: Exception) {
            0
        }
    }

    private fun deleteIfInCacheProofs(context: Context, sourceFile: File) {
        try {
            val cacheProofsDir = File(context.applicationContext.cacheDir, CACHE_PROOFS_DIR_NAME)
            val canonicalCacheDir = cacheProofsDir.canonicalPath
            val canonicalSource = sourceFile.canonicalPath
            val prefix = if (canonicalCacheDir.endsWith(File.separator)) {
                canonicalCacheDir
            } else {
                canonicalCacheDir + File.separator
            }
            if (canonicalSource.startsWith(prefix) && sourceFile.isFile) {
                sourceFile.delete()
            }
        } catch (_: Exception) {
            // Best-effort temp cleanup.
        }
    }
}
