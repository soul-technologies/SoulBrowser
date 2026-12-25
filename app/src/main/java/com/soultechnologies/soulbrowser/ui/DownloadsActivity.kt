package com.soultechnologies.soulbrowser.ui

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.soultechnologies.soulbrowser.R
import com.soultechnologies.soulbrowser.downloads.DownloadRecord
import com.soultechnologies.soulbrowser.downloads.DownloadStore
import com.soultechnologies.soulbrowser.downloads.Downloads

/** What he downloaded, with progress, and open, share, cancel and retry for each one. */
class DownloadsActivity : AppCompatActivity() {

    private lateinit var listView: ListView
    private lateinit var emptyView: TextView
    private lateinit var store: DownloadStore
    private val handler = Handler(Looper.getMainLooper())
    private var records: List<DownloadRecord> = emptyList()
    private val lines = ArrayList<String>()

    private val ticker = object : Runnable {
        override fun run() {
            reload()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = DownloadStore(this)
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

        setContentView(column)
        listView.onItemClickListener = AdapterView.OnItemClickListener { _, _, position, _ ->
            val record = records.getOrNull(position) ?: return@OnItemClickListener
            val progress = Downloads.progress(this, record.id)
            if (progress.status == Downloads.STATUS_DONE) {
                if (!Downloads.open(this, record.id)) {
                    Toast.makeText(this, R.string.download_no_app, Toast.LENGTH_LONG).show()
                }
            } else if (progress.status == Downloads.STATUS_FAILED) {
                showFailed(record, progress.reason)
            } else {
                Toast.makeText(this, R.string.download_still_running, Toast.LENGTH_SHORT).show()
            }
        }
        listView.onItemLongClickListener = AdapterView.OnItemLongClickListener { _, _, position, _ ->
            records.getOrNull(position)?.let { showActions(it) }
            true
        }
        reload()
    }

    override fun onResume() {
        super.onResume()
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacksAndMessages(null)
    }

    private fun reload() {
        records = store.all()
        lines.clear()
        for (record in records) {
            val progress = Downloads.progress(this, record.id)
            lines.add(record.name + "\n" + describe(record, progress))
        }
        listView.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, lines)
        emptyView.text = getString(R.string.downloads_empty)
        emptyView.visibility = if (records.isEmpty()) View.VISIBLE else View.GONE
        listView.visibility = if (records.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun describe(record: DownloadRecord, progress: Downloads.Progress): String {
        val size = if (progress.total > 0) formatSize(progress.total) else formatSize(record.size)
        return when (progress.status) {
            Downloads.STATUS_DONE -> getString(R.string.download_done, size)
            Downloads.STATUS_FAILED -> getString(R.string.download_failed, reasonText(progress.reason))
            else -> {
                val percent = if (progress.total > 0) (progress.bytes * 100 / progress.total) else -1
                if (percent >= 0) {
                    getString(R.string.download_progress, percent, formatSize(progress.total))
                } else {
                    getString(R.string.download_running, formatSize(progress.bytes))
                }
            }
        }
    }

    private fun showActions(record: DownloadRecord) {
        val items = arrayOf(
            getString(R.string.open),
            getString(R.string.share),
            getString(R.string.retry),
            getString(R.string.cancel),
            getString(R.string.delete)
        )
        AlertDialog.Builder(this)
            .setTitle(record.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> if (!Downloads.open(this, record.id)) {
                        Toast.makeText(this, R.string.download_no_app, Toast.LENGTH_LONG).show()
                    }
                    1 -> if (!Downloads.share(this, record.id)) {
                        Toast.makeText(this, R.string.download_no_app, Toast.LENGTH_LONG).show()
                    }
                    2 -> retry(record)
                    3 -> {
                        Downloads.cancel(this, record.id)
                        Toast.makeText(this, R.string.download_cancelled, Toast.LENGTH_SHORT).show()
                        reload()
                    }
                    4 -> {
                        Downloads.cancel(this, record.id)
                        store.remove(record.id)
                        reload()
                    }
                }
            }
            .show()
    }

    private fun showFailed(record: DownloadRecord, reason: String) {
        AlertDialog.Builder(this)
            .setTitle(record.name)
            .setMessage(getString(R.string.download_failed, reasonText(reason)))
            .setPositiveButton(R.string.retry) { _, _ -> retry(record) }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun retry(record: DownloadRecord) {
        val id = Downloads.enqueue(this, record.url, null, null, record.mime.ifEmpty { null }, null)
        if (id != null) {
            store.remove(record.id)
            Toast.makeText(this, R.string.download_started, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, R.string.download_failed_retry, Toast.LENGTH_LONG).show()
        }
        reload()
    }

    private fun reasonText(reason: String): String = when (reason) {
        "no_space" -> getString(R.string.download_reason_no_space)
        "network" -> getString(R.string.download_reason_network)
        "file_error" -> getString(R.string.download_reason_file)
        "cannot_resume" -> getString(R.string.download_reason_resume)
        "" -> getString(R.string.download_reason_unknown)
        else -> getString(R.string.download_reason_http, reason)
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "—"
        val kb = bytes / 1024.0
        return when {
            kb < 1024 -> String.format("%.0f KB", kb)
            kb < 1024 * 1024 -> String.format("%.1f MB", kb / 1024)
            else -> String.format("%.2f GB", kb / (1024 * 1024))
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
