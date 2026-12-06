package pl.jamnik.reardisplay

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.util.concurrent.TimeUnit

/**
 * Polecenia systemowe przez Shizuku (uprawnienia ADB, bez roota).
 * Podejście znane z otwartych projektów dla tylnego ekranu Xiaomi 17/18 Pro
 * (m.in. mi-back-screen, licencja MIT): start aktywności poleceniem `am start --display`
 * oraz zatrzymanie launchera tylnego ekranu Xiaomi, który wtedy uruchamia się ponownie bez niego.
 */
object Rear {
    const val XIAOMI_REAR = "com.xiaomi.subscreencenter"
    private val XIAOMI_LAUNCHERS = listOf(
        "$XIAOMI_REAR/.SubScreenLauncher",
        "$XIAOMI_REAR/.subscreenlauncher.SubScreenLauncherActivity",
    )

    fun installed(): Boolean = try { Shizuku.pingBinder() } catch (_: Throwable) { false }

    fun ready(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) { false }

    fun requestPermission() = try { Shizuku.requestPermission(42) } catch (_: Throwable) {}

    /** Uruchamia polecenie bez powłoki (argumenty wprost). Zwraca "ok" albo krótki błąd. Nie z wątku UI. */
    fun run(vararg cmd: String): String {
        if (!ready()) return "Shizuku niegotowe"
        return try {
            val m = Shizuku::class.java.getDeclaredMethod(
                "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java
            ).apply { isAccessible = true }
            val p = m.invoke(null, arrayOf(*cmd), null, null) as Process
            if (!p.waitFor(5, TimeUnit.SECONDS)) { p.destroy(); return "przekroczony czas" }
            val out = (p.inputStream.bufferedReader().readText() + p.errorStream.bufferedReader().readText()).trim()
            val err = out.lines().firstOrNull { it.startsWith("Error") || it.startsWith("Exception") }
            when {
                p.exitValue() != 0 -> "błąd (${p.exitValue()}): ${out.lines().lastOrNull().orEmpty()}"
                err != null -> "błąd: $err"
                else -> "ok"
            }
        } catch (e: Throwable) { "błąd: ${e.cause?.message ?: e.message}" }
    }

    fun wake(display: Int) = run("/system/bin/input", "-d", "$display", "keyevent", "KEYCODE_WAKEUP")

    fun startDog(pkg: String, display: Int) = run(
        "/system/bin/am", "start", "--display", "$display",
        "-n", "$pkg/.DogActivity", "--ei", DogActivity.EXTRA_REAR, "$display"
    )

    /** Launcher Xiaomi znika z tylnego ekranu (aplikacja Xiaomi sama wraca, ale bez launchera). */
    fun hideXiaomi() = run("/system/bin/am", "force-stop", XIAOMI_REAR)

    /** Przywraca ekran Xiaomi na tylnym wyświetlaczu. */
    fun restoreXiaomi(display: Int): String {
        var r = ""
        for (l in XIAOMI_LAUNCHERS) { r = run("/system/bin/am", "start", "--display", "$display", "-n", l); if (r == "ok") return r }
        return r
    }
}
