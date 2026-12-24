package com.example.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure, testable image preparation pipeline for rider verification documents:
 * - Reads EXIF orientation and rotates/flips upright.
 * - Downscales so the longest edge is at most [MAX_DIMENSION_PX].
 * - Re-encodes as JPEG at quality [JPEG_QUALITY], which strips all EXIF metadata
 *   (including GPS coordinates) for privacy.
 * - Rejects any processed payload exceeding [MAX_FILE_SIZE_BYTES] (5 MB).
 */
object DocumentImageProcessor {

    const val MAX_DIMENSION_PX: Int = 1600
    const val JPEG_QUALITY: Int = 80
    const val MAX_FILE_SIZE_BYTES: Int = 5 * 1024 * 1024
    const val OUTPUT_MIME_TYPE: String = "image/jpeg"

    val ALLOWED_UPLOAD_MIME_TYPES: Set<String> = setOf(
        "image/jpeg",
        "image/png",
        "image/webp",
        "application/pdf"
    )

    sealed interface ImageProcessResult {
        data class Success(
            val bytes: ByteArray,
            val mimeType: String,
            val width: Int,
            val height: Int
        ) : ImageProcessResult

        data object FileTooLarge : ImageProcessResult
        data object InvalidImage : ImageProcessResult
    }

    /**
     * Computes target (width, height) preserving aspect ratio so the longest edge <= [maxEdge].
     * Never upscales smaller images.
     */
    fun calculateScaledDimensions(
        width: Int,
        height: Int,
        maxEdge: Int = MAX_DIMENSION_PX
    ): Pair<Int, Int> {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 0 to 0
        val longest = max(width, height)
        if (longest <= maxEdge) return width to height
        val scale = maxEdge.toDouble() / longest.toDouble()
        val targetWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val targetHeight = (height * scale).roundToInt().coerceAtLeast(1)
        return targetWidth to targetHeight
    }

    /**
     * Computes a power-of-two BitmapFactory inSampleSize so decoded bounds stay manageable.
     */
    fun calculateInSampleSize(
        width: Int,
        height: Int,
        maxEdge: Int = MAX_DIMENSION_PX
    ): Int {
        var inSampleSize = 1
        val longest = max(width, height)
        while ((longest / inSampleSize) > maxEdge * 2) {
            inSampleSize *= 2
        }
        return inSampleSize
    }

    /**
     * Maps an [ExifInterface] orientation constant to (rotationDegrees, flipHorizontal).
     */
    fun exifOrientationTransform(orientation: Int): Pair<Float, Boolean> = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f to false
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f to false
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f to false
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> 0f to true
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> 180f to true
        ExifInterface.ORIENTATION_TRANSPOSE -> 90f to true
        ExifInterface.ORIENTATION_TRANSVERSE -> 270f to true
        else -> 0f to false
    }

    fun isWithinSizeLimit(
        byteCount: Int,
        maxBytes: Int = MAX_FILE_SIZE_BYTES
    ): Boolean = byteCount in 1..maxBytes

    /**
     * Checks file magic bytes for JPEG (FF D8 FF), PNG (89 50 4E 47), or WebP (RIFF....WEBP)
     * so invalid or non-image payloads are rejected before decoding.
     */
    fun hasSupportedImageHeader(rawBytes: ByteArray): Boolean {
        if (rawBytes.size < 4) return false
        val isJpeg = rawBytes[0] == 0xFF.toByte() &&
            rawBytes[1] == 0xD8.toByte() &&
            rawBytes[2] == 0xFF.toByte()
        val isPng = rawBytes.size >= 8 &&
            rawBytes[0] == 0x89.toByte() &&
            rawBytes[1] == 0x50.toByte() &&
            rawBytes[2] == 0x4E.toByte() &&
            rawBytes[3] == 0x47.toByte()
        val isWebp = rawBytes.size >= 12 &&
            rawBytes[0] == 'R'.code.toByte() &&
            rawBytes[1] == 'I'.code.toByte() &&
            rawBytes[2] == 'F'.code.toByte() &&
            rawBytes[3] == 'F'.code.toByte() &&
            rawBytes[8] == 'W'.code.toByte() &&
            rawBytes[9] == 'E'.code.toByte() &&
            rawBytes[10] == 'B'.code.toByte() &&
            rawBytes[11] == 'P'.code.toByte()
        return isJpeg || isPng || isWebp
    }

    /**
     * Decodes, rotates upright using EXIF orientation, scales to <= [maxEdge], re-encodes as
     * JPEG at [jpegQuality] (stripping EXIF/GPS metadata), and enforces [maxBytes].
     */
    fun processImageBytes(
        rawBytes: ByteArray,
        maxEdge: Int = MAX_DIMENSION_PX,
        jpegQuality: Int = JPEG_QUALITY,
        maxBytes: Int = MAX_FILE_SIZE_BYTES
    ): ImageProcessResult {
        if (rawBytes.isEmpty() || !hasSupportedImageHeader(rawBytes)) {
            return ImageProcessResult.InvalidImage
        }

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return ImageProcessResult.InvalidImage
        }

        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(rawBytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        var decoded: Bitmap? = null
        var oriented: Bitmap? = null
        var scaled: Bitmap? = null
        return try {
            decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
                ?: return ImageProcessResult.InvalidImage

            val (rotation, flipHorizontal) = exifOrientationTransform(orientation)
            oriented = if (rotation != 0f || flipHorizontal) {
                val matrix = Matrix().apply {
                    if (flipHorizontal) postScale(-1f, 1f)
                    if (rotation != 0f) postRotate(rotation)
                }
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            } else {
                decoded
            }

            val (targetWidth, targetHeight) = calculateScaledDimensions(
                width = oriented.width,
                height = oriented.height,
                maxEdge = maxEdge
            )
            scaled = if (oriented.width != targetWidth || oriented.height != targetHeight) {
                Bitmap.createScaledBitmap(oriented, targetWidth, targetHeight, true)
            } else {
                oriented
            }

            val out = ByteArrayOutputStream()
            val compressed = scaled.compress(Bitmap.CompressFormat.JPEG, jpegQuality, out)
            if (!compressed) return ImageProcessResult.InvalidImage

            val outputBytes = out.toByteArray()
            if (!isWithinSizeLimit(outputBytes.size, maxBytes)) {
                return ImageProcessResult.FileTooLarge
            }

            ImageProcessResult.Success(
                bytes = outputBytes,
                mimeType = OUTPUT_MIME_TYPE,
                width = scaled.width,
                height = scaled.height
            )
        } catch (_: OutOfMemoryError) {
            ImageProcessResult.FileTooLarge
        } catch (_: Throwable) {
            ImageProcessResult.InvalidImage
        } finally {
            if (scaled != null && scaled !== oriented && scaled !== decoded) scaled.recycle()
            if (oriented != null && oriented !== decoded) oriented.recycle()
            decoded?.recycle()
        }
    }
}
