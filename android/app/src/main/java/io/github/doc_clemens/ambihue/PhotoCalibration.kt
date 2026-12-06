package io.github.doc_clemens.ambihue

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

/**
 * Camera calibration: the TV shows a plain green picture and the strip glows magenta along its whole length.
 * From one photo we find the screen (4 corners), undo the perspective, and measure where the strip starts
 * and ends relative to the picture's left/right edge.
 */
object PhotoCalibration {
    const val SCREEN_R = 0; const val SCREEN_G = 200; const val SCREEN_B = 0

    class Result(val ok: Boolean, val error: String? = null, val corners: List<FloatArray> = emptyList(),
                 val stripEnds: List<FloatArray> = emptyList(), val leftCm: Float = 0f, val rightCm: Float = 0f,
                 val width: Int = 0, val height: Int = 0) {
        fun json(): JSONObject = JSONObject().put("ok", ok).put("error", error ?: JSONObject.NULL)
            .put("width", width).put("height", height)
            .put("corners", JSONArray(corners.map { JSONArray(listOf(it[0].toDouble(), it[1].toDouble())) }))
            .put("strip", JSONArray(stripEnds.map { JSONArray(listOf(it[0].toDouble(), it[1].toDouble())) }))
            .put("leftCm", leftCm.toDouble()).put("rightCm", rightCm.toDouble())
    }

    private fun fail(msg: String) = Result(false, msg)

    fun analyze(jpeg: ByteArray, tvWidthCm: Int): Result {
        val src = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return fail("image")
        // work on ~640 px wide image; coordinates are returned in that image's pixels (the phone scales them)
        val scale = min(1f, 640f / src.width)
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(src, (src.width * scale).toInt(), (src.height * scale).toInt(), true) else src
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h); bmp.getPixels(px, 0, w, 0, 0, w, h)

        // ---- screen: strongly green pixels, brightest part only (Ambilight glow on the wall is dimmer)
        val greenness = FloatArray(w * h)
        val gs = ArrayList<Float>()
        for (i in px.indices) {
            val c = px[i]; val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
            val d = g - max(r, b)
            if (d > 35 && g > 70) { greenness[i] = g.toFloat(); gs.add(g.toFloat()) }
        }
        if (gs.size < w * h / 100) return fail("screen")
        gs.sort()
        val gTh = gs[(gs.size * 0.9).toInt().coerceAtMost(gs.size - 1)] * 0.6f
        val mask = BooleanArray(w * h) { greenness[it] >= gTh && greenness[it] > 0 }
        val comp = largestComponent(mask, w, h) ?: return fail("screen")
        if (comp.size < w * h / 80) return fail("screen")
        var tl = comp[0]; var tr = comp[0]; var br = comp[0]; var bl = comp[0]
        for (i in comp) {
            val x = i % w; val y = i / w
            if (x + y < tl % w + tl / w) tl = i
            if (x + y > br % w + br / w) br = i
            if (x - y > tr % w - tr / w) tr = i
            if (x - y < bl % w - bl / w) bl = i
        }
        val corners = listOf(tl, tr, br, bl).map { floatArrayOf((it % w).toFloat(), (it / w).toFloat()) }
        val hm = homography(corners) ?: return fail("screen")

        // ---- strip: magenta pixels below the screen's bottom edge, in screen coordinates (u: 0..1 = picture width)
        val us = ArrayList<Float>()
        val ys = ArrayList<Float>()
        for (y in 0 until h) for (x in 0 until w) {
            val c = px[y * w + x]; val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
            if (r < 80 || b < 80 || g > 0.65f * min(r, b)) continue
            val (u, v) = apply(hm, x.toFloat(), y.toFloat())
            if (v < 1.0f || v > 2.5f || u < -1.5f || u > 2.5f) continue
            us.add(u); ys.add(y.toFloat())
        }
        if (us.size < 40) return fail("strip")
        val sortedU = us.sorted()
        val uL = sortedU[(sortedU.size * 0.02).toInt()]
        val uR = sortedU[(sortedU.size * 0.98).toInt().coerceAtMost(sortedU.size - 1)]
        val yMid = ys.sorted()[ys.size / 2]
        val inv = invert(hm) ?: return fail("screen")
        val vStrip = apply(hm, ((corners[2][0] + corners[3][0]) / 2), yMid).second
        val endL = apply(inv, uL, vStrip); val endR = apply(inv, uR, vStrip)
        return Result(true, null, corners, listOf(floatArrayOf(endL.first, endL.second), floatArrayOf(endR.first, endR.second)),
            leftCm = (0.5f - uL) * tvWidthCm, rightCm = (uR - 0.5f) * tvWidthCm, width = w, height = h)
    }

    private fun largestComponent(mask: BooleanArray, w: Int, h: Int): IntArray? {
        val label = IntArray(mask.size)
        var best: IntArray? = null
        var id = 0
        val stack = IntArray(mask.size)
        for (s in mask.indices) {
            if (!mask[s] || label[s] != 0) continue
            id++
            var sp = 0; stack[sp++] = s; label[s] = id
            val members = ArrayList<Int>()
            while (sp > 0) {
                val i = stack[--sp]; members.add(i)
                val x = i % w; val y = i / w
                if (x > 0 && mask[i - 1] && label[i - 1] == 0) { label[i - 1] = id; stack[sp++] = i - 1 }
                if (x < w - 1 && mask[i + 1] && label[i + 1] == 0) { label[i + 1] = id; stack[sp++] = i + 1 }
                if (y > 0 && mask[i - w] && label[i - w] == 0) { label[i - w] = id; stack[sp++] = i - w }
                if (y < h - 1 && mask[i + w] && label[i + w] == 0) { label[i + w] = id; stack[sp++] = i + w }
            }
            if (best == null || members.size > best.size) best = members.toIntArray()
        }
        return best
    }

    /** Homography mapping the 4 image corners (TL, TR, BR, BL) to the unit square. */
    private fun homography(c: List<FloatArray>): DoubleArray? {
        val dst = listOf(0.0 to 0.0, 1.0 to 0.0, 1.0 to 1.0, 0.0 to 1.0)
        val a = Array(8) { DoubleArray(9) }
        for (k in 0 until 4) {
            val x = c[k][0].toDouble(); val y = c[k][1].toDouble(); val (u, v) = dst[k]
            a[2 * k] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
            a[2 * k + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
        }
        val sol = solve(a) ?: return null
        return doubleArrayOf(sol[0], sol[1], sol[2], sol[3], sol[4], sol[5], sol[6], sol[7], 1.0)
    }

    private fun solve(a: Array<DoubleArray>): DoubleArray? {
        val n = 8
        for (col in 0 until n) {
            var piv = col
            for (r in col + 1 until n) if (kotlin.math.abs(a[r][col]) > kotlin.math.abs(a[piv][col])) piv = r
            if (kotlin.math.abs(a[piv][col]) < 1e-12) return null
            val t = a[col]; a[col] = a[piv]; a[piv] = t
            for (r in 0 until n) if (r != col) {
                val f = a[r][col] / a[col][col]
                for (k in col..n) a[r][k] -= f * a[col][k]
            }
        }
        return DoubleArray(n) { a[it][n] / a[it][it] }
    }

    private fun apply(m: DoubleArray, x: Float, y: Float): Pair<Float, Float> {
        val d = m[6] * x + m[7] * y + m[8]
        return ((m[0] * x + m[1] * y + m[2]) / d).toFloat() to ((m[3] * x + m[4] * y + m[5]) / d).toFloat()
    }

    private fun invert(m: DoubleArray): DoubleArray? {
        val (a, b, c) = Triple(m[0], m[1], m[2]); val (d, e, f) = Triple(m[3], m[4], m[5]); val (g, hh, i) = Triple(m[6], m[7], m[8])
        val det = a * (e * i - f * hh) - b * (d * i - f * g) + c * (d * hh - e * g)
        if (kotlin.math.abs(det) < 1e-12) return null
        return doubleArrayOf(
            (e * i - f * hh) / det, (c * hh - b * i) / det, (b * f - c * e) / det,
            (f * g - d * i) / det, (a * i - c * g) / det, (c * d - a * f) / det,
            (d * hh - e * g) / det, (b * g - a * hh) / det, (a * e - b * d) / det)
    }
}
