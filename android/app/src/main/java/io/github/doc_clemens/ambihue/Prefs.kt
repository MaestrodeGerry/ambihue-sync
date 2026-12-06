package io.github.doc_clemens.ambihue

import android.content.Context
import org.json.JSONObject

/** All settings live in one SharedPreferences file. */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("ambihue", Context.MODE_PRIVATE)

    var tvHost: String get() = p.getString("tv_host", "127.0.0.1")!!; set(v) = p.edit().putString("tv_host", v).apply()
    var tvUser: String? get() = p.getString("tv_user", null); set(v) = p.edit().putString("tv_user", v).apply()
    var tvPass: String? get() = p.getString("tv_pass", null); set(v) = p.edit().putString("tv_pass", v).apply()

    var bridgeIp: String? get() = p.getString("bridge_ip", null); set(v) = p.edit().putString("bridge_ip", v).apply()
    var appKey: String? get() = p.getString("app_key", null); set(v) = p.edit().putString("app_key", v).apply()
    var clientKey: String? get() = p.getString("client_key", null); set(v) = p.edit().putString("client_key", v).apply()
    var areaId: String? get() = p.getString("area_id", null); set(v) = p.edit().putString("area_id", v).apply()
    var areaName: String? get() = p.getString("area_name", null); set(v) = p.edit().putString("area_name", v).apply()

    /** "ambilight" = sync while the TV's Ambilight is on, "always", "off" */
    var mode: String get() = p.getString("mode", "ambilight")!!; set(v) = p.edit().putString("mode", v).apply()
    var smoothingMs: Int get() = p.getInt("smoothing_ms", 300); set(v) = p.edit().putInt("smoothing_ms", v).apply()
    var brightness: Float get() = p.getFloat("brightness", 1f); set(v) = p.edit().putFloat("brightness", v).apply()
    /** Where the strip under the TV takes its colours from on TVs without bottom LEDs: edges | mix | bottom | top */
    var colorSource: String get() = p.getString("color_source", "edges")!!; set(v) = p.edit().putString("color_source", v).apply()
    var saturation: Float get() = p.getFloat("saturation", 1f); set(v) = p.edit().putFloat("saturation", v).apply()
    /** Picture width: set by the user, else derived from the TV's model number (e.g. 55" -> 122 cm). 0 resets to automatic. */
    var tvWidthCm: Int
        get() = if (p.contains("tv_width_cm")) p.getInt("tv_width_cm", 122) else TvInfo.diagonalInch?.let { TvInfo.widthCm(it) } ?: 122
        set(v) { if (v <= 0) p.edit().remove("tv_width_cm").apply() else p.edit().putInt("tv_width_cm", v).apply() }
    val tvWidthAuto get() = !p.contains("tv_width_cm") && TvInfo.diagonalInch != null

    /** per light name: {"lengthCm":200,"fade":true} for strips wider than the TV */
    var lights: JSONObject
        get() = runCatching { JSONObject(p.getString("lights", "{}")!!) }.getOrDefault(JSONObject())
        set(v) = p.edit().putString("lights", v.toString()).apply()

    /** One-time repair of strip lengths saved as "TV width" by versions before 0.6.2. */
    var lengthFixDone: Boolean get() = p.getBoolean("length_fix_062", false); set(v) = p.edit().putBoolean("length_fix_062", v).apply()

    /** Secret in the QR code; the phone page needs it for every API call. */
    val webToken: String
        get() = p.getString("web_token", null) ?: java.util.UUID.randomUUID().toString().replace("-", "").take(20)
            .also { p.edit().putString("web_token", it).apply() }

    fun resetPairing() = p.edit().remove("tv_user").remove("tv_pass").remove("bridge_ip").remove("app_key")
        .remove("client_key").remove("area_id").remove("area_name").apply()

    val tvPaired get() = tvUser != null && tvPass != null
    val huePaired get() = bridgeIp != null && appKey != null && clientKey != null
    val ready get() = tvPaired && huePaired && areaId != null

    fun register(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = p.registerOnSharedPreferenceChangeListener(l)
    fun unregister(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener) = p.unregisterOnSharedPreferenceChangeListener(l)
}
