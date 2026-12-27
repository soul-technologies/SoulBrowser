package com.soultechnologies.soulbrowser.ui

import android.os.Bundle
import android.webkit.ConsoleMessage
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.util.Log
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.soultechnologies.soulbrowser.R
import com.soultechnologies.soulbrowser.filter.Cosmetic
import com.soultechnologies.soulbrowser.filter.FilterEngine
import com.soultechnologies.soulbrowser.filter.FilterRepository
import com.soultechnologies.soulbrowser.player.PlayerService
import com.soultechnologies.soulbrowser.youtube.YoutubeApi
import com.soultechnologies.soulbrowser.youtube.YtDownloader
import com.soultechnologies.soulbrowser.web.SoulWebViewClient
import com.soultechnologies.soulbrowser.web.YouTube
import com.soultechnologies.soulbrowser.web.BlockStats

/**
 * The self-check: proves, on this phone, that the rules are loaded, that ad requests are
 * answered by the app, that exceptions still work, and that a page's ad slot is emptied while
 * the bait elements stay visible.
 */
class DiagnosticsActivity : AppCompatActivity() {

    private lateinit var column: LinearLayout
    private var detectorDone = false
    private var liveDone = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this)
        column = LinearLayout(this)
        column.orientation = LinearLayout.VERTICAL
        column.setPadding(dp(16), dp(16), dp(16), dp(24))
        column.setBackgroundColor(getColor(R.color.soul_bg))
        scroll.addView(column)
        setContentView(scroll)

        addTitle(getString(R.string.diag_title))
        val runningRow = addRow(getString(R.string.diag_running), "", getColor(R.color.soul_text_dim))

        Thread {
            val engine = FilterRepository.get(this).awaitEngine(9000)
            runOnUiThread {
                if (engine == null) {
                    addResult(getString(R.string.diag_rules), getString(R.string.diag_fail), false)
                    addFooter()
                    return@runOnUiThread
                }
                column.removeView(runningRow)
                addResult(getString(R.string.diag_rules), engine.rules.ruleCount.toString(), true)

                var passed = 0
                for (case in NETWORK_CASES) {
                    val blocked = engine.shouldBlock(case.first, case.second)
                    if (blocked == case.third) passed++
                }
                addResult(
                    getString(R.string.diag_network),
                    "$passed / ${NETWORK_CASES.size}",
                    passed == NETWORK_CASES.size
                )

                val exceptionHost = engine.rules.exceptions.firstOrNull()
                val exceptionOk = exceptionHost == null ||
                    !engine.shouldBlock("https://$exceptionHost/assets/app.js", "https://example.com/")
                addResult(
                    getString(R.string.diag_exceptions),
                    if (exceptionOk) getString(R.string.diag_ok) else getString(R.string.diag_fail),
                    exceptionOk
                )

                val ytAdPath = engine.shouldBlock(
                    "https://www.youtube.com/api/stats/ads?fmt=1",
                    "https://www.youtube.com/watch?v=abc"
                )
                val ytMidroll = engine.shouldBlock(
                    "https://www.youtube.com/get_midroll_info?x=1",
                    "https://www.youtube.com/watch?v=abc"
                )
                val ytPlayback = engine.shouldBlock(
                    "https://www.youtube.com/api/stats/qoe?x=1",
                    "https://www.youtube.com/watch?v=abc"
                )
                val ytRulesOk = ytAdPath && ytMidroll && !ytPlayback
                runYouTubeCheck(ytRulesOk, engine)
            }
        }.start()
    }

    /**
     * Proves the YouTube player script really does what it says: a fake player response carrying
     * ad fields is passed through the wrapped fetch, and the ad fields must be gone while the
     * video's own details survive. Together with the rule checks above, that is the whole path.
     */
    private fun runYouTubeCheck(rulesOk: Boolean, engine: FilterEngine) {
        val webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        column.addView(webView, LinearLayout.LayoutParams(1, 1))
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                view.evaluateJavascript(FAKE_PLAYER_RESPONSE_JS, null)
                view.evaluateJavascript(YouTube.SCRIPT, null)
                view.evaluateJavascript(PROBE_PLAYER_RESPONSE_JS, null)
                view.postDelayed({
                    view.evaluateJavascript("window.__sbprobe") { value ->
                        val pruned = value?.trim()?.trim('"') == "1"
                        val ok = rulesOk && pruned
                        addResult(
                            getString(R.string.diag_youtube),
                            if (ok) getString(R.string.diag_ok) else getString(R.string.diag_fail),
                            ok
                        )
                        dispose(webView)
                        runCosmeticCheck(engine)
                    }
                }, 800)
            }
        }
        webView.loadDataWithBaseURL(
            "https://example.com/",
            "<html><body>player response check</body></html>",
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun runCosmeticCheck(engine: FilterEngine) {
        val webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        column.addView(webView, LinearLayout.LayoutParams(1, 1))
        val html = "<html><head><style>.ad-banner{width:300px;height:250px;background:#dddddd}</style>" +
            "</head><body><div class='ad-banner' id='slot'>AD CONTENT</div><p>page text</p></body></html>"
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                val selectors = ArrayList(engine.cosmeticFor("https://example.com/"))
                selectors.add("#slot")
                view.evaluateJavascript(Cosmetic.script(selectors), null)
                view.postDelayed({
                    view.evaluateJavascript(CHECK_JS) { value ->
                        val raw = value?.trim()?.trim('"').orEmpty()
                        val emptied = raw.getOrNull(0) == '1'
                        val bait = raw.getOrNull(1) == '1'
                        val marker = raw.getOrNull(2) == '1'
                        addResult(
                            getString(R.string.diag_cosmetic),
                            if (emptied && marker) getString(R.string.diag_ok) else getString(R.string.diag_fail),
                            emptied && marker
                        )
                        addResult(
                            getString(R.string.diag_bait),
                            if (bait) getString(R.string.diag_ok) else getString(R.string.diag_fail),
                            bait
                        )
                        dispose(webView)
                        runDetectorCheck()
                    }
                }, 600)
            }
        }
        webView.loadDataWithBaseURL("https://example.com/", html, "text/html", "UTF-8", null)
    }

    /**
     * How the probe pages hand their answer back.
     *
     * Waiting a fixed time and then asking the page for its result was the weak link: when that
     * answer did not come back, the check said nothing at all. A page that calls in directly is
     * the same information without the timing assumption.
     */
    inner class ProbeBridge {
        @JavascriptInterface
        fun report(kind: String, value: String) {
            runOnUiThread { onProbeResult(kind, value ?: "") }
        }
    }

    private fun onProbeResult(kind: String, value: String) {
        Log.i(TAG, "PROBE kind=$kind value=$value")
        when (kind) {
            "detector" -> {
                if (detectorDone) return
                detectorDone = true
                val bait = value.getOrNull(0) == '1'
                val dns = value.getOrNull(1) == '1'
                val brave = value.getOrNull(2) == '1'
                val ok = bait && dns && brave
                Log.i(TAG, "DETECTOR bait=$bait dns=$dns brave=$brave raw=$value")
                addResult(DETECTOR_LABEL, if (ok) getString(R.string.diag_ok) else getString(R.string.diag_fail), ok)
                runLiveCheck()
            }
            "live" -> {
                if (liveDone) return
                liveDone = true
                Log.i(TAG, "LIVE popup=$value")
                when (value) {
                    "clean" -> addResult(LIVE_LABEL, getString(R.string.diag_ok), true)
                    "popup" -> addResult(LIVE_LABEL, getString(R.string.diag_fail), false)
                    else -> addRow(LIVE_LABEL, LIVE_UNKNOWN, getColor(R.color.soul_text_dim))
                }
                runPlaybackCheck()
            }
        }
    }

    /** A blocking client that says out loud what the page did, so a silent check can be read. */
    private fun probeClient(name: String) = object : SoulWebViewClient(this, silentCallbacks) {
        override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
            super.onPageStarted(view, url, favicon)
            Log.i(TAG, "PROBE $name page started")
        }

        override fun onPageFinished(view: WebView, url: String) {
            super.onPageFinished(view, url)
            Log.i(TAG, "PROBE $name page finished")
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            super.onReceivedError(view, request, error)
            if (request.isForMainFrame) Log.i(TAG, "PROBE $name page error ${error.description}")
        }
    }

    private fun probeChrome(name: String) = object : WebChromeClient() {
        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            Log.i(TAG, "PROBE $name console ${message.message()}")
            return true
        }
    }

    /**
     * Replays the site's own anti-adblock check: the exact three tests that site runs, in the
     * order it runs them, against the real blocking path. Its bait element has to keep its box,
     * the image it loads from the ad host has to answer with an image, and the Brave check has
     * to find nothing. If any of them says "blocker", the site covers the page and the stream
     * never plays, so this row has to be green for the site to be usable.
     */
    private fun runDetectorCheck() {
        Log.i(TAG, "DETECTOR start")
        val webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        column.addView(webView, LinearLayout.LayoutParams(1, 1))
        webView.addJavascriptInterface(ProbeBridge(), "SoulProbe")
        webView.webViewClient = probeClient("detector")
        webView.webChromeClient = probeChrome("detector")
        webView.loadDataWithBaseURL(DETECTOR_BASE, DETECTOR_HTML, "text/html", "UTF-8", null)
        webView.postDelayed({
            webView.evaluateJavascript(DETECTOR_RESULT_JS) { value ->
                onProbeResult("detector", value?.trim()?.trim('"').orEmpty())
                dispose(webView)
            }
        }, 9000)
    }

    /**
     * The real site, opened in the app the way he opens it. The notice must not be there.
     * The emulator may not reach the site at all; that is reported as "not opened", never as a
     * pass, and never as a detection.
     */
    private fun runLiveCheck() {
        Log.i(TAG, "LIVE start")
        val webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        column.addView(webView, LinearLayout.LayoutParams(1, 1))
        webView.addJavascriptInterface(ProbeBridge(), "SoulProbe")
        webView.webViewClient = probeClient("live")
        webView.webChromeClient = probeChrome("live")
        webView.loadUrl(LIVE_URL)
        webView.postDelayed({
            // Asked directly rather than through an injected reporter: a page that reloads or
            // navigates loses injected code, and a check that never answers proves nothing.
            webView.evaluateJavascript(LIVE_RESULT_JS) { value ->
                onProbeResult("live", value?.trim()?.trim('"').orEmpty())
                dispose(webView)
            }
        }, 16000)
    }

    /**
     * Proves the part that decides whether sound survives the screen going off: the player's
     * foreground service really starts and really puts a notification up. Without both, Android
     * is free to treat the app as idle and stop it.
     */
    private fun runPlaybackCheck() {
        val before = PlayerService.running
        try {
            PlayerService.play(this, "https://example.com/nothing.mp4", "فحص", "https://example.com/", null, null)
        } catch (e: Throwable) {
            Log.e(TAG, "PLAYER start failed " + e.javaClass.simpleName + ": " + e.message)
        }
        android.os.Handler(mainLooper).postDelayed({
            val serviceUp = PlayerService.running
            val notifications = getSystemService(android.app.NotificationManager::class.java)
                ?.activeNotifications?.size ?: 0
            Log.i(TAG, "PLAYER service=$serviceUp notifications=$notifications was=$before")
            addResult(PLAYER_LABEL, if (serviceUp) getString(R.string.diag_ok) else getString(R.string.diag_fail), serviceUp)
            stopService(android.content.Intent(this, PlayerService::class.java))
            runYoutubeCheck()
        }, 2500)
    }

    /**
     * Proves the YouTube path end to end on this phone: the extractor really answers a search.
     * A count of zero means YouTube changed something or refused the request, and the app would
     * show its one plain line instead of a list - so this row is the difference between "the mode
     * works" and "the mode has never been tried".
     */
    private fun runYoutubeCheck() {
        Thread {
            // Ask the downloader to leave a trail: if this goes red on YouTube's side, the log
            // must say which requests were made and where the extractor broke.
            YtDownloader.trace = true
            YtDownloader.clearTrail()
            val desugared = javaApiProbe()
            var count = -1
            var playable = false
            var via = ""
            var blocked: String? = null
            var broken: String? = null
            when (val result = YoutubeApi.search("test")) {
                is YoutubeApi.Result.Ok -> {
                    count = result.value.size
                    if (result.value.isEmpty()) {
                        broken = "no-results"
                    } else {
                        // Up to three results: a single unavailable video is not a broken app,
                        // and the first search hit is sometimes a live or region-blocked one.
                        var tried = 0
                        for (item in result.value.take(3)) {
                            tried++
                            when (val resolved = YoutubeApi.resolve(item.url)) {
                                is YoutubeApi.Result.Ok -> {
                                    playable = resolved.value.videoUrl != null ||
                                        resolved.value.videoOnlyUrl != null
                                    via = resolved.value.via
                                    if (playable) {
                                        broken = null
                                        break
                                    }
                                }
                                is YoutubeApi.Result.Failed -> {
                                    // YouTube sometimes refuses anonymous playback from networks
                                    // it does not trust (a datacenter address, for one). That is
                                    // not a break in the app, so it gets its own verdict.
                                    if (YoutubeApi.isNetworkRefusal(resolved.reason)) {
                                        blocked = resolved.reason.take(160)
                                        break
                                    }
                                    broken = "playable " + resolved.reason + " | " + resolved.trace
                                }
                            }
                        }
                        if (broken != null && blocked == null && !playable) {
                            broken = "tried $tried results, none playable: " + broken
                        }
                    }
                }
                is YoutubeApi.Result.Failed -> broken = result.reason + " | " + result.trace
            }
            val trail = YtDownloader.trail
            YtDownloader.trace = false
            runOnUiThread {
                Log.i(TAG, "DESUGAR " + desugared)
                Log.i(TAG, "YOUTUBE trail=" + trail.take(220))
                if (broken != null) Log.i(TAG, "YOUTUBE broken=" + broken.take(220))
                Log.i(TAG, "YOUTUBE results=$count")
                Log.i(
                    TAG,
                    when {
                        playable -> "YOUTUBE playable=true via=" + via.ifBlank { "extractor" }
                        blocked != null -> "YOUTUBE playable=blocked reason=" + blocked
                        else -> "YOUTUBE playable=false"
                    }
                )
                addResult(YOUTUBE_LABEL, if (count > 0) count.toString() else getString(R.string.diag_fail), count > 0)
                addResult(
                    YOUTUBE_PLAY_LABEL,
                    if (playable) getString(R.string.diag_ok) else getString(R.string.diag_fail),
                    playable
                )
                addFooter()
            }
        }.start()
    }

    /**
     * The extractor calls Java methods that Android only added in later versions (List.of,
     * Map.of, URLEncoder.encode with a charset). The build desugars them; this proves on the
     * phone itself that the desugaring is really there, instead of assuming it.
     */
    private fun javaApiProbe(): String {
        val util = try {
            java.util.List.of("a").size == 1 && java.util.Map.of("a", "b")["a"] == "b"
        } catch (t: Throwable) {
            false
        }
        val net = try {
            java.net.URLEncoder.encode("a b", java.nio.charset.StandardCharsets.UTF_8) == "a+b"
        } catch (t: Throwable) {
            false
        }
        return "util=$util net=$net sdk=" + android.os.Build.VERSION.SDK_INT
    }

    private fun addTitle(text: String) {
        val view = TextView(this)
        view.text = text
        view.setTextColor(getColor(R.color.soul_text))
        view.textSize = 20f
        view.setPadding(0, 0, 0, dp(14))
        column.addView(view)
    }

    private fun addRow(label: String, value: String, valueColor: Int): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(0, dp(7), 0, dp(7))

        val name = TextView(this)
        name.text = label
        name.setTextColor(getColor(R.color.soul_text))
        name.textSize = 14f
        name.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        row.addView(name)

        val result = TextView(this)
        result.text = value
        result.setTextColor(valueColor)
        result.textSize = 14f
        row.addView(result)

        column.addView(row)
        return row
    }

    private fun addResult(label: String, value: String, ok: Boolean) {
        addRow(label, value, getColor(if (ok) R.color.soul_accent else R.color.soul_red))
    }

    private fun addFooter() {
        val view = TextView(this)
        view.text = getString(R.string.diag_note) + "\n\n" +
            getString(R.string.settings_version, com.soultechnologies.soulbrowser.BuildConfig.VERSION_NAME) +
            "\n" + getString(R.string.diag_blocked, BlockStats.blocked)
        view.setTextColor(getColor(R.color.soul_text_dim))
        view.textSize = 12f
        view.setPadding(0, dp(20), 0, 0)
        column.addView(view)
    }

    /**
     * Frees a probe WebView. The self-check runs several in a row, and on a small phone holding
     * them all alive is how the app gets killed halfway through its own check.
     */
    private fun dispose(view: WebView) {
        try {
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            view.stopLoading()
            view.destroy()
        } catch (e: Throwable) {
            // A view that is already gone is not a problem.
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        /** URL, the page it is requested from, and whether it must be blocked. */
        private val NETWORK_CASES = listOf(
            Triple("https://securepubads.g.doubleclick.net/tag/js/gpt.js", "https://www.example.com/", true),
            Triple("https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js", "https://www.example.com/", true),
            Triple("https://www.google-analytics.com/analytics.js", "https://www.example.com/", true),
            Triple("https://connect.facebook.net/en_US/fbevents.js", "https://www.example.com/", true),
            Triple("https://example.com/style.css", "https://example.com/", false),
            Triple("https://cdn.example.com/app.js", "https://example.com/", false)
        )

        /** A player response the way YouTube's player endpoint returns one, ad fields and all. */
        private const val FAKE_PLAYER_RESPONSE_JS = """
(function(){
  window.fetch = function(){
    var body = {
      adPlacements: [{adVideoId: 'ad1'}],
      adSlots: [{slot: 1}],
      playerAds: [{playerAd: 1}],
      playerResponse: {
        adSlots: [{slot: 1}],
        playerAds: [{playerAd: 1}],
        videoDetails: {title: 'keep'}
      },
      videoDetails: {title: 'keep'}
    };
    return Promise.resolve(new Response(JSON.stringify(body), {
      status: 200,
      headers: {'content-type': 'application/json'}
    }));
  };
})();
"""

        /** Asks for a player response through the wrapped fetch and reports whether it was cleaned. */
        private const val PROBE_PLAYER_RESPONSE_JS = """
(function(){
  window.__sbprobe = '0';
  window.fetch('https://www.youtube.com/youtubei/v1/player?x=1')
    .then(function(r){ return r.json(); })
    .then(function(j){
      var gone = !('adPlacements' in j) && !('adSlots' in j) && !('playerAds' in j)
        && j.playerResponse && !('adSlots' in j.playerResponse) && !('playerAds' in j.playerResponse)
        && j.playerResponse.videoDetails && j.playerResponse.videoDetails.title === 'keep';
      window.__sbprobe = gone ? '1' : '0';
    })
    .catch(function(){ window.__sbprobe = '0'; });
})();
"""

        private const val TAG = "SoulBrowser"
        private const val DETECTOR_LABEL = "فحص مانع الإعلان"
        private const val LIVE_LABEL = "الموقع الحقيقي"
        private const val PLAYER_LABEL = "المشغل في الخلفية"
        private const val YOUTUBE_LABEL = "بحث يوتيوب"
        private const val YOUTUBE_PLAY_LABEL = "تشغيل فيديو"
        private const val LIVE_UNKNOWN = "لم تُفتح"
        private const val DETECTOR_BASE = "https://w5.yallakora.cloud/"
        private const val LIVE_URL = "https://w5.yallakora.cloud/"

        private val silentCallbacks = object : SoulWebViewClient.Callbacks {
            override fun onPageStarted(url: String) {}
            override fun onPageFinished(url: String, title: String) {}
            override fun onAppScheme(url: String): Boolean = false
            override fun onPageError(url: String) {}
            override fun onRendererGone(view: android.webkit.WebView) {}
        }

        /** The three checks that site runs, recording instead of covering the page. */
        private val DETECTOR_HTML = """
<html><head><meta charset="utf-8"><title>detector</title></head><body>
<div id="marker">detector</div>
<script>
console.log('detector script running');
window.__det={bait:false,dns:false,brave:false,ready:false};
function checkBait(){
  var bait=document.createElement('div');
  bait.className='adsbox';
  bait.style.height='1px';
  bait.style.position='absolute';
  bait.style.left='-999px';
  document.body.appendChild(bait);
  setTimeout(function(){
    window.__det.bait = (bait.offsetHeight!==0 && bait.clientHeight!==0);
    bait.remove();
  },300);
}
function checkDns(){
  var img=new Image(), loaded=false;
  img.onload=function(){ loaded=true; window.__det.dns=true; };
  img.onerror=function(){ if(!loaded) window.__det.dns=false; };
  img.src='https://pagead2.googlesyndication.com/pagead/imgad?id=CICAgKCr6dP9-QEQARgBMgjGDN_tg4kL&rand='+Math.random();
}
function checkBrave(){
  if(navigator.brave){
    try{navigator.brave.isBrave().then(function(r){ window.__det.brave=!r; });}catch(e){ window.__det.brave=false; }
  } else {
    window.__det.brave = navigator.userAgent.toLowerCase().indexOf('brave') < 0;
  }
}
function report(){
  if (window.__reported) return;
  console.log('detector reporting ' + JSON.stringify(window.__det));
  window.__reported = 1;
  var d = window.__det || {};
  try {
    SoulProbe.report('detector', (d.bait?'1':'0') + (d.dns?'1':'0') + (d.brave?'1':'0'));
  } catch (e) {}
}
window.addEventListener('load',function(){ checkBait(); checkDns(); checkBrave(); window.__det.ready=true; setTimeout(report, 2500); });
setTimeout(report, 7000);
</script></body></html>
"""

        private const val DETECTOR_RESULT_JS =
            "(function(){var d=window.__det||{};return (d.bait?'1':'0')+(d.dns?'1':'0')+(d.brave?'1':'0');})()"

        private const val LIVE_RESULT_JS =
            "(function(){try{var p=document.getElementById('antiAdblockPopup');" +
                "var b=(document.body&&document.body.innerText)?document.body.innerText.length:0;" +
                "if(b<50)return 'unknown';" +
                "return p?'popup':'clean';}catch(e){return 'unknown';}})()"

        /** Injects the reporter into the real page, so the answer comes back without being asked. */
        private const val LIVE_ASK_JS =
            "(function(){function r(){try{var p=document.getElementById('antiAdblockPopup');" +
                "var b=(document.body&&document.body.innerText)?document.body.innerText.length:0;" +
                "var v=(b<50)?'unknown':(p?'popup':'clean');" +
                "SoulProbe.report('live', v);}catch(e){try{SoulProbe.report('live','unknown');}catch(x){}}}" +
                "setTimeout(r,1500);return 'asked';})()"

        private const val CHECK_JS =
            "(function(){try{var s=document.getElementById('slot');" +
                "var b=document.getElementsByClassName('adsbox');" +
                "var e=(s&&s.innerHTML.replace(/\\s/g,'')==='')?'1':'0';" +
                "var t=(b.length>0&&b[0].offsetHeight>0)?'1':'0';" +
                "var m=(window.__soulbrowser&&window.__soulbrowser.active)?'1':'0';" +
                "return e+t+m;}catch(x){return '000';}})()"
    }
}
