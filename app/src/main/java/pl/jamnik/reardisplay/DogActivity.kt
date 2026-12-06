package pl.jamnik.reardisplay

import android.app.Activity
import android.os.Bundle
import android.view.Display
import android.view.WindowInsets
import android.view.WindowInsetsController

/**
 * Jamnik na pełnym ekranie. Uruchamiana przez JamnikService na tylnym wyświetlaczu
 * (w manifeście ma miui.rear.policy = 1 – bez tego HyperOS nie wpuszcza aplikacji na tylny ekran).
 * Bez EXTRA_REAR działa jako podgląd na głównym ekranie.
 */
class DogActivity : Activity() {
    companion object {
        const val EXTRA_REAR = "rear"
        /** ID wyświetlacza, na którym jamnik jest teraz widoczny, albo -1. */
        @Volatile var visibleOn = -1
    }

    private lateinit var dog: DogView
    private var shownAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val wanted = intent.getIntExtra(EXTRA_REAR, -1)
        val here = display?.displayId ?: Display.DEFAULT_DISPLAY
        if (wanted >= 0 && here != wanted) {
            // System przekierował start na główny ekran – nie pokazujemy tam jamnika
            JamnikService.lastResult = "HyperOS przeniósł start na ekran #$here zamiast #$wanted"
            finish(); return
        }
        setShowWhenLocked(true)
        dog = DogView(this, rear = wanted >= 0)
        setContentView(dog)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onStart() {
        super.onStart()
        if (!::dog.isInitialized) return
        visibleOn = display?.displayId ?: 0
        shownAt = System.currentTimeMillis()
        if (visibleOn != Display.DEFAULT_DISPLAY) JamnikService.lastResult = "jamnik widoczny na tylnym ekranie #$visibleOn ✓"
        dog.onResume(); dog.resumeTimers()
    }

    override fun onStop() {
        // ekran zgasł albo inna karta przykryła jamnika – zatrzymujemy animację (oszczędność baterii)
        if (::dog.isInitialized) { dog.onPause(); dog.pauseTimers() }
        val wasRear = visibleOn > 0
        visibleOn = -1
        if (wasRear) {
            val shownFor = System.currentTimeMillis() - shownAt
            val pm = getSystemService(android.os.PowerManager::class.java)
            if (shownFor < 2500 || !pm.isInteractive) JamnikService.onCovered?.invoke()   // przykrył go ekran Xiaomi
            else JamnikService.userLeft = true                                             // sam przesunąłeś
        }
        super.onStop()
    }

    override fun onDestroy() { if (::dog.isInitialized) dog.stop(); super.onDestroy() }
}
