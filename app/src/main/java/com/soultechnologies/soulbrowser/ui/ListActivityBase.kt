package com.soultechnologies.soulbrowser.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.soultechnologies.soulbrowser.R

/** Shared screen for history and bookmarks: a list, tap to open, long press to remove. */
abstract class ListActivityBase : AppCompatActivity() {

    protected lateinit var listView: ListView
    protected lateinit var emptyView: TextView
    private var urls: List<String> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        column.setBackgroundColor(getColor(R.color.soul_bg))

        listView = ListView(this)
        column.addView(listView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        emptyView = TextView(this)
        emptyView.setTextColor(getColor(R.color.soul_text_dim))
        emptyView.textSize = 14f
        emptyView.setPadding(dp(20), dp(20), dp(20), dp(20))
        column.addView(emptyView)

        val clear = Button(this)
        clear.text = getString(clearLabel())
        clear.setOnClickListener { confirmClear() }
        column.addView(clear)

        setContentView(column)
        listView.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
            if (position in urls.indices) open(urls[position])
        }
        listView.onItemLongClickListener = AdapterView.OnItemLongClickListener { _, _, position, _ ->
            if (position in urls.indices) {
                delete(urls[position])
                reload()
            }
            true
        }
        reload()
    }

    protected abstract fun clearLabel(): Int
    protected abstract fun rows(): List<Pair<String, String>>
    protected abstract fun delete(url: String)
    protected abstract fun clearAll()
    protected abstract fun emptyText(): Int

    private fun reload() {
        val data = rows()
        urls = data.map { it.first }
        emptyView.text = getString(emptyText())
        emptyView.visibility = if (data.isEmpty()) View.VISIBLE else View.GONE
        listView.visibility = if (data.isEmpty()) View.GONE else View.VISIBLE
        listView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, data.map { it.second })
    }

    private fun open(url: String) {
        val intent = Intent(this, MainActivity::class.java)
        intent.action = Intent.ACTION_VIEW
        intent.data = Uri.parse(url)
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(intent)
        finish()
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle(clearLabel())
            .setPositiveButton(R.string.delete) { _, _ ->
                clearAll()
                reload()
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
