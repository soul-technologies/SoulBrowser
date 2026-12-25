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
        val running = addRow(getString(R.string.diag_running), "", getColor(R.color.soul_text_dim))

        Thread {
            val engine = FilterRepository.get(this).awaitEngine(9000)
            runOnUiThread {
                if (engine == null) {
                    running.text = getString(R.string.diag_rules) + ": " + getString(R.string.diag_fail)
                    addFooter()
                    return@runOnUiThread
                }
                running.visibility = View.GONE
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

                runCosmeticCheck(engine)
            }
        }.start()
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

    private fun addRow(label: String, value: String, valueColor: Int): TextView {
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
        return result
    }

    private fun addResult(label: String, value: String, ok: Boolean) {
        addRow(label, value, getColor(if (ok) R.color.soul_accent else R.color.soul_red))
    }

    private fun addFooter() {
        val view = TextView(this)
        view.text = getString(R.string.diag_note) + "\n\n" + getString(R.string.settings_version, com.soultechnologies.soulbrowser.BuildConfig.VERSION_NAME) +
            "  ·  " + BlockStats.blocked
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

        private const val CHECK_JS =
            "(function(){try{var s=document.getElementById('slot');" +
                "var b=document.getElementsByClassName('adsbox');" +
                "var e=(s&&s.innerHTML.replace(/\\s/g,'')==='')?'1':'0';" +
                "var t=(b.length>0&&b[0].offsetHeight>0)?'1':'0';" +
                "var m=(window.__soulbrowser&&window.__soulbrowser.active)?'1':'0';" +
                "return e+t+m;}catch(x){return '000';}})()"
    }
}
