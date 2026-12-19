package com.focusnet.app.focus

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.focusnet.app.data.AppPolicy
import com.focusnet.app.data.AppPolicyStore
import com.focusnet.app.data.FocusState
import com.focusnet.app.data.Prefs
import com.focusnet.app.data.StatsStore

/** Removes notifications from restricted apps while Focus is on. */
class PhocusNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (!FocusState.isActive()) return
        if (!Prefs.getMuteNotifications(applicationContext)) return
        if (AppPolicyStore.get(sbn.packageName) == AppPolicy.NONE) return
        try {
            cancelNotification(sbn.key)
            StatsStore.inc("notifs")
        } catch (_: Exception) {
            // Some ongoing notifications cannot be removed.
        }
    }
}
