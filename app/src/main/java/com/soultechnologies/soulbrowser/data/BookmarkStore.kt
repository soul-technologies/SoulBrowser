package com.soultechnologies.soulbrowser.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Bookmarks: a small JSON file, newest first. */
class BookmarkStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "bookmarks.json")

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

    fun contains(url: String): Boolean = all().any { it.url == url }

    fun add(url: String, title: String) {
        if (!url.startsWith("http")) return
        val entries = all().toMutableList()
        entries.removeAll { it.url == url }
        entries.add(0, Entry(url, if (title.isBlank()) url else title, System.currentTimeMillis()))
        save(entries)
    }

    fun remove(url: String) {
        val entries = all().toMutableList()
        entries.removeAll { it.url == url }
        save(entries)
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
}
