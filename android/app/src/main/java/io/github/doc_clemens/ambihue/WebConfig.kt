package io.github.doc_clemens.ambihue

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/**
 * Phone setup & settings: a small web app served by the TV on http://<tv-ip>:8099/.
 * The page itself is static (assets/web/index.html); everything else goes through a JSON API
 * that only answers requests carrying the token from the QR code shown on the TV.
 */
class WebConfig(private val ctx: Context, private val prefs: Prefs) {
    private var server: ServerSocket? = null
    @Volatile private var tvPending: Pair<JointSpace, JointSpace.Pending>? = null

    fun start() {
        thread(name = "ambihue-web", isDaemon = true) {
            runCatching {
                val s = ServerSocket(PORT); server = s
                while (!s.isClosed) {
                    val c = runCatching { s.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { handle(c) }; runCatching { c.close() } }
                }
            }
        }
    }

    fun stop() { runCatching { server?.close() } }

    // ------------------------------------------------------------------ HTTP
    private class Req(val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val raw: ByteArray) {
        val body: String get() = String(raw, Charsets.UTF_8)
        fun json(): JSONObject = runCatching { JSONObject(body) }.getOrDefault(JSONObject())
    }

    private fun readLine(ins: java.io.InputStream): String? {
        val b = java.io.ByteArrayOutputStream()
        while (true) {
            val c = ins.read()
            if (c < 0) return if (b.size() == 0) null else b.toString("UTF-8")
            if (c == '\n'.code) return b.toString("UTF-8").trimEnd('\r')
            b.write(c)
            if (b.size() > 16384) return null
        }
    }

    private fun handle(c: Socket) {
        c.soTimeout = 30000
        val ins = java.io.BufferedInputStream(c.getInputStream())
        val first = readLine(ins) ?: return
        val headers = HashMap<String, String>()
        while (true) {
            val l = readLine(ins) ?: break
            if (l.isEmpty()) break
            if (':' in l) headers[l.substringBefore(':').trim().lowercase()] = l.substringAfter(':').trim()
        }
        val len = (headers["content-length"]?.toIntOrNull() ?: 0).coerceIn(0, 20_000_000)
        val buf = ByteArray(len); var read = 0
        while (read < len) { val n = ins.read(buf, read, len - read); if (n < 0) break; read += n }
        val parts = first.split(" ")
        val target = parts.getOrElse(1) { "/" }
        val query = target.substringAfter('?', "").split('&').filter { '=' in it }.associate {
            URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
        }
        val req = Req(parts[0], target.substringBefore('?'), query, headers, if (read == len) buf else buf.copyOf(read))

        if (!req.path.startsWith("/api/")) {
            val html = ctx.assets.open("web/index.html").use { it.readBytes() }
            return reply(c, 200, html, "text/html; charset=utf-8")
        }
        val token = req.headers["x-token"] ?: req.query["t"]
        if (token != prefs.webToken) return replyJson(c, 403, JSONObject().put("error", "token"))
        val out = runCatching { api(req) }.getOrElse { JSONObject().put("ok", false).put("error", it.message ?: it.javaClass.simpleName) }
        replyJson(c, 200, out)
    }

    private fun reply(c: Socket, code: Int, body: ByteArray, type: String) {
        val status = when (code) { 200 -> "200 OK"; 403 -> "403 Forbidden"; else -> "$code" }
        c.getOutputStream().apply {
            write(("HTTP/1.1 $status\r\nContent-Type: $type\r\nCache-Control: no-store\r\n" +
                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n").toByteArray())
            write(body); flush()
        }
    }

    private fun replyJson(c: Socket, code: Int, j: JSONObject) = reply(c, code, j.toString().toByteArray(), "application/json")

    // ------------------------------------------------------------------ API
    private fun hue() = Hue(prefs.bridgeIp ?: throw IllegalStateException("bridge not paired"), prefs.appKey)

    private fun api(r: Req): JSONObject = when (r.path) {
        "/api/state" -> state()

        "/api/hue/discover" -> {
            val ip = prefs.bridgeIp ?: Hue.discover(ctx)
            JSONObject().put("ok", ip != null).put("ip", ip)
        }

        "/api/hue/pair" -> {
            val ip = r.json().optString("ip").ifEmpty { prefs.bridgeIp ?: throw IllegalStateException("no bridge ip") }
            val res = Hue(ip).tryPair()
            if (res != null) {
                prefs.bridgeIp = ip; prefs.appKey = res.first; prefs.clientKey = res.second
                prefs.areaId = null; prefs.areaName = null
            }
            JSONObject().put("ok", res != null)
        }

        "/api/areas" -> {
            val hue = hue()
            val arr = JSONArray()
            for (a in hue.areas()) {
                val names = runCatching { hue.channelNames(a).values.distinct() }.getOrDefault(emptyList())
                arr.put(JSONObject().put("id", a.id).put("name", a.name).put("channels", a.channels.length()).put("lights", JSONArray(names)))
            }
            JSONObject().put("ok", true).put("areas", arr)
        }

        "/api/strips" -> {
            val hue = hue()
            val a = hue.areas().firstOrNull { it.id == prefs.areaId } ?: throw IllegalStateException("no area")
            val strips = Strips.candidates(hue, a)
            Strips.fixStaleLengths(prefs, strips)
            JSONObject().put("ok", true).put("strips", Strips.toJson(strips, prefs.lights))
                .put("tv", JSONObject().put("model", TvInfo.model ?: JSONObject.NULL).put("inch", TvInfo.diagonalInch ?: JSONObject.NULL)
                    .put("widthCm", prefs.tvWidthCm).put("auto", prefs.tvWidthAuto))
        }

        "/api/area" -> {
            val id = r.json().getString("id")
            val hue = hue()
            val a = hue.areas().firstOrNull { it.id == id } ?: throw IllegalStateException("area not found")
            prefs.areaId = a.id; prefs.areaName = a.name
            runCatching { SyncService.knownLights.set(hue.channelNames(a).values.distinct()) }
            JSONObject().put("ok", true)
        }

        "/api/tv/request" -> tvRequest()

        "/api/tv/grant" -> {
            val (js, p) = tvPending ?: throw IllegalStateException("no pairing in progress")
            val ok = js.pairGrant(p, r.json().getString("pin").trim())
            if (ok) { prefs.tvHost = js.host; prefs.tvUser = js.user; prefs.tvPass = js.pass; tvPending = null }
            JSONObject().put("ok", ok)
        }

        "/api/settings" -> {
            val j = r.json()
            if (j.has("mode")) j.getString("mode").let { if (it in setOf("ambilight", "always", "off")) prefs.mode = it }
            if (j.has("smoothingMs")) prefs.smoothingMs = j.getInt("smoothingMs").coerceIn(0, 3000)
            if (j.has("brightness")) prefs.brightness = j.getDouble("brightness").toFloat().coerceIn(0.05f, 1f)
            if (j.has("saturation")) prefs.saturation = j.getDouble("saturation").toFloat().coerceIn(0f, 2f)
            if (j.has("colorSource")) j.getString("colorSource").let { if (it in setOf("edges", "bottom", "top", "mix")) prefs.colorSource = it }
            if (j.has("tvWidthCm")) prefs.tvWidthCm = j.getInt("tvWidthCm").let { if (it <= 0) 0 else it.coerceIn(30, 400) }
            j.optJSONObject("lights")?.let { prefs.lights = it }
            JSONObject().put("ok", true)
        }

        "/api/calibrate" -> {
            val j = r.json()
            val name = j.getString("light")
            val wasActive = Calibration.active
            if (j.has("reverse")) Calibration.reverse = j.getBoolean("reverse")
            Calibration.update(name, j.optDouble("leftCm", 100.0).toFloat().coerceIn(0f, 1000f), j.optDouble("rightCm", 100.0).toFloat().coerceIn(0f, 1000f))
            if (!wasActive) { SyncService.poke(); MainActivity.bringToFront(ctx) }
            JSONObject().put("ok", true).put("segments", Calibration.segments).put("tvVisible", MainActivity.visible)
        }

        "/api/calibrate/stop" -> {
            val j = r.json()
            if (j.optBoolean("save") && Calibration.light != null) {
                val l = prefs.lights
                val o = l.optJSONObject(Calibration.light) ?: JSONObject()
                l.put(Calibration.light, o.put("leftCm", Calibration.leftCm.toDouble()).put("rightCm", Calibration.rightCm.toDouble())
                    .put("lengthCm", (Calibration.leftCm + Calibration.rightCm).toDouble()).put("fade", true).put("reverse", Calibration.reverse))
                prefs.lights = l
            }
            Calibration.stop()
            SyncService.poke()
            JSONObject().put("ok", true)
        }

        "/api/reset" -> {
            when (r.json().optString("what")) {
                "hue" -> { prefs.bridgeIp = null; prefs.appKey = null; prefs.clientKey = null; prefs.areaId = null; prefs.areaName = null }
                "tv" -> { prefs.tvUser = null; prefs.tvPass = null }
                "area" -> { prefs.areaId = null; prefs.areaName = null }
                "all" -> prefs.resetPairing()
            }
            JSONObject().put("ok", true)
        }

        else -> throw IllegalArgumentException("unknown ${r.path}")
    }

    private fun tvRequest(): JSONObject {
        var err: Throwable? = null
        for (h in listOfNotNull("127.0.0.1", localIp())) {
            val js = JointSpace(h)
            val p = runCatching { js.pairRequest() }.onFailure { err = it }.getOrNull() ?: continue
            tvPending = js to p
            return JSONObject().put("ok", true)
        }
        throw IllegalStateException("TV API not reachable: ${err?.message}")
    }

    private fun state(): JSONObject {
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
        return JSONObject()
            .put("ok", true)
            .put("version", version)
            .put("ready", prefs.ready)
            .put("huePaired", prefs.huePaired)
            .put("bridgeIp", prefs.bridgeIp)
            .put("tvPaired", prefs.tvPaired)
            .put("areaId", prefs.areaId)
            .put("areaName", prefs.areaName)
            .put("mode", prefs.mode)
            .put("smoothingMs", prefs.smoothingMs)
            .put("brightness", prefs.brightness.toDouble())
            .put("saturation", prefs.saturation.toDouble())
            .put("tvWidthCm", prefs.tvWidthCm)
            .put("colorSource", prefs.colorSource)
            .put("tvHasBottom", SyncService.tvHasBottom ?: JSONObject.NULL)
            .put("tvWidthAuto", prefs.tvWidthAuto)
            .put("tvModel", TvInfo.model ?: JSONObject.NULL)
            .put("lights", prefs.lights)
            .put("knownLights", JSONArray(SyncService.knownLights.get()))
            .put("status", SyncService.status.get().name)
            .put("fps", SyncService.fps.get().toDouble())
            .put("restRate", SyncService.restRate.get().toDouble())
            .put("error", SyncService.lastError.get())
            .put("tvVisible", MainActivity.visible)
            .put("calibrating", Calibration.active)
    }

    companion object {
        const val PORT = 8099

        fun localIp(): String? = runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .sortedBy { if (it.name.startsWith("eth") || it.name.startsWith("wlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
        }.getOrNull()

        fun address(ctx: Context): String? = localIp()?.let { "http://$it:$PORT" }

        /** What the QR code on the TV points to. */
        fun setupUrl(ctx: Context, prefs: Prefs): String? = address(ctx)?.let { "$it/?t=${prefs.webToken}" }
    }
}
