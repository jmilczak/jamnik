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
            if (i.action == Intent.ACTION_SCREEN_OFF) detach()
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
        refresh()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_SHOW) {
            Displays.rear(this)?.let { lastLaunch = System.currentTimeMillis(); showOnRear(it) }
            return START_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            getSharedPreferences("cfg", MODE_PRIVATE).edit().putBoolean("enabled", false).apply()
            stopSelf(); return START_NOT_STICKY
        }
        getSharedPreferences("cfg", MODE_PRIVATE).edit().putBoolean("enabled", true).apply()
        scheduleRefresh(100)
        return START_STICKY   // system wznowi usługę, jeśli ją ubije
    }

    override fun onDestroy() {
        running = false
        detach()
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(displayListener)
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private var lastLaunch = 0L
    private var wasOn = false

    /**
     * Jamnik startuje TYLKO w chwili włączenia tylnego ekranu (dwie próby: po 0,4 s i 1,6 s,
     * bo ekran Xiaomi zwykle pojawia się chwilę po wybudzeniu). Jeśli potem przesuniesz
     * na ekran Xiaomi, jamnik nie wraca na siłę aż do następnego włączenia – koniec „walki”.
     */
    private fun refresh() {
        val rear = Displays.rear(this)
        if (rear == null) { lastResult = "system nie udostępnia tylnego ekranu aplikacjom"; detach(); return }
        val on = rear.state == Display.STATE_ON
        val wokeUp = on && !wasOn
        wasOn = on
        if (!on) { detach(); return }
        if (!wokeUp) return
        for (delay in longArrayOf(400, 1600)) main.postDelayed({
            val d = Displays.rear(this) ?: return@postDelayed
            if (d.state == Display.STATE_ON && DogActivity.visibleOn != d.displayId && dog == null) {
                lastLaunch = System.currentTimeMillis(); showOnRear(d)
            }
        }, delay)
    }

    fun showOnRear(rear: Display) {
        try {
            val opts = ActivityOptions.makeBasic().setLaunchDisplayId(rear.displayId)
            startActivity(
                Intent(this, DogActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(DogActivity.EXTRA_REAR, rear.displayId),
                opts.toBundle()
            )
            lastResult = "wysłano jamnika na #${rear.displayId} ${rear.name}"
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
