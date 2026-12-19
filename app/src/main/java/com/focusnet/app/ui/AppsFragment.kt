package com.focusnet.app.ui

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.focusnet.app.R
import com.focusnet.app.data.AppPolicy
import com.focusnet.app.data.AppPolicyStore
import com.focusnet.app.data.AppProfiles
import com.focusnet.app.data.Prefs
import com.focusnet.app.data.ProtectedStore
import com.google.android.material.bottomsheet.BottomSheetDialog

sealed class AppRow {
    data class Header(val title: String) : AppRow()
    data class App(val item: AppItem) : AppRow()
}

/** Apps tab: restricted apps first, then suggestions, then everything else. Tap an app to choose its rule. */
class AppsFragment : Fragment(R.layout.fragment_apps) {

    private lateinit var adapter: AppsAdapter
    private lateinit var etSearch: EditText
    private lateinit var tvEmpty: TextView
    private var all: List<AppItem> = emptyList()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        etSearch = view.findViewById(R.id.etSearch)
        tvEmpty = view.findViewById(R.id.tvAppsEmpty)
        val rv = view.findViewById<RecyclerView>(R.id.rvApps)
        rv.layoutManager = LinearLayoutManager(ctx)
        adapter = AppsAdapter(ctx) { item -> showSheet(item) }
        rv.adapter = adapter

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                applyFilter()
            }
        })

        Thread {
            val list = AppLoader.load(ctx)
            activity?.runOnUiThread {
                all = list
                applyFilter()
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        if (all.isNotEmpty()) applyFilter()
    }

    private fun applyFilter() {
        val q = etSearch.text.toString().trim().lowercase()
        val matching = all.filter { q.isEmpty() || it.label.lowercase().contains(q) }
        val byLabel = compareBy<AppItem> { it.label.lowercase() }

        val restricted = matching.filter { AppPolicyStore.get(it.pkg) != AppPolicy.NONE }.sortedWith(byLabel)
        val suggested = if (q.isEmpty()) {
            matching.filter {
                AppPolicyStore.get(it.pkg) == AppPolicy.NONE &&
                    AppProfiles.isSuggested(it.pkg) && !ProtectedStore.isProtected(it.pkg)
            }.sortedWith(byLabel)
        } else {
            emptyList()
        }
        val suggestedPkgs = suggested.map { it.pkg }.toSet()
        val others = matching.filter {
            AppPolicyStore.get(it.pkg) == AppPolicy.NONE && !suggestedPkgs.contains(it.pkg)
        }.sortedWith(byLabel)

        val rows = ArrayList<AppRow>()
        if (restricted.isNotEmpty()) {
            rows.add(AppRow.Header("Restricted (${restricted.size})"))
            restricted.forEach { rows.add(AppRow.App(it)) }
        }
        if (suggested.isNotEmpty()) {
            rows.add(AppRow.Header("Suggested for you"))
            suggested.forEach { rows.add(AppRow.App(it)) }
        }
        if (others.isNotEmpty()) {
            rows.add(AppRow.Header(if (q.isEmpty()) "All apps" else "Results"))
            others.forEach { rows.add(AppRow.App(it)) }
        }
        adapter.submit(rows)
        tvEmpty.visibility = if (rows.isEmpty() && all.isNotEmpty()) View.VISIBLE else View.GONE
    }

    /** Bottom sheet with the three choices for one app (within thumb reach). */
    private fun showSheet(item: AppItem) {
        val ctx = requireContext()
        val dialog = BottomSheetDialog(ctx)
        val v = LayoutInflater.from(ctx).inflate(R.layout.sheet_policy, null)

        v.findViewById<TextView>(R.id.sheetTitle).text = item.label
        try {
            v.findViewById<ImageView>(R.id.sheetIcon).setImageDrawable(ctx.packageManager.getApplicationIcon(item.pkg))
        } catch (_: Exception) {
        }
        v.findViewById<TextView>(R.id.descCooldown).text =
            "Wait ${Prefs.getCooldownSeconds(ctx)} seconds before it opens."

        val rows = listOf(
            Triple(v.findViewById<LinearLayout>(R.id.optNone), v.findViewById<ImageView>(R.id.chkNone), AppPolicy.NONE),
            Triple(v.findViewById<LinearLayout>(R.id.optCooldown), v.findViewById<ImageView>(R.id.chkCooldown), AppPolicy.COOLDOWN),
            Triple(v.findViewById<LinearLayout>(R.id.optBlock), v.findViewById<ImageView>(R.id.chkBlock), AppPolicy.BLOCK)
        )
        val current = AppPolicyStore.get(item.pkg)
        val isProtected = ProtectedStore.isProtected(item.pkg)

        if (isProtected) {
            val note = v.findViewById<TextView>(R.id.sheetNote)
            note.text = "This is a protected app. Banking and payment apps are never restricted, so Phocus cannot interfere with them."
            note.visibility = View.VISIBLE
        }
        for ((row, check, policy) in rows) {
            val selected = policy == current
            row.setBackgroundResource(if (selected) R.drawable.bg_option_selected else R.drawable.bg_option)
            check.visibility = if (selected) View.VISIBLE else View.INVISIBLE
            if (isProtected) {
                row.isEnabled = false
                row.alpha = 0.4f
            } else {
                row.setOnClickListener {
                    AppPolicyStore.set(ctx, item.pkg, policy)
                    dialog.dismiss()
                    applyFilter()
                }
            }
        }
        dialog.setContentView(v)
        dialog.show()
    }
}

class AppsAdapter(
    private val ctx: Context,
    private val onClick: (AppItem) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private var rows: List<AppRow> = emptyList()
    private val pm = ctx.packageManager

    fun submit(list: List<AppRow>) {
        rows = list
        notifyDataSetChanged()
    }

    class AppVH(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.appIcon)
        val name: TextView = v.findViewById(R.id.appName)
        val sub: TextView = v.findViewById(R.id.appSub)
        val chip: TextView = v.findViewById(R.id.appChip)
    }

    class HeaderVH(val text: TextView) : RecyclerView.ViewHolder(text)

    override fun getItemViewType(position: Int): Int = if (rows[position] is AppRow.Header) 0 else 1

    override fun getItemCount(): Int = rows.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == 0) {
            HeaderVH(inflater.inflate(R.layout.item_section, parent, false) as TextView)
        } else {
            AppVH(inflater.inflate(R.layout.item_app, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = rows[position]
        if (holder is HeaderVH && row is AppRow.Header) {
            holder.text.text = row.title
            return
        }
        if (holder !is AppVH || row !is AppRow.App) return
        val item = row.item
        holder.name.text = item.label
        try {
            holder.icon.setImageDrawable(pm.getApplicationIcon(item.pkg))
        } catch (e: Exception) {
            holder.icon.setImageDrawable(null)
        }
        val policy = AppPolicyStore.get(item.pkg)
        if (ProtectedStore.isProtected(item.pkg)) {
            holder.sub.text = "Banking or payment app, never restricted"
            holder.chip.text = "Protected"
            holder.chip.setBackgroundResource(R.drawable.bg_chip_none)
            holder.chip.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
        } else when (policy) {
            AppPolicy.NONE -> {
                holder.sub.text = "Not restricted"
                holder.chip.text = "Off"
                holder.chip.setBackgroundResource(R.drawable.bg_chip_none)
                holder.chip.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            }
            AppPolicy.COOLDOWN -> {
                holder.sub.text = "Waits ${Prefs.getCooldownSeconds(ctx)} s before opening"
                holder.chip.text = "Cooldown"
                holder.chip.setBackgroundResource(R.drawable.bg_chip_cooldown)
                holder.chip.setTextColor(ContextCompat.getColor(ctx, R.color.amber_text))
            }
            AppPolicy.BLOCK -> {
                holder.sub.text = "Closed during focus"
                holder.chip.text = "Blocked"
                holder.chip.setBackgroundResource(R.drawable.bg_chip_block)
                holder.chip.setTextColor(ContextCompat.getColor(ctx, R.color.primary))
            }
        }
        holder.itemView.setOnClickListener { onClick(item) }
    }
}
