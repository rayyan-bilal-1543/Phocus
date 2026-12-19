package com.focusnet.app.ui

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.focusnet.app.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator

/** Guided setup: four short steps, each with the reason in plain words. */
class SetupActivity : AppCompatActivity() {

    private class Step(
        val title: String,
        val desc: String,
        val done: () -> Boolean,
        val actionLabel: String,
        val action: () -> Unit
    )

    private lateinit var steps: List<Step>
    private val rows = ArrayList<View>()
    private lateinit var tvProgress: TextView
    private lateinit var bar: LinearProgressIndicator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)

        val root = findViewById<View>(R.id.setupRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        tvProgress = findViewById(R.id.tvSetupProgress)
        bar = findViewById(R.id.barSetup)
        findViewById<MaterialButton>(R.id.btnSetupDone).setOnClickListener { finish() }

        steps = listOf(
            Step(
                "Usage access",
                "Lets Phocus see which app is open so it can step in. It never reads your screen.",
                { Permissions.hasUsageAccess(this) },
                "Open usage access",
                { Permissions.openUsageAccess(this) }
            ),
            Step(
                "Display over other apps",
                "Lets Phocus show the focus screen on top of the apps you restricted.",
                { Permissions.hasOverlay(this) },
                "Open display settings",
                { Permissions.openOverlay(this) }
            ),
            Step(
                "Notifications",
                "Android shows a small notification while a focus session runs. It keeps Phocus alive.",
                { Permissions.hasPostNotifications(this) },
                "Allow notifications",
                {
                    if (Build.VERSION.SDK_INT >= 33) {
                        ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 11)
                    }
                }
            ),
            Step(
                "Keep running",
                "Stops your phone from closing Phocus in the middle of a session.",
                { Permissions.isIgnoringBatteryOptimizations(this) },
                "Open battery settings",
                { Permissions.openBattery(this) }
            )
        )

        val container = findViewById<LinearLayout>(R.id.llSteps)
        for (step in steps) {
            val row = LayoutInflater.from(this).inflate(R.layout.item_setup_row, container, false)
            row.findViewById<TextView>(R.id.stepTitle).text = step.title
            row.findViewById<TextView>(R.id.stepDesc).text = step.desc
            row.findViewById<MaterialButton>(R.id.stepAction).setOnClickListener { step.action() }
            container.addView(row)
            rows.add(row)
        }
    }

    override fun onResume() {
        super.onResume()
        var done = 0
        for ((i, step) in steps.withIndex()) {
            val row = rows[i]
            val ok = step.done()
            if (ok) done++
            val btn = row.findViewById<MaterialButton>(R.id.stepAction)
            btn.text = if (ok) "Done" else step.actionLabel
            btn.isEnabled = !ok
            row.findViewById<ImageView>(R.id.stepIcon)
                .setImageResource(if (ok) R.drawable.ic_check else R.drawable.ic_lock)
        }
        tvProgress.text = "$done of ${steps.size} ready" +
            if (done >= 2) ". App lock is ready." else ". Steps 1 and 2 are needed to lock apps."
        bar.setProgressCompat(done * 100 / steps.size, true)
    }
}
