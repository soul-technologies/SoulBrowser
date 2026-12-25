package com.soultechnologies.soulbrowser.web

/** How many requests this run has answered itself, for the self-check screen. */
object BlockStats {
    @Volatile
    var blocked: Int = 0

    fun add() {
        blocked += 1
    }

    fun reset() {
        blocked = 0
    }
}
