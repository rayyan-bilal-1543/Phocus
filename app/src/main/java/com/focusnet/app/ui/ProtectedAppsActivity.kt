package com.focusnet.app.ui

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.focusnet.app.R
import com.focusnet.app.data.ProtectedStore
import com.google.android.material.switchmaterial.SwitchMaterial

/** Lists every app with a switch. Protected apps are never restricted and bypass the VPN completely. */
class ProtectedAppsActivity : AppCompatActivity() {

    private lateinit var adapter: ProtectedAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_protected)

        val root = findViewById<View>(R.id.protRoot)
        val pad = (16 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left + pad, bars.top + pad, bars.right + pad, bars.bottom + pad)
            insets
        }

        val rv = findViewById<RecyclerView>(R.id.rvProtected)
        rv.layoutManager = LinearLayoutManager(this)
        adapter = ProtectedAdapter(this)
        rv.adapter = adapter

        Thread {
            if (!ProtectedStore.ready) ProtectedStore.refreshDetected(applicationContext)
            val apps = AppLoader.load(applicationContext)
            runOnUiThread { adapter.submit(apps) }
        }.start()
    }
}

class ProtectedAdapter(private val ctx: Context) : RecyclerView.Adapter<ProtectedAdapter.VH>() {

    private var items: List<AppItem> = emptyList()
    private val pm = ctx.packageManager

    fun submit(list: List<AppItem>) {
        // Protected apps first, then alphabetical.
        items = list.sortedWith(
            compareBy<AppItem> { !ProtectedStore.isProtected(it.pkg) }.thenBy { it.label.lowercase() }
        )
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.pIcon)
        val name: TextView = v.findViewById(R.id.pName)
        val sub: TextView = v.findViewById(R.id.pSub)
        val sw: SwitchMaterial = v.findViewById(R.id.pSwitch)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(LayoutInflater.from(parent.context).inflate(R.layout.item_protected, parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.name.text = item.label
        try {
            holder.icon.setImageDrawable(pm.getApplicationIcon(item.pkg))
        } catch (e: Exception) {
            holder.icon.setImageDrawable(null)
        }
        val on = ProtectedStore.isProtected(item.pkg)
        holder.sub.text = when {
            on && ProtectedStore.isUserAdded(item.pkg) -> "Added by you"
            on -> "Detected automatically"
            else -> "Not protected"
        }
        holder.sw.setOnCheckedChangeListener(null)
        holder.sw.isChecked = on
        holder.sw.contentDescription = "Protect ${item.label}"
        holder.sw.setOnCheckedChangeListener { _, checked ->
            ProtectedStore.setProtected(ctx, item.pkg, checked)
            holder.sub.text = if (checked) {
                if (ProtectedStore.isAutoDetected(item.pkg)) "Detected automatically" else "Added by you"
            } else {
                "Not protected"
            }
        }
    }
}
