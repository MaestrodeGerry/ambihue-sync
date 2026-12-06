package io.github.doc_clemens.ambihue

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

typealias Zone = Pair<String, Int>

/**
 * Maps Ambilight zones (screen edges) onto Hue entertainment channels.
 * Screen space: u = -1 left .. 1 right, v = -1 bottom .. 1 top.
 * Hue channel positions: x = left/right, y = depth (ignored), z = height.
 */
class Mapper(
    topology: JSONObject,
    channels: JSONArray,
    names: Map<Int, String>,
    lights: JSONObject,
    tvWidthCm: Int,
    private val spread: Float = 0.3f,
    /**
     * Where light strips under the TV take their colours from (TVs without bottom LEDs):
     * "edges" = part under the TV copies the top-edge column above it, overhang takes the lowest side zone;
     * "mix" = all zones interpolated; "bottom" = gradient between the lowest side zones; "top" = top-edge columns.
     */
    private val bottomSource: String = "edges",
    /** Channels that are points along an under-TV strip, with their real position (x may lie beyond -1..1). */
    stripPoints: Set<Int> = emptySet(),
) {
    private val zones = HashMap<Zone, FloatArray>()
    private val mapping = HashMap<Int, List<Pair<Float, Zone>>>()
    private val tops = ArrayList<Pair<Float, Zone>>()
    private val hasBottom: Boolean

    init {
        val nl = topology.optInt("left"); val nt = topology.optInt("top")
        val nr = topology.optInt("right"); val nb = topology.optInt("bottom")
        for (i in 0 until nl) zones["left" to i] = floatArrayOf(-1f, -1f + (2 * i + 1f) / nl)
        for (i in 0 until nt) zones["top" to i] = floatArrayOf(-1f + (2 * i + 1f) / nt, 1f)
        for (i in 0 until nr) zones["right" to i] = floatArrayOf(1f, -1f + (2 * i + 1f) / nr)
        for (i in 0 until nb) zones["bottom" to i] = floatArrayOf(1f - (2 * i + 1f) / nb, -1f)
        hasBottom = nb > 0
        if (!hasBottom) for (i in 0 until 15) zones["vbottom" to i] = floatArrayOf(-1f + (2 * i + 1f) / 15, -1f)
        for ((k, p) in zones) if (k.first == "top") tops.add(p[0] to k)
        tops.sortBy { it.first }

        // sample points per channel: (u, v, gain)
        val samples = HashMap<Int, List<FloatArray>>()
        val byLight = HashMap<String, MutableList<Int>>()
        val pos = HashMap<Int, FloatArray>()
        for (i in 0 until channels.length()) {
            val ch = channels.getJSONObject(i)
            val id = ch.getInt("channel_id")
            val p = ch.getJSONObject("position")
            pos[id] = floatArrayOf(p.getDouble("x").toFloat(), p.getDouble("z").toFloat())
            samples[id] = listOf(floatArrayOf(pos[id]!![0], pos[id]!![1], 1f))
            names[id]?.let { byLight.getOrPut(it) { mutableListOf() }.add(id) }
        }
        val stripIds = HashSet(stripPoints)
        // strips wider than the TV: spread the channels over the physical strip, picture on the TV-wide middle
        for (name in lights.keys()) {
            val o = lights.optJSONObject(name) ?: continue
            val ids = byLight[name]?.sortedBy { pos[it]!![0] }?.let { if (o.optBoolean("reverse")) it.reversed() else it } ?: continue
            val (uL, uR) = stripExtent(o, tvWidthCm) ?: continue
            val fade = o.optBoolean("fade", true)
            val v = o.optDouble("v", -1.15).toFloat()
            val n = ids.size
            ids.forEachIndexed { idx, id ->
                val a0 = uL + (uR - uL) * idx / n
                val a1 = uL + (uR - uL) * (idx + 1) / n
                samples[id] = (0 until 7).map { j ->
                    val u = a0 + (a1 - a0) * (j + 0.5f) / 7
                    floatArrayOf(u, v, fadeAt(u, uL, uR, fade))
                }
                stripIds.add(id)
            }
        }
        val edges = bottomSource == "edges" && !hasBottom && tops.isNotEmpty() && ("left" to 0) in zones && ("right" to 0) in zones
        val fadeU = EDGE_FADE_CM / (tvWidthCm / 2f)
        for ((id, ss) in samples) {
            val acc = HashMap<Zone, Float>()
            val strip = id in stripIds
            for (s0 in ss) {
                if (strip && edges) {
                    // under the TV: the top-edge column above; beyond the TV: the lowest side zone; short crossfade at the edge
                    val u = s0[0]; val g = s0[2] / ss.size
                    val e = (((abs(u) - (1 - fadeU / 2)) / fadeU).coerceIn(0f, 1f)).let { it * it * (3 - 2 * it) }
                    val side: Zone = if (u < 0) "left" to 0 else "right" to 0
                    if (e > 0) acc[side] = (acc[side] ?: 0f) + g * e
                    if (e < 1) for ((k, w) in topWeights(u.coerceIn(-1f, 1f))) acc[k] = (acc[k] ?: 0f) + g * (1 - e) * w
                    continue
                }
                val s = if (strip) floatArrayOf(s0[0].coerceIn(-1f, 1f), s0[1], s0[2]) else s0
                val w = zones.map { (k, z) ->
                    val d2 = (s[0] - z[0]).pow(2) + (s[1] - z[1]).pow(2)
                    k to exp(-d2 / (2 * spread * spread))
                }
                val sum = w.sumOf { it.second.toDouble() }.toFloat().takeIf { it > 0 } ?: 1f
                for ((k, x) in w) acc[k] = (acc[k] ?: 0f) + s[2] * x / sum / ss.size
            }
            mapping[id] = acc.filter { it.value > 0.01f }.map { it.value to it.key }
        }
    }

    val channelIds: Set<Int> get() = mapping.keys

    companion object {
        /** Width of the crossfade between top-edge colour and side colour at the TV's left/right edge. */
        const val EDGE_FADE_CM = 8f

        /**
         * Physical extent of a light strip in screen units (TV picture = -1..1), from the light's settings:
         * leftCm/rightCm = distance from the TV centre to the strip's left/right end (asymmetric strips),
         * or lengthCm for a strip centred under the TV. null = no strip geometry set.
         */
        fun stripExtent(o: JSONObject, tvWidthCm: Int): Pair<Float, Float>? {
            val half = tvWidthCm / 2f
            if (o.has("leftCm") && o.has("rightCm"))
                return -o.getDouble("leftCm").toFloat() / half to o.getDouble("rightCm").toFloat() / half
            val len = o.optDouble("lengthCm", 0.0).toFloat()
            if (len <= 0) return null
            if (len <= tvWidthCm) return -1f to 1f   // not wider than the TV: spread over the whole picture
            return -len / 2 / half to len / 2 / half
        }

        /** Strip parts beyond the picture carry the edge colour and fade out towards the strip's end. */
        fun fadeAt(u: Float, uL: Float, uR: Float, fade: Boolean): Float {
            if (!fade) return 1f
            if (u < -1 && uL < -1) return max(0f, 1 - (-1 - u) / (-1 - uL))
            if (u > 1 && uR > 1) return max(0f, 1 - (u - 1) / (uR - 1))
            return 1f
        }
    }

    /** Linear interpolation between the two top zones around u. */
    private fun topWeights(u: Float): List<Pair<Zone, Float>> {
        if (u <= tops.first().first) return listOf(tops.first().second to 1f)
        for (i in 0 until tops.size - 1) {
            val (u0, k0) = tops[i]; val (u1, k1) = tops[i + 1]
            if (u <= u1) { val t = (u - u0) / (u1 - u0); return listOf(k0 to 1 - t, k1 to t) }
        }
        return listOf(tops.last().second to 1f)
    }

    private fun topAt(cols: Map<Zone, FloatArray>, u: Float): FloatArray? {
        if (tops.isEmpty()) return null
        if (u <= tops.first().first) return cols[tops.first().second]
        for (i in 0 until tops.size - 1) {
            val (u0, k0) = tops[i]; val (u1, k1) = tops[i + 1]
            if (u <= u1) {
                val c0 = cols[k0] ?: return null; val c1 = cols[k1] ?: return null
                val t = (u - u0) / (u1 - u0)
                return FloatArray(3) { c0[it] * (1 - t) + c1[it] * t }
            }
        }
        return cols[tops.last().second]
    }

    /**
     * No bottom LEDs: synthesise the bottom edge. "bottom": soft gradient between the lowest side zones
     * (the next zone up weighted in a little); "top": picture columns from the top edge; "mix" (default): 2-D
     * interpolation of all zones – each top column corrected by the top-to-bottom change seen at the sides.
     */
    private fun withVirtualBottom(cols: Map<Zone, FloatArray>): Map<Zone, FloatArray> {
        if (hasBottom) return cols
        fun low(side: String): FloatArray? {
            val c0 = cols[side to 0] ?: return null
            val c1 = cols[side to 1] ?: return c0
            return FloatArray(3) { c0[it] * 0.8f + c1[it] * 0.2f }
        }
        val l = low("left") ?: return cols
        val r = low("right") ?: return cols
        val out = HashMap(cols)
        for ((k, z) in zones) {
            if (k.first != "vbottom") continue
            val u = z[0]; val t = (u + 1) / 2
            val side = FloatArray(3) { l[it] * (1 - t) + r[it] * t }
            val top = topAt(cols, u)
            out[k] = when {
                top == null || bottomSource == "bottom" -> side
                bottomSource == "top" -> top
                else -> {
                    // Coons patch: the top-edge column above, shifted by how the colour changes from top to bottom
                    // at the two sides (lowest side zones vs. top corners), blended linearly across the picture.
                    // Every column keeps its own colour, the corners match the lowest side LEDs exactly.
                    val tl = cols[tops.first().second]!!; val tr = cols[tops.last().second]!!
                    FloatArray(3) { (top[it] + (l[it] - tl[it]) * (1 - t) + (r[it] - tr[it]) * t).coerceIn(0f, 1f) }
                }
            }
        }
        return out
    }

    fun map(cols: Map<Zone, FloatArray>): Map<Int, FloatArray> {
        val full = withVirtualBottom(cols)
        return mapping.mapValues { (_, ws) ->
            val c = FloatArray(3)
            for ((w, k) in ws) full[k]?.let { z -> for (i in 0..2) c[i] += w * z[i] }
            c
        }
    }
}

/** Exponential smoothing with faster reaction on scene cuts, plus colour tuning. */
class Smoother {
    private val state = HashMap<Int, FloatArray>()
    private var last = System.nanoTime()

    fun step(target: Map<Int, FloatArray>, tauMs: Int, brightness: Float, saturation: Float, sceneCut: Float = 0.35f): Map<Int, FloatArray> {
        val now = System.nanoTime()
        val dt = (now - last) / 1e9f
        last = now
        val out = HashMap<Int, FloatArray>()
        for ((id, t) in target) {
            val p = state[id] ?: t.copyOf()
            val jump = (0..2).maxOf { abs(t[it] - p[it]) }
            val tau = (if (jump > sceneCut) tauMs / 4f else tauMs.toFloat()) / 1000f
            val k = if (tau > 0) 1 - exp(-dt / tau) else 1f
            val n = FloatArray(3) { p[it] + (t[it] - p[it]) * k }
            state[id] = n
            var (r, g, b) = Triple(n[0], n[1], n[2])
            if (saturation != 1f) {
                val y = 0.2126f * r + 0.7152f * g + 0.0722f * b
                r = y + (r - y) * saturation; g = y + (g - y) * saturation; b = y + (b - y) * saturation
            }
            out[id] = floatArrayOf((r * brightness).coerceIn(0f, 1f), (g * brightness).coerceIn(0f, 1f), (b * brightness).coerceIn(0f, 1f))
        }
        return out
    }

    fun reset() = state.clear()
}
