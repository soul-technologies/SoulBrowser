package com.soultechnologies.soulbrowser.web

import android.view.View
import android.webkit.WebChromeClient
import android.webkit.WebView

/** Progress, titles and the full-screen video surface. */
class SoulChromeClient(private val callbacks: Callbacks) : WebChromeClient() {

    interface Callbacks {
        fun onProgressChanged(progress: Int)
        fun onShowFullscreen(view: View, callback: WebChromeClient.CustomViewCallback)
        fun onHideFullscreen()
        fun onReceivedTitle(title: String)
    }

    override fun onProgressChanged(view: WebView, newProgress: Int) {
        callbacks.onProgressChanged(newProgress)
    }

    override fun onReceivedTitle(view: WebView, title: String) {
        callbacks.onReceivedTitle(title ?: "")
    }

    override fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
        callbacks.onShowFullscreen(view, callback)
    }

    override fun onHideCustomView() {
        callbacks.onHideFullscreen()
    }
}
