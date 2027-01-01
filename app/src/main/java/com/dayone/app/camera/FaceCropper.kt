package com.dayone.app.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Runs on-device ML Kit face detection on a captured photo, then produces a square,
 * face-centered crop (matching the head-alignment oval shown in the capture UI),
 * so every day's photo lines up the same way in the timeline/overlay/video.
 *
 * Entirely offline - ML Kit's bundled face-detection model runs on-device, no network call.
 */
object FaceCropper {

    private val detector by lazy {
        FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .build()
        )
    }

    data class Result(val face: RectF?, val usedFaceCrop: Boolean)

    /**
     * @param outputSize final square output resolution in pixels
     * @param headFraction how much of the output height the head should occupy (0..1),
     *   matching the on-screen guide oval
     * @param autoCrop when false the frame is only squared off and scaled, never re-centred
     * @param squareWithoutFace the crop used when there is no face to centre on, given the
     *   upright image's width and height
     */
    fun processAndSave(
        srcFile: File,
        outFile: File,
        outputSize: Int = 1440,
        headFraction: Float = 0.42f,
        autoCrop: Boolean = true,
        squareWithoutFace: (Int, Int) -> FrameGeometry.PixelBox = FrameGeometry::legacySquare
    ): Result {
        // A head-sized crop out of a shrunken image has to be blown back up, which is where
        // the softness in 2.3's photos came from. Start at the resolution a typical sensor
        // delivers and step down only on phones without the memory for it.
        var lastError: OutOfMemoryError? = null
        for (maxDimension in intArrayOf(4096, 2560, 1600)) {
            try {
                return process(srcFile, outFile, outputSize, headFraction, autoCrop, squareWithoutFace, maxDimension)
            } catch (e: OutOfMemoryError) {
                lastError = e
            }
        }
        throw IllegalStateException("Not enough free memory to process the photo", lastError)
    }

    private fun process(
        srcFile: File,
        outFile: File,
        outputSize: Int,
        headFraction: Float,
        autoCrop: Boolean,
        squareWithoutFace: (Int, Int) -> FrameGeometry.PixelBox,
        maxDimension: Int
    ): Result {
        val upright = PhotoDecoder.upright(decodeSampledBitmap(srcFile, maxDimension), srcFile)
        try {
            val faceRect = if (autoCrop) detectFace(upright) else null

            val box = if (faceRect != null) {
                centredOnFace(upright.width, upright.height, faceRect, headFraction)
            } else {
                squareWithoutFace(upright.width, upright.height)
            }

            val finalBmp = Bitmap.createBitmap(outputSize, outputSize, Bitmap.Config.ARGB_8888)
            try {
                Canvas(finalBmp).drawBitmap(
                    upright,
                    Rect(box.left, box.top, box.left + box.side, box.top + box.side),
                    Rect(0, 0, outputSize, outputSize),
                    Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
                )
                outFile.parentFile?.mkdirs()
                FileOutputStream(outFile).use { fos ->
                    // compress() reports a full disk by returning false, not by throwing.
                    if (!finalBmp.compress(Bitmap.CompressFormat.JPEG, 94, fos)) {
                        throw IOException("Could not write the photo - is the phone's storage full?")
                    }
                }
            } finally {
                finalBmp.recycle()
            }
            return Result(faceRect, faceRect != null)
        } finally {
            upright.recycle()
        }
    }

    /**
     * Detection runs on a reduced copy: the detector gains nothing from twelve megapixels
     * and takes several times as long over them. The result is in [bitmap]'s coordinates.
     */
    private fun detectFace(bitmap: Bitmap): RectF? {
        val scale = min(1f, DETECTION_SIZE / max(bitmap.width, bitmap.height))
        if (scale == 1f) return detectFaceSync(bitmap)
        val small = Bitmap.createScaledBitmap(
            bitmap, (bitmap.width * scale).roundToInt(), (bitmap.height * scale).roundToInt(), true
        )
        return try {
            detectFaceSync(small)?.let {
                RectF(it.left / scale, it.top / scale, it.right / scale, it.bottom / scale)
            }
        } finally {
            small.recycle()
        }
    }

    private fun detectFaceSync(bitmap: Bitmap): RectF? {
        return try {
            val input = InputImage.fromBitmap(bitmap, 0)
            val faces = Tasks.await(detector.process(input))
            val best = faces.maxByOrNull { it.boundingBox.width().toLong() * it.boundingBox.height() }
            best?.boundingBox?.let { RectF(it) }
        } catch (t: Throwable) {
            null
        }
    }

    private fun centredOnFace(
        imgW: Int, imgH: Int, face: RectF, headFraction: Float
    ): FrameGeometry.PixelBox {
        // Desired crop height so that the face height occupies `headFraction` of it
        val faceH = face.height()
        val fraction = headFraction.coerceIn(0.15f, 0.9f)
        val side = (faceH / fraction).roundToInt().coerceIn(1, min(imgW, imgH))

        // Bias slightly above face center so hair/shoulders fit nicely (passport style)
        val centerY = face.centerY() - faceH * FrameGeometry.FACE_DROP

        return FrameGeometry.PixelBox(
            left = (face.centerX() - side / 2f).roundToInt().coerceIn(0, imgW - side),
            top = (centerY - side / 2f).roundToInt().coerceIn(0, imgH - side),
            side = side
        )
    }

    private fun decodeSampledBitmap(file: File, maxDim: Int): Bitmap {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        var inSample = 1
        while (opts.outWidth / inSample > maxDim || opts.outHeight / inSample > maxDim) {
            inSample *= 2
        }
        val realOpts = BitmapFactory.Options().apply {
            inSampleSize = inSample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeFile(file.absolutePath, realOpts)
            ?: throw IllegalStateException("Could not decode ${file.name}")
    }

    /** Longest side handed to the face detector; about what 2.3 used for a 12 MP photo. */
    private const val DETECTION_SIZE = 2000f
}
