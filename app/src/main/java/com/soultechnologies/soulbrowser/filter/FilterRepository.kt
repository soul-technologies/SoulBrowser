package com.soultechnologies.soulbrowser.filter

import android.content.Context
import com.soultechnologies.soulbrowser.data.Settings
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Holds the filter rules for the whole app: loads the copy that ships inside the APK on a
 * background thread, can replace it with a newer list from the network, and hands out the engine.
 *
 * The rules live in memory once parsed, so deciding on a request is a few hash lookups.
 */
class FilterRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val executor = Executors.newSingleThreadExecutor()
    private val ready = CountDownLatch(1)

    @Volatile
    var engine: FilterEngine? = null
        private set

    @Volatile
    var source: String = "bundled"
        private set

    private val updatedFile: File get() = File(appContext.filesDir, "filters-update.txt")

    fun loadAsync() {
        executor.execute { loadBlocking() }
    }

    private fun loadBlocking() {
        try {
            val update = updatedFile
            if (update.exists() && update.length() > 4096) {
                val rules = withExtra(update.bufferedReader().useLines { FilterParser.parse(it) })
                if (rules.hosts.isNotEmpty()) {
                    engine = FilterEngine(rules)
                    source = "updated"
                    Settings(appContext).filterRuleCount = rules.ruleCount
                }
            }
            if (engine == null) {
                val rules = withExtra(appContext.assets.open(ASSET).bufferedReader().useLines { FilterParser.parse(it) })
                engine = FilterEngine(rules)
                source = "bundled"
                Settings(appContext).filterRuleCount = rules.ruleCount
            }
        } catch (e: Throwable) {
            // An unreadable list must not stop the browser: it just runs without blocking.
            engine = engine ?: FilterEngine(FilterParser.parse(emptySequence()))
        } finally {
            ready.countDown()
        }
    }

    /** The hand-kept list (YouTube's own ad endpoints) is always part of the rules. */
    private fun withExtra(rules: FilterRules): FilterRules {
        val extra = try {
            appContext.assets.open(EXTRA).bufferedReader().useLines { FilterParser.parse(it) }
        } catch (e: Throwable) {
            return rules
        }
        return FilterParser.merge(rules, extra)
    }

    /** Blocks briefly if the rules are still loading, so the first page is covered too. */
    fun awaitEngine(timeoutMs: Long = 4000): FilterEngine? {
        ready.await(timeoutMs, TimeUnit.MILLISECONDS)
        return engine
    }

    fun updateFromUrl(url: String, done: (Boolean, String) -> Unit) {
        executor.execute {
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 20000
                connection.readTimeout = 30000
                connection.setRequestProperty("User-Agent", "SoulBrowser filter update")
                connection.instanceFollowRedirects = true
                if (connection.responseCode != 200) {
                    done(false, "HTTP ${connection.responseCode}")
                    return@execute
                }
                val text = connection.inputStream.bufferedReader().use { it.readText() }
                connection.disconnect()
                if (text.length < 10000 || !text.contains("[hosts]")) {
                    done(false, "the list did not look right")
                    return@execute
                }
                val rules = withExtra(text.lineSequence().let { FilterParser.parse(it) })
                if (rules.hosts.size < 1000) {
                    done(false, "the list was too short")
                    return@execute
                }
                val temp = File(appContext.filesDir, "filters-update.tmp")
                temp.writeText(text)
                if (!temp.renameTo(updatedFile)) {
                    updatedFile.writeText(text)
                    temp.delete()
                }
                engine = FilterEngine(rules)
                source = "updated"
                val settings = Settings(appContext)
                settings.filterRuleCount = rules.ruleCount
                settings.filterLastUpdate = System.currentTimeMillis()
                done(true, "${rules.ruleCount}")
            } catch (e: Throwable) {
                done(false, e.message ?: "network error")
            }
        }
    }

    companion object {
        private const val ASSET = "filters/soulbrowser-filters.txt"
        private const val EXTRA = "filters/soulbrowser-extra.txt"

        @Volatile
        private var instance: FilterRepository? = null

        fun get(context: Context): FilterRepository {
            return instance ?: synchronized(this) {
                instance ?: FilterRepository(context).also { instance = it }
            }
        }
    }
}
