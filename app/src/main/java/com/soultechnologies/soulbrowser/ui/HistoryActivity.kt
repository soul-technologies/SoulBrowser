package com.soultechnologies.soulbrowser.ui

import android.os.Bundle
import com.soultechnologies.soulbrowser.R
import com.soultechnologies.soulbrowser.data.HistoryStore

class HistoryActivity : ListActivityBase() {

    private val store: HistoryStore by lazy { HistoryStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun clearLabel(): Int = R.string.clear_history

    override fun emptyText(): Int = R.string.no_history

    override fun rows(): List<Pair<String, String>> =
        store.all().map { entry ->
            val label = if (entry.title.isBlank()) entry.url else entry.title + "\n" + entry.url
            entry.url to label
        }

    override fun delete(url: String) = store.remove(url)

    override fun clearAll() = store.clear()
}
