package io.github.doc_clemens.ambihue

import org.json.JSONArray
import org.json.JSONObject

/** Things the app can find out by itself, so setup only asks for what it cannot know. */
object TvInfo {
    /** Philips model number, e.g. "55OLED810/12" (TP Vision system property), or null. */
    val model: String? by lazy {
        listOf("persist.odm.tpv.sys.ACR_ModName", "ro.odm.tpv.product.model", "ro.product.ctn").firstNotNullOfOrNull { key ->
            runCatching {
                Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as String
            }.getOrNull()?.takeIf { it.isNotBlank() }
        }
    }

    /** Screen diagonal in inches from the model number ("55OLED810" -> 55). */
    val diagonalInch: Int? get() = model?.let { Regex("^(\\d{2,3})[A-Z]").find(it)?.groupValues?.get(1)?.toIntOrNull() }

    /** Picture width of a 16:9 screen. */
    fun widthCm(inch: Int) = Math.round(inch * 2.54 * 16 / Math.sqrt(16.0 * 16 + 9 * 9)).toInt()
}

/** Light strips: known lengths by Hue model id, and the geometry the sync actually uses. */
object Strips {
    /** Free-standing strips with a known base length (cm). Play gradient TV strips (LCX001-3) sit on the TV and need nothing. */
    private val KNOWN_LENGTH = mapOf("LCX004" to 200)

    data class Info(val name: String, val model: String, val product: String, val channels: Int)

    fun knownLength(model: String) = KNOWN_LENGTH[model]

    /** Lights the user may want to align: everything with more than one channel (gradient strips) except TV-mounted Play strips. */
    fun candidates(hue: Hue, area: Hue.Area): List<Info> {
        val names = hue.channelNames(area)
        val models = hue.lightProducts(area)
        return names.values.groupingBy { it }.eachCount().filter { it.value > 1 }.mapNotNull { (n, c) ->
            val (m, p) = models[n] ?: ("" to "")
            if (m in setOf("LCX001", "LCX002", "LCX003")) null else Info(n, m, p, c)
        }
    }

    /** User settings plus automatic defaults for strips whose length is known from the Hue product data. */
    fun effective(user: JSONObject, strips: List<Info>): JSONObject {
        val out = JSONObject(user.toString())
        for (s in strips) {
            val known = knownLength(s.model) ?: continue
            val o = out.optJSONObject(s.name) ?: JSONObject().also { out.put(s.name, it) }
            // ends not aligned yet: the product's real length, centred under the TV
            if (!(o.has("leftCm") && o.has("rightCm"))) o.put("lengthCm", known).put("fade", true)
        }
        return out
    }

    /**
     * Versions before 0.6.2 could store a strip's length as the TV width (122 cm for a 2 m strip).
     * Once, replace values that do not match the product's real length with that length, centred.
     */
    fun fixStaleLengths(prefs: Prefs, strips: List<Info>) {
        if (prefs.lengthFixDone || strips.isEmpty()) return
        val l = prefs.lights; val w = prefs.tvWidthCm; var changed = false
        for (s in strips) {
            val known = knownLength(s.model) ?: continue
            val o = l.optJSONObject(s.name) ?: continue
            val total = if (o.has("leftCm") && o.has("rightCm")) o.getDouble("leftCm") + o.getDouble("rightCm") else o.optDouble("lengthCm", 0.0)
            if (total > 0 && kotlin.math.abs(total - known) > 3) {
                o.remove("lengthCm"); o.put("leftCm", known / 2.0).put("rightCm", known / 2.0).put("fade", true); changed = true
            }
        }
        if (changed) prefs.lights = l
        prefs.lengthFixDone = true
    }

    fun toJson(strips: List<Info>, user: JSONObject) = JSONArray().apply {
        for (s in strips) put(JSONObject().put("name", s.name).put("model", s.model).put("product", s.product).put("channels", s.channels)
            .put("knownLengthCm", knownLength(s.model) ?: JSONObject.NULL)
            .put("saved", user.optJSONObject(s.name) ?: JSONObject.NULL))
    }
}
