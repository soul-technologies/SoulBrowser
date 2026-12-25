package com.soultechnologies.soulbrowser.youtube

import android.util.Log
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * How the extractor reaches the network.
 *
 * The extractor knows how to ask YouTube for a page and how to read the answer; it does not know
 * how to make the request. This is that part, on top of the phone's own HTTP stack, with the
 * browser user agent YouTube expects from a mobile browser.
 */
class YtDownloader : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val url = URL(request.url())
        val connection = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = request.httpMethod()
            connectTimeout = 15000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", UA)
        }
        try {
            for ((name, values) in request.headers()) {
                connection.setRequestProperty(name, values.joinToString(","))
            }
            val data = request.dataToSend()
            if (data != null && data.isNotEmpty()) {
                connection.doOutput = true
                connection.outputStream.use { it.write(data) }
            }
            val code = connection.responseCode
            if (trace) {
                trail += "${request.httpMethod()} ${url.path}:$code "
                Log.i(TAG, "YTREQ ${request.httpMethod()} ${url.path} -> $code")
            }
            val message = connection.responseMessage ?: ""
            val stream = if (code >= 400) connection.errorStream else connection.inputStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val headers = HashMap<String, List<String>>()
            for ((name, values) in connection.headerFields) {
                if (name != null) headers[name] = values ?: emptyList()
            }
            val latest = connection.url?.toString() ?: request.url()
            return Response(code, message, headers, text, latest)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val TAG = "SoulBrowser"

        /**
         * A desktop browser user agent, on purpose.
         *
         * The extractor speaks YouTube's desktop web client and reads the desktop pages. Ask
         * youtube.com for a page as a phone and it redirects to the mobile site, which carries
         * none of the data the extractor looks for.
         */
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        /** Set while the self-check runs, so a red gate can show which requests were made. */
        @Volatile
        var trace = false

        /** Every request the check made, in order, so one log line can carry the whole story. */
        @Volatile
        var trail = ""

        fun clearTrail() {
            trail = ""
        }
    }
}
