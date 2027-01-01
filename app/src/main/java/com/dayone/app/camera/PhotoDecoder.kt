package com.dayone.app.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File

/**
 * Decodes a photo the right way up.
 *
 * Android's BitmapFactory ignores the EXIF orientation tag. Photos shot inside the app are
 * saved already upright, but an imported one usually isn't - it relies on the tag - so
 * anything drawing photos by hand (the overlay, the video) has to apply it or the picture
 * comes out on its side.
 */
object PhotoDecoder {

    /**
     * @param minSide the photo is subsampled as far as possible while keeping its shorter
     *   side at least this long; null decodes at full size
     */
    fun decodeUpright(file: File, minSide: Int? = null): Bitmap? {
        if (!file.exists()) return null
        var sample = 1
        if (minSide != null) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val shorter = minOf(bounds.outWidth, bounds.outHeight)
            while (shorter / (sample * 2) >= minSide) sample *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        ) ?: return null
        return upright(decoded, file)
    }

    /**
     * Applies the full EXIF orientation, including the mirrored variants CameraX writes
     * for a front-camera shot when horizontal reversal is requested. Recycles [bitmap] if
     * it had to be redrawn.
     */
    fun upright(bitmap: Bitmap, file: File): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return bitmap
        }
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }

    /** The middle square of [bitmap], which is how a non-square import is shown everywhere else. */
    fun centreSquare(bitmap: Bitmap): Bitmap {
        if (bitmap.width == bitmap.height) return bitmap
        val side = minOf(bitmap.width, bitmap.height)
        val square = Bitmap.createBitmap(
            bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side
        )
        if (square !== bitmap) bitmap.recycle()
        return square
    }

    fun isReadable(file: File): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }
}
