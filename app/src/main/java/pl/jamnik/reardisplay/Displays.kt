package pl.jamnik.reardisplay

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display

/** Wyszukiwanie tylnego wyświetlacza (każdy wyświetlacz inny niż główny). */
object Displays {
    fun rear(context: Context): Display? {
        val dm = context.getSystemService(DisplayManager::class.java)
        val others = dm.displays.filter { it.displayId != Display.DEFAULT_DISPLAY }
        // najpierw wyświetlacz oznaczony jako „presentation”, potem dowolny inny niż główny
        val pres = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .filter { it.displayId != Display.DEFAULT_DISPLAY }
        return pres.firstOrNull() ?: others.firstOrNull()
    }

    fun describe(context: Context): String =
        context.getSystemService(DisplayManager::class.java).displays
            .joinToString("\n") { "#${it.displayId} ${it.name} – ${stateName(it.state)}" }

    fun stateName(s: Int) = when (s) {
        Display.STATE_ON -> "włączony"
        Display.STATE_OFF -> "wyłączony"
        Display.STATE_DOZE, Display.STATE_DOZE_SUSPEND -> "tryb AOD"
        else -> "stan $s"
    }
}
