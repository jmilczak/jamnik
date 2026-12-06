package pl.jamnik.reardisplay

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Po restarcie telefonu (lub aktualizacji aplikacji) ponownie uruchamia jamnika. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val enabled = context.getSharedPreferences("cfg", Context.MODE_PRIVATE)
            .getBoolean("enabled", false)
        if (enabled) try { JamnikService.start(context) } catch (_: Exception) {}
    }
}
