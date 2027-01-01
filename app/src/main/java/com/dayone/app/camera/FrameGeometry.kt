package com.dayone.app.camera

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Where the square on the capture screen is, and which part of the full camera image it
 * covers. The overlay draws from [frameOn] and the cropper cuts with [frameInImage], so
 * the outlined square and the saved photo are the same rectangle by construction.
 */
object FrameGeometry {

    data class Box(val left: Float, val top: Float, val side: Float)

    data class PixelBox(val left: Int, val top: Int, val side: Int)

    /** The square sits slightly above centre, leaving the controls room below it. */
    private const val CENTER_Y = 0.44f

    fun frameOn(viewWidth: Float, viewHeight: Float): Box {
        val side = min(viewWidth, viewHeight)
        val centerY = (viewHeight * CENTER_Y).coerceIn(side / 2f, viewHeight - side / 2f)
        return Box(left = (viewWidth - side) / 2f, top = centerY - side / 2f, side = side)
    }

    /**
     * Maps the on-screen square back into the captured image.
     *
     * The viewfinder scales the camera image until it fills the screen and centres it, so
     * on a tall phone the sides of the image are off screen. Undoing that scale gives the
     * pixels that were actually inside the square.
     */
    fun frameInImage(imageWidth: Int, imageHeight: Int, viewWidth: Int, viewHeight: Int): PixelBox {
        if (viewWidth <= 0 || viewHeight <= 0) return legacySquare(imageWidth, imageHeight)

        val scale = max(viewWidth.toFloat() / imageWidth, viewHeight.toFloat() / imageHeight)
        val hiddenX = (imageWidth * scale - viewWidth) / 2f
        val hiddenY = (imageHeight * scale - viewHeight) / 2f
        val frame = frameOn(viewWidth.toFloat(), viewHeight.toFloat())

        val side = (frame.side / scale).roundToInt().coerceIn(1, min(imageWidth, imageHeight))
        return PixelBox(
            left = ((frame.left + hiddenX) / scale).roundToInt().coerceIn(0, imageWidth - side),
            top = ((frame.top + hiddenY) / scale).roundToInt().coerceIn(0, imageHeight - side),
            side = side
        )
    }

    /**
     * The widest square in the image, biased up a little. This is what every version up to
     * 2.3 saved when a face wasn't being centred; projects already running keep it, so
     * their new photos still match their old ones.
     */
    fun legacySquare(imageWidth: Int, imageHeight: Int): PixelBox {
        val side = min(imageWidth, imageHeight)
        return PixelBox(
            left = (imageWidth - side) / 2,
            top = (imageHeight - side) / 3,
            side = side
        )
    }

    /** How far below the middle of a face-centred crop the face itself lands, in face heights. */
    const val FACE_DROP = 0.08f

    /** Vertical centre of the head within a face-centred crop, 0f..1f. */
    fun faceCenterInCrop(headFraction: Float): Float = 0.5f + FACE_DROP * headFraction
}
