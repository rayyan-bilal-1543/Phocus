package com.focusnet.app.focus

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.focusnet.app.R
import com.focusnet.app.data.AppPolicy
import com.focusnet.app.data.AppPolicyStore
import com.focusnet.app.data.FocusState
import com.focusnet.app.data.Prefs
import com.focusnet.app.data.StatsStore
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.CircularProgressIndicator

/**
 * Detects which app comes to the foreground (package name only; it never reads screen content)
 * and, while Focus is on, covers restricted apps with the Phocus screen:
 *   BLOCK    -> "blocked" screen, the user can only go home.
 *   COOLDOWN -> countdown screen; after the timer the user may continue (and is then left alone
 *               for the configured grace period) or go back home.
 * The screen is an accessibility overlay window, so no extra "draw over other apps" permission is needed.
 */
class PhocusAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: PhocusAccessibilityService? = null

        private val COOLDOWN_MESSAGES = listOf(
            "Do you really want to doomscroll?",
            "Is this what you meant to do right now?",
            "Take a breath. What did you open this app for?",
            "Your future self is watching.",
            "Five more minutes rarely stays five minutes."
        )
        private val BLOCK_MESSAGES = listOf(
            "This app is blocked while Focus is on.",
            "Stay with your goal. You can do this.",
            "Not now. Get back to what matters.",
            "Deep work beats endless scrolling."
        )
        private val IGNORED = setOf("com.android.systemui")
    }

    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var overlay: View? = null
    private var overlayPkg: String? = null
    private var countdown: Runnable? = null
    private val grace = HashMap<String, Long>()   // package -> time until which it is not interrupted

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        handleForeground(pkg)
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        removeOverlay()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        removeOverlay()
        instance = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ decision

    private fun handleForeground(pkg: String) {
        if (!FocusState.isActive()) {
            removeOverlay()
            return
        }
        val policy = AppPolicyStore.get(pkg)
        if (policy == AppPolicy.NONE) {
            // Another normal app (or the launcher) took over: remove our screen.
            if (overlay != null && pkg != overlayPkg && !isIgnored(pkg)) removeOverlay()
            return
        }
        if (overlay != null && overlayPkg == pkg) return
        if (policy == AppPolicy.COOLDOWN) {
            val until = grace[pkg]
            if (until != null && System.currentTimeMillis() < until) return
        }
        showOverlay(pkg, policy)
    }

    /** Keyboards and system UI report window changes too; they must not close our screen. */
    private fun isIgnored(pkg: String): Boolean {
        if (IGNORED.contains(pkg)) return true
        return try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.enabledInputMethodList.any { it.packageName == pkg }
        } catch (e: Exception) {
            false
        }
    }

    // ------------------------------------------------------------------ overlay

    private fun showOverlay(pkg: String, policy: AppPolicy) {
        val wm = windowManager ?: return
        removeOverlay()

        val themed = ContextThemeWrapper(this, R.style.Theme_Phocus)
        val view = LayoutInflater.from(themed).inflate(R.layout.overlay_block, null) as KeyInterceptLayout

        val icon = view.findViewById<ImageView>(R.id.ovIcon)
        val title = view.findViewById<TextView>(R.id.ovTitle)
        val message = view.findViewById<TextView>(R.id.ovMessage)
        val ringBox = view.findViewById<FrameLayout>(R.id.ovRingBox)
        val ring = view.findViewById<CircularProgressIndicator>(R.id.ovRing)
        val count = view.findViewById<TextView>(R.id.ovCount)
        val info = view.findViewById<TextView>(R.id.ovInfo)
        val primary = view.findViewById<MaterialButton>(R.id.ovPrimary)
        val secondary = view.findViewById<MaterialButton>(R.id.ovSecondary)

        val label = appLabel(pkg)
        icon.setImageDrawable(appIcon(pkg))
        val goHome = {
            removeOverlay()
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
        view.onBack = { goHome() }

        if (policy == AppPolicy.BLOCK) {
            StatsStore.inc("blocked")
            title.text = "$label is blocked"
            message.text = BLOCK_MESSAGES.random()
            ringBox.visibility = View.GONE
            secondary.visibility = View.GONE
            val left = FocusState.remainingMs()
            info.text = if (left < 0) "Focus mode is on" else "${(left + 59_999L) / 60_000L} min of focus left"
            primary.setOnClickListener { goHome() }
        } else {
            StatsStore.inc("cooldown_shown")
            title.text = "Pause before $label"
            message.text = COOLDOWN_MESSAGES.random()
            info.text = "Take a moment, then decide."
            val total = Prefs.getCooldownSeconds(this)
            var remaining = total
            ring.max = total * 100
            ring.progress = total * 100
            count.text = remaining.toString()
            secondary.isEnabled = false
            secondary.alpha = 0.5f
            secondary.text = "Continue in ${remaining}s"
            primary.setOnClickListener {
                StatsStore.inc("resisted")
                goHome()
            }
            secondary.setOnClickListener {
                StatsStore.inc("continued")
                grace[pkg] = System.currentTimeMillis() + Prefs.getGraceMinutes(this) * 60_000L
                removeOverlay()
            }
            val tick = object : Runnable {
                override fun run() {
                    if (overlay !== view) return          // replaced or removed
                    if (!FocusState.isActive()) {
                        removeOverlay()
                        return
                    }
                    remaining--
                    count.text = maxOf(remaining, 0).toString()
                    ring.setProgressCompat(maxOf(remaining, 0) * 100, true)
                    if (remaining <= 0) {
                        secondary.isEnabled = true
                        secondary.alpha = 1f
                        secondary.text = "Continue to $label"
                    } else {
                        secondary.text = "Continue in ${remaining}s"
                        handler.postDelayed(this, 1000)
                    }
                }
            }
            countdown = tick
            handler.postDelayed(tick, 1000)
        }

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try {
            wm.addView(view, lp)
        } catch (e: Exception) {
            countdown?.let { handler.removeCallbacks(it) }
            countdown = null
            return
        }
        overlay = view
        overlayPkg = pkg
        view.requestFocus()
    }

    private fun removeOverlay() {
        countdown?.let { handler.removeCallbacks(it) }
        countdown = null
        val v = overlay
        if (v != null) {
            try {
                windowManager?.removeView(v)
            } catch (_: Exception) {
            }
        }
        overlay = null
        overlayPkg = null
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun appIcon(pkg: String): Drawable? = try {
        packageManager.getApplicationIcon(pkg)
    } catch (e: Exception) {
        null
    }
}
