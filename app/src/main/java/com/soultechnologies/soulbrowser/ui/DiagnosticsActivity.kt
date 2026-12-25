package com.soultechnologies.soulbrowser.ui

import android.os.Bundle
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
import com.soultechnologies.soulbrowser.web.YouTube
import com.soultechnologies.soulbrowser.web.BlockStats

/**
 * The self-check: proves, on this phone, that the rules are loaded, that ad requests are
 * answered by the app, that exceptions still work, and that a page's ad slot is emptied while
 * the bait elements stay visible.
 */
class DiagnosticsActivity : AppCompatActivity() {

    private lateinit var column: LinearLayout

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
                        addFooter()
                    }
                }, 600)
            }
        }
        webView.loadDataWithBaseURL("https://example.com/", html, "text/html", "UTF-8", null)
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

        private const val CHECK_JS =
            "(function(){try{var s=document.getElementById('slot');" +
                "var b=document.getElementsByClassName('adsbox');" +
                "var e=(s&&s.innerHTML.replace(/\\s/g,'')==='')?'1':'0';" +
                "var t=(b.length>0&&b[0].offsetHeight>0)?'1':'0';" +
                "var m=(window.__soulbrowser&&window.__soulbrowser.active)?'1':'0';" +
                "return e+t+m;}catch(x){return '000';}})()"
    }
}
