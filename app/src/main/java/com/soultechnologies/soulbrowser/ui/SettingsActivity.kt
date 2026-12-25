package com.soultechnologies.soulbrowser.ui

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.soultechnologies.soulbrowser.BuildConfig
import com.soultechnologies.soulbrowser.R
import com.soultechnologies.soulbrowser.data.Settings
import com.soultechnologies.soulbrowser.data.UrlUtils
import com.soultechnologies.soulbrowser.filter.FilterRepository
import java.text.DateFormat
import java.util.Date

/** Every switch explained in one line under it, because he reads little. */
class SettingsActivity : AppCompatActivity() {

    private lateinit var settings: Settings
    private lateinit var rulesText: TextView
    private lateinit var updateText: TextView
    private lateinit var updateButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        settings = Settings(this)
        val column = findViewById<LinearLayout>(R.id.settingsColumn)

        addSwitch(
            column,
            getString(R.string.settings_block_ads),
            getString(R.string.settings_block_ads_hint),
            settings.adBlock
        ) { settings.adBlock = it }

        addSwitch(
            column,
            getString(R.string.settings_cosmetic),
            getString(R.string.settings_cosmetic_hint),
            settings.cosmetic
        ) { settings.cosmetic = it }

        addSwitch(
            column,
            getString(R.string.settings_youtube),
            getString(R.string.settings_youtube_hint),
            settings.youtubeFix
        ) { settings.youtubeFix = it }

        addSwitch(
            column,
            getString(R.string.settings_third_party_cookies),
            getString(R.string.settings_third_party_cookies_hint),
            settings.blockThirdPartyCookies
        ) { settings.blockThirdPartyCookies = it }

        addSwitch(column, getString(R.string.settings_clear_exit), "", settings.clearOnExit) {
            settings.clearOnExit = it
        }

        addSwitch(column, getString(R.string.settings_desktop), "", settings.desktopMode) {
            settings.desktopMode = it
        }

        column.addView(sectionTitle(getString(R.string.settings_search)))
        val spinner = Spinner(this)
        val engines = listOf("Google", "DuckDuckGo", "Bing")
        val bases = listOf(UrlUtils.GOOGLE, UrlUtils.DUCKDUCKGO, UrlUtils.BING)
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, engines)
        spinner.setSelection(bases.indexOf(settings.searchBase).coerceAtLeast(0))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                settings.searchBase = bases[position]
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        column.addView(spinner)

        column.addView(sectionTitle(getString(R.string.settings_homepage)))
        val homepage = EditText(this)
        homepage.inputType = InputType.TYPE_TEXT_VARIATION_URI
        homepage.setText(if (settings.homepage == UrlUtils.SEARCH_HOME) "" else settings.homepage)
        homepage.hint = getString(R.string.home)
        homepage.setTextColor(getColor(R.color.soul_text))
        homepage.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus) {
                val text = homepage.text.toString().trim()
                settings.homepage = if (text.isEmpty()) UrlUtils.SEARCH_HOME else UrlUtils.toUrl(text)
            }
        }
        column.addView(homepage)

        column.addView(sectionTitle(getString(R.string.settings_filters)))
        rulesText = TextView(this)
        rulesText.setTextColor(getColor(R.color.soul_text))
        rulesText.textSize = 14f
        column.addView(rulesText)

        updateText = TextView(this)
        updateText.setTextColor(getColor(R.color.soul_text_dim))
        updateText.textSize = 13f
        column.addView(updateText)

        updateButton = Button(this)
        updateButton.text = getString(R.string.settings_update_filters)
        updateButton.setOnClickListener { updateFilters() }
        column.addView(updateButton)

        column.addView(sectionTitle(getString(R.string.about)))
        val about = TextView(this)
        about.text = getString(R.string.about_body, BuildConfig.VERSION_NAME)
        about.setTextColor(getColor(R.color.soul_text_dim))
        about.textSize = 13f
        column.addView(about)

        refreshRules()
    }

    private fun refreshRules() {
        val engine = FilterRepository.get(this).engine
        val count = engine?.rules?.ruleCount ?: settings.filterRuleCount
        rulesText.text = getString(R.string.settings_filters_count, count)
        val last = settings.filterLastUpdate
        updateText.text = if (last == 0L) {
            getString(R.string.settings_last_update, getString(R.string.settings_never))
        } else {
            getString(R.string.settings_last_update, DateFormat.getDateInstance().format(Date(last)))
        }
    }

    private fun updateFilters() {
        updateButton.isEnabled = false
        updateButton.text = getString(R.string.settings_updating)
        FilterRepository.get(this).updateFromUrl(settings.filterUrl) { ok, _ ->
            runOnUiThread {
                updateButton.isEnabled = true
                updateButton.text = getString(R.string.settings_update_filters)
                Toast.makeText(
                    this,
                    if (ok) getString(R.string.settings_updated) else getString(R.string.settings_update_failed),
                    Toast.LENGTH_LONG
                ).show()
                refreshRules()
            }
        }
    }

    private fun addSwitch(
        column: LinearLayout,
        title: String,
        hint: String,
        checked: Boolean,
        onChange: (Boolean) -> Unit
    ) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.VERTICAL
        row.setPadding(0, dp(10), 0, dp(6))

        val switch = Switch(this)
        switch.text = title
        switch.setTextColor(getColor(R.color.soul_text))
        switch.textSize = 15f
        switch.isChecked = checked
        switch.setOnCheckedChangeListener { _, value -> onChange(value) }
        row.addView(switch)

        if (hint.isNotEmpty()) {
            val hintView = TextView(this)
            hintView.text = hint
            hintView.setTextColor(getColor(R.color.soul_text_dim))
            hintView.textSize = 12f
            hintView.setPadding(dp(4), 0, dp(4), dp(4))
            row.addView(hintView)
        }
        column.addView(row)
    }

    private fun sectionTitle(text: String): TextView {
        val view = TextView(this)
        view.text = text
        view.setTextColor(getColor(R.color.soul_accent))
        view.textSize = 13f
        view.setPadding(0, dp(18), 0, dp(6))
        return view
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
