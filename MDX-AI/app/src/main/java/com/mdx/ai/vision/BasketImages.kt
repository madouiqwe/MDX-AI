package com.mdx.ai.vision

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream

/** Helpers to turn a captured photo into a base64 JPEG small enough for the vision endpoint. */
object BasketImages {

    const val MAX_DIMENSION = 1280
    const val JPEG_QUALITY = 82

    /**
     * Loads a bitmap from a Uri (content or file), rotates it according to EXIF orientation,
     * and scales it down so the longest side is at most [MAX_DIMENSION].
     */
    fun prepare(uri: Uri, resolver: ContentResolver): Bitmap? {
        val bytes = runCatching {
            resolver.openInputStream(uri)?.use { stream -> stream.readBytes() }
        }.getOrNull() ?: return null
        val bitmap = prepareBytes(bytes) ?: return null
        return rotateExif(bitmap, uri, resolver)
    }

    /** Decodes base64 image bytes, and scales the result down to [MAX_DIMENSION]. */
    fun prepareBytes(bytes: ByteArray): Bitmap? {
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val maxDim = maxOf(bitmap.width, bitmap.height)
        if (maxDim > MAX_DIMENSION) {
            val scale = MAX_DIMENSION.toFloat() / maxDim
            val newWidth = maxOf(1, Math.round(bitmap.width * scale))
            val newHeight = maxOf(1, Math.round(bitmap.height * scale))
            val scaled = Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
            bitmap.recycle()
            return scaled
        }
        return bitmap
    }

    /** Rotates a bitmap for the EXIF orientation stored in the image at the Uri, if any. */
    private fun rotateExif(bitmap: Bitmap, uri: Uri, resolver: ContentResolver): Bitmap {
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
        if (degrees == 0f) return bitmap

        val matrix = Matrix().apply { postRotate(degrees) }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        bitmap.recycle()
        return rotated
    }

    /** Compresses a bitmap to JPEG at [JPEG_QUALITY]. */
    fun compress(bitmap: Bitmap): ByteArray {
        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
        return stream.toByteArray()
    }

    /** Base64-encodes bytes without line breaks (NO_WRAP). */
    fun toBase64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
}
