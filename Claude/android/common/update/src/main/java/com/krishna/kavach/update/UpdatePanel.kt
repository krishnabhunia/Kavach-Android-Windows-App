package com.krishna.kavach.update

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The "Updates" section, built in code so both apps share one implementation:
 * current version, a "Check for updates daily" switch, and one button that
 * reads "Check for updates" or "Update to x.y.z" when a newer version exists.
 * Call [onStart] from the activity's onStart (it re-checks at most every 6 h).
 * [collapsible]: the section starts folded behind a one-line header (used where
 * screen space is tight); the header says when an update is available.
 */
class UpdatePanel(
    private val activity: Activity,
    container: ViewGroup,
    private val appKey: String,
    private val appName: String,
    private val collapsible: Boolean = false
) {
    private val header = TextView(activity)
    private val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private var expanded = !collapsible
    private val status = TextView(activity)
    private val button = Button(activity)
    private val daily = CheckBox(activity)
    private var checking = false

    init {
        val outer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        header.setTextColor(BLUE)
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (collapsible) 15f else 18f)
        header.setTypeface(header.typeface, Typeface.BOLD)
        if (collapsible) {
            val pad = (8 * activity.resources.displayMetrics.density).toInt()
            header.setPadding(0, pad, 0, pad)
            header.setOnClickListener { expanded = !expanded; render() }
        }
        outer.addView(header)
        outer.addView(body)
        val col = body
        col.addView(TextView(activity).apply {
            text = "$appName ${Updater.currentVersion(activity)}"
            setTextColor(INK)
        })
        daily.text = "Check for updates daily"
        daily.isChecked = UpdatePrefs.isDaily(activity)
        daily.setOnCheckedChangeListener { _, on ->
            UpdatePrefs.setDaily(activity, on)
            Updater.schedule(activity, appKey, appName)
        }
        col.addView(daily)
        button.setOnClickListener { onButton() }
        col.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        status.setTextColor(MUTED)
        status.visibility = View.GONE
        col.addView(status)
        container.addView(outer)
        render()
    }

    fun onStart() {
        Updater.schedule(activity, appKey, appName)
        render()
        if (System.currentTimeMillis() - UpdatePrefs.lastCheck(activity) > RECHECK_MS) check(quiet = true)
    }

    private fun onButton() {
        val update = Updater.pending(activity)
        if (update == null) check(quiet = false)
        else Updater.install(activity, appKey, appName, update, ::showStatus)
    }

    private fun check(quiet: Boolean) {
        if (checking) return
        checking = true
        if (!quiet) showStatus("Checking…")
        Updater.checkAsync(activity, appKey) { update, error ->
            checking = false
            if (activity.isDestroyed) return@checkAsync
            render()
            when {
                error != null -> if (!quiet) showStatus(error)
                update == null -> if (!quiet) showStatus("You have the latest version.")
                else -> showStatus("$appName ${update.version} is available.")
            }
        }
    }

    private fun render() {
        val update = Updater.pending(activity)
        button.text = if (update == null) "Check for updates" else "Update to ${update.version}"
        val arrow = if (!collapsible) "" else if (expanded) "  ▾" else "  ▸"
        header.text = (if (update == null) "Updates" else "Updates · ${update.version} available") + arrow
        body.visibility = if (expanded) View.VISIBLE else View.GONE
    }

    private fun showStatus(text: String) {
        status.text = text
        status.visibility = View.VISIBLE
    }

    private companion object {
        const val RECHECK_MS = 6 * 60 * 60 * 1000L
        val BLUE = Color.parseColor("#1A3E8C")
        val INK = Color.parseColor("#1A1A1A")
        val MUTED = Color.parseColor("#5F5E5A")
    }
}
