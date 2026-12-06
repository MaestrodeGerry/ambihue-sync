package io.github.doc_clemens.ambihue

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

/** Setup screen on the TV, fully usable with the remote (D-pad + OK). */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var status: TextView
    private lateinit var list: LinearLayout
    private val ui = Handler(Looper.getMainLooper())
    private val t = Net::t

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        SyncService.start(this)

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(96, 48, 96, 48)
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.rgb(16, 16, 24)); addView(list) })
        build()
        ui.post(object : Runnable { override fun run() { refreshStatus(); ui.postDelayed(this, 1000) } })
    }

    private fun build() {
        list.removeAllViews()
        list.addView(TextView(this).apply { text = getString(R.string.app_name); textSize = 30f; setTextColor(Color.WHITE) })
        status = TextView(this).apply { textSize = 16f; setTextColor(Color.LTGRAY); setPadding(0, 8, 0, 24) }
        list.addView(status)

        button(t("1. Hue Bridge koppeln", "1. Pair Hue Bridge") + if (prefs.huePaired) "  ✓" else "") { pairHue() }
        button(t("2. Entertainment-Bereich wählen", "2. Choose entertainment area") + (prefs.areaName?.let { "  ✓ $it" } ?: "")) { chooseArea() }
        button(t("3. Fernseher koppeln (PIN)", "3. Pair this TV (PIN)") + if (prefs.tvPaired) "  ✓" else "") { pairTv() }

        section(t("Einstellungen", "Settings"))
        val modes = listOf("ambilight" to t("wenn Ambilight an ist", "while Ambilight is on"), "always" to t("immer", "always"), "off" to t("aus", "off"))
        button(t("Sync: ", "Sync: ") + modes.first { it.first == prefs.mode }.second) {
            prefs.mode = modes[(modes.indexOfFirst { it.first == prefs.mode } + 1) % modes.size].first; build()
        }
        cycle(t("Weichheit", "Smoothing"), listOf(100, 200, 300, 500, 800, 1200), prefs.smoothingMs, { "$it ms" }) { prefs.smoothingMs = it }
        cycle(t("Helligkeit", "Brightness"), listOf(40, 60, 80, 100), (prefs.brightness * 100).toInt(), { "$it %" }) { prefs.brightness = it / 100f }
        cycle(t("Sättigung", "Saturation"), listOf(80, 100, 120, 150), (prefs.saturation * 100).toInt(), { "$it %" }) { prefs.saturation = it / 100f }
        button(t("TV-Breite: ", "TV width: ") + "${prefs.tvWidthCm} cm") {
            number(t("Breite des Fernsehers in cm", "TV width in cm"), prefs.tvWidthCm) { prefs.tvWidthCm = it.coerceIn(30, 400); build() }
        }
        for (name in SyncService.knownLights.get()) {
            val o = prefs.lights.optJSONObject(name)
            val len = o?.optInt("lengthCm", 0) ?: 0
            button(t("Länge „$name“: ", "Length \"$name\": ") + if (len > 0) "$len cm" else t("wie Position in Hue-App", "as placed in Hue app")) {
                number(t("Länge von $name in cm (0 = aus)", "Length of $name in cm (0 = off)"), len) {
                    val l = prefs.lights
                    if (it > 0) l.put(name, org.json.JSONObject().put("lengthCm", it).put("fade", true)) else l.remove(name)
                    prefs.lights = l; build()
                }
            }
        }
        section(t("Am Handy einstellen", "Configure from your phone"))
        list.addView(TextView(this).apply {
            text = (WebConfig.address(this@MainActivity) ?: "–")
            textSize = 18f; setTextColor(Color.rgb(120, 180, 255))
        })
    }

    private fun section(title: String) = list.addView(TextView(this).apply {
        text = title; textSize = 20f; setTextColor(Color.WHITE); setPadding(0, 32, 0, 8)
    })

    private fun button(label: String, onClick: () -> Unit) {
        list.addView(Button(this).apply {
            text = label; isAllCaps = false; textSize = 17f; gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    private fun cycle(label: String, values: List<Int>, current: Int, fmt: (Int) -> String, set: (Int) -> Unit) {
        button("$label: ${fmt(current)}") {
            val i = values.indexOfFirst { it >= current }.let { if (it < 0 || values[it] != current) it else it + 1 }
            set(values[((if (i < 0) 0 else i)) % values.size]); build()
        }
    }

    private fun number(title: String, value: Int, done: (Int) -> Unit) {
        val e = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(value.toString()) }
        AlertDialog.Builder(this).setTitle(title).setView(e)
            .setPositiveButton("OK") { _, _ -> e.text.toString().toIntOrNull()?.let(done) }
            .setNegativeButton(t("Abbrechen", "Cancel"), null).show()
    }

    private fun refreshStatus() {
        val s = SyncService.status.get()
        status.text = when {
            !prefs.ready -> t("Noch nicht eingerichtet – bitte Schritte 1–3 ausführen.", "Not set up yet – please do steps 1–3.")
            s == SyncService.Status.SYNCING -> t("Sync läuft", "Syncing") + " (%.0f fps)".format(SyncService.fps.get())
            s == SyncService.Status.WAITING -> t("Bereit – wartet, bis Ambilight eingeschaltet wird.", "Ready – waiting for Ambilight to be switched on.")
            s == SyncService.Status.ERROR -> t("Fehler: ", "Error: ") + SyncService.lastError.get()
            else -> t("Bereit", "Ready")
        }
    }

    private fun busy(msg: String): AlertDialog =
        AlertDialog.Builder(this).setMessage(msg).setCancelable(true).show()

    private fun toast(msg: String) = ui.post { AlertDialog.Builder(this).setMessage(msg).setPositiveButton("OK", null).show() }

    // ------------------------------------------------------------------ Hue pairing
    private fun pairHue() {
        val d = busy(t("Suche Hue Bridge …", "Looking for the Hue Bridge …"))
        thread {
            val ip = prefs.bridgeIp ?: Hue.discover(this)
            if (ip == null) { ui.post { d.dismiss() }; toast(t("Keine Hue Bridge gefunden.", "No Hue Bridge found.")); return@thread }
            ui.post { d.setMessage(t("Bitte jetzt den runden Knopf auf der Hue Bridge drücken …", "Press the round link button on the Hue Bridge now …")) }
            val hue = Hue(ip)
            val end = System.currentTimeMillis() + 60_000
            while (System.currentTimeMillis() < end && d.isShowing) {
                val r = runCatching { hue.tryPair() }.getOrNull()
                if (r != null) {
                    prefs.bridgeIp = ip; prefs.appKey = r.first; prefs.clientKey = r.second
                    ui.post { d.dismiss(); build(); chooseArea() }
                    return@thread
                }
                Thread.sleep(2000)
            }
            ui.post { d.dismiss() }
            toast(t("Knopf wurde nicht gedrückt – bitte erneut versuchen.", "Link button was not pressed – please try again."))
        }
    }

    private fun chooseArea() {
        if (!prefs.huePaired) { pairHue(); return }
        thread {
            val areas = runCatching { Hue(prefs.bridgeIp!!, prefs.appKey).areas() }.getOrDefault(emptyList())
            ui.post {
                if (areas.isEmpty()) {
                    toast(t("Kein Entertainment-Bereich gefunden. Lege in der Hue-App unter Einstellungen → Entertainment-Bereiche einen an.",
                        "No entertainment area found. Create one in the Hue app: Settings → Entertainment areas."))
                    return@post
                }
                AlertDialog.Builder(this).setTitle(t("Entertainment-Bereich", "Entertainment area"))
                    .setItems(areas.map { "${it.name}  (${it.channels.length()} ${t("Kanäle", "channels")})" }.toTypedArray()) { _, i ->
                        prefs.areaId = areas[i].id; prefs.areaName = areas[i].name; build()
                        thread { runCatching { SyncService.knownLights.set(Hue(prefs.bridgeIp!!, prefs.appKey).channelNames(areas[i]).values.distinct()) }; ui.post { build() } }
                    }.show()
            }
        }
    }

    // ------------------------------------------------------------------ TV pairing
    private fun pairTv() {
        val d = busy(t("Verbinde mit dem Fernseher …", "Connecting to the TV …"))
        thread {
            val hosts = listOf("127.0.0.1", WebConfig.address(this)?.removePrefix("http://")?.substringBefore(':')).filterNotNull()
            var pending: JointSpace.Pending? = null
            var js: JointSpace? = null
            for (h in hosts) {
                val j = JointSpace(h)
                pending = runCatching { j.pairRequest() }.getOrNull()
                if (pending != null) { js = j; break }
            }
            ui.post {
                d.dismiss()
                if (pending == null || js == null) { toast(t("Fernseher-Schnittstelle nicht erreichbar.", "TV API not reachable.")); return@post }
                val e = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = "PIN" }
                AlertDialog.Builder(this).setTitle(t("PIN vom Bildschirm eingeben", "Enter the PIN shown on screen")).setView(e)
                    .setPositiveButton("OK") { _, _ ->
                        val pin = e.text.toString().trim()
                        thread {
                            val ok = runCatching { js.pairGrant(pending, pin) }.getOrDefault(false)
                            if (ok) { prefs.tvHost = js.host; prefs.tvUser = js.user; prefs.tvPass = js.pass }
                            ui.post { build() }
                            toast(if (ok) t("Fernseher gekoppelt.", "TV paired.") else t("PIN falsch oder abgelaufen.", "Wrong or expired PIN."))
                        }
                    }.setNegativeButton(t("Abbrechen", "Cancel"), null).show()
            }
        }
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    @Suppress("unused") private fun View.gone() { visibility = View.GONE }
}
