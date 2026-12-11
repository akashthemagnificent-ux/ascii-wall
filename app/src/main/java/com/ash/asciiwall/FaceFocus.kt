package com.ash.asciiwall

import android.graphics.Bitmap
import android.media.FaceDetector
import kotlin.math.max

/**
 * Finds the subject of a photo and says where the crop should look.
 *
 * Faces are found with the detector built into Android, so the app still ships
 * with no extra library. When no face is found the head is assumed to sit in
 * the upper part of the picture, which is right for most phone portraits.
 */
object FaceFocus {

    /** The wallpaper is drawn in this shape, so the crop is cut to it. */
    private const val TARGET_ASPECT = 9f / 19.5f

    /**
     * Returns (focusX, focusY) for [AsciiRenderer.focusX]/[focusY], given the
     * picture and the centre of the face in it, or the default for no face.
     */
    fun focusFor(bitmap: Bitmap, faceCx: Float, faceCy: Float, found: Boolean): Pair<Float, Float> {
        val iw = bitmap.width.toFloat()
        val ih = bitmap.height.toFloat()
        var cropW = iw
        var cropH = iw / TARGET_ASPECT
        if (cropH > ih) {
            cropH = ih
            cropW = ih * TARGET_ASPECT
        }
        val slackX = max(0f, iw - cropW)
        val slackY = max(0f, ih - cropH)
        val cx = if (found) faceCx else iw * 0.5f
        val cy = if (found) faceCy else ih * 0.34f
        // Keep the face a little above the middle of the screen, which leaves
        // room for the body and the clock line.
        val wantX = cx - cropW * 0.5f
        val wantY = cy - cropH * 0.42f
        val fx = if (slackX > 1f) (wantX / slackX).coerceIn(0f, 1f) else 0.5f
        val fy = if (slackY > 1f) (wantY / slackY).coerceIn(0f, 1f) else 0.5f
        return fx to fy
    }

    /** Largest face in the picture, as a centre point, or null. */
    fun biggestFace(bitmap: Bitmap): Pair<Float, Float>? {
        val probe = downscale(bitmap, 480)
        val rgb565 = try {
            probe.copy(Bitmap.Config.RGB_565, false)
        } catch (_: Throwable) {
            null
        } ?: return null
        return try {
            val detector = FaceDetector(rgb565.width, rgb565.height, 8)
            val faces = arrayOfNulls<FaceDetector.Face>(8)
            val count = detector.findFaces(rgb565, faces)
            var best: FaceDetector.Face? = null
            var bestEye = 0f
            for (i in 0 until count) {
                val f = faces[i] ?: continue
                val eye = try { f.eyesDistance() } catch (_: Throwable) { 0f }
                if (eye > bestEye) { bestEye = eye; best = f }
            }
            val face = best ?: return null
            val mid = android.graphics.PointF()
            face.getMidPoint(mid)
            // FaceDetector works on the downscaled copy, so the centre is in
            // that copy's pixels. Convert back to the full picture.
            val k = bitmap.width.toFloat() / rgb565.width
            mid.x * k to mid.y * k
        } catch (_: Throwable) {
            null
        } finally {
            if (rgb565 !== probe) rgb565.recycle()
            if (probe !== bitmap) probe.recycle()
        }
    }

    private fun downscale(src: Bitmap, maxEdge: Int): Bitmap {
        val longest = max(src.width, src.height)
        if (longest <= maxEdge && src.width % 2 == 0) return src
        val k = if (longest <= maxEdge) 1f else maxEdge.toFloat() / longest
        // FaceDetector needs an even width, so round down to one.
        val w = max(2, (((src.width * k).toInt()) / 2) * 2)
        val h = max(2, (src.height * k).toInt())
        return Bitmap.createScaledBitmap(src, w, h, true)
    }
}
