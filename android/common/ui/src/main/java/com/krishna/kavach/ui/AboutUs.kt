package com.krishna.kavach.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** The mail "Send" builds (pure, unit-tested). Never personal data. */
object AboutMail {
    const val EMAIL = "kri.subsc@gmail.com"
    const val LINKEDIN = "https://www.linkedin.com/in/krishnabhunia/"
    const val FACEBOOK = "https://www.facebook.com/kdbhunia/"
    val TYPES = listOf("Suggestion", "Feedback", "Bug", "Error")

    fun subject(appName: String, version: String, type: String): String =
        "[$appName $version] ${if (type in TYPES) type else "Feedback"}"

    fun body(
        appName: String, version: String, versionCode: Int, type: String,
        whenText: String, device: String, android: String, locale: String
    ): String = listOf(
        "", "", "",
        "----- please keep this line and the details below -----",
        "App: $appName",
        "Version: $version ($versionCode)",
        "Report type: ${if (type in TYPES) type else "Feedback"}",
        "Date-time: $whenText",
        "Device: $device",
        "Android: $android",
        "Locale: $locale",
        "If it helps, attach a screenshot."
    ).joinToString("\n")

    fun whenText(now: Date, tz: TimeZone): String =
        SimpleDateFormat("dd-MMM-yyyy HH:mm", Locale.ENGLISH).apply { timeZone = tz }.format(now) + " " + tz.id
}

/**
 * About Us, ultra-compact-B: tinted strip, identity row with LinkedIn and
 * Facebook, report-type chips + Send, and the two-line footer
 * (app · version / Released on dd-MMM-yyyy). Never collapsible, always last.
 */
object AboutUs {

    private const val TAG = "KavachAbout"

    fun build(
        activity: Activity, container: ViewGroup, appName: String,
        version: String, versionCode: Int, releaseDate: String
    ) {
        val c = activity
        val box = Ui.column(c).apply { background = Ui.rounded(Color.WHITE, Ui.LINE, Ui.dp(c, 10).toFloat()) }
        box.addView(Ui.text(c, "About Us", 14f, Ui.BLUE, bold = true).apply {
            setBackgroundColor(Ui.TINT)
            setPadding(Ui.dp(c, 12), Ui.dp(c, 8), Ui.dp(c, 12), Ui.dp(c, 8))
            minHeight = Ui.dp(c, 34)
        })
        val id = Ui.row(c).apply { setPadding(Ui.dp(c, 12), Ui.dp(c, 10), Ui.dp(c, 12), Ui.dp(c, 6)) }
        id.addView(Ui.avatar(c, "KB"))
        val names = Ui.column(c)
        names.addView(Ui.text(c, "Krishna Dipayan Bhunia", 15f, Ui.INK, bold = true))
        names.addView(Ui.text(c, "Developer", 12f, Ui.MUTED))
        id.addView(names, Ui.weighted())
        id.addView(roundLink(activity, "in", AboutMail.LINKEDIN))
        id.addView(roundLink(activity, "f", AboutMail.FACEBOOK))
        box.addView(id)

        var type = "Feedback"
        val chips = Ui.row(c).apply { setPadding(Ui.dp(c, 8), 0, Ui.dp(c, 8), 0) }
        val chipViews = mutableListOf<TextView>()
        fun paint() = chipViews.forEach { v ->
            val on = v.text == type
            v.setTextColor(if (on) Color.WHITE else Ui.INK)
            v.background = Ui.rounded(if (on) Ui.BLUE else Color.WHITE, if (on) Ui.BLUE else Ui.LINE, Ui.dp(c, 14).toFloat())
        }
        AboutMail.TYPES.forEach { t ->
            val v = chip(activity, t) { type = t; paint() }
            chipViews += v
            chips.addView(v)
        }
        chips.addView(chip(activity, "✉ Send") { send(activity, appName, version, versionCode, type) }.apply {
            setTextColor(Color.WHITE)
            background = Ui.rounded(Ui.BLUE, Ui.BLUE, Ui.dp(c, 14).toFloat())
        })
        paint()
        box.addView(chips)
        box.addView(Ui.text(c, "✉ opens your mail app · ${AboutMail.EMAIL}", 11f, Ui.MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(c, 6), 0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val foot = Ui.column(c).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, Ui.dp(c, 8), 0, Ui.dp(c, 12))
        }
        // VB1 (1.24.0): the version is no longer shown here; Settings > Updates is the place for it.
        // [version] still goes into the feedback mail, so a report names the exact build.
        if (releaseDate.isNotBlank()) foot.addView(Ui.text(c, "Released on $releaseDate", 12f, Ui.MUTED))
        box.addView(foot, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        container.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(c, 14)
        })
    }

    private fun chip(a: Activity, label: String, onClick: () -> Unit) = Ui.text(a, label, 12f).apply {
        setPadding(Ui.dp(a, 10), Ui.dp(a, 4), Ui.dp(a, 10), Ui.dp(a, 4))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = Ui.dp(a, 4)
        }
        setOnClickListener { onClick() }
    }

    private fun roundLink(a: Activity, label: String, url: String) = Ui.text(a, label, 13f, Ui.BLUE, bold = true).apply {
        gravity = Gravity.CENTER
        background = Ui.rounded(Color.WHITE, Ui.BLUE, Ui.dp(a, 15).toFloat())
        layoutParams = LinearLayout.LayoutParams(Ui.dp(a, 30), Ui.dp(a, 30)).apply { marginStart = Ui.dp(a, 6) }
        setOnClickListener { open(a, Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    private fun send(a: Activity, appName: String, version: String, versionCode: Int, type: String) {
        val body = AboutMail.body(
            appName, version, versionCode, type,
            AboutMail.whenText(Date(), TimeZone.getDefault()),
            "${Build.MANUFACTURER} ${Build.MODEL}",
            "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            Locale.getDefault().toLanguageTag()
        )
        val uri = Uri.parse(
            "mailto:${AboutMail.EMAIL}?subject=" + Uri.encode(AboutMail.subject(appName, version, type)) +
                "&body=" + Uri.encode(body)
        )
        open(a, Intent(Intent.ACTION_SENDTO, uri))
    }

    private fun open(a: Activity, intent: Intent) {
        try {
            a.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "No app to open ${intent.data?.scheme}", e)
            Toast.makeText(a, "No app can open this. Email: ${AboutMail.EMAIL}", Toast.LENGTH_LONG).show()
        }
    }
}
