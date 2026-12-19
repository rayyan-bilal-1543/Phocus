package com.focusnet.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import androidx.core.app.NotificationManagerCompat
import com.focusnet.app.focus.PhocusAccessibilityService

/** Permission checks and the prominent disclosure shown before the Accessibility settings. */
object Permissions {

    fun isAccessibilityEnabled(ctx: Context): Boolean {
        if (PhocusAccessibilityService.instance != null) return true
        val enabled = android.provider.Settings.Secure.getString(
            ctx.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val me = ComponentName(ctx, PhocusAccessibilityService::class.java)
        return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
    }

    fun isNotificationAccessEnabled(ctx: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun openAccessibilitySettings(ctx: Context) {
        ctx.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun openNotificationSettings(ctx: Context) {
        ctx.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    /** Explains what the Accessibility service does before sending the user to the system settings. */
    fun showAccessibilityDisclosure(ctx: Context, onSkip: (() -> Unit)?) {
        AlertDialog.Builder(ctx)
            .setTitle("Allow Phocus to detect open apps")
            .setMessage(
                "To show the focus screen over apps you restricted, Phocus uses Android's " +
                    "Accessibility service.\n\nIt only checks which app is in the foreground. It does " +
                    "not read what is on your screen, and nothing is sent off your device.\n\n" +
                    "On the next screen, open Phocus and switch the service on."
            )
            .setPositiveButton("Agree and open settings") { _, _ -> openAccessibilitySettings(ctx) }
            .setNegativeButton(if (onSkip != null) "Skip for now" else "Cancel") { _, _ -> onSkip?.invoke() }
            .show()
    }
}
