package com.soultechnologies.soulbrowser.ui

import android.os.Bundle
import com.soultechnologies.soulbrowser.R
import com.soultechnologies.soulbrowser.data.BookmarkStore

class BookmarksActivity : ListActivityBase() {

    private val store: BookmarkStore by lazy { BookmarkStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun clearLabel(): Int = R.string.delete

    override fun emptyText(): Int = R.string.no_bookmarks

    override fun rows(): List<Pair<String, String>> =
        store.all().map { entry ->
            val label = if (entry.title.isBlank()) entry.url else entry.title + "\n" + entry.url
            entry.url to label
        }

    override fun delete(url: String) = store.remove(url)

    override fun clearAll() {
        for (entry in store.all()) store.remove(entry.url)
    }
}
