package com.soultechnologies.soulbrowser.youtube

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
        /** The mobile browser user agent YouTube serves its normal pages to. */
        const val UA = "Mozilla/5.0 (Linux; Android 10; Redmi Note 7) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
