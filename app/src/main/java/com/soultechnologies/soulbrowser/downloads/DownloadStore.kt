package com.soultechnologies.soulbrowser.downloads

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** One download the app has asked the system to fetch. */
data class DownloadRecord(
    val id: Long,
    val url: String,
    val name: String,
    val mime: String,
    val size: Long,
    val createdAt: Long
)

/** What the app remembers about its downloads, so the list survives a restart. */
class DownloadStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "downloads.json")

    fun all(): List<DownloadRecord> {
        val text = runCatching { file.readText() }.getOrNull() ?: return emptyList()
        return runCatching {
            val array = JSONArray(text)
            val out = ArrayList<DownloadRecord>(array.length())
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                out.add(
                    DownloadRecord(
                        id = o.optLong("id"),
                        url = o.optString("url"),
                        name = o.optString("name"),
                        mime = o.optString("mime"),
                        size = o.optLong("size"),
                        createdAt = o.optLong("createdAt")
                    )
                )
            }
            out.sortedByDescending { it.createdAt }
        }.getOrDefault(emptyList())
    }

    fun add(record: DownloadRecord) {
        val list = all().toMutableList()
        list.removeAll { it.id == record.id }
        list.add(0, record)
        while (list.size > MAX) list.removeAt(list.size - 1)
        save(list)
    }

    fun remove(id: Long) {
        val list = all().toMutableList()
        list.removeAll { it.id == id }
        save(list)
    }

    private fun save(list: List<DownloadRecord>) {
        runCatching {
            val array = JSONArray()
            for (r in list) {
                array.put(
                    JSONObject()
                        .put("id", r.id)
                        .put("url", r.url)
                        .put("name", r.name)
                        .put("mime", r.mime)
                        .put("size", r.size)
                        .put("createdAt", r.createdAt)
                )
            }
            file.writeText(array.toString())
        }
    }

    companion object {
        private const val MAX = 200
    }
}
