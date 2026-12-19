package com.focusnet.app

import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.ListView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.focusnet.app.data.BlocklistStore
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText

/** Manage the list of websites that are blocked for every app and browser while Focus is on. */
class WebsitesActivity : AppCompatActivity() {

    private lateinit var adapter: ArrayAdapter<String>

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_websites)

        val root = findViewById<android.view.View>(R.id.webRoot)
        val pad = (16 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left + pad, bars.top + pad, bars.right + pad, bars.bottom + pad)
            insets
        }

        val et = findViewById<TextInputEditText>(R.id.etSite)
        val lv = findViewById<ListView>(R.id.lvSites)
        adapter = ArrayAdapter(this, R.layout.item_site, mutableListOf<String>())
        lv.adapter = adapter

        findViewById<MaterialButton>(R.id.btnAddSite).setOnClickListener {
            val added = BlocklistStore.add(this, et.text.toString())
            if (added == null) {
                Toast.makeText(this, "Enter a valid domain, e.g. instagram.com", Toast.LENGTH_SHORT).show()
            } else {
                et.setText("")
                reload()
            }
        }
        lv.setOnItemLongClickListener { _, _, position, _ ->
            val domain = adapter.getItem(position) ?: return@setOnItemLongClickListener true
            BlocklistStore.remove(this, domain)
            reload()
            Toast.makeText(this, "Removed $domain", Toast.LENGTH_SHORT).show()
            true
        }
        reload()
    }

    private fun reload() {
        adapter.clear()
        adapter.addAll(BlocklistStore.all())
        adapter.notifyDataSetChanged()
        findViewById<android.view.View>(R.id.tvSitesEmpty).visibility =
            if (adapter.count == 0) android.view.View.VISIBLE else android.view.View.GONE
    }
}
