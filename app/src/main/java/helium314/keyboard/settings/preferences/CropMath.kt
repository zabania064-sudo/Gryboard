// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.settings.preferences

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Gryboard v0.2.1: pure crop transform math shared by the editor preview and
 * the bitmap save, so what Grimm frames is exactly what gets saved (WYSIWYG).
 *
 * Model: the crop frame is a fixed keyboard-aspect rectangle (frameW x frameH
 * in editor pixels). The image is placed behind it with a uniform [scale]
 * (editor px per bitmap px) and top-left [offsetX]/[offsetY] relative to the
 * frame's top-left. Saving renders that same placement into an output bitmap
 * of outW x outH where outH/outW == frameH/frameW, scaled by outW/frameW.
 * No auto-fit, no re-zoom, no aspect change anywhere in the chain.
 */
object CropMath {

    /** Scale at which the image exactly covers the frame (no empty bars). */
    fun coverScale(bmpW: Int, bmpH: Int, frameW: Float, frameH: Float): Float =
        max(frameW / bmpW, frameH / bmpH)

    /** Scale at which the whole image fits inside the frame (bars possible). */
    fun fitScale(bmpW: Int, bmpH: Int, frameW: Float, frameH: Float): Float =
        min(frameW / bmpW, frameH / bmpH)

    /** Initial placement: cover the frame, centered. Returns scale, offsetX, offsetY. */
    fun initialPlacement(bmpW: Int, bmpH: Int, frameW: Float, frameH: Float): Triple<Float, Float, Float> {
        val s = coverScale(bmpW, bmpH, frameW, frameH)
        return Triple(s, (frameW - bmpW * s) / 2f, (frameH - bmpH * s) / 2f)
    }

    /** Zoom limits: allow shrinking to fit-inside (whole art visible) up to 5x cover. */
    fun clampScale(scale: Float, bmpW: Int, bmpH: Int, frameW: Float, frameH: Float): Float =
        scale.coerceIn(fitScale(bmpW, bmpH, frameW, frameH), coverScale(bmpW, bmpH, frameW, frameH) * 5f)

    /**
     * Clamp pan so the image never leaves a gap on an axis where it covers the
     * frame, and stays reachable (at least half visible) where it does not.
     */
    fun clampOffset(
        offsetX: Float, offsetY: Float, scale: Float,
        bmpW: Int, bmpH: Int, frameW: Float, frameH: Float,
    ): Pair<Float, Float> {
        val imgW = bmpW * scale
        val imgH = bmpH * scale
        val x = if (imgW >= frameW) offsetX.coerceIn(frameW - imgW, 0f)
                else offsetX.coerceIn(-imgW / 2f, frameW - imgW / 2f)
        val y = if (imgH >= frameH) offsetY.coerceIn(frameH - imgH, 0f)
                else offsetY.coerceIn(-imgH / 2f, frameH - imgH / 2f)
        return x to y
    }

    /** Zoom by [factor] keeping the bitmap point under the frame-space focal point fixed. */
    fun zoomAround(
        scale: Float, offsetX: Float, offsetY: Float,
        focalX: Float, focalY: Float, factor: Float,
        bmpW: Int, bmpH: Int, frameW: Float, frameH: Float,
    ): Triple<Float, Float, Float> {
        val newScale = clampScale(scale * factor, bmpW, bmpH, frameW, frameH)
        val applied = newScale / scale
        val nx = focalX - (focalX - offsetX) * applied
        val ny = focalY - (focalY - offsetY) * applied
        val (cx, cy) = clampOffset(nx, ny, newScale, bmpW, bmpH, frameW, frameH)
        return Triple(newScale, cx, cy)
    }

    /** Output bitmap height for a given output width, preserving frame aspect exactly. */
    fun outputHeight(outW: Int, frameW: Float, frameH: Float): Int =
        (outW * frameH / frameW).roundToInt().coerceAtLeast(1)

    /**
     * Save transform: editor placement -> output bitmap placement.
     * Returns (matrixScale, translateX, translateY) for canvas drawBitmap.
     */
    fun saveTransform(
        scale: Float, offsetX: Float, offsetY: Float,
        frameW: Float, outW: Int,
    ): Triple<Float, Float, Float> {
        val factor = outW / frameW
        return Triple(scale * factor, offsetX * factor, offsetY * factor)
    }

    /**
     * Source-bitmap rectangle that lands inside the frame, for verification:
     * (left, top, right, bottom) in bitmap pixels, clamped to bitmap bounds.
     */
    fun visibleSourceRect(
        scale: Float, offsetX: Float, offsetY: Float,
        bmpW: Int, bmpH: Int, frameW: Float, frameH: Float,
    ): FloatArray {
        val left = (-offsetX / scale).coerceIn(0f, bmpW.toFloat())
        val top = (-offsetY / scale).coerceIn(0f, bmpH.toFloat())
        val right = ((frameW - offsetX) / scale).coerceIn(0f, bmpW.toFloat())
        val bottom = ((frameH - offsetY) / scale).coerceIn(0f, bmpH.toFloat())
        return floatArrayOf(left, top, right, bottom)
    }
}
