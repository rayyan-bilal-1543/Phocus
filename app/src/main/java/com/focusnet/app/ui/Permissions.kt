package com.focusnet.app.ui

import android.Manifest
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.focusnet.app.focus.PhocusNotificationListener

/** Permission checks and the shortcuts to the matching system screens. */
object Permissions {

    /** "Usage access": lets Phocus see which app is in the foreground (package name only). */
    fun hasUsageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        @Suppress("DEPRECATION")
        val mode = ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** "Display over other apps": lets Phocus show the focus screen. */
    fun hasOverlay(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    /** Android 13+ asks before an app may show its notification (needed for the focus notification). */
    fun hasPostNotifications(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun isIgnoringBatteryOptimizations(ctx: Context): Boolean {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }

    /** Required for app lock: usage access + overlay. */
    fun appLockReady(ctx: Context): Boolean = hasUsageAccess(ctx) && hasOverlay(ctx)

    fun openUsageAccess(ctx: Context) {
        ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
    }

    fun openOverlay(ctx: Context) {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
        )
    }

    fun openBattery(ctx: Context) {
        ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    // ---- optional: silence notifications (the listener component is disabled until the user opts in)

    private fun listener(ctx: Context) = ComponentName(ctx, PhocusNotificationListener::class.java)

    fun isNotificationAccessEnabled(ctx: Context): Boolean =
        androidx.core.app.NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun setNotificationListenerComponent(ctx: Context, enabled: Boolean) {
        ctx.packageManager.setComponentEnabledSetting(
            listener(ctx),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP
        )
    }

    fun openNotificationAccess(ctx: Context) {
        ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    /** Number of the four setup steps that are done. */
    fun setupDoneCount(ctx: Context): Int {
        var n = 0
        if (hasUsageAccess(ctx)) n++
        if (hasOverlay(ctx)) n++
        if (hasPostNotifications(ctx)) n++
        if (isIgnoringBatteryOptimizations(ctx)) n++
        return n
    }
}
