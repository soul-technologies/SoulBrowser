package com.soultechnologies.soulbrowser.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Browsing history: a small JSON file, newest first, capped so it cannot grow forever. */
class HistoryStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "history.json")

    fun all(): List<Entry> {
        val text = runCatching { file.readText() }.getOrNull() ?: return emptyList()
        return runCatching {
            val array = JSONArray(text)
            val out = ArrayList<Entry>(array.length())
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                out.add(Entry(o.optString("url"), o.optString("title"), o.optLong("ts")))
            }
            out
        }.getOrDefault(emptyList())
    }

    fun add(url: String, title: String) {
        if (!url.startsWith("http")) return
        val entries = all().toMutableList()
        entries.removeAll { it.url == url }
        entries.add(0, Entry(url, title, System.currentTimeMillis()))
        while (entries.size > MAX) entries.removeAt(entries.size - 1)
        save(entries)
    }

    fun remove(url: String) {
        val entries = all().toMutableList()
        entries.removeAll { it.url == url }
        save(entries)
    }

    fun clear() {
        runCatching { file.delete() }
    }

    private fun save(entries: List<Entry>) {
        runCatching {
            val array = JSONArray()
            for (e in entries) {
                array.put(JSONObject().put("url", e.url).put("title", e.title).put("ts", e.ts))
            }
            file.writeText(array.toString())
        }
    }

    data class Entry(val url: String, val title: String, val ts: Long)

    companion object {
        private const val MAX = 500
    }
}
