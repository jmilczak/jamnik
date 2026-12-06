package pl.jamnik.reardisplay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Ekran konfiguracji: prowadzi przez uprawnienia i włącza/wyłącza jamnika działającego w tle.
 */
class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var stepBtn: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply { textSize = 15f; setPadding(48, 48, 48, 24) }
        stepBtn = Button(this)
        fun btn(t: String, f: () -> Unit) = Button(this).apply { text = t; setOnClickListener { f() } }

        val title = TextView(this).apply {
            text = "Jamnik"; textSize = 26f; setPadding(48, 24, 48, 0)
            setCompoundDrawablesRelative(
                this@MainActivity.getDrawable(R.mipmap.ic_launcher)?.apply { setBounds(0, 0, 96, 96) }, null, null, null)
            compoundDrawablePadding = 24
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            addView(title)
            addView(status)
            addView(stepBtn)
            addView(btn("Odśwież diagnostykę") { update() })
            addView(btn("Wyłącz jamnika") { setDogEnabled(false); JamnikService.stop(this@MainActivity); later(::update) })
            addView(btn("Podgląd na tym ekranie") {
                startActivity(Intent(this@MainActivity, DogActivity::class.java))
            })
            addView(btn("Pogoda w tle: lokalizacja „zawsze”") {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 3)
            })
            addView(btn("Bez ograniczeń baterii") { askBattery() })
            addView(btn("Uprawnienia Xiaomi (autostart, okna w tle)") { openXiaomiPerms() })
        }
        val scroll = ScrollView(this).apply { addView(col) }
        // Margines na pasek stanu i wycięcie aparatu, żeby nic nie było zasłonięte
        scroll.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(android.view.WindowInsets.Type.systemBars() or
                android.view.WindowInsets.Type.displayCutout())
            v.setPadding(b.left, b.top + 16, b.right, b.bottom + 16)
            insets
        }
        setContentView(scroll)
    }

    override fun onResume() { super.onResume(); update() }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r); update()
    }

    private fun later(f: () -> Unit) = window.decorView.postDelayed({ f() }, 400)

    private val cfg get() = getSharedPreferences("cfg", MODE_PRIVATE)
    private fun isDogEnabled() = cfg.getBoolean("enabled", true)
    private fun setDogEnabled(v: Boolean) = cfg.edit().putBoolean("enabled", v).apply()

    private fun has(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Krok po kroku: lokalizacja → powiadomienia → nakładka → start usługi. */
    private fun update() {
        val info = StringBuilder("Wyświetlacze:\n${Displays.describe(this)}\n\n")
        when {
            !has(Manifest.permission.ACCESS_COARSE_LOCATION) -> {
                info.append("Krok 1/3: zezwól na lokalizację (pogoda).")
                stepBtn.text = "Zezwól na lokalizację"
                stepBtn.setOnClickListener {
                    requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.ACCESS_FINE_LOCATION), 1)
                }
            }
            Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS) -> {
                info.append("Krok 2/3: zezwól na powiadomienia (wymagane, by usługa działała w tle).")
                stepBtn.text = "Zezwól na powiadomienia"
                stepBtn.setOnClickListener {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
                }
            }
            !Settings.canDrawOverlays(this) -> {
                info.append("Krok 3/3: włącz „Wyświetlanie nad innymi aplikacjami”. " +
                    "Dzięki temu jamnik może stale być na tylnym ekranie.")
                stepBtn.text = "Otwórz ustawienie nakładki"
                stepBtn.setOnClickListener {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")))
                }
            }
            else -> {
                if (isDogEnabled() && !JamnikService.running) JamnikService.start(this)
                if (isDogEnabled()) {
                    info.append("Usługa działa ✓\nOstatnia próba: ${JamnikService.lastResult}")
                    stepBtn.text = "Uruchom ponownie"
                    stepBtn.setOnClickListener {
                        JamnikService.stop(this); later { setDogEnabled(true); JamnikService.start(this); update() }
                    }
                } else {
                    info.append("Jamnik jest wyłączony.")
                    stepBtn.text = "Włącz jamnika"
                    stepBtn.setOnClickListener { setDogEnabled(true); JamnikService.start(this); later(::update) }
                }
            }
        }
        val pm = getSystemService(PowerManager::class.java)
        if (!pm.isIgnoringBatteryOptimizations(packageName))
            info.append("\n\nZalecane: „Bez ograniczeń baterii” i Autostart – inaczej HyperOS może po czasie zamknąć jamnika.")
        status.text = info
    }

    private fun askBattery() {
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun openXiaomiPerms() {
        try {
            startActivity(Intent("miui.intent.action.APP_PERM_EDITOR")
                .putExtra("extra_pkgname", packageName))
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")))
        }
    }
}
