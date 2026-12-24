package com.krishna.kavach.update

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.krishna.kavach.ui.Ui

/**
 * Settings → Updates → Other versions: every published version with Upgrade /
 * Downgrade. Upgrades go straight to Android's installer. A downgrade saves the
 * older APK to Downloads and then asks Android to uninstall this version,
 * because Android never installs an older version over a newer one.
 * [afterDowngrade] tells the user what to redo (sign in again / pair again).
 * Hidden while "Update automatically" is ticked ([setVisible]): updating or
 * downgrading by hand is only for the unticked box.
 */
class VersionsPanel(
    private val activity: Activity,
    container: ViewGroup,
    private val appKey: String,
    private val appName: String,
    private val afterDowngrade: String
) {
    private val root = Ui.column(activity)
    private val list = Ui.column(activity)
    private val status = Ui.text(activity, "", 12f, Ui.MUTED)
    private var loaded = false

    init {
        root.addView(Ui.text(activity, "Other versions · update or downgrade", 14f, Ui.INK, bold = true).apply {
            setPadding(0, Ui.dp(activity, 10), 0, Ui.dp(activity, 4))
        })
        root.addView(list)
        root.addView(status)
        container.addView(root)
    }

    /** Shows the list (and loads it the first time) or hides it. */
    fun setVisible(visible: Boolean, loadNow: Boolean = false) {
        root.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible && loadNow) load()
    }

    /** Loads the list the first time the Updates group opens. */
    fun load() {
        if (loaded) return
        loaded = true
        status.text = "Loading versions…"
        Updater.listVersionsAsync(activity, appKey) { versions, error ->
            if (activity.isDestroyed) return@listVersionsAsync
            status.text = error.orEmpty()
            if (error != null && versions.isEmpty()) loaded = false   // try again next time
            render(versions)
        }
    }

    private fun render(versions: List<ReleaseInfo>) {
        list.removeAllViews()
        val current = Updater.currentVersion(activity)
        val newest = versions.firstOrNull()?.version
        versions.forEach { v ->
            val row = Ui.row(activity).apply { setPadding(0, Ui.dp(activity, 6), 0, Ui.dp(activity, 6)) }
            val text = Ui.column(activity)
            text.addView(Ui.text(activity, v.version + if (v.version == newest) " · latest" else "", 14f, Ui.INK, bold = true))
            v.publishedAt?.take(10)?.let { text.addView(Ui.text(activity, it, 12f, Ui.MUTED)) }
            row.addView(text, Ui.weighted())
            val cmp = Versions.compare(v.version, current)
            if (cmp == 0) {
                row.addView(Ui.text(activity, "installed ✓", 12f, Ui.GREEN, bold = true))
            } else {
                val label = if (cmp > 0) "Upgrade" else "Downgrade"
                row.addView(Ui.button(activity, label, filled = cmp > 0) { choose(v, cmp > 0) })
            }
            list.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun choose(v: ReleaseInfo, upgrade: Boolean) {
        status.text = "Reading $appName ${v.version}…"
        Updater.fetchVersionAsync(activity, appKey, v.tag) { update, error ->
            if (activity.isDestroyed) return@fetchVersionAsync
            if (update == null) { status.text = error.orEmpty(); return@fetchVersionAsync }
            status.text = ""
            if (upgrade) Updater.install(activity, appKey, appName, update, ::show)
            else confirmDowngrade(update)
        }
    }

    private fun confirmDowngrade(update: AppUpdate) {
        val body = Ui.text(
            activity,
            "Android only installs an older version after the current one is removed. Kavach will save " +
                "$appName ${update.version} to Downloads, then Android asks to uninstall " +
                "${Updater.currentVersion(activity)}; then open Downloads and tap the file to install it.\n\n$afterDowngrade",
            14f, Ui.INK
        ).apply { setPadding(0, Ui.dp(activity, 8), 0, 0) }
        Ui.sheet(activity, "Downgrade to ${update.version}?", body, "Download & continue") { dialog, _ ->
            dialog.dismiss()
            Updater.saveForDowngrade(activity, appKey, appName, update, ::show) { fileName -> uninstallStep(fileName) }
        }
    }

    private fun uninstallStep(fileName: String) {
        if (activity.isDestroyed) return
        show("Saved $fileName to Downloads.")
        val body = Ui.text(
            activity,
            "1. Tap \"Uninstall now\" and confirm.\n2. Open Files › Downloads and tap $fileName to install it.",
            14f, Ui.INK
        ).apply { setPadding(0, Ui.dp(activity, 8), 0, 0) }
        Ui.sheet(activity, "Saved $fileName", body, "Uninstall now") { dialog, _ ->
            dialog.dismiss()
            Updater.requestUninstall(activity, ::show)
        }
    }

    private fun show(text: String) {
        status.text = text
        status.visibility = View.VISIBLE
    }
}
