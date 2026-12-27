package com.soultechnologies.soulbrowser.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.app.PictureInPictureParams
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewDatabase
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.util.Rational
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.soultechnologies.soulbrowser.BuildConfig
import com.soultechnologies.soulbrowser.R
import com.soultechnologies.soulbrowser.data.BookmarkStore
import com.soultechnologies.soulbrowser.data.HistoryStore
import com.soultechnologies.soulbrowser.data.Settings
import com.soultechnologies.soulbrowser.data.UrlUtils
import com.soultechnologies.soulbrowser.downloads.Downloads
import com.soultechnologies.soulbrowser.media.MediaCatcher
import com.soultechnologies.soulbrowser.player.PlayerActivity
import com.soultechnologies.soulbrowser.playback.PlaybackService
import com.soultechnologies.soulbrowser.web.MediaScript
import com.soultechnologies.soulbrowser.web.MediaState
import com.soultechnologies.soulbrowser.web.SoulChromeClient
import com.soultechnologies.soulbrowser.web.SoulWebViewClient
import java.util.concurrent.Executors

/**
 * The browser itself: an address bar, a handful of tabs, and one WebView per tab.
 *
 * Tabs are kept in memory, but only the three most recently used keep a live WebView; the rest
 * are frozen to a saved state and rebuilt when he comes back to them, which is what keeps a
 * 4 GB phone comfortable.
 */
class MainActivity : AppCompatActivity(), SoulWebViewClient.Callbacks, SoulChromeClient.Callbacks {

    private lateinit var settings: Settings
    private lateinit var historyStore: HistoryStore
    private lateinit var bookmarkStore: BookmarkStore

    private lateinit var mainColumn: View
    private lateinit var webContainer: FrameLayout
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var address: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var tabBadge: TextView
    private lateinit var backButton: ImageButton
    private lateinit var forwardButton: ImageButton
    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var blockStatus: TextView
    private lateinit var miniPlayer: View
    private lateinit var mediaBar: View
    private lateinit var miniTitle: TextView
    private lateinit var miniToggle: TextView
    private var playingTab: TabEntry? = null
    private var playingVideo = false
    private var playingPaused = false
    private var playingTitle = ""

    private var pendingDownload: Array<String>? = null

    private val tabs = ArrayList<TabEntry>()

    /** History writes happen here, never on the thread that is drawing the page. */
    private val io = Executors.newSingleThreadExecutor()

    /** A line for him at the top of the screen, until the next page or six seconds. */
    private var noticeText: String? = null
    private val clearNotice = Runnable {
        noticeText = null
        updateBlockStatus()
    }
    private var activeTab: TabEntry? = null
    private var nextTabId = 1L
    private var fullscreenView: View? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    class TabEntry(val id: Long) {
        var webView: WebView? = null
        var savedState: Bundle? = null
        var url: String = ""
        var title: String = ""
        var lastUsed: Long = 0L
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        settings = Settings(this)
        historyStore = HistoryStore(this)
        bookmarkStore = BookmarkStore(this)
        bindViews()
        askForNotificationPermission()
        applySystemBarInsets()
        CookieManager.getInstance().setAcceptCookie(true)
        if (!restoreTabs()) newTab(null)
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /**
     * Android 13 and later hide a foreground service's notification until the app is allowed to
     * post one, and the notification is what keeps the sound alive in the background.
     */
    private fun askForNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.POST_NOTIFICATIONS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                41
            )
        }
    }

    private fun bindViews() {
        mainColumn = findViewById(R.id.mainColumn)
        webContainer = findViewById(R.id.webContainer)
        fullscreenContainer = findViewById(R.id.fullscreenContainer)
        address = findViewById(R.id.address)
        progressBar = findViewById(R.id.progress)
        tabBadge = findViewById(R.id.tabCount)
        backButton = findViewById(R.id.btnBack)
        forwardButton = findViewById(R.id.btnForward)
        findBar = findViewById(R.id.findBar)
        findInput = findViewById(R.id.findInput)
        blockStatus = findViewById(R.id.blockStatus)
        mediaBar = findViewById(R.id.mediaBar)
        mediaBar.setOnClickListener { playCaughtMedia() }
        miniPlayer = findViewById(R.id.miniPlayer)
        miniTitle = findViewById(R.id.miniTitle)
        miniToggle = findViewById(R.id.miniToggle)
        miniToggle.setOnClickListener { togglePlayback() }
        findViewById<TextView>(R.id.miniClose).setOnClickListener { stopPlayback() }
        findViewById<TextView>(R.id.miniPip).setOnClickListener { enterPip() }

        backButton.setOnClickListener { activeTab?.webView?.let { if (it.canGoBack()) it.goBack() } }
        forwardButton.setOnClickListener { activeTab?.webView?.let { if (it.canGoForward()) it.goForward() } }
        tabBadge.setOnClickListener { showTabs() }
        findViewById<ImageButton>(R.id.btnMenu).setOnClickListener { showMenu() }

        address.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
                openFromAddress()
                true
            } else {
                false
            }
        }
        address.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) address.selectAll()
        }

        findInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                val text = s?.toString().orEmpty()
                if (text.isEmpty()) activeTab?.webView?.clearMatches() else activeTab?.webView?.findAllAsync(text)
            }
        })
        findViewById<TextView>(R.id.findNext).setOnClickListener { activeTab?.webView?.findNext(true) }
        findViewById<TextView>(R.id.findPrev).setOnClickListener { activeTab?.webView?.findNext(false) }
        findViewById<TextView>(R.id.findClose).setOnClickListener { hideFind() }
    }

    /**
     * Android 15 draws apps edge to edge by design, while older versions lay the window out
     * inside the bars. Reading the insets works on every version: on the older ones they are
     * zero, so the layout does not move.
     */
    private fun applySystemBarInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(mainColumn) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data
        if (data != null) {
            val url = data.toString()
            if (url.startsWith("soulbrowser://")) {
                onAppScheme(url)
                return
            }
            if (url.startsWith("http")) {
                val tab = activeTab ?: newTab(null)
                tab.webView?.loadUrl(url)
            }
        }
    }

    // ---------------------------------------------------------------- tabs

    /**
     * Brings back the tabs he had. MIUI kills a background app whenever it likes, and without
     * this he came back to one blank tab and lost where he was.
     */
    private fun restoreTabs(): Boolean {
        val saved = settings.openTabs.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        if (saved.isEmpty()) return false
        for (url in saved) newTab(url)
        val index = settings.activeTabIndex.coerceIn(0, tabs.size - 1)
        showTab(tabs[index])
        return true
    }

    private fun saveTabs() {
        if (tabs.isEmpty()) return
        val urls = tabs.map { tab -> tab.webView?.url ?: tab.url }
        settings.openTabs = urls.joinToString("\n")
        settings.activeTabIndex = tabs.indexOf(activeTab).coerceAtLeast(0)
    }

    private fun newTab(url: String?): TabEntry {
        val tab = TabEntry(nextTabId++)
        tabs.add(tab)
        showTab(tab)
        val target = url ?: homeUrl()
        tab.webView?.loadUrl(target)
        return tab
    }

    private fun homeUrl(): String {
        val home = settings.homepage
        return if (home == UrlUtils.SEARCH_HOME || home.isBlank()) HOME_PAGE else home
    }

    private fun showTab(tab: TabEntry) {
        val previous = activeTab
        if (previous != null && previous !== tab) {
            previous.webView?.let { wv ->
                // A page that is playing is left running; it keeps its sound and its position.
                if (previous !== playingTab) wv.onPause()
                webContainer.removeView(wv)
            }
        }
        activeTab = tab
        tab.lastUsed = System.currentTimeMillis()
        val webView = ensureWebView(tab)
        if (webView.parent == null) {
            webContainer.addView(
                webView,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        }
        webView.onResume()
        webView.requestFocus()
        address.setText(displayAddress(webView.url ?: tab.url))
        updateNavigation()
        updateTabBadge()
        freezeExtraTabs(tab)
    }

    private fun ensureWebView(tab: TabEntry): WebView {
        tab.webView?.let { return it }
        val webView = buildWebView(tab)
        webView.addJavascriptInterface(MediaBridge(tab.id), MediaState.BRIDGE)
        tab.webView = webView
        val state = tab.savedState
        if (state != null) {
            tab.savedState = null
            val restored = try {
                webView.restoreState(state)
            } catch (e: Throwable) {
                null
            }
            if (restored == null && tab.url.isNotEmpty()) webView.loadUrl(tab.url)
        } else if (tab.url.isNotEmpty()) {
            webView.loadUrl(tab.url)
        }
        return webView
    }

    /** Keeps at most MAX_LIVE_WEBVIEWS alive: the rest go to a saved state and are rebuilt later. */
    private fun freezeExtraTabs(keep: TabEntry) {
        val live = tabs.filter { it.webView != null && it !== keep }
        if (live.size <= MAX_LIVE_WEBVIEWS - 1) return
        val extra = live.size - (MAX_LIVE_WEBVIEWS - 1)
        live.sortedBy { it.lastUsed }.take(extra).forEach { freeze(it) }
    }

    private fun freeze(tab: TabEntry) {
        if (tab === playingTab) return
        val webView = tab.webView ?: return
        tab.url = webView.url ?: tab.url
        tab.title = webView.title ?: tab.title
        tab.savedState = try {
            Bundle().also { webView.saveState(it) }
        } catch (e: Throwable) {
            null
        }
        webContainer.removeView(webView)
        try {
            webView.stopLoading()
            webView.destroy()
        } catch (e: Throwable) {
            // Nothing useful to do if the renderer is already gone.
        }
        tab.webView = null
    }

    private fun closeTab(tab: TabEntry) {
        val webView = tab.webView
        if (webView != null) {
            webContainer.removeView(webView)
            webView.stopLoading()
            webView.destroy()
            tab.webView = null
        }
        tabs.remove(tab)
        if (tabs.isEmpty()) {
            newTab(null)
            return
        }
        if (activeTab === tab) {
            activeTab = null
            val next = tabs.maxByOrNull { it.lastUsed } ?: tabs[0]
            showTab(next)
        }
        updateTabBadge()
    }

    private fun updateTabBadge() {
        tabBadge.text = tabs.size.toString()
    }

    private fun buildWebView(tab: TabEntry): WebView {
        val webView = WebView(this)
        webView.setBackgroundColor(Color.WHITE)
        val s = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.setSupportZoom(true)
        s.builtInZoomControls = true
        s.displayZoomControls = false
        s.mediaPlaybackRequiresUserGesture = false
        s.javaScriptCanOpenWindowsAutomatically = false
        s.setSupportMultipleWindows(false)
        s.cacheMode = WebSettings.LOAD_DEFAULT
        // A browser has to open old pages, including the ones that mix http content into an
        // https page. The address bar and the banner say when a page is not secure.
        s.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        s.userAgentString = if (settings.desktopMode) Settings.DESKTOP_UA else Settings.MOBILE_UA
        // The home page ships inside the APK, so file access stays on for assets only.
        s.allowFileAccess = true
        s.allowContentAccess = false
        s.setGeolocationEnabled(false)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, !settings.blockThirdPartyCookies)
        webView.webViewClient = SoulWebViewClient(this, this)
        webView.webChromeClient = SoulChromeClient(this)
        webView.setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
            startDownload(url, userAgent, contentDisposition, mimeType)
        }
        webView.setOnLongClickListener {
            val hit = webView.hitTestResult
            val extra = hit.extra
            if (extra.isNullOrBlank()) {
                false
            } else {
                when (hit.type) {
                    WebView.HitTestResult.IMAGE_TYPE,
                    WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE -> {
                        showMediaMenu(extra, "image")
                        true
                    }
                    WebView.HitTestResult.SRC_ANCHOR_TYPE -> {
                        showMediaMenu(extra, if (MediaScript.isMediaFile(extra)) "file" else "link")
                        true
                    }
                    else -> false
                }
            }
        }
        return webView
    }

    // ---------------------------------------------------------------- navigation

    private fun openFromAddress() {
        val text = address.text.toString()
        if (text.isBlank()) return
        hideKeyboard()
        address.clearFocus()
        val url = UrlUtils.toUrl(text, settings.searchBase)
        val target = if (url == UrlUtils.SEARCH_HOME) homeUrl() else url
        // What is playing keeps its own page: what he opens next goes to a new tab.
        if (playingTab != null && playingTab === activeTab) {
            newTab(target)
        } else {
            val tab = activeTab ?: newTab(null)
            tab.webView?.loadUrl(target)
        }
    }

    private fun updateNavigation() {
        val webView = activeTab?.webView
        val canBack = webView?.canGoBack() == true
        val canForward = webView?.canGoForward() == true
        backButton.alpha = if (canBack) 1f else 0.35f
        forwardButton.alpha = if (canForward) 1f else 0.35f
    }

    // ---------------------------------------------------------------- callbacks

    override fun onPageStarted(url: String) {
        // He left the page that was playing: its sound has no reason to keep a service alive.
        val playing = playingTab
        if (playing != null && playing === activeTab && !url.startsWith("file:")) stopPlayback()
        noticeText = null
        mediaBar.visibility = View.GONE
        if (url.startsWith("http")) {
            progressBar.visibility = View.VISIBLE
            progressBar.progress = 5
        }
        activeTab?.url = url
        if (!address.hasFocus()) address.setText(displayAddress(url))
        updateNavigation()
        updateBlockStatus()
    }

    override fun onPageFinished(url: String, title: String) {
        progressBar.visibility = View.GONE
        updateMediaBar()
        // Media often starts a moment after the page settles; look again then.
        webContainer.postDelayed({ updateMediaBar() }, 2500)
        val tab = activeTab
        if (tab != null) {
            tab.url = url
            if (title.isNotBlank()) tab.title = title
        }
        // Reading and rewriting the whole history file belongs on a background thread, not on
        // the moment the page becomes usable.
        if (url.startsWith("http")) {
            val pageUrl = url
            val pageTitle = title
            io.execute { runCatching { historyStore.add(pageUrl, pageTitle) } }
        }
        if (!address.hasFocus()) address.setText(displayAddress(url))
        updateNavigation()
        updateBlockStatus()
    }

    override fun onProgressChanged(progress: Int) {
        if (progress in 0..100) {
            progressBar.progress = progress
            progressBar.visibility = if (progress in 1..99) View.VISIBLE else View.GONE
        }
    }

    override fun onReceivedTitle(title: String) {
        activeTab?.title = title
    }

    override fun onShowFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (fullscreenView != null) {
            callback.onCustomViewHidden()
            return
        }
        fullscreenView = view
        fullscreenCallback = callback
        fullscreenContainer.addView(
            view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )
        fullscreenContainer.visibility = View.VISIBLE
        mainColumn.visibility = View.GONE
    }

    override fun onHideFullscreen() {
        val view = fullscreenView ?: return
        fullscreenContainer.removeView(view)
        fullscreenContainer.visibility = View.GONE
        mainColumn.visibility = View.VISIBLE
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
        fullscreenView = null
    }

    override fun onAppScheme(url: String): Boolean {
        when {
            url.startsWith("soulbrowser://home") -> {
                activeTab?.webView?.loadUrl(homeUrl())
                return true
            }
            url.startsWith("soulbrowser://bookmarks") -> {
                startActivity(Intent(this, BookmarksActivity::class.java))
                return true
            }
            url.startsWith("soulbrowser://history") -> {
                startActivity(Intent(this, HistoryActivity::class.java))
                return true
            }
            url.startsWith("soulbrowser://settings") -> {
                startActivity(Intent(this, SettingsActivity::class.java))
                return true
            }
            url.startsWith("soulbrowser://diagnostics") -> {
                startActivity(Intent(this, DiagnosticsActivity::class.java))
                return true
            }
            url.startsWith("soulbrowser://open?url=") -> {
                val target = Uri.decode(url.substringAfter("url="))
                activeTab?.webView?.loadUrl(target)
                return true
            }
            url.startsWith("soulbrowser://media") -> {
                val kind = Uri.decode(url.substringAfter("kind=", "").substringBefore("&"))
                val target = Uri.decode(url.substringAfter("url=", ""))
                if (target.isNotEmpty()) showMediaMenu(target, kind)
                return true
            }
            url.startsWith("soulbrowser://downloads") -> {
                startActivity(Intent(this, DownloadsActivity::class.java))
                return true
            }
            url.startsWith("soulbrowser://search?q=") -> {
                val query = Uri.decode(url.substringAfter("q="))
                activeTab?.webView?.loadUrl(settings.searchBase + Uri.encode(query))
                return true
            }
        }
        return true
    }

    // ---------------------------------------------------------------- menu

    private fun showMenu() {
        val popup = PopupMenu(this, findViewById(R.id.btnMenu))
        popup.menu.add(0, 1, 0, getString(R.string.new_tab))
        popup.menu.add(0, 2, 1, getString(R.string.tabs))
        popup.menu.add(0, 3, 2, getString(R.string.reload))
        popup.menu.add(0, 4, 3, getString(R.string.bookmarks))
        popup.menu.add(0, 5, 4, getString(R.string.history))
        popup.menu.add(0, 6, 5, getString(R.string.find_in_page))
        popup.menu.add(
            0, 7, 6,
            if (settings.desktopMode) getString(R.string.mobile_site) else getString(R.string.desktop_site)
        )
        popup.menu.add(0, 8, 7, getString(R.string.add_bookmark))
        popup.menu.add(0, 9, 8, getString(R.string.share))
        popup.menu.add(0, 10, 9, getString(R.string.home))
        popup.menu.add(0, 15, 10, if (isCurrentSitePaused()) getString(R.string.block_resume_here) else getString(R.string.block_pause_here))
        popup.menu.add(0, 14, 11, getString(R.string.downloads))
        popup.menu.add(0, 11, 11, getString(R.string.settings))
        popup.menu.add(0, 12, 11, getString(R.string.diagnostics))
        popup.menu.add(0, 19, 11, getString(R.string.player_menu))
        popup.menu.add(0, 17, 11, getString(R.string.youtube_mode))
        if (caughtMedia() != null) {
            popup.menu.add(0, 18, 11, getString(R.string.play_in_player))
        }
        if (playingVideo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            popup.menu.add(0, 16, 10, getString(R.string.playback_pip))
        }
        popup.menu.add(0, 13, 12, getString(R.string.about))
        popup.setOnMenuItemClickListener { item ->
            onMenuItem(item.itemId)
            true
        }
        popup.show()
    }

    private fun onMenuItem(id: Int) {
        val webView = activeTab?.webView
        when (id) {
            1 -> newTab(null)
            2 -> showTabs()
            3 -> webView?.reload()
            4 -> startActivity(Intent(this, BookmarksActivity::class.java))
            5 -> startActivity(Intent(this, HistoryActivity::class.java))
            6 -> showFind()
            7 -> toggleDesktop()
            8 -> toggleBookmark()
            9 -> shareCurrent()
            10 -> webView?.loadUrl(homeUrl())
            11 -> startActivity(Intent(this, SettingsActivity::class.java))
            12 -> startActivity(Intent(this, DiagnosticsActivity::class.java))
            13 -> showAbout()
            14 -> startActivity(Intent(this, DownloadsActivity::class.java))
            15 -> toggleSiteBlocking()
            16 -> enterPip()
            17 -> startActivity(Intent(this, YoutubeActivity::class.java))
            19 -> startActivity(com.soultechnologies.soulbrowser.player.PlayerActivity.emptyIntent(this))
            18 -> playCaughtMedia()
        }
    }

    private fun currentHost(): String? {
        val url = activeTab?.webView?.url ?: return null
        if (!url.startsWith("http")) return null
        return com.soultechnologies.soulbrowser.filter.FilterEngine.hostOf(url)
    }

    private fun isCurrentSitePaused(): Boolean = settings.isPaused(currentHost())

    /** Turns the blocking off for this site only, and says so on the screen while it is off. */
    private fun toggleSiteBlocking() {
        val host = currentHost() ?: return
        val paused = !settings.isPaused(host)
        settings.setPaused(host, paused)
        updateBlockStatus()
        activeTab?.webView?.reload()
        Toast.makeText(
            this,
            if (paused) R.string.block_paused_toast else R.string.block_resumed_toast,
            Toast.LENGTH_SHORT
        ).show()
    }

    /** One line at the top of the screen, for six seconds or until the next page starts. */
    private fun showNotice(text: String) {
        noticeText = text
        updateBlockStatus()
        mainColumn.removeCallbacks(clearNotice)
        mainColumn.postDelayed(clearNotice, 6000)
    }

    override fun onPageError(url: String) {
        showNotice(getString(R.string.page_error))
    }

    /**
     * The page's renderer process died. The app stays up, the dead tab is closed, and he is told
     * why - the alternative was the whole browser disappearing without a word.
     */
    override fun onRendererGone(view: WebView) {
        runOnUiThread {
            val tab = tabs.firstOrNull { it.webView === view }
            if (tab != null && tab === playingTab) stopPlayback()
            if (tab != null) {
                tab.webView = null
                try {
                    webContainer.removeView(view)
                    view.destroy()
                } catch (e: Throwable) {
                    // A renderer that is already gone cannot be destroyed again.
                }
                closeTab(tab)
            }
            showNotice(getString(R.string.renderer_gone))
        }
    }

    private fun updateBlockStatus() {
        val notice = noticeText
        val insecure = activeTab?.webView?.url?.startsWith("http://") == true
        when {
            notice != null -> {
                blockStatus.visibility = View.VISIBLE
                blockStatus.text = notice
            }
            insecure -> {
                blockStatus.visibility = View.VISIBLE
                blockStatus.text = getString(R.string.insecure_page)
            }
            isCurrentSitePaused() -> {
                blockStatus.visibility = View.VISIBLE
                blockStatus.text = getString(R.string.block_paused_banner)
            }
            else -> blockStatus.visibility = View.GONE
        }
    }

    /** Long press on an image, a media element or a file link. */
    private fun showMediaMenu(url: String, kind: String) {
        if (url.startsWith("blob:") || url.startsWith("data:")) {
            AlertDialog.Builder(this)
                .setTitle(R.string.download)
                .setMessage(R.string.download_blob_not_possible)
                .setPositiveButton(R.string.close, null)
                .show()
            return
        }
        if (url.contains(".m3u8") || url.contains(".mpd")) {
            AlertDialog.Builder(this)
                .setTitle(R.string.download)
                .setMessage(R.string.download_stream_not_possible)
                .setPositiveButton(R.string.close, null)
                .show()
            return
        }
        val label = when (kind) {
            "image" -> getString(R.string.download_image)
            "video" -> getString(R.string.download_video)
            "audio" -> getString(R.string.download_audio)
            else -> getString(R.string.download_file)
        }
        val items = arrayOf(
            label,
            getString(R.string.open_in_new_tab),
            getString(R.string.copy_link),
            getString(R.string.share)
        )
        AlertDialog.Builder(this)
            .setTitle(if (kind == "link") getString(R.string.link_actions) else getString(R.string.download))
            .setItems(items) { _, which ->
                when (which) {
                    0 -> startDownload(url, Settings.MOBILE_UA, null, null)
                    1 -> newTab(url)
                    2 -> {
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("url", url))
                        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
                    }
                    3 -> {
                        val intent = Intent(Intent.ACTION_SEND)
                        intent.type = "text/plain"
                        intent.putExtra(Intent.EXTRA_TEXT, url)
                        startActivity(Intent.createChooser(intent, getString(R.string.share_via)))
                    }
                }
            }
            .show()
    }

    private fun toggleDesktop() {
        settings.desktopMode = !settings.desktopMode
        val userAgent = if (settings.desktopMode) Settings.DESKTOP_UA else Settings.MOBILE_UA
        for (tab in tabs) tab.webView?.settings?.userAgentString = userAgent
        activeTab?.webView?.reload()
        Toast.makeText(
            this,
            if (settings.desktopMode) R.string.desktop_site else R.string.mobile_site,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun toggleBookmark() {
        val webView = activeTab?.webView ?: return
        val url = webView.url ?: return
        if (!url.startsWith("http")) return
        if (bookmarkStore.contains(url)) {
            bookmarkStore.remove(url)
            Toast.makeText(this, R.string.bookmark_removed, Toast.LENGTH_SHORT).show()
        } else {
            bookmarkStore.add(url, webView.title ?: url)
            Toast.makeText(this, R.string.bookmark_added, Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareCurrent() {
        val url = activeTab?.webView?.url ?: return
        val intent = Intent(Intent.ACTION_SEND)
        intent.type = "text/plain"
        intent.putExtra(Intent.EXTRA_TEXT, url)
        startActivity(Intent.createChooser(intent, getString(R.string.share_via)))
    }

    private fun showAbout() {
        AlertDialog.Builder(this)
            .setTitle(R.string.app_name)
            .setMessage(getString(R.string.about_body, BuildConfig.VERSION_NAME))
            .setPositiveButton(R.string.close, null)
            .show()
    }

    // ---------------------------------------------------------------- tabs sheet

    private fun showTabs() {
        val column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        column.setPadding(dp(8), dp(8), dp(8), dp(8))
        lateinit var dialog: AlertDialog

        for (tab in ArrayList(tabs)) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(8), dp(10), dp(8), dp(10))

            val label = TextView(this)
            label.text = when {
                tab.title.isNotBlank() -> tab.title
                tab.url.isNotBlank() -> tab.url
                else -> getString(R.string.new_tab)
            }
            label.setTextColor(getColor(R.color.soul_text))
            label.textSize = 15f
            label.maxLines = 1
            label.ellipsize = TextUtils.TruncateAt.END
            label.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            row.addView(label)

            val close = TextView(this)
            close.text = "\u2715"
            close.setTextColor(getColor(R.color.soul_text_dim))
            close.textSize = 16f
            close.setPadding(dp(12), dp(4), dp(4), dp(4))
            close.contentDescription = getString(R.string.close_tab)
            row.addView(close)

            label.setOnClickListener {
                dialog.dismiss()
                showTab(tab)
            }
            close.setOnClickListener {
                dialog.dismiss()
                closeTab(tab)
            }
            column.addView(row)
        }

        val addRow = TextView(this)
        addRow.text = "+  " + getString(R.string.new_tab)
        addRow.setTextColor(getColor(R.color.soul_accent))
        addRow.textSize = 15f
        addRow.setPadding(dp(8), dp(14), dp(8), dp(8))
        column.addView(addRow)

        val scroll = ScrollView(this)
        scroll.addView(column)
        dialog = AlertDialog.Builder(this)
            .setTitle(R.string.tabs)
            .setView(scroll)
            .setNegativeButton(R.string.close, null)
            .create()
        addRow.setOnClickListener {
            dialog.dismiss()
            newTab(null)
        }
        dialog.show()
    }

    // ---------------------------------------------------------------- find in page

    private fun showFind() {
        findBar.visibility = View.VISIBLE
        findInput.requestFocus()
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(findInput, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun hideFind() {
        findBar.visibility = View.GONE
        activeTab?.webView?.clearMatches()
        findInput.setText("")
        hideKeyboard()
    }

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(address.windowToken, 0)
    }

    // ---------------------------------------------------------------- downloads

    private fun startDownload(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        // Android 9 and older need the storage permission before DownloadManager may write.
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingDownload = arrayOf(url, userAgent ?: "", contentDisposition ?: "", mimeType ?: "")
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE),
                REQUEST_STORAGE
            )
            return
        }
        enqueueDownload(url, userAgent, contentDisposition, mimeType)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_STORAGE) return
        val pending = pendingDownload
        pendingDownload = null
        if (pending == null) return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            enqueueDownload(
                pending[0],
                pending[1].ifEmpty { null },
                pending[2].ifEmpty { null },
                pending[3].ifEmpty { null }
            )
        } else {
            Toast.makeText(this, R.string.page_not_supported, Toast.LENGTH_LONG).show()
        }
    }

    private fun enqueueDownload(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        val id = Downloads.enqueue(
            this,
            url,
            userAgent ?: Settings.MOBILE_UA,
            contentDisposition,
            mimeType,
            activeTab?.webView?.url
        )
        if (id != null) {
            Toast.makeText(this, R.string.download_started, Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, R.string.download_failed_retry, Toast.LENGTH_LONG).show()
        }
    }

    // ---------------------------------------------------------------- the caught stream

    /** The media this page has asked for, if any, so the menu can offer our own player. */
    private fun caughtMedia(): MediaCatcher.Candidate? {
        val pageUrl = activeTab?.webView?.url ?: return null
        if (!pageUrl.startsWith("http")) return null
        return MediaCatcher.best(pageUrl)
    }

    /** Says, on the page itself, that there is something to play in our player. */
    private fun updateMediaBar() {
        mediaBar.visibility = if (caughtMedia() != null) View.VISIBLE else View.GONE
    }

    private fun playCaughtMedia() {
        val pageUrl = activeTab?.webView?.url ?: return
        val candidate = caughtMedia() ?: return
        val title = candidate.title.ifBlank { activeTab?.title ?: "" }
        startActivity(PlayerActivity.intent(this, candidate.url, title, pageUrl, pageUrl))
    }

    // ---------------------------------------------------------------- playback

    /** The page tells the app when sound starts, pauses or ends. */
    inner class MediaBridge(private val tabId: Long) {
        @JavascriptInterface
        fun report(state: String, kind: String, title: String) {
            runOnUiThread { onMediaState(tabId, state ?: "", kind ?: "", title ?: "") }
        }
    }

    private val controls = object : PlaybackService.Controls {
        override fun onPlayPause() {
            runOnUiThread { togglePlayback() }
        }

        override fun onStopPlayback() {
            runOnUiThread { stopPlayback() }
        }
    }

    private fun onMediaState(tabId: Long, state: String, kind: String, title: String) {
        val tab = tabs.firstOrNull { it.id == tabId } ?: return
        when (state) {
            "playing" -> {
                playingTab = tab
                playingVideo = kind == "video"
                playingPaused = false
                playingTitle = title
                PlaybackService.controls = controls
                PlaybackService.start(this, title, false)
                showMiniPlayer()
            }
            "paused" -> {
                if (playingTab !== tab) return
                playingPaused = true
                PlaybackService.update(this, playingTitle, true)
                showMiniPlayer()
            }
            "ended" -> {
                if (playingTab !== tab) return
                stopPlayback()
            }
        }
    }

    private fun showMiniPlayer() {
        miniPlayer.visibility = View.VISIBLE
        miniTitle.text = playingTitle.ifBlank { getString(R.string.app_name) }
        miniToggle.text = getString(if (playingPaused) R.string.playback_play else R.string.playback_pause)
        val canPip = playingVideo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
        findViewById<View>(R.id.miniPip).visibility = if (canPip) View.VISIBLE else View.GONE
    }

    private fun togglePlayback() {
        val webView = playingTab?.webView ?: return
        val js = "window.__sbPlaying ? (window.__sbToggle(!window.__sbPlaying()), window.__sbPlaying()) : false"
        webView.evaluateJavascript(js) { value ->
            playingPaused = value?.trim()?.trim('"') != "true"
            PlaybackService.update(this, playingTitle, playingPaused)
            showMiniPlayer()
        }
    }

    private fun stopPlayback() {
        try {
            playingTab?.webView?.evaluateJavascript("window.__sbToggle && window.__sbToggle(false)", null)
        } catch (e: Throwable) {
            // The page is gone; the service still has to stop.
        }
        playingTab = null
        playingVideo = false
        playingPaused = false
        playingTitle = ""
        miniPlayer.visibility = View.GONE
        PlaybackService.stop(this)
    }

    private fun enterPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        try {
            enterPictureInPictureMode(
                PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build()
            )
        } catch (e: Throwable) {
            // A phone that cannot do picture in picture simply stays as it is.
        }
    }

    // ---------------------------------------------------------------- lifecycle

    override fun onResume() {
        super.onResume()
        activeTab?.webView?.onResume()
        // The desktop toggle and the cookie choice can change while another screen is open.
        val userAgent = if (settings.desktopMode) Settings.DESKTOP_UA else Settings.MOBILE_UA
        for (tab in tabs) {
            val webView = tab.webView ?: continue
            webView.settings.userAgentString = userAgent
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, !settings.blockThirdPartyCookies)
        }
    }

    override fun onPause() {
        super.onPause()
        saveTabs()
        // Leaving the app must not stop what he started; the service keeps it alive.
        if (playingTab == null) activeTab?.webView?.onPause()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (fullscreenView != null) {
            onHideFullscreen()
            return
        }
        if (findBar.visibility == View.VISIBLE) {
            hideFind()
            return
        }
        val webView = activeTab?.webView
        if (webView != null && webView.canGoBack()) {
            webView.goBack()
            return
        }
        if (tabs.size > 1 && activeTab != null) {
            closeTab(activeTab!!)
            return
        }
        // Something is playing: go to the home screen instead of tearing the browser down.
        if (playingTab != null) {
            moveTaskToBack(true)
            return
        }
        super.onBackPressed()
    }

    override fun onDestroy() {
        PlaybackService.controls = null
        io.shutdown()
        super.onDestroy()
        if (settings.clearOnExit && isFinishing) {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            WebViewDatabase.getInstance(this).clearFormData()
            WebViewDatabase.getInstance(this).clearHttpAuthUsernamePassword()
        }
        for (tab in tabs) {
            tab.webView?.destroy()
            tab.webView = null
        }
        tabs.clear()
    }

    /** The home page is ours, so the bar stays empty instead of showing a file:// address. */
    private fun displayAddress(url: String?): String {
        if (url.isNullOrEmpty() || url.startsWith("file:///android_asset/")) return ""
        return UrlUtils.display(url)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        private const val HOME_PAGE = "file:///android_asset/home.html"
        private const val MAX_LIVE_WEBVIEWS = 3
        private const val REQUEST_STORAGE = 41
    }
}
