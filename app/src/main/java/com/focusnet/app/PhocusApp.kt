package com.focusnet.app

import android.app.Application
import com.focusnet.app.data.AppPolicyStore
import com.focusnet.app.data.BlocklistStore
import com.focusnet.app.data.FocusState
import com.focusnet.app.data.Prefs
import com.focusnet.app.data.ProtectedStore
import com.focusnet.app.ui.Permissions
import com.focusnet.app.data.QueryLog

/** Loads all saved state once per process, before any activity or service runs. */
class PhocusApp : Application() {

    companion object {
        lateinit var instance: PhocusApp
            private set
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        AppPolicyStore.load(this)
        BlocklistStore.load(this)     // also rebuilds the effective blocklist
        ProtectedStore.load(this)
        FocusState.load(this)
        QueryLog.init(this)
        Permissions.setNotificationListenerComponent(this, Prefs.getMuteNotifications(this))
        Thread { ProtectedStore.refreshDetected(this) }.start()   // find banking/payment apps
    }
}
