package com.mtgscanner.app.scan

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import androidx.camera.core.ImageProxy
import kotlin.math.max

/**
 * The on-screen card frame, and the maths to map it onto the captured photo
 * so OCR only sees the card (with the name at the top, info line at the bottom).
 */
object CardGuide {
    /** MTG cards are 63 × 88 mm. */
    const val ASPECT = 63f / 88f

    fun rectInView(viewW: Float, viewH: Float): RectF {
        var w = viewW * 0.80f
        var h = w / ASPECT
        if (h > viewH * 0.70f) {
            h = viewH * 0.70f
            w = h * ASPECT
        }
        val left = (viewW - w) / 2f
        val top = (viewH - h) / 2f
        return RectF(left, top, left + w, top + h)
    }

    /** Maps the guide frame from a FILL_CENTER preview of size view onto an upright image. */
    fun cropRectInImage(viewW: Int, viewH: Int, imgW: Int, imgH: Int): Rect {
        val g = rectInView(viewW.toFloat(), viewH.toFloat())
        val scale = max(viewW / imgW.toFloat(), viewH / imgH.toFloat())
        fun mapX(x: Float) = ((x - viewW / 2f) / scale + imgW / 2f).coerceIn(0f, imgW.toFloat())
        fun mapY(y: Float) = ((y - viewH / 2f) / scale + imgH / 2f).coerceIn(0f, imgH.toFloat())
        val padX = g.width() * 0.04f
        val padY = g.height() * 0.04f
        val rect = Rect(
            mapX(g.left - padX).toInt(),
            mapY(g.top - padY).toInt(),
            mapX(g.right + padX).toInt(),
            mapY(g.bottom + padY).toInt(),
        )
        return if (rect.width() > 10 && rect.height() > 10) rect else Rect(0, 0, imgW, imgH)
    }
}

/**
 * CameraX turns frames by how the device is held, but the card's outline is on the screen, which may not have turned along:
 * when that's locked, or the device is held flat above a card. [forScreen] is what the turn would be for the screen as it is.
 */
fun turnToScreen(forScreen: Int, byCameraX: Int): Int = (forScreen - byCameraX).mod(360)

/** Turns a captured frame into an upright bitmap cropped to the card guide. [turn] comes from [turnToScreen]. */
fun ImageProxy.toCardBitmap(viewW: Int, viewH: Int, turn: Int = 0): Bitmap {
    val raw = toBitmap()

    // Apply the viewport crop if CameraX reported one but didn't bake it into the bitmap.
    val crop = cropRect
    val cropped = if (raw.width == width && raw.height == height &&
        (crop.width() != width || crop.height() != height)
    ) {
        Bitmap.createBitmap(raw, crop.left, crop.top, crop.width(), crop.height())
    } else raw

    val rotation = (imageInfo.rotationDegrees + turn).mod(360)
    val onSide = rotation % 180 != 0
    val uprightW = if (onSide) cropped.height else cropped.width
    val uprightH = if (onSide) cropped.width else cropped.height
    val card = if (viewW <= 0 || viewH <= 0) Rect(0, 0, uprightW, uprightH) else CardGuide.cropRectInImage(viewW, viewH, uprightW, uprightH)
    // Only the card is turned. Turning the whole picture first takes several times as long.
    val r = beforeTurn(card, rotation, cropped.width, cropped.height)
    return Bitmap.createBitmap(cropped, r.left, r.top, r.width(), r.height(), Matrix().apply { postRotate(rotation.toFloat()) }, true)
}

/** Where [r], a part of a picture that was turned clockwise by [rotation], was in the picture of [w] by [h] before that. */
internal fun beforeTurn(r: Rect, rotation: Int, w: Int, h: Int): Rect = when (rotation) {
    90 -> Rect(r.top, h - r.right, r.bottom, h - r.left)
    180 -> Rect(w - r.right, h - r.bottom, w - r.left, h - r.top)
    270 -> Rect(w - r.bottom, r.left, w - r.top, r.right)
    else -> r
}
