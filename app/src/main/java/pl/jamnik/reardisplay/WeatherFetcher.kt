package pl.jamnik.reardisplay

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

data class Weather(val code: Int, val tempC: Double, val isDay: Boolean, val city: String = "")

/**
 * Aktualna pogoda dla bieżącej lokalizacji z Open-Meteo (bez klucza).
 * Ostatni wynik jest zapamiętywany, więc po włączeniu ekranu pogoda pojawia się od razu.
 */
class WeatherFetcher(private val context: Context) {

    companion object { private val io = Executors.newSingleThreadExecutor() }
    private val prefs = context.getSharedPreferences("weather", Context.MODE_PRIVATE)

    fun cached(): Weather? {
        if (!prefs.contains("code")) return null
        return Weather(prefs.getInt("code", 0), prefs.getFloat("temp", 0f).toDouble(), prefs.getBoolean("day", true), prefs.getString("city", "") ?: "")
    }

    /** true, jeśli zapamiętana pogoda jest młodsza niż [maxAgeMs]. */
    fun isFresh(maxAgeMs: Long) = System.currentTimeMillis() - prefs.getLong("time", 0) < maxAgeMs

    fun fetch(onResult: (Weather) -> Unit) {
        val lm = context.getSystemService(LocationManager::class.java) ?: return
        val granted = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        if (!granted) return
        val provider = when {
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            else -> LocationManager.PASSIVE_PROVIDER
        }
        try {
            lm.getCurrentLocation(provider, null, io) { loc: Location? ->
                val l = loc ?: lastKnown(lm) ?: return@getCurrentLocation
                download(l.latitude, l.longitude)?.copy(city = cityName(l))?.let { w ->
                    prefs.edit().putInt("code", w.code).putFloat("temp", w.tempC.toFloat())
                        .putBoolean("day", w.isDay).putString("city", w.city).putLong("time", System.currentTimeMillis()).apply()
                    onResult(w)
                }
            }
        } catch (_: SecurityException) { }
    }

    @Suppress("MissingPermission")
    private fun lastKnown(lm: LocationManager): Location? = try {
        lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
    } catch (_: SecurityException) { null }

    /** Nazwa miejscowości dla współrzędnych (geokoder systemu). */
    @Suppress("DEPRECATION")
    private fun cityName(l: Location): String = try {
        val a = android.location.Geocoder(context, java.util.Locale("pl", "PL"))
            .getFromLocation(l.latitude, l.longitude, 1)?.firstOrNull()
        a?.locality ?: a?.subAdminArea ?: a?.adminArea ?: ""
    } catch (_: Exception) { prefs.getString("city", "") ?: "" }

    private fun download(lat: Double, lon: Double): Weather? = try {
        val url = URL(
            "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code,is_day"
        )
        val con = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000; readTimeout = 10_000
        }
        val body = con.inputStream.bufferedReader().use { it.readText() }
        con.disconnect()
        val cur = JSONObject(body).getJSONObject("current")
        Weather(cur.getInt("weather_code"), cur.getDouble("temperature_2m"), cur.getInt("is_day") == 1)
    } catch (_: Exception) { null }
}
