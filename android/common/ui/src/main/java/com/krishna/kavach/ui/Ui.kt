package com.krishna.kavach.ui

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.FrameLayout
import android.view.Window
import android.view.WindowManager

/** Shared look for the Kavach Android apps (built in code, so both apps use one copy). */
object Ui {
    val BLUE = Color.parseColor("#1A3E8C")
    val RED = Color.parseColor("#C00000")
    val GREEN = Color.parseColor("#0F6E56")
    val INK = Color.parseColor("#1A1A1A")
    val MUTED = Color.parseColor("#5F5E5A")
    val LINE = Color.parseColor("#E2E0DA")
    val TINT = Color.parseColor("#E8EDF7")

    /** Every sheet keeps 25% of the screen clear below it (project standard). */
    const val SHEET_CLEAR_PCT = 0.25f

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    fun text(c: Context, s: CharSequence, sp: Float = 14f, color: Int = INK, bold: Boolean = false): TextView =
        TextView(c).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    fun button(c: Context, label: String, filled: Boolean = false, onClick: () -> Unit): Button =
        Button(c).apply {
            text = label
            isAllCaps = false
            if (filled) {
                setTextColor(Color.WHITE)
                background = rounded(BLUE, BLUE, dp(c, 8).toFloat())
            }
            setOnClickListener { onClick() }
        }

    fun rounded(fill: Int, stroke: Int, radius: Float, strokeWidth: Int = 2): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radius
            setStroke(strokeWidth, stroke)
        }

    fun column(c: Context): LinearLayout = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }

    fun row(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun avatar(c: Context, letters: String, color: Int = BLUE): TextView = TextView(c).apply {
        text = letters
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setTypeface(typeface, Typeface.BOLD)
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        layoutParams = LinearLayout.LayoutParams(dp(c, 34), dp(c, 34)).apply { marginEnd = dp(c, 10) }
    }

    fun weighted(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

    /**
     * A bottom sheet: [content] above a shared Cancel / action row, with 25% of the
     * screen height (or the navigation bar + 24 dp, if larger) left clear below.
     */
    fun sheet(
        activity: Activity,
        title: String,
        content: View?,
        action: String,
        danger: Boolean = false,
        onAction: (Dialog, Button) -> Unit
    ): Dialog {
        val d = Dialog(activity)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val body = column(activity).apply {
            val p = dp(activity, 16)
            setPadding(p, p, p, p)
            background = rounded(Color.WHITE, Color.WHITE, dp(activity, 14).toFloat(), 0)
        }
        body.addView(text(activity, title, 17f, if (danger) RED else BLUE, bold = true))
        content?.let { body.addView(it) }
        val actions = row(activity).apply { setPadding(0, dp(activity, 12), 0, 0) }
        val cancel = button(activity, "Cancel") { d.dismiss() }
        val go = button(activity, action, filled = true) {}
        if (danger) go.background = rounded(RED, RED, dp(activity, 8).toFloat())
        go.setOnClickListener { onAction(d, go) }
        actions.addView(cancel, LinearLayout.LayoutParams(0, dp(activity, 50), 1f).apply { marginEnd = dp(activity, 8) })
        actions.addView(go, LinearLayout.LayoutParams(0, dp(activity, 50), 1f))
        body.addView(actions)
        val frame = FrameLayout(activity)
        frame.addView(body)
        d.setContentView(frame)
        d.window?.let { w ->
            w.setBackgroundDrawableResource(android.R.color.transparent)
            w.setGravity(Gravity.BOTTOM)
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            val screen = activity.resources.displayMetrics.heightPixels
            val nav = activity.window.decorView.rootWindowInsets?.stableInsetBottom ?: 0
            val clear = maxOf((screen * SHEET_CLEAR_PCT).toInt(), nav + dp(activity, 24))
            frame.setPadding(dp(activity, 12), 0, dp(activity, 12), clear)
        }
        d.show()
        return d
    }
}

/**
 * Settings groups: named, all folded, only one open at a time. Sections are
 * added in order; About Us is added separately (always open, last).
 */
class Accordion(private val context: Context, private val container: LinearLayout) {

    inner class Section(val key: String, title: String) {
        val header: TextView = Ui.text(context, title, 15f, Ui.INK, bold = true)
        val body: LinearLayout = Ui.column(context)
        private var titleText = title

        fun setTitle(t: String) { titleText = t; render() }
        fun render() { header.text = titleText + if (openKey == key) "  ▾" else "  ▸" ; body.visibility = if (openKey == key) View.VISIBLE else View.GONE }
    }

    private val sections = mutableListOf<Section>()
    var openKey: String? = null
        private set
    var onOpen: ((String) -> Unit)? = null

    fun section(key: String, title: String): Section {
        val s = Section(key, title)
        val box = Ui.column(context).apply {
            background = Ui.rounded(Color.WHITE, Ui.LINE, Ui.dp(context, 10).toFloat())
            val p = Ui.dp(context, 12)
            setPadding(p, Ui.dp(context, 4), p, Ui.dp(context, 4))
        }
        s.header.setPadding(0, Ui.dp(context, 10), 0, Ui.dp(context, 10))
        s.header.setOnClickListener { open(if (openKey == key) null else key) }
        s.body.setPadding(0, 0, 0, Ui.dp(context, 10))
        box.addView(s.header)
        box.addView(s.body)
        container.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Ui.dp(context, 8)
        })
        sections += s
        s.render()
        return s
    }

    fun open(key: String?) {
        openKey = key
        sections.forEach { it.render() }
        key?.let { onOpen?.invoke(it) }
    }
}
