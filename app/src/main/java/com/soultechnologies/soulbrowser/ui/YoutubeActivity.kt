package com.soultechnologies.soulbrowser.ui

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.LruCache
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.soultechnologies.soulbrowser.R
import com.soultechnologies.soulbrowser.player.PlayerActivity
import com.soultechnologies.soulbrowser.youtube.YoutubeApi
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * YouTube without youtube.com.
 *
 * Search, a list of results, and the video played by our own player from the streams the
 * extractor resolves. No page, so no page player, so the sound keeps going and the ad has nothing
 * to attach to.
 *
 * Every failure lands in one plain line and a way back to the page: if YouTube changes something
 * and the extractor cannot read it, he sees that sentence, not a dead screen.
 */
class YoutubeActivity : AppCompatActivity() {

    private val items = ArrayList<YoutubeApi.Item>()
    private lateinit var list: ListView
    private lateinit var input: EditText
    private lateinit var status: TextView
    private lateinit var browserButton: TextView
    private lateinit var adapter: Rows
    private var lastTapped: YoutubeApi.Item? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_youtube)
        list = findViewById(R.id.ytList)
        input = findViewById(R.id.ytInput)
        status = findViewById(R.id.ytStatus)
        browserButton = findViewById(R.id.ytBrowser)
        adapter = Rows()
        list.adapter = adapter

        findViewById<TextView>(R.id.ytGo).setOnClickListener { search() }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                search()
                true
            } else {
                false
            }
        }
        list.setOnItemClickListener { _, _, position, _ ->
            items.getOrNull(position)?.let { play(it) }
        }
        browserButton.setOnClickListener {
            val item = lastTapped ?: return@setOnClickListener
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.url)).apply {
                setClassName(packageName, "com.soultechnologies.soulbrowser.ui.MainActivity")
            })
        }
    }

    private fun search() {
        val query = input.text.toString().trim()
        if (query.isEmpty()) return
        hideKeyboard()
        say(getString(R.string.yt_searching), showBrowser = false)
        Thread {
            val result = YoutubeApi.search(query)
            runOnUiThread {
                when (result) {
                    is YoutubeApi.Result.Ok -> {
                        items.clear()
                        items.addAll(result.value)
                        adapter.notifyDataSetChanged()
                        if (items.isEmpty()) {
                            say(getString(R.string.yt_no_results), showBrowser = false)
                        } else {
                            status.visibility = View.GONE
                            browserButton.visibility = View.GONE
                        }
                    }
                    is YoutubeApi.Result.Failed -> say(getString(R.string.yt_failed), showBrowser = false)
                }
            }
        }.start()
    }

    private fun play(item: YoutubeApi.Item) {
        lastTapped = item
        say(getString(R.string.yt_opening), showBrowser = false)
        Thread {
            val resolved = YoutubeApi.resolve(item.url)
            runOnUiThread {
                when (resolved) {
                    is YoutubeApi.Result.Ok -> {
                        val playable = resolved.value
                        val video = playable.videoUrl ?: playable.videoOnlyUrl
                        if (video == null) {
                            say(getString(R.string.yt_cannot_play), showBrowser = true)
                            return@runOnUiThread
                        }
                        val audio = if (playable.videoUrl == null) playable.audioUrl else null
                        status.visibility = View.GONE
                        browserButton.visibility = View.GONE
                        startActivity(
                            PlayerActivity.intent(
                                this,
                                video,
                                playable.title.ifBlank { item.title },
                                "https://www.youtube.com/",
                                item.url,
                                audio
                            )
                        )
                    }
                    is YoutubeApi.Result.Failed ->
                        say(
                            if (YoutubeApi.isNetworkRefusal(resolved.reason)) {
                                getString(R.string.yt_network_refused)
                            } else {
                                getString(R.string.yt_cannot_play)
                            },
                            showBrowser = true
                        )
                }
            }
        }.start()
    }

    private fun say(message: String, showBrowser: Boolean) {
        status.text = message
        status.visibility = View.VISIBLE
        browserButton.visibility = if (showBrowser) View.VISIBLE else View.GONE
    }

    private fun hideKeyboard() {
        val manager = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
        manager.hideSoftInputFromWindow(input.windowToken, 0)
    }

    /** The list, with a thumbnail that loads itself and never blocks the scroll. */
    private inner class Rows : BaseAdapter() {
        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView
                ?: layoutInflater.inflate(R.layout.row_youtube, parent, false)
            val item = items[position]
            view.findViewById<TextView>(R.id.rowTitle).text = item.title
            val minutes = item.durationSeconds / 60
            val seconds = item.durationSeconds % 60
            val duration = if (item.durationSeconds > 0) {
                String.format("%d:%02d", minutes, seconds)
            } else {
                ""
            }
            view.findViewById<TextView>(R.id.rowMeta).text =
                listOf(item.channel, duration).filter { it.isNotBlank() }.joinToString(" · ")
            val thumb = view.findViewById<ImageView>(R.id.rowThumb)
            thumb.setImageDrawable(null)
            val url = item.thumbnail
            if (!url.isNullOrBlank()) {
                thumb.tag = url
                val cached = thumbCache.get(url)
                if (cached != null) {
                    thumb.setImageBitmap(cached)
                } else {
                    loader.execute {
                        val bitmap = loadBitmap(url)
                        if (bitmap != null) {
                            thumbCache.put(url, bitmap)
                            runOnUiThread {
                                if (thumb.tag == url) thumb.setImageBitmap(bitmap)
                            }
                        }
                    }
                }
            }
            return view
        }
    }

    private val loader = Executors.newFixedThreadPool(3)
    private val thumbCache = LruCache<String, Bitmap>(40)

    private fun loadBitmap(address: String): Bitmap? = try {
        val connection = (URL(address).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
        }
        val bytes = connection.inputStream.use { it.readBytes() }
        connection.disconnect()
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (e: Throwable) {
        null
    }

    override fun onDestroy() {
        loader.shutdownNow()
        super.onDestroy()
    }
}
