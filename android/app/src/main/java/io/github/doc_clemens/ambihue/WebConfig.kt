package io.github.doc_clemens.ambihue

import android.content.Context
import android.net.wifi.WifiManager
import org.json.JSONObject
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import kotlin.concurrent.thread

/** Tiny settings page for phone browsers: http://<tv-ip>:8099/ (local network only). */
class WebConfig(private val ctx: Context, private val prefs: Prefs) {
    private var server: ServerSocket? = null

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

    private fun handle(c: Socket) {
        c.soTimeout = 5000
        val inp = c.getInputStream().bufferedReader()
        val first = inp.readLine() ?: return
        var len = 0
        while (true) {
            val l = inp.readLine() ?: break
            if (l.isEmpty()) break
            if (l.startsWith("Content-Length:", true)) len = l.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        val (method, path) = first.split(" ").let { it[0] to it.getOrElse(1) { "/" } }
        if (method == "POST" && path.startsWith("/save")) {
            val buf = CharArray(len); var read = 0
            while (read < len) { val n = inp.read(buf, read, len - read); if (n < 0) break; read += n }
            save(parse(String(buf, 0, read)))
            reply(c, 303, "", "Location: /\r\n")
            return
        }
        reply(c, 200, page(), "Content-Type: text/html; charset=utf-8\r\n")
    }

    private fun parse(body: String) = body.split('&').filter { '=' in it }.associate {
        URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8")
    }

    private fun save(f: Map<String, String>) {
        f["mode"]?.let { if (it in setOf("ambilight", "always", "off")) prefs.mode = it }
        f["smoothing"]?.toIntOrNull()?.let { prefs.smoothingMs = it.coerceIn(0, 3000) }
        f["brightness"]?.toIntOrNull()?.let { prefs.brightness = it.coerceIn(5, 100) / 100f }
        f["saturation"]?.toIntOrNull()?.let { prefs.saturation = it.coerceIn(0, 200) / 100f }
        f["tvwidth"]?.toIntOrNull()?.let { prefs.tvWidthCm = it.coerceIn(30, 400) }
        val lights = JSONObject()
        f.keys.filter { it.startsWith("len_") }.forEach { k ->
            val name = k.removePrefix("len_")
            val cm = f[k]?.toIntOrNull() ?: 0
            if (cm > 0) lights.put(name, JSONObject().put("lengthCm", cm).put("fade", f["fade_$name"] == "on"))
        }
        prefs.lights = lights
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")

    private fun page(): String {
        val t = Net::t
        val lights = prefs.lights
        val names = (SyncService.knownLights.get() + lights.keys().asSequence()).distinct()
        val rows = names.joinToString("") { n ->
            val o = lights.optJSONObject(n)
            val len = o?.optInt("lengthCm", 0) ?: 0
            val fade = o?.optBoolean("fade", true) ?: true
            "<tr><td>${esc(n)}</td><td><input name=\"len_${esc(n)}\" type=number value=\"${if (len > 0) len else ""}\" placeholder=\"–\"> cm</td>" +
                "<td><input type=checkbox name=\"fade_${esc(n)}\" ${if (fade) "checked" else ""}></td></tr>"
        }
        fun opt(v: String, label: String) = "<option value=$v ${if (prefs.mode == v) "selected" else ""}>$label</option>"
        return """<!doctype html><html><head><meta name=viewport content="width=device-width,initial-scale=1">
<title>${ctx.getString(R.string.app_name)}</title>
<style>body{font-family:-apple-system,sans-serif;max-width:560px;margin:20px auto;padding:0 16px;background:#111;color:#eee}
input,select{font-size:16px;padding:6px;background:#222;color:#eee;border:1px solid #444;border-radius:6px}
input[type=number]{width:80px}label{display:block;margin:14px 0 4px}button{font-size:17px;padding:10px 18px;margin-top:20px;border-radius:8px;border:0;background:#3a8dff;color:#fff}
td{padding:4px 8px}small{color:#999}</style></head><body>
<h2>${ctx.getString(R.string.app_name)}</h2>
<p>${t("Status", "Status")}: <b>${SyncService.status.get()}</b> ${if (SyncService.status.get() == SyncService.Status.SYNCING) "(%.0f fps)".format(SyncService.fps.get()) else ""}
<br><small>${t("Bereich", "Area")}: ${esc(prefs.areaName ?: "–")}</small></p>
<form method=post action=/save>
<label>${t("Sync", "Sync")}</label><select name=mode>${opt("ambilight", t("wenn Ambilight an ist", "while Ambilight is on"))}${opt("always", t("immer (TV an)", "always (TV on)"))}${opt("off", t("aus", "off"))}</select>
<label>${t("Weichheit (ms)", "Smoothing (ms)")}</label><input name=smoothing type=number value=${prefs.smoothingMs}>
<label>${t("Helligkeit (%)", "Brightness (%)")}</label><input name=brightness type=number value=${(prefs.brightness * 100).toInt()}>
<label>${t("Sättigung (%)", "Saturation (%)")}</label><input name=saturation type=number value=${(prefs.saturation * 100).toInt()}>
<label>${t("TV-Breite (cm)", "TV width (cm)")}</label><input name=tvwidth type=number value=${prefs.tvWidthCm}>
<label>${t("Lightstrips breiter als der TV", "Light strips wider than the TV")}</label>
<table><tr><th>${t("Lampe", "Light")}</th><th>${t("Länge", "Length")}</th><th>${t("Ausblenden", "Fade")}</th></tr>$rows</table>
<small>${t("Leer lassen für normale Lampen. Das Bild liegt auf der TV-Breite in der Strip-Mitte, die Enden tragen die Randfarbe weiter.", "Leave empty for normal lights. The picture covers the TV-wide middle of the strip; the ends carry the edge colour.")}</small><br>
<button>${t("Speichern", "Save")}</button></form></body></html>"""
    }

    private fun reply(c: Socket, code: Int, body: String, headers: String) {
        val b = body.toByteArray()
        val status = if (code == 200) "200 OK" else "303 See Other"
        c.getOutputStream().apply {
            write("HTTP/1.1 $status\r\n${headers}Content-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(b); flush()
        }
    }

    companion object {
        const val PORT = 8099

        fun address(ctx: Context): String? {
            val ip = NetworkInterface.getNetworkInterfaces()?.toList()?.flatMap { it.inetAddresses.toList() }
                ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
            return ip?.let { "http://$it:$PORT" }
        }
    }
}
