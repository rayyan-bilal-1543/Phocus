package com.focusnet.app.focus

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.focusnet.app.R
import com.focusnet.app.data.AppPolicy
import com.focusnet.app.data.FocusState
import com.focusnet.app.data.Prefs
import com.focusnet.app.data.StatsStore
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.CircularProgressIndicator

/**
 * Draws the Phocus screen over a restricted app:
 *   BLOCK    -> "blocked" screen, the only way out is to go home.
 *   COOLDOWN -> countdown screen; after the timer the user may continue (and is then left alone for
 *               the grace period) or go home.
 * It is an ordinary overlay window ("Display over other apps"); no Accessibility service is involved.
 */
class OverlayController(private val ctx: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private val windowManager = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: View? = null
    private var countdown: Runnable? = null
    private val grace = HashMap<String, Long>()   // package -> time until which it is not interrupted

    var pkg: String? = null
        private set

    fun isShowing(): Boolean = view != null

    fun inGrace(p: String): Boolean {
        val until = grace[p]
        return until != null && System.currentTimeMillis() < until
    }

    fun show(target: String, policy: AppPolicy) {
        if (!Settings.canDrawOverlays(ctx)) return
        hide()

        val themed = ContextThemeWrapper(ctx, R.style.Theme_Phocus)
        val root = LayoutInflater.from(themed).inflate(R.layout.overlay_block, null) as KeyInterceptLayout
        val icon = root.findViewById<ImageView>(R.id.ovIcon)
        val title = root.findViewById<TextView>(R.id.ovTitle)
        val message = root.findViewById<TextView>(R.id.ovMessage)
        val ringBox = root.findViewById<FrameLayout>(R.id.ovRingBox)
        val ring = root.findViewById<CircularProgressIndicator>(R.id.ovRing)
        val count = root.findViewById<TextView>(R.id.ovCount)
        val info = root.findViewById<TextView>(R.id.ovInfo)
        val primary = root.findViewById<MaterialButton>(R.id.ovPrimary)
        val secondary = root.findViewById<MaterialButton>(R.id.ovSecondary)

        val label = appLabel(target)
        icon.setImageDrawable(appIcon(target))
        root.onBack = { goHome() }

        if (policy == AppPolicy.BLOCK) {
            StatsStore.inc("blocked")
            title.text = "$label is blocked"
            message.text = BLOCK_MESSAGES.random()
            ringBox.visibility = View.GONE
            secondary.visibility = View.GONE
            val left = FocusState.remainingMs()
            info.text = if (left < 0) "Focus session in progress" else "${(left + 59_999L) / 60_000L} min of focus left"
            primary.setOnClickListener { goHome() }
        } else {
            StatsStore.inc("cooldown_shown")
            title.text = "Pause before $label"
            message.text = COOLDOWN_MESSAGES.random()
            info.text = "Take a moment, then decide."
            val total = Prefs.getCooldownSeconds(ctx)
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
                grace[target] = System.currentTimeMillis() + Prefs.getGraceMinutes(ctx) * 60_000L
                hide()
            }
            val tick = object : Runnable {
                override fun run() {
                    if (view !== root) return
                    if (!FocusState.isActive()) {
                        hide()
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
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try {
            windowManager.addView(root, lp)
        } catch (e: Exception) {
            countdown?.let { handler.removeCallbacks(it) }
            countdown = null
            return
        }
        view = root
        pkg = target
        root.requestFocus()
    }

    fun hide() {
        countdown?.let { handler.removeCallbacks(it) }
        countdown = null
        val v = view
        if (v != null) {
            try {
                windowManager.removeView(v)
            } catch (_: Exception) {
            }
        }
        view = null
        pkg = null
    }

    /** Sends the user to the home screen (done while our window is still visible), then closes the overlay. */
    private fun goHome() {
        try {
            ctx.startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
        hide()
    }

    private fun appLabel(p: String): String = try {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(p, 0)).toString()
    } catch (e: Exception) {
        p
    }

    private fun appIcon(p: String): Drawable? = try {
        ctx.packageManager.getApplicationIcon(p)
    } catch (e: Exception) {
        null
    }

    companion object {
        private val COOLDOWN_MESSAGES = listOf(
            "Do you really want to doomscroll?",
            "Is this what you meant to do right now?",
            "What did you open this app for?",
            "Your future self is watching.",
            "Five more minutes rarely stays five minutes."
        )
        private val BLOCK_MESSAGES = listOf(
            "Stay with your goal. You've got this.",
            "Not now. Get back to what matters.",
            "Deep work beats endless scrolling.",
            "This will still be here when you're done."
        )
    }
}
