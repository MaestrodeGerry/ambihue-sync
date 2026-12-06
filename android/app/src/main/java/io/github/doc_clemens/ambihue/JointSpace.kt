package io.github.doc_clemens.ambihue

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection
import kotlin.random.Random

/**
 * Minimal Philips JointSPACE v6 client (https port 1926, HTTP digest auth).
 * Only *reads* Ambilight data – writing via this API is slow and can crash the TV's API service.
 */
class JointSpace(var host: String, var user: String? = null, var pass: String? = null) {

    data class Resp(val code: Int, val body: String) {
        fun json(): JSONObject? = runCatching { JSONObject(body) }.getOrNull()
    }

    private var realm: String? = null
    private var nonce: String? = null
    private var opaque: String? = null
    private var qop: String? = null
    private var nc = 0

    fun get(path: String) = request("GET", path, null)
    fun post(path: String, body: JSONObject) = request("POST", path, body.toString())

    @Synchronized
    fun request(method: String, path: String, body: String?, retry: Boolean = true): Resp {
        val uri = "/6/" + path.trimStart('/')
        val c = URL("https://${hostForUrl()}:1926$uri").openConnection() as HttpsURLConnection
        c.sslSocketFactory = Net.sslFactory
        c.hostnameVerifier = Net.anyHost
        c.connectTimeout = 3000
        c.readTimeout = 3000
        c.requestMethod = method
        if (user != null && nonce != null) c.setRequestProperty("Authorization", authHeader(method, uri))
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        if (code == 401 && user != null && retry) {
            val chal = c.getHeaderField("WWW-Authenticate")
            runCatching { c.errorStream?.readBytes() }
            if (chal != null && chal.startsWith("Digest", true)) {
                parseChallenge(chal)
                return request(method, path, body, false)
            }
        }
        val stream = if (code in 200..299) c.inputStream else c.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        return Resp(code, text)
    }

    private fun hostForUrl() = if (host.contains(':')) "[$host]" else host

    private fun parseChallenge(h: String) {
        val m = Regex("(\\w+)=\"?([^\",]*)\"?").findAll(h.substringAfter(' ')).associate { it.groupValues[1] to it.groupValues[2] }
        realm = m["realm"]; nonce = m["nonce"]; opaque = m["opaque"]; qop = m["qop"]; nc = 0
    }

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    private fun authHeader(method: String, uri: String): String {
        val ha1 = md5("$user:$realm:$pass")
        val ha2 = md5("$method:$uri")
        nc++
        val ncs = "%08x".format(nc)
        val cnonce = (1..16).map { "0123456789abcdef"[Random.nextInt(16)] }.joinToString("")
        val response = if (qop != null) md5("$ha1:$nonce:$ncs:$cnonce:auth:$ha2") else md5("$ha1:$nonce:$ha2")
        val sb = StringBuilder("Digest username=\"$user\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", response=\"$response\", algorithm=MD5")
        if (qop != null) sb.append(", qop=auth, nc=$ncs, cnonce=\"$cnonce\"")
        if (opaque != null) sb.append(", opaque=\"$opaque\"")
        return sb.toString()
    }

    // ------------------------------------------------------------------ pairing
    class Pending(val deviceId: String, val authKey: String, val timestamp: Long)

    private fun device(id: String) = JSONObject()
        .put("device_name", "AmbiHueSync").put("device_os", "Android").put("app_name", "AmbiHueSync")
        .put("type", "native").put("app_id", "app.id").put("id", id)

    /** Step 1: the TV shows a 4-digit PIN for ~60 s. */
    fun pairRequest(): Pending {
        val id = (1..16).map { "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"[Random.nextInt(62)] }.joinToString("")
        user = null
        val r = post("pair/request", JSONObject().put("scope", JSONArray(listOf("read", "write", "control"))).put("device", device(id)))
        val j = r.json() ?: throw IllegalStateException("pair/request ${r.code}: ${r.body}")
        if (!j.has("auth_key")) throw IllegalStateException("pair/request: ${r.body}")
        return Pending(id, j.getString("auth_key"), j.getLong("timestamp"))
    }

    /** Step 2: sign timestamp+PIN with the shared Philips key (public, from the Pylips project). */
    fun pairGrant(p: Pending, pin: String): Boolean {
        val key = Base64.decode(SECRET, Base64.DEFAULT)
        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(key, "HmacSHA1")) }
        val hex = mac.doFinal("${p.timestamp}$pin".toByteArray()).joinToString("") { "%02x".format(it) }
        val sig = Base64.encodeToString(hex.toByteArray(), Base64.NO_WRAP)
        val auth = JSONObject().put("auth_AppId", "1").put("pin", pin).put("auth_timestamp", p.timestamp).put("auth_signature", sig)
        user = p.deviceId; pass = p.authKey; nonce = null
        val r = post("pair/grant", JSONObject().put("auth", auth).put("device", device(p.deviceId)))
        return r.code == 200
    }

    // ------------------------------------------------------------------ ambilight
    /** Colours per (side, index) as r,g,b floats 0..1. */
    fun readLayer(endpoint: String): Map<Pair<String, Int>, FloatArray> {
        val j = get("ambilight/$endpoint").json()?.optJSONObject("layer1") ?: return emptyMap()
        val out = HashMap<Pair<String, Int>, FloatArray>()
        for (side in j.keys()) {
            val zs = j.getJSONObject(side)
            for (i in zs.keys()) {
                val c = zs.getJSONObject(i)
                out[side to i.toInt()] = floatArrayOf(c.getInt("r") / 255f, c.getInt("g") / 255f, c.getInt("b") / 255f)
            }
        }
        return out
    }

    fun topology(): JSONObject? = get("ambilight/topology").json()

    /** Is Ambilight switched on at the TV? (ambilight/power is unreliable on Android TVs; the style is not.) */
    /** (style node, "off" child) from the TV's settings menu; node ids differ per model, so look them up by name. */

    private fun findStyleNodes(): Pair<Long, Long>? {
        styleNodes?.let { return it }
        val r = get("menuitems/settings/structure")
        val root = r.json()?.optJSONObject("node")
        if (root == null) { debug("structure: ${r.code} ${r.body.take(120)}"); return null }
        fun find(n: JSONObject, ctx: String): JSONObject? {
            if (n.optString("context") == ctx) return n
            val kids = n.optJSONObject("data")?.optJSONArray("nodes") ?: return null
            for (i in 0 until kids.length()) find(kids.getJSONObject(i), ctx)?.let { return it }
            return null
        }
        val style = find(root, "ambilight_style") ?: return null.also { debug("structure: no ambilight_style node") }
        val off = find(style, "ambilight_off") ?: return null.also { debug("structure: no ambilight_off node") }
        debug("style node ${style.optLong("node_id")}, off node ${off.optLong("node_id")}")
        return (style.getLong("node_id") to off.getLong("node_id")).also { styleNodes = it }
    }

    /**
     * true/false if the TV says whether Ambilight is on, null if unknown.
     * Primary source: the active child of the "Ambilight style" menu node (reliable on Google TV models,
     * where ambilight/currentconfiguration and ambilight/power stay "OFF").
     */
    fun ambilightOn(): Boolean? {
        findStyleNodes()?.let { (style, off) ->
            val body = JSONObject().put("nodes", org.json.JSONArray().put(JSONObject().put("nodeid", style)))
            val r = post("menuitems/settings/current", body)
            val active = r.json()?.optJSONArray("values")
                ?.optJSONObject(0)?.optJSONObject("value")?.optJSONObject("data")?.optLong("activenode_id", -1L) ?: -1L
            debug("style active=$active (http ${r.code})")
            if (active > 0) return active != off
        }
        val style = get("ambilight/currentconfiguration").json()?.optString("styleName") ?: return null
        return !style.equals("OFF", true)
    }

    private fun debug(msg: String) {
        if (msg != lastDebug) { lastDebug = msg; android.util.Log.i("AmbiHue", "tv: $msg") }
    }

    companion object {
        /** Cached per process: the menu structure is ~100 kB and does not change. */
        @Volatile private var styleNodes: Pair<Long, Long>? = null
        @Volatile private var lastDebug: String? = null
        const val SECRET = "ZmVay1EQVFOaZhwQ4Kv81ypLAZNczV9sG4KkseXWn1NEk6cXmPKO/MCa9sryslvLCFMnNe4Z4CPXzToowvhHvA=="
    }
}
