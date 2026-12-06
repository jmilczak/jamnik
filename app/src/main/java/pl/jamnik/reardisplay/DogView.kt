package pl.jamnik.reardisplay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView

/**
 * WebView z animacją jamnika (assets/jamnik.html).
 * Najpierw pokazuje zapamiętaną pogodę, potem pobiera świeżą i odświeża co 30 min.
 */
@SuppressLint("SetJavaScriptEnabled", "ViewConstructor")
class DogView(context: Context, rear: Boolean = false) : WebView(context) {

    private val main = Handler(Looper.getMainLooper())
    private val weather = WeatherFetcher(context)
    private var alive = true

    private fun push(w: Weather) = main.post {
        if (alive) evaluateJavascript("window.setWeather(${w.code},${w.tempC},${w.isDay},${org.json.JSONObject.quote(w.city)})", null)
    }

    private val refresh = object : Runnable {
        override fun run() {
            if (!alive) return
            if (!weather.isFresh(15 * 60 * 1000L) || weather.cached()?.city.isNullOrEmpty()) weather.fetch { push(it) }
            main.postDelayed(this, 30 * 60 * 1000L)
        }
    }

    init {
        setBackgroundColor(Color.parseColor("#0f1726"))
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        addJavascriptInterface(Bridge(), "AndroidBridge")
        loadUrl("file:///android_asset/jamnik.html" + if (rear) "?rear=1" else "")
    }

    inner class Bridge {
        @JavascriptInterface
        fun ready() {
            main.post {
                weather.cached()?.let { push(it) }
                main.removeCallbacks(refresh); refresh.run()
            }
        }
    }

    fun stop() {
        alive = false
        main.removeCallbacks(refresh)
        try { onPause(); pauseTimers(); destroy() } catch (_: Exception) {}
    }
}
