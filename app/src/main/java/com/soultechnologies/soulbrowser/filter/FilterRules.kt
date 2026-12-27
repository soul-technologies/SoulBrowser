package com.soultechnologies.soulbrowser.filter

/**
 * The compiled filter data, and the matching logic that decides whether a request is an ad.
 *
 * Everything here is plain Kotlin with no Android types, so the rules can be tested on a
 * desktop JVM (see FilterEngineTest) and reused by the self-check screen.
 */
class FilterRules(
    val hosts: Set<String>,
    val thirdPartyHosts: Set<String>,
    val exceptions: Set<String>,
    val pathRules: Map<String, List<String>>,
    val pathExceptions: Map<String, List<String>>,
    val cosmetic: List<String>,
    val cosmeticByDomain: Map<String, List<String>>
) {
    /** How many blocking rules this data carries, for the settings and the self-check screen. */
    val ruleCount: Int
        get() {
            var n = hosts.size + thirdPartyHosts.size
            for (list in pathRules.values) n += list.size
            return n
        }
}

object FilterParser {

    private const val HOSTS = "[hosts]"
    private const val THIRD = "[thirdparty]"
    private const val EXCEPTIONS = "[exceptions]"
    private const val PATHS = "[paths]"
    private const val PATH_EXCEPTIONS = "[path-exceptions]"
    private const val COSMETIC = "[cosmetic]"
    private const val COSMETIC_DOMAIN = "[cosmetic-domain]"

    private val SECTIONS = setOf(HOSTS, THIRD, EXCEPTIONS, PATHS, PATH_EXCEPTIONS, COSMETIC, COSMETIC_DOMAIN)

    fun parse(lines: Sequence<String>): FilterRules {
        // Sized from what the list usually holds, not from the largest it could ever be: the
        // table grows if it has to, and an empty 200k-bucket table costs him memory for nothing.
        val hosts = HashSet<String>(1 shl 16)
        val thirdParty = HashSet<String>(1 shl 12)
        val exceptions = HashSet<String>(1024)
        val paths = HashMap<String, MutableList<String>>(1 shl 13)
        val pathExceptions = HashMap<String, MutableList<String>>(512)
        val cosmetic = ArrayList<String>(1600)
        val cosmeticByDomain = HashMap<String, MutableList<String>>(1 shl 12)

        var section = ""
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("!")) continue
            if (line.startsWith("[") && line.endsWith("]") && SECTIONS.contains(line)) {
                section = line
                continue
            }
            when (section) {
                HOSTS -> hosts.add(line)
                THIRD -> thirdParty.add(line)
                EXCEPTIONS -> exceptions.add(line)
                PATHS -> addPairRule(line, paths)
                PATH_EXCEPTIONS -> addPairRule(line, pathExceptions)
                COSMETIC -> cosmetic.add(line)
                COSMETIC_DOMAIN -> {
                    val bar = line.indexOf('|')
                    if (bar > 0 && bar < line.length - 1) {
                        val domain = line.substring(0, bar)
                        val selector = line.substring(bar + 1)
                        cosmeticByDomain.getOrPut(domain) { ArrayList(4) }.add(selector)
                    }
                }
            }
        }
        // A host exception always wins over the same host being blocked.
        hosts.removeAll(exceptions)
        thirdParty.removeAll(exceptions)
        return FilterRules(
            hosts = hosts,
            thirdPartyHosts = thirdParty,
            exceptions = exceptions,
            pathRules = paths,
            pathExceptions = pathExceptions,
            cosmetic = cosmetic,
            cosmeticByDomain = cosmeticByDomain
        )
    }

    /**
     * Combines the compiled list with a small hand-kept one, so an update cannot lose it.
     *
     * The host sets hold a couple of hundred thousand entries, so the second list is added into
     * the loaded one instead of into a copy of it: both copies alive at once was tens of
     * megabytes of peak memory on a 4 GB phone. The path and cosmetic maps are small, and are
     * copied as before.
     */
    fun merge(a: FilterRules, b: FilterRules): FilterRules {
        val hosts = a.hosts as? MutableSet<String> ?: HashSet(a.hosts)
        hosts.addAll(b.hosts)
        val thirdParty = a.thirdPartyHosts as? MutableSet<String> ?: HashSet(a.thirdPartyHosts)
        thirdParty.addAll(b.thirdPartyHosts)
        val exceptions = a.exceptions as? MutableSet<String> ?: HashSet(a.exceptions)
        exceptions.addAll(b.exceptions)
        val paths = HashMap<String, MutableList<String>>(a.pathRules.size + b.pathRules.size)
        for ((k, v) in a.pathRules) paths[k] = ArrayList(v)
        for ((k, v) in b.pathRules) paths.getOrPut(k) { ArrayList(2) }.addAll(v)
        val pathExceptions =
            HashMap<String, MutableList<String>>(a.pathExceptions.size + b.pathExceptions.size)
        for ((k, v) in a.pathExceptions) pathExceptions[k] = ArrayList(v)
        for ((k, v) in b.pathExceptions) pathExceptions.getOrPut(k) { ArrayList(2) }.addAll(v)
        val cosmeticByDomain =
            HashMap<String, MutableList<String>>(a.cosmeticByDomain.size + b.cosmeticByDomain.size)
        for ((k, v) in a.cosmeticByDomain) cosmeticByDomain[k] = ArrayList(v)
        for ((k, v) in b.cosmeticByDomain) cosmeticByDomain.getOrPut(k) { ArrayList(2) }.addAll(v)
        return FilterRules(
            hosts = hosts,
            thirdPartyHosts = thirdParty,
            exceptions = exceptions,
            pathRules = paths,
            pathExceptions = pathExceptions,
            cosmetic = a.cosmetic + b.cosmetic,
            cosmeticByDomain = cosmeticByDomain
        )
    }

    private fun addPairRule(line: String, into: HashMap<String, MutableList<String>>) {
        val bar = line.indexOf('|')
        if (bar <= 0 || bar >= line.length - 1) return
        val host = line.substring(0, bar)
        val path = line.substring(bar + 1)
        into.getOrPut(host) { ArrayList(2) }.add(path)
    }
}

/**
 * Answers "is this request an ad?" for one URL, given the page it was made from.
 *
 * A request is blocked when its host (or any parent of it) is on the host list, when it is a
 * third-party host on the third-party list and the page is a different site, or when a path
 * rule for its host matches. Host and path exceptions win over all of that.
 */
class FilterEngine(val rules: FilterRules) {

    fun shouldBlock(url: String, pageUrl: String?): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        val host = hostOf(url) ?: return false
        if (host.isEmpty()) return false
        val pageHost = pageUrl?.let { hostOf(it) }
        if (suffixMatch(host, rules.exceptions)) return false

        val path = pathOf(url)
        if (path != null && hasPathRule(host, path, rules.pathExceptions)) return false
        // A path rule is how a site's own ad endpoints are named (YouTube's /api/stats/ads is on
        // youtube.com itself), so path rules are checked before the same-host guard below.
        if (path != null && hasPathRule(host, path, rules.pathRules)) return true
        // Otherwise the page's own host is never blocked: that would break the page itself.
        if (pageHost != null && pageHost == host) return false
        if (suffixMatch(host, rules.hosts)) return true
        if (suffixMatch(host, rules.thirdPartyHosts) && isThirdParty(host, pageHost)) return true
        return false
    }

    /** The element rules that apply to a page: the generic list plus this site's own rules. */
    fun cosmeticFor(pageUrl: String?): List<String> {
        val host = pageUrl?.let { hostOf(it) }
        if (host == null || host.isEmpty()) return rules.cosmetic
        val out = ArrayList<String>(rules.cosmetic.size + 24)
        out.addAll(rules.cosmetic)
        var index = 0
        while (true) {
            val suffix = if (index == 0) host else host.substring(index)
            rules.cosmeticByDomain[suffix]?.let { out.addAll(it) }
            val dot = host.indexOf('.', index)
            if (dot < 0) break
            index = dot + 1
        }
        return if (out.size > MAX_SELECTORS) ArrayList(out.subList(0, MAX_SELECTORS)) else out
    }

    private fun hasPathRule(host: String, path: String, table: Map<String, List<String>>): Boolean {
        var index = 0
        while (true) {
            val suffix = if (index == 0) host else host.substring(index)
            val list = table[suffix]
            if (list != null) {
                for (prefix in list) {
                    if (path.startsWith(prefix)) return true
                }
            }
            val dot = host.indexOf('.', index)
            if (dot < 0) return false
            index = dot + 1
        }
    }

    private fun suffixMatch(host: String, set: Set<String>): Boolean {
        var index = 0
        while (true) {
            val suffix = if (index == 0) host else host.substring(index)
            if (set.contains(suffix)) return true
            val dot = host.indexOf('.', index)
            if (dot < 0) return false
            index = dot + 1
        }
    }

    companion object {
        private const val MAX_SELECTORS = 900

        /** Two-label public suffixes common enough to matter for the third-party test. */
        private val TWO_PART_SUFFIXES = setOf(
            "co.uk", "org.uk", "me.uk", "ac.uk", "gov.uk",
            "com.au", "net.au", "org.au", "co.jp", "com.br", "co.in", "com.eg", "com.sa",
            "com.tr", "co.za", "com.mx", "com.ar", "co.il", "com.sg", "com.my", "co.kr",
            "com.cn", "com.pk", "com.ng", "com.ua", "co.nz", "com.qa", "com.kw", "com.om"
        )

        fun hostOf(url: String): String? {
            var rest = url.trim()
            val schemeEnd = rest.indexOf("://")
            if (schemeEnd >= 0) {
                rest = rest.substring(schemeEnd + 3)
            } else if (rest.startsWith("//")) {
                rest = rest.substring(2)
            } else if (rest.contains(' ') || !rest.contains('.')) {
                return null
            }
            var end = rest.length
            for (i in rest.indices) {
                val c = rest[i]
                if (c == '/' || c == '?' || c == '#') {
                    end = i
                    break
                }
            }
            var authority = rest.substring(0, end)
            val at = authority.lastIndexOf('@')
            if (at >= 0) authority = authority.substring(at + 1)
            val colon = authority.lastIndexOf(':')
            if (colon > 0) {
                val port = authority.substring(colon + 1)
                if (port.isNotEmpty() && port.all { it.isDigit() }) {
                    authority = authority.substring(0, colon)
                }
            }
            return authority.lowercase().trimEnd('.')
        }

        fun pathOf(url: String): String? {
            var rest = url.trim()
            val schemeEnd = rest.indexOf("://")
            if (schemeEnd >= 0) rest = rest.substring(schemeEnd + 3)
            val slash = rest.indexOf('/')
            if (slash < 0) return null
            var path = rest.substring(slash)
            val q = path.indexOfAny(charArrayOf('?', '#'))
            if (q >= 0) path = path.substring(0, q)
            return path
        }

        /** The site a host belongs to: the last two labels, or three for a two-part suffix. */
        fun siteKey(host: String): String {
            val parts = host.split('.')
            if (parts.size <= 2) return host
            val lastTwo = parts[parts.size - 2] + "." + parts[parts.size - 1]
            return if (TWO_PART_SUFFIXES.contains(lastTwo)) {
                parts[parts.size - 3] + "." + lastTwo
            } else {
                lastTwo
            }
        }

        fun isThirdParty(host: String, pageHost: String?): Boolean {
            if (pageHost.isNullOrEmpty()) return true
            return siteKey(host) != siteKey(pageHost)
        }
    }
}
