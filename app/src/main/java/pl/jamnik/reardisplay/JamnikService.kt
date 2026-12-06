package pl.jamnik.reardisplay

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Display
import android.view.WindowManager

/**
 * Usługa działająca w tle przez cały czas.
 * - gdy tylny ekran jest włączony, wyświetla na nim jamnika jako okno nakładki,
 * - gdy ekran gaśnie, usuwa jamnika (zero animacji = zero zużycia baterii),
 * - po ponownym włączeniu ekranu (lub odblokowaniu) jamnik wraca.
 */
class JamnikService : Service() {

    companion object {
        const val ACTION_STOP = "pl.jamnik.STOP"
        const val ACTION_SHOW = "pl.jamnik.SHOW"
        private const val CHANNEL = "jamnik"
        @Volatile var running = false
        @Volatile var lastResult = "jeszcze nie próbowano"
        /** Użytkownik sam przeszedł na ekran Xiaomi – nie wracamy do następnego wybudzenia. */
        @Volatile var userLeft = false
        /** Jamnik zniknął szybko (przykrył go ekran Xiaomi) – spróbuj ponownie. */
        var onCovered: (() -> Unit)? = null
        fun start(ctx: Context) =
            ctx.startForegroundService(Intent(ctx, JamnikService::class.java))
        fun show(ctx: Context) =
            ctx.startForegroundService(Intent(ctx, JamnikService::class.java).setAction(ACTION_SHOW))
        fun stop(ctx: Context) =
            ctx.startService(Intent(ctx, JamnikService::class.java).setAction(ACTION_STOP))
    }

    private val main = Handler(Looper.getMainLooper())
    private var dog: DogView? = null
    private var wm: WindowManager? = null
    private var shownOn = -1

    private val refreshTask = Runnable { refresh() }
    private fun scheduleRefresh(delay: Long = 400) {
        main.removeCallbacks(refreshTask); main.postDelayed(refreshTask, delay)
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) { detach(); userLeft = false; wasOn = false; covered = 0 }
            if (i.action == Intent.ACTION_USER_PRESENT) ensure(force = true)
            // Ekran tylny czasem włącza się chwilę po zdarzeniu – sprawdzamy kilka razy
            scheduleRefresh(300); main.postDelayed({ refresh() }, 1200)
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = scheduleRefresh()
        override fun onDisplayRemoved(id: Int) { if (id == shownOn) detach(); scheduleRefresh() }
        override fun onDisplayChanged(id: Int) = scheduleRefresh(150)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        startInForeground()
        registerReceiver(screenReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        getSystemService(DisplayManager::class.java).registerDisplayListener(displayListener, main)
        // najwyżej 3 ponowienia na jedno wybudzenie – bez niekończącej się „walki”
        onCovered = { main.post { if (covered++ < 3) ensure(force = true) } }
        refresh()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_SHOW) {
            userLeft = false
            Displays.rear(this)?.let { showOnRear(it) }
            return START_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences("cfg", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            // oddaj tylny ekran Xiaomi
            if (Rear.ready()) io.execute { Displays.rear(this)?.let { Rear.restoreXiaomi(it.displayId) } }
            stopSelf(); return START_NOT_STICKY
        }
        getSharedPreferences("cfg", MODE_PRIVATE).edit().putBoolean("enabled", true).apply()
        scheduleRefresh(100)
        return START_STICKY   // system wznowi usługę, jeśli ją ubije
    }

    override fun onDestroy() {
        running = false
        onCovered = null
        detach()
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private var wasOn = false
    private var lastBurst = 0L
    private var covered = 0
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()

    /**
     * Pilnuje, żeby po włączeniu/wybudzeniu tylnego ekranu był na nim jamnik.
     * Seria prób (0,3 / 1 / 2 / 3,5 / 5 s) kończy się, gdy jamnik jest widoczny.
     * Jeśli sam przesuniesz na ekran Xiaomi (jamnik był już widoczny dłużej), nie wraca
     * na siłę – aż do następnego zgaszenia i włączenia ekranu.
     */
    private fun refresh() {
        val rear = Displays.rear(this)
        if (rear == null) { lastResult = "system nie udostępnia tylnego ekranu aplikacjom"; detach(); return }
        val on = rear.state == Display.STATE_ON
        if (!on) { if (wasOn) userLeft = false; wasOn = false; detach(); return }
        val wokeUp = !wasOn; wasOn = true
        if (wokeUp) { userLeft = false; covered = 0 }
        ensure(force = wokeUp)
    }

    private fun ensure(force: Boolean) {
        if (userLeft || !enabled()) return
        val now = System.currentTimeMillis()
        if (!force && now - lastBurst < 6000) return
        lastBurst = now
        for (delay in longArrayOf(300, 1000, 2000, 3500, 5000)) main.postDelayed({
            val d = Displays.rear(this) ?: return@postDelayed
            if (userLeft || d.state != Display.STATE_ON || DogActivity.visibleOn == d.displayId || dog != null) return@postDelayed
            showOnRear(d)
        }, delay)
    }

    private fun enabled() = getSharedPreferences("cfg", MODE_PRIVATE).getBoolean("enabled", true)
    private fun hideXiaomiOpt() = getSharedPreferences("cfg", MODE_PRIVATE).getBoolean("hideXiaomi", true)

    fun showOnRear(rear: Display) {
        val id = rear.displayId
        if (Rear.ready()) {
            // Z Shizuku: (opcjonalnie) usuń ekran Xiaomi, wybudź tylny ekran, uruchom jamnika
            io.execute {
                if (hideXiaomiOpt()) Rear.hideXiaomi()
                Rear.wake(id)
                val r = Rear.startDog(packageName, id)
                lastResult = if (r == "ok") "Shizuku: wysłano jamnika na #$id" else "Shizuku: $r"
                if (r != "ok") main.post { startDirect(rear) }
            }
        } else startDirect(rear)
    }

    private fun startDirect(rear: Display) {
        try {
            val opts = ActivityOptions.makeBasic().setLaunchDisplayId(rear.displayId)
            startActivity(
                Intent(this, DogActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(DogActivity.EXTRA_REAR, rear.displayId),
                opts.toBundle()
            )
            lastResult = "wysłano jamnika na #${rear.displayId} (bez Shizuku)"
        } catch (e: Exception) {
            lastResult = "start na tylnym ekranie odrzucony (${e.javaClass.simpleName}) – próbuję nakładki"
            attach(rear)
        }
    }

    private fun attach(display: Display) {
        // Bez zgody na nakładkę nic nie robimy – start aktywności mógłby trafić na główny ekran
        if (!Settings.canDrawOverlays(this)) { lastResult = "brak zgody na nakładkę"; return }
        try {
            val wctx = createDisplayContext(display)
                .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            val manager = wctx.getSystemService(WindowManager::class.java)
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.OPAQUE
            ).apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                title = "Jamnik"
            }
            val v = DogView(wctx, rear = true)
            manager.addView(v, lp)
            dog = v; wm = manager; shownOn = display.displayId
            lastResult = "jamnik na #${display.displayId} ${display.name}"
        } catch (e: Exception) {
            dog = null; wm = null; shownOn = -1
            lastResult = "system odmówił: ${e.javaClass.simpleName} ${e.message ?: ""}"
        }
    }

    private fun detach() {
        dog?.let { v ->
            try { wm?.removeViewImmediate(v) } catch (_: Exception) {}
            v.stop()
        }
        dog = null; wm = null; shownOn = -1
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Jamnik w tle", NotificationManager.IMPORTANCE_MIN)
        )
        val stopPi = PendingIntent.getService(
            this, 1, Intent(this, JamnikService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val openPi = PendingIntent.getActivity(
            this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("Jamnik pilnuje tylnego ekranu")
            .setContentIntent(openPi)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Wyłącz", stopPi).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }
}
