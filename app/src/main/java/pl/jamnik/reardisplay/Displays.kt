package pl.jamnik.reardisplay

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display

/** Wyszukiwanie tylnego wyświetlacza (każdy wyświetlacz inny niż główny). */
object Displays {
    fun rear(context: Context): Display? {
        val dm = context.getSystemService(DisplayManager::class.java)
        // Na Xiaomi 17/18 Pro tylny ekran ma ID 1
        dm.getDisplay(1)?.let { return it }
        val others = dm.displays.filter { it.displayId != Display.DEFAULT_DISPLAY }
        // najpierw wyświetlacz oznaczony jako „presentation”, potem dowolny inny niż główny
        val pres = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .filter { it.displayId != Display.DEFAULT_DISPLAY }
        return pres.firstOrNull() ?: others.firstOrNull()
    }

    fun describe(context: Context): String =
        context.getSystemService(DisplayManager::class.java).displays
            .joinToString("\n") { d ->
                val m = android.util.DisplayMetrics().also { d.getRealMetrics(it) }
                val f = buildList {
                    if (d.flags and Display.FLAG_PRIVATE != 0) add("prywatny")
                    if (d.flags and Display.FLAG_PRESENTATION != 0) add("prezentacja")
                    if (d.flags and Display.FLAG_SECURE != 0) add("bezpieczny")
                }.joinToString(",")
                "#${d.displayId} ${d.name} ${m.widthPixels}×${m.heightPixels} – ${stateName(d.state)}" +
                    (if (f.isNotEmpty()) " [$f]" else "")
            }

    fun stateName(s: Int) = when (s) {
        Display.STATE_ON -> "włączony"
        Display.STATE_OFF -> "wyłączony"
        Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND -> "tryb AOD"
        else -> "stan $s"
    }
}
