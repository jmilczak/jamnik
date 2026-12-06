package pl.jamnik.reardisplay

import android.app.Activity
import android.os.Bundle
import android.view.WindowInsets
import android.view.WindowInsetsController

/** Pełnoekranowy podgląd jamnika (oraz awaryjny sposób startu bez uprawnienia nakładki). */
class DogActivity : Activity() {
    private lateinit var dog: DogView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dog = DogView(this)
        setContentView(dog)
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onDestroy() { dog.stop(); super.onDestroy() }
}
