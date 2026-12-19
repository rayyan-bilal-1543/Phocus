package com.focusnet.app.focus

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.focusnet.app.MainActivity
import com.focusnet.app.R
import com.focusnet.app.data.AppPolicy
import com.focusnet.app.data.AppPolicyStore
import com.focusnet.app.data.FocusState
import com.focusnet.app.data.ProtectedStore
import com.focusnet.app.vpn.DnsVpnService

/**
 * Runs only while a focus session is on. Every 400 ms it asks Android's usage-events log which app is
 * in the foreground (package name only; no screen content, no Accessibility service) and covers
 * restricted apps with the Phocus screen. It also catches an app that was already open when the
 * session started, and it ends the session when a timed session runs out.
 * Banking and payment apps (ProtectedStore) are never touched.
 */
class FocusMonitorService : Service() {

    companion object {
        const val ACTION_START = "com.focusnet.app.MONITOR_START"
        const val ACTION_STOP = "com.focusnet.app.MONITOR_STOP"
        private const val CHANNEL = "phocus_focus"
        private const val NOTIFICATION_ID = 1001
        private const val POLL_MS = 400L
        private const val EVENT_SCREEN_OFF = 16          // UsageEvents.Event.SCREEN_NON_INTERACTIVE

        @Volatile
        var isRunning = false
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var overlay: OverlayController
    private var currentPkg: String? = null
    private var lastQuery = 0L

    private val poll = object : Runnable {
        override fun run() {
            if (!isRunning) return
            try {
                tick()
            } catch (_: Exception) {
            }
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        overlay = OverlayController(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || (intent == null && !FocusState.isActive())) {
            shutdown()
            return START_NOT_STICKY
        }
        startInForeground()
        if (!isRunning) {
            isRunning = true
            currentPkg = null
            lastQuery = 0L
            handler.post(poll)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        overlay.hide()
        super.onDestroy()
    }

    // ------------------------------------------------------------------ polling

    private fun tick() {
        if (FocusState.expireIfNeeded() || !FocusState.isActive()) {
            stopNetwork()
            shutdown()
            return
        }
        val pkg = foregroundPackage() ?: return
        val policy = AppPolicyStore.get(pkg)

        // Our own app, normal apps, the launcher and every protected (banking) app: no screen.
        if (pkg == packageName || policy == AppPolicy.NONE || ProtectedStore.isProtected(pkg)) {
            if (overlay.isShowing() && overlay.pkg != pkg) overlay.hide()
            return
        }
        if (overlay.isShowing()) {
            if (overlay.pkg == pkg) return
            overlay.hide()
        }
        if (policy == AppPolicy.COOLDOWN && overlay.inGrace(pkg)) return
        overlay.show(pkg, policy)
    }

    /** The app whose activity was most recently resumed (null while the screen is off). */
    private fun foregroundPackage(): String? {
        val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val begin = if (lastQuery == 0L) now - 6 * 3_600_000L else lastQuery - 1_000L
        val events = try {
            usm.queryEvents(begin, now)
        } catch (e: Exception) {
            return currentPkg
        }
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.MOVE_TO_FOREGROUND -> currentPkg = e.packageName
                EVENT_SCREEN_OFF -> currentPkg = null
                else -> { }
            }
        }
        lastQuery = now
        return currentPkg
    }

    private fun stopNetwork() {
        try {
            startService(Intent(this, DnsVpnService::class.java).setAction(DnsVpnService.ACTION_STOP))
        } catch (_: Exception) {
        }
    }

    private fun shutdown() {
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        overlay.hide()
        try {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } catch (_: Exception) {
        }
        stopSelf()
    }

    // ------------------------------------------------------------------ notification

    private fun startInForeground() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Focus session", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle("Focus is on")
            .setContentText("Phocus is keeping you on track.")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }
}
