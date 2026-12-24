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
import com.krishna.kavach.ui.Ui

/**
 * The "Updates" section, built in code so both apps share one implementation.
 *
 * A tick box "Update automatically" decides everything:
 *  - ticked (the default): GitHub is checked once a day and a newer full
 *    release installs by itself; updating or downgrading by hand is locked;
 *  - unticked: nothing is checked or installed by itself; "Check for updates",
 *    "Update to x.y.z" and Other versions work by hand, as before 1.23.0.
 *
 * Call [onStart] from the activity's onStart. [onAutoChanged] tells the screen
 * to show or hide its by-hand part (Other versions).
 * [collapsible]: the section starts folded behind a one-line header.
 * [waitWhileOnScreen]: never install while this app is in front of the user.
 */
class UpdatePanel(
    private val activity: Activity,
    container: ViewGroup,
    private val appKey: String,
    private val appName: String,
    private val collapsible: Boolean = false,
    private val buildLabel: String? = null,
    private val waitWhileOnScreen: Boolean = false,
    private val onAutoChanged: (Boolean) -> Unit = {}
) {
    private val header = TextView(activity)
    private val body = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
    private var expanded = !collapsible
    private val auto = CheckBox(activity)
    private val boxTitle = Ui.text(activity, "", 15f, Ui.INK, bold = true)
    private val boxLines = Ui.text(activity, "", 13f, Ui.INK)
    private val button = Button(activity)
    private val status = TextView(activity)
    private val locked = Ui.column(activity)
    private var checking = false

    init {
        val outer = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        header.setTextColor(BLUE)
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (collapsible) 15f else 18f)
        header.setTypeface(header.typeface, Typeface.BOLD)
        if (collapsible) {
            val pad = Ui.dp(activity, 8)
            header.setPadding(0, pad, 0, pad)
            header.setOnClickListener { expanded = !expanded; render() }
        }
        outer.addView(header)
        outer.addView(body)

        val version = Updater.currentVersion(activity)
        body.addView(Ui.text(activity, "$appName ${AutoUpdate.shownVersion(version, buildLabel)} · ${AutoUpdate.channel(buildLabel)}", 15f, Ui.INK))

        auto.text = "Update automatically"
        auto.setTypeface(auto.typeface, Typeface.BOLD)
        auto.isChecked = UpdatePrefs.isAuto(activity)
        auto.setOnCheckedChangeListener { _, on ->
            UpdatePrefs.setAuto(activity, on)
            Updater.schedule(activity, appKey, appName, waitWhileOnScreen)
            status.visibility = View.GONE
            render()
            onAutoChanged(on)
        }
        body.addView(auto)
        body.addView(Ui.text(activity, hint(), 13f, Ui.MUTED))

        val box = Ui.column(activity).apply {
            val p = Ui.dp(activity, 12)
            setPadding(p, p, p, p)
            background = Ui.rounded(Ui.TINT, Ui.INK, Ui.dp(activity, 4).toFloat(), 1)
        }
        box.addView(boxTitle)
        box.addView(boxLines)
        body.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(activity, 10)
        })

        button.isAllCaps = false
        button.setOnClickListener { onButton() }
        body.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(activity, 6)
        })
        status.setTextColor(MUTED)
        status.visibility = View.GONE
        body.addView(status)

        locked.addView(Ui.text(activity, "Update or downgrade by hand · locked", 14f, Ui.MUTED, bold = true))
        locked.addView(Ui.text(activity, "Untick “Update automatically” to choose a version yourself.", 13f, Ui.MUTED))
        locked.setPadding(0, Ui.dp(activity, 10), 0, 0)
        body.addView(locked)

        container.addView(outer)
        render()
    }

    private fun hint(): String =
        "Checks GitHub once a day and installs a new full release " +
            (if (waitWhileOnScreen) "while $appName is closed" else "in the background") +
            ". Beta versions are never installed."

    fun onStart() {
        Updater.schedule(activity, appKey, appName, waitWhileOnScreen)
        if (auto.isChecked != UpdatePrefs.isAuto(activity)) auto.isChecked = UpdatePrefs.isAuto(activity)
        render()
    }

    /** The version that is ready but needs one tap, when it is still newer than this install. */
    private fun tapVersion(): AppUpdate? {
        val v = UpdatePrefs.needsTap(activity) ?: return null
        return Updater.pending(activity)?.takeIf { it.version == v }
    }

    private fun onButton() {
        val isAuto = UpdatePrefs.isAuto(activity)
        val update = if (isAuto) tapVersion() else Updater.pending(activity)
        if (update != null) Updater.install(activity, appKey, appName, update, ::showStatus)
        else check()
    }

    private fun check() {
        if (checking) return
        checking = true
        showStatus("Checking…")
        Updater.checkAsync(activity, appKey) { update, error ->
            checking = false
            if (activity.isDestroyed) return@checkAsync
            val isAuto = UpdatePrefs.isAuto(activity)
            when {
                error != null -> showStatus(error)
                update == null -> showStatus("You have the latest version.")
                !isAuto -> showStatus("$appName ${update.version} is available.")
                else -> when (Updater.nextStep(activity, update, waitWhileOnScreen)) {
                    AutoUpdate.Step.NEEDS_TAP -> {
                        UpdatePrefs.setNeedsTap(activity, update.version)
                        showStatus("$appName ${update.version} is ready. Tap Update.")
                    }
                    AutoUpdate.Step.NOTHING -> showStatus("You have the latest version.")
                    else -> {
                        Updater.runNow(activity, appKey, appName, waitWhileOnScreen)
                        showStatus(
                            if (waitWhileOnScreen) "$appName ${update.version} found. It installs by itself when $appName is closed."
                            else "$appName ${update.version} found. It installs by itself in a moment."
                        )
                    }
                }
            }
            render()
        }
    }

    private fun render() {
        val isAuto = UpdatePrefs.isAuto(activity)
        val update = Updater.pending(activity)
        val tap = if (isAuto) tapVersion() else null
        val now = System.currentTimeMillis()

        val state = when {
            tap != null -> "${tap.version} needs one tap"
            isAuto -> "automatic"
            update != null -> "${update.version} available"
            else -> "manual"
        }
        val arrow = if (!collapsible) "" else if (expanded) "  ▾" else "  ▸"
        header.text = "Updates · $state$arrow"
        body.visibility = if (expanded) View.VISIBLE else View.GONE

        when {
            tap != null -> {
                box(Ui.RED, "$appName ${tap.version} is ready",
                    UpdatePrefs.note(activity) ?: "Android on this phone asks for one tap to install an update.")
                button.text = "Update to ${tap.version}"
            }
            isAuto && update != null -> {
                box(BLUE, "$appName ${update.version} found",
                    if (waitWhileOnScreen) "It installs by itself when $appName is closed." else "It installs by itself in the background.")
                button.text = "Check now"
            }
            isAuto -> {
                val checked = UpdatePrefs.lastCheck(activity)
                val lines = mutableListOf(
                    if (checked > 0) "Last checked: ${UpdateText.lastChecked(checked, now)} · next check within a day"
                    else "First check within a day, or tap Check now."
                )
                UpdatePrefs.lastUpdate(activity)?.let { (from, to, at) ->
                    lines += "Last update: $from → $to on ${UpdateText.stamp(at)}"
                }
                box(Ui.GREEN, if (checked > 0) "✓ Up to date" else "Automatic updates are on", lines.joinToString("\n"))
                button.text = "Check now"
            }
            else -> {
                box(Ui.RED, "Automatic updates are off", "Nothing is checked or installed by itself. Update or downgrade by hand below.")
                button.text = if (update == null) "Check for updates" else "Update to ${update.version}"
            }
        }
        locked.visibility = if (isAuto) View.VISIBLE else View.GONE
    }

    private fun box(color: Int, title: String, lines: String) {
        boxTitle.text = title
        boxTitle.setTextColor(color)
        boxLines.text = lines
    }

    private fun showStatus(text: String) {
        status.text = text
        status.visibility = View.VISIBLE
    }

    private companion object {
        val BLUE = Color.parseColor("#1A3E8C")
        val MUTED = Color.parseColor("#5F5E5A")
    }
}
