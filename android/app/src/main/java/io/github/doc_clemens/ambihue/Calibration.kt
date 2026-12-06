package io.github.doc_clemens.ambihue

import org.json.JSONObject

/**
 * Light-strip calibration: the TV shows vertical colour bands, the phone moves the strip's ends,
 * and the strip shows – live – the band that lies above each of its segments.
 */
object Calibration {
    /** Same colours as the bands on the TV and in the phone preview (assets/web/index.html). */
    val BANDS = arrayOf(
        intArrayOf(255, 40, 40), intArrayOf(255, 150, 0), intArrayOf(255, 235, 0), intArrayOf(40, 220, 60),
        intArrayOf(0, 200, 255), intArrayOf(40, 60, 255), intArrayOf(220, 40, 255),
    )

    @Volatile var light: String? = null
        private set
    @Volatile var leftCm = 0f
    @Volatile var rightCm = 0f
    @Volatile var lastTouch = 0L
    /** Number of Hue channels of the light being calibrated (for the phone preview). */
    @Volatile var segments = 0

    val active get() = light != null

    /** "bands" = colour bands on the TV + live slider, "photo" = green screen + whole strip magenta for the camera. */
    @Volatile var mode = "bands"

    fun update(name: String, left: Float, right: Float) {
        leftCm = left; rightCm = right; lastTouch = System.currentTimeMillis(); light = name
    }

    fun stop() { light = null }

    fun band(u: Float): IntArray {
        val i = (((u.coerceIn(-1f, 1f) + 1) / 2) * BANDS.size).toInt().coerceIn(0, BANDS.size - 1)
        return BANDS[i]
    }

    /** Colours for one frame: segments of the calibrated light show their band, everything else is off. */
    fun frame(channelIds: List<Int>, stripIds: List<Int>, tvWidthCm: Int): Map<Int, FloatArray> {
        val out = HashMap<Int, FloatArray>()
        for (id in channelIds) out[id] = FloatArray(3)
        if (mode == "photo") { for (id in stripIds) out[id] = floatArrayOf(1f, 0f, 1f); return out }
        val (uL, uR) = Mapper.stripExtent(JSONObject().put("leftCm", leftCm.toDouble()).put("rightCm", rightCm.toDouble()), tvWidthCm) ?: return out
        val n = stripIds.size
        stripIds.forEachIndexed { idx, id ->
            val u = uL + (uR - uL) * (idx + 0.5f) / n
            val f = Mapper.fadeAt(u, uL, uR, true).coerceAtLeast(0.15f)
            val b = band(u)
            out[id] = FloatArray(3) { b[it] / 255f * f }
        }
        return out
    }
}
