package com.focusnet.app.ui

import android.content.Context
import android.content.Intent

data class AppItem(val pkg: String, val label: String)

/** Lists the apps that can be opened from the launcher (Phocus itself excluded). */
object AppLoader {
    fun load(ctx: Context): List<AppItem> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { AppItem(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .distinctBy { it.pkg }
            .filter { it.pkg != ctx.packageName }
    }
}
