package com.focusnet.app

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.focusnet.app.vpn.DnsVpnService

/** Runs the automated experiment and exports its CSV. */
class ExperimentActivity : AppCompatActivity() {

    private lateinit var runner: ExperimentRunner
    private lateinit var tvMode: TextView
    private lateinit var tvOutput: TextView
    private lateinit var scroll: ScrollView
    private lateinit var btnCapture: Button
    private lateinit var btnRun: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_experiment)

        val root = findViewById<android.view.View>(R.id.expRoot)
        val pad = (12 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left + pad, bars.top + pad, bars.right + pad, bars.bottom + pad)
            insets
        }

        runner = ExperimentRunner(this)
        tvMode = findViewById(R.id.tvExpMode)
        tvOutput = findViewById(R.id.tvExpOutput)
        scroll = findViewById(R.id.expScroll)
        btnCapture = findViewById(R.id.btnCapture)
        btnRun = findViewById(R.id.btnRun)

        btnCapture.setOnClickListener {
            setButtons(false)
            runner.captureRealIps({ line -> append(line) }, { setButtons(true) })
        }
        btnRun.setOnClickListener {
            setButtons(false)
            append("--- run started ---")
            runner.runExperiment({ line -> append(line) }, { setButtons(true) })
        }
        findViewById<Button>(R.id.btnExpExport).setOnClickListener { exportResults() }
        findViewById<Button>(R.id.btnExpClear).setOnClickListener {
            runner.clearResults()
            append("Experiment results cleared.")
        }
    }

    override fun onResume() {
        super.onResume()
        val text = if (DnsVpnService.isRunning) {
            "Current mode: ${DnsVpnService.activeMode.label} (filter running)"
        } else {
            "Filter is OFF (results are recorded as no_filter)"
        }
        tvMode.text = text
    }

    private fun setButtons(enabled: Boolean) {
        btnCapture.isEnabled = enabled
        btnRun.isEnabled = enabled
    }

    private fun append(line: String) {
        tvOutput.append(line + "\n")
        scroll.post { scroll.fullScroll(android.view.View.FOCUS_DOWN) }
    }

    private fun exportResults() {
        val file = runner.resultsFile()
        if (!file.exists() || file.length() == 0L) {
            Toast.makeText(this, "No experiment results yet", Toast.LENGTH_SHORT).show()
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Export experiment results"))
    }
}
