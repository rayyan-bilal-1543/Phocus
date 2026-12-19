package com.focusnet.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.focusnet.app.R
import com.focusnet.app.data.AppPolicy
import com.focusnet.app.data.AppPolicyStore

data class AppItem(val pkg: String, val label: String)

/** Lists the installed apps and lets the user choose what happens when each one is opened. */
class AppsFragment : Fragment(R.layout.fragment_apps) {

    private lateinit var adapter: AppsAdapter
    private lateinit var etSearch: EditText
    private var all: List<AppItem> = emptyList()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        etSearch = view.findViewById(R.id.etSearch)
        val rv = view.findViewById<RecyclerView>(R.id.rvApps)
        rv.layoutManager = LinearLayoutManager(ctx)
        adapter = AppsAdapter(ctx) { item -> chooseDialog(item) }
        rv.adapter = adapter

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                applyFilter()
            }
        })

        Thread {
            val list = loadApps(ctx)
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

    private fun loadApps(ctx: Context): List<AppItem> {
        val pm = ctx.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .map { AppItem(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .distinctBy { it.pkg }
            .filter { it.pkg != ctx.packageName }
    }

    private fun applyFilter() {
        val q = etSearch.text.toString().trim().lowercase()
        val filtered = all.filter { q.isEmpty() || it.label.lowercase().contains(q) }
            .sortedWith(
                compareBy<AppItem> { AppPolicyStore.get(it.pkg) == AppPolicy.NONE }
                    .thenBy { it.label.lowercase() }
            )
        adapter.submit(filtered)
    }

    private fun chooseDialog(item: AppItem) {
        val options = arrayOf(
            "No restriction",
            "Cooldown (a pause before it opens)",
            "Blocked during focus"
        )
        val current = AppPolicyStore.get(item.pkg).ordinal
        AlertDialog.Builder(requireContext())
            .setTitle(item.label)
            .setSingleChoiceItems(options, current) { dialog, which ->
                AppPolicyStore.set(requireContext(), item.pkg, AppPolicy.values()[which])
                dialog.dismiss()
                applyFilter()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}

class AppsAdapter(
    private val ctx: Context,
    private val onClick: (AppItem) -> Unit
) : RecyclerView.Adapter<AppsAdapter.VH>() {

    private var items: List<AppItem> = emptyList()
    private val pm = ctx.packageManager

    fun submit(list: List<AppItem>) {
        items = list
        notifyDataSetChanged()
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.appIcon)
        val name: TextView = v.findViewById(R.id.appName)
        val pkg: TextView = v.findViewById(R.id.appPkg)
        val chip: TextView = v.findViewById(R.id.appChip)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.name.text = item.label
        holder.pkg.text = item.pkg
        try {
            holder.icon.setImageDrawable(pm.getApplicationIcon(item.pkg))
        } catch (e: Exception) {
            holder.icon.setImageDrawable(null)
        }
        when (AppPolicyStore.get(item.pkg)) {
            AppPolicy.NONE -> {
                holder.chip.text = "Off"
                holder.chip.setBackgroundResource(R.drawable.bg_chip_none)
                holder.chip.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            }
            AppPolicy.COOLDOWN -> {
                holder.chip.text = "Cooldown"
                holder.chip.setBackgroundResource(R.drawable.bg_chip_cooldown)
                holder.chip.setTextColor(ContextCompat.getColor(ctx, R.color.warning))
            }
            AppPolicy.BLOCK -> {
                holder.chip.text = "Blocked"
                holder.chip.setBackgroundResource(R.drawable.bg_chip_block)
                holder.chip.setTextColor(ContextCompat.getColor(ctx, R.color.danger))
            }
        }
        holder.itemView.setOnClickListener { onClick(item) }
    }
}
