package com.miui.volumebar.ui

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * The glass of [GlassPill] for Android 11 and 12, which have no RuntimeShader. It does the same maths as
 * the Android 13 shader (GLASS_PILL_SKSL) on the processor, once per size, at a reduced resolution. The
 * backdrop is already soft, so the lower resolution is not visible, and nothing here depends on the
 * phone's graphics driver. The filled part of the bar is drawn on top by the caller.
 */
internal class GlassCpu {
    private var out: Bitmap? = null
    private var pixels = IntArray(0)

    private var key: FloatArray? = null
    private var keyPhoto: IntArray? = null

    /** Pixels of the backdrop, read once per backdrop image. */
    class Photo(bitmap: Bitmap) {
        val w = bitmap.width
        val h = bitmap.height
        val data = IntArray(w * h).also { bitmap.getPixels(it, 0, w, 0, 0, w, h) }
    }

    /**
     * Renders the glass for a pill of [w] x [h] pixels whose top-left corner is at ([ox], [oy]) on the
     * display. [sx] and [sy] convert display pixels to backdrop pixels. Returns a small bitmap that is to be
     * stretched over the pill and clipped to its rounded shape. The same bitmap is returned again while
     * nothing has changed.
     */
    fun render(
        photo: Photo, sx: Float, sy: Float, ox: Float, oy: Float, w: Float, h: Float,
        radius: Float, unit: Float, calm: Float, darken: Float
    ): Bitmap? {
        if (w < 2f || h < 2f) return null
        // About 20 000 pixels is plenty: the backdrop is blurred anyway
        val rs = min(0.5f, sqrt(20000f / (w * h)))
        val bw = max(2, (w * rs).toInt())
        val bh = max(2, (h * rs).toInt())

        val k = floatArrayOf(sx, sy, ox, oy, w, h, radius, unit, calm, darken)
        val same = key?.contentEquals(k) == true && keyPhoto === photo.data && out != null && out!!.width == bw && out!!.height == bh
        if (same) return out

        var bmp = out
        if (bmp == null || bmp.width != bw || bmp.height != bh) {
            bmp?.recycle()
            bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            out = bmp
            pixels = IntArray(bw * bh)
        }
        key = k
        keyPhoto = photo.data

        val hsx = w * 0.5f
        val hsy = h * 0.5f
        val r = min(radius, min(hsx, hsy))
        val wu = min(min(w, h), unit)
        val pw = photo.w
        val ph = photo.h
        val data = photo.data
        val calmOn = calm > 0.01f
        val reach = 16f * calm

        for (iy in 0 until bh) {
            val py = (iy + 0.5f) / rs
            val cy = py - hsy
            for (ix in 0 until bw) {
                val px = (ix + 0.5f) / rs
                val cx = px - hsx

                val d = sdBox(cx, cy, hsx, hsy, r)
                val depth = -d
                val gx = sdBox(cx + 1f, cy, hsx, hsy, r) - sdBox(cx - 1f, cy, hsx, hsy, r)
                val gy = sdBox(cx, cy + 1f, hsx, hsy, r) - sdBox(cx, cy - 1f, hsx, hsy, r)
                val gl = sqrt(gx * gx + gy * gy)
                val nx: Float
                val ny: Float
                if (gl > 0.0001f) { nx = gx / gl; ny = gy / gl } else { nx = 0f; ny = -1f }

                // The glass bends what lies behind it only along the top cap
                val up = (-ny).coerceIn(0f, 1f)
                val topFacing = up * sqrt(up)
                val edge = 1f - smooth(0f, wu * 0.34f, depth)
                val pull = edge * edge * wu * (0.20f * topFacing + 0.02f) * (1f - 0.8f * calm)
                val qx = px + nx * pull
                val qy = py + ny * pull
                val fx = nx * edge * edge * 0.8f
                val fy = ny * edge * edge * 0.8f

                val u = (qx + ox) * sx
                val v = (qy + oy) * sy
                val fu = fx * sx
                val fv = fy * sy
                var cr = ((at(data, pw, ph, u + fu, v + fv) shr 16) and 0xFF) / 255f
                var cg = ((at(data, pw, ph, u, v) shr 8) and 0xFF) / 255f
                var cb = (at(data, pw, ph, u - fu, v - fv) and 0xFF) / 255f

                if (calmOn) {
                    // Calm glass is frosted: a wider soft blur of the same spot
                    val rx = reach * sx
                    val ry = reach * sy
                    val a = at(data, pw, ph, u + rx, v)
                    val b = at(data, pw, ph, u - rx, v)
                    val c = at(data, pw, ph, u, v + ry)
                    val e = at(data, pw, ph, u, v - ry)
                    val sr = cr * 0.4f + 0.15f * (chan(a, 16) + chan(b, 16) + chan(c, 16) + chan(e, 16))
                    val sg = cg * 0.4f + 0.15f * (chan(a, 8) + chan(b, 8) + chan(c, 8) + chan(e, 8))
                    val sb = cb * 0.4f + 0.15f * (chan(a, 0) + chan(b, 0) + chan(c, 0) + chan(e, 0))
                    cr += (sr - cr) * calm
                    cg += (sg - cg) * calm
                    cb += (sb - cb) * calm
                }

                // A soft, milky grey wash: darks come up a little, colours are calmer
                val lum = cr * 0.299f + cg * 0.587f + cb * 0.114f
                cr = lum + (cr - lum) * 0.70f
                cg = lum + (cg - lum) * 0.70f
                cb = lum + (cb - lum) * 0.70f
                val veil = 0.34f + (0.80f - 0.34f) * calm
                cr += (0.62f - cr) * veil
                cg += (0.60f - cg) * veil
                cb += (0.58f - cb) * veil
                if (darken > 0f) {
                    cr += (cr * 0.30f + 0.02f - cr) * darken
                    cg += (cg * 0.30f + 0.02f - cg) * darken
                    cb += (cb * 0.30f + 0.02f - cb) * darken
                }

                pixels[iy * bw + ix] = (0xFF shl 24) or (to8(cr) shl 16) or (to8(cg) shl 8) or to8(cb)
            }
        }
        bmp.setPixels(pixels, 0, bw, 0, 0, bw, bh)
        return bmp
    }

    private fun at(data: IntArray, w: Int, h: Int, u: Float, v: Float): Int {
        val x = u.toInt().coerceIn(0, w - 1)
        val y = v.toInt().coerceIn(0, h - 1)
        return data[y * w + x]
    }

    private fun chan(c: Int, shift: Int) = ((c shr shift) and 0xFF) / 255f

    private fun to8(v: Float) = (v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun sdBox(px: Float, py: Float, bx: Float, by: Float, r: Float): Float {
        val qx = abs(px) - bx + r
        val qy = abs(py) - by + r
        val mx = max(qx, 0f)
        val my = max(qy, 0f)
        return min(max(qx, qy), 0f) + sqrt(mx * mx + my * my) - r
    }
}
