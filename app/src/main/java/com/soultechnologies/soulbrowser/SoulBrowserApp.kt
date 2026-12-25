package com.soultechnologies.soulbrowser

import android.app.Application
import com.soultechnologies.soulbrowser.filter.FilterRepository

class SoulBrowserApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Parse the bundled filter list once, off the main thread, before the first page loads.
        FilterRepository.get(this).loadAsync()
    }
}
