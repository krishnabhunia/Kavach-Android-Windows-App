package com.krishna.kavach.family

import android.content.Intent
import android.os.Bundle
import android.graphics.Typeface
import android.text.InputFilter
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.widget.TextView
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.AdapterView
import android.view.View
import android.text.Editable
import android.text.TextWatcher
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.firestore.ListenerRegistration
import com.krishna.kavach.family.alerts.AlertWorker
import com.krishna.kavach.family.data.Accounts
import com.krishna.kavach.family.data.ChildDevice
import com.krishna.kavach.family.data.DeviceNames
import com.krishna.kavach.family.data.FamilyPrefs
import com.krishna.kavach.family.data.FamilyRepo
import com.krishna.kavach.family.data.FamilyText
import com.krishna.kavach.family.data.PairingCode
import com.krishna.kavach.ui.AboutUs
import com.krishna.kavach.ui.Accordion
import com.krishna.kavach.ui.Ui
import com.krishna.kavach.update.AutoUpdate
import com.krishna.kavach.update.UpdatePanel
import com.krishna.kavach.update.UpdatePrefs
import com.krishna.kavach.update.UpdateText
import com.krishna.kavach.update.VersionsPanel

/**
 * Kavach Family Settings: Accounts, Children & devices (pair, rename, remove),
 * Notifications, SMS & history, Updates; About Us last, always open.
 * One group open at a time. Sign out is only here.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var accordion: Accordion
    private lateinit var accountsSection: Accordion.Section
    private lateinit var childrenSection: Accordion.Section
    private lateinit var updates: UpdatePanel
    private lateinit var versions: VersionsPanel
    private var repo: FamilyRepo? = null
    private var devicesReg: ListenerRegistration? = null
    private var devices: List<ChildDevice> = emptyList()
    private val childList by lazy { Ui.column(this) }
    private val pairCodeText by lazy { Ui.text(this, "", 15f, Ui.INK).apply { setTextIsSelectable(true) } }
    private var activeCode: String? = null
    private var pairedCountAtCode = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Accounts.ensure(this)
        val root = Ui.column(this).apply { setPadding(dp(16), dp(12), dp(16), dp(32)) }
        setContentView(ScrollView(this).apply { addView(root) })
        root.addView(Ui.text(this, "←  Settings", 20f, Ui.BLUE, bold = true).apply {
            setPadding(0, dp(8), 0, dp(8))
            setOnClickListener { finish() }
        })

        accordion = Accordion(this, root)
        accountsSection = accordion.section(GROUP_ACCOUNTS, "Accounts")
        childrenSection = accordion.section(GROUP_CHILDREN, "Children & devices")
        val notif = accordion.section(GROUP_NOTIFICATIONS, "Notifications")
        val sms = accordion.section(GROUP_SMS, "SMS & history")
        val upd = accordion.section(GROUP_UPDATES, "Updates")

        buildChildren(childrenSection.body)
        buildNotifications(notif.body)
        buildSms(sms.body)
        updates = UpdatePanel(this, upd.body, MainActivity.APP_KEY, getString(R.string.app_name),
            buildLabel = BuildConfig.BUILD_LABEL, waitWhileOnScreen = true,
            onAutoChanged = { auto -> versions.setVisible(!auto, loadNow = !auto) })
        versions = VersionsPanel(this, upd.body, MainActivity.APP_KEY, getString(R.string.app_name),
            "Kavach Family: sign in again afterwards — the history is safe in the cloud.")
        // Updating or downgrading by hand is only for the unticked "Update automatically" box.
        versions.setVisible(!UpdatePrefs.isAuto(this))
        accordion.onOpen = { key -> if (key == GROUP_UPDATES && !UpdatePrefs.isAuto(this)) versions.load() }

        AboutUs.build(this, root, getString(R.string.app_name), BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE, BuildConfig.RELEASE_DATE)

        savedInstanceState?.let {
            activeCode = it.getString(KEY_CODE)
            pairedCountAtCode = it.getInt(KEY_PAIRED_COUNT)
        }
        accordion.open(savedInstanceState?.getString(KEY_OPEN) ?: intent.getStringExtra(EXTRA_OPEN))
    }

    private fun dp(v: Int) = Ui.dp(this, v)

    override fun onStart() {
        super.onStart()
        updates.onStart()
        renderAccounts()
        val key = Accounts.activeKey(this)
        if (key != repo?.accountKey) {
            devicesReg?.remove()
            repo = key?.let { FamilyRepo(it) }
            devicesReg = repo?.listenDevices(::onDevices) { msg -> showChildMessage(msg) }
        }
        renderPairCode()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_OPEN, accordion.openKey)
        outState.putString(KEY_CODE, activeCode)
        outState.putInt(KEY_PAIRED_COUNT, pairedCountAtCode)
    }

    override fun onDestroy() {
        devicesReg?.remove()
        // A code nobody used is retired when Settings closes (unless only rotating).
        if (isFinishing) activeCode?.let { repo?.deletePairingCode(it) }
        super.onDestroy()
    }

    // --- Accounts ---

    private fun renderAccounts() {
        val accounts = Accounts.list(this)
        val active = Accounts.activeKey(this)
        accountsSection.setTitle("Accounts · ${accounts.size} signed in")
        val body = accountsSection.body
        body.removeAllViews()
        accounts.forEach { a ->
            val row = Ui.row(this).apply { setPadding(0, dp(6), 0, dp(6)) }
            row.addView(Ui.avatar(this, a.email.take(1).uppercase().ifBlank { "?" }))
            val text = Ui.column(this)
            text.addView(Ui.text(this, a.email.ifBlank { a.uid }, 14f, Ui.INK, bold = true))
            text.addView(Ui.text(this, if (a.key == active) "Email · ✓ active" else "Email", 12f, if (a.key == active) Ui.GREEN else Ui.MUTED))
            row.addView(text, Ui.weighted())
            if (a.key != active) row.addView(Ui.button(this, "Switch") {
                Accounts.setActive(this, a.key)
                finish()   // the main screen shows the switched account
            })
            row.addView(Ui.button(this, "Sign out") { confirmSignOut(a.key, a.email) })
            body.addView(row, matchWidth())
        }
        body.addView(Ui.button(this, "＋ Add account (email)", filled = true) {
            startActivity(Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_ADD_ACCOUNT, true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            finish()
        })
        body.addView(Ui.text(this, "Sign out is per account. Alerts arrive for every signed-in account.", 12f, Ui.MUTED))
    }

    private fun confirmSignOut(key: String, email: String) {
        val body = Ui.text(this, "Stops alerts for this account on this phone. You can sign in again any time.", 14f, Ui.INK)
            .apply { setPadding(0, dp(8), 0, 0) }
        Ui.sheet(this, "Sign out $email?", body, "Sign out") { dialog, _ ->
            dialog.dismiss()
            if (key == repo?.accountKey) {
                activeCode?.let { repo?.deletePairingCode(it) }
                activeCode = null
                devicesReg?.remove(); devicesReg = null; repo = null
            }
            Accounts.signOut(this, key)
            if (Accounts.list(this).isEmpty()) finish() else onStart()
        }
    }

    // --- Children & devices ---

    private fun buildChildren(body: LinearLayout) {
        body.addView(childList)
        body.addView(Ui.button(this, "Pair a child phone", filled = true) { newPairingCode(1) })
        body.addView(pairCodeText)
    }

    private fun onDevices(list: List<ChildDevice>) {
        val code = activeCode
        if (code != null && list.size > pairedCountAtCode) {
            // A new child used the code: retire it so it cannot bind another device.
            repo?.deletePairingCode(code)
            activeCode = null
            pairCodeText.text = getString(R.string.pair_done)
        }
        devices = list
        renderChildren()
    }

    /** "Kavach Kid 1.23.0 · Release · up to date": the status in green, "behind …" and Beta in red. */
    private fun kidVersionLine(d: ChildDevice, newest: String?): TextView {
        val base = FamilyText.kidVersion(d.appVersion, d.appBuild, d.appChannel)
        val status = FamilyText.kidStatus(d.appVersion, d.appBuild, d.appChannel, newest)
        val line = SpannableStringBuilder(base)
        if (base.endsWith("Beta")) {
            line.setSpan(ForegroundColorSpan(Ui.RED), base.length - 4, base.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        if (status.isNotEmpty()) {
            line.append(" · ")
            val from = line.length
            line.append(status)
            line.setSpan(ForegroundColorSpan(if (status == "up to date") Ui.GREEN else Ui.RED), from, line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            line.setSpan(StyleSpan(Typeface.BOLD), from, line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return Ui.text(this, line, 13f, Ui.INK)
    }

    private fun renderChildren() {
        childrenSection.setTitle("Children & devices · ${devices.size}")
        childList.removeAllViews()
        if (devices.isEmpty()) {
            childList.addView(Ui.text(this, "No child phone paired yet.", 14f, Ui.MUTED))
            return
        }
        val now = System.currentTimeMillis()
        // A beta build of this app does not prove that its version was released.
        val ownRelease = BuildConfig.VERSION_NAME.takeIf { AutoUpdate.channel(BuildConfig.BUILD_LABEL) == "Release" }
        val newest = FamilyText.newestKnown(ownRelease, UpdatePrefs.latestVersion(this))
        devices.forEach { d ->
            val row = Ui.row(this).apply { setPadding(0, dp(6), 0, dp(6)) }
            row.addView(Ui.avatar(this, d.name.take(1).uppercase()))
            val text = Ui.column(this)
            text.addView(Ui.text(this, if (d.name != d.model) "${d.name} — ${d.model}" else d.name, 14f, Ui.INK, bold = true))
            text.addView(Ui.text(this, "Seen ${FamilyText.ago(d.lastSeen, now)} · ${FamilyText.battery(d.batteryLevel, d.charging)}", 12f, Ui.MUTED))
            text.addView(kidVersionLine(d, newest))
            FamilyText.kidDetail(d.appVersionCode, d.appBuiltOn, d.appUpdatedAt?.let { UpdateText.stamp(it) })
                .takeIf { it.isNotEmpty() }?.let { text.addView(Ui.text(this, it, 12f, Ui.MUTED)) }
            row.addView(text, Ui.weighted())
            val more = Ui.text(this, "⋮", 22f, Ui.INK).apply { setPadding(dp(12), dp(4), dp(8), dp(4)) }
            more.setOnClickListener {
                PopupMenu(this, more).apply {
                    menu.add(0, 1, 0, "Rename")
                    menu.add(0, 2, 1, "Remove")
                    setOnMenuItemClickListener { item -> if (item.itemId == 1) rename(d) else remove(d); true }
                }.show()
            }
            row.addView(more)
            childList.addView(row, matchWidth())
        }
    }

    private fun showChildMessage(msg: String) {
        childList.removeAllViews()
        childList.addView(Ui.text(this, msg, 14f, Ui.RED))
    }

    private fun rename(d: ChildDevice) {
        val input = EditText(this).apply {
            setText(d.name)
            filters = arrayOf(InputFilter.LengthFilter(40))
            setSelectAllOnFocus(true)
        }
        val msg = Ui.text(this, "", 12f, Ui.RED)
        val box = Ui.column(this).apply { addView(input); addView(msg) }
        Ui.sheet(this, "Rename ${d.name}", box, "Save") { dialog, button ->
            button.isEnabled = false
            repo?.renameDevice(d.childId, input.text.toString()) { err ->
                if (err == null) dialog.dismiss() else { msg.text = err; button.isEnabled = true }
            }
        }
    }

    private fun remove(d: ChildDevice) {
        val model = if (d.name != d.model) " (${d.model})" else ""
        val box = Ui.column(this)
        box.addView(Ui.text(this,
            "Deletes this phone's SMS, calls and locations from Kavach on every parent device. Kavach Kid on that phone " +
                "shows \"Not paired\" and stops reporting. To monitor it again, pair it again.", 14f, Ui.INK)
            .apply { setPadding(0, dp(8), 0, dp(8)) })
        box.addView(Ui.text(this, "Type the phone's name \"${d.name}\" to confirm", 12f, Ui.MUTED))
        val input = EditText(this).apply { isSingleLine = true }
        box.addView(input)
        val status = Ui.text(this, "", 12f, Ui.MUTED)
        box.addView(status)
        val dialog = Ui.sheet(this, "Remove ${d.name}$model?", box, "Remove", danger = true) { dialog, button ->
            if (!DeviceNames.isRemoveConfirmed(input.text.toString(), d.name)) return@sheet
            button.isEnabled = false
            dialog.setCancelable(false)
            status.text = "Removing…"
            repo?.removeDevice(d.childId) { err ->
                if (err == null) dialog.dismiss()
                else { status.text = err; status.setTextColor(Ui.RED); button.isEnabled = true; dialog.setCancelable(true) }
            }
        }
        val removeButton = findRemoveButton(dialog)
        removeButton?.isEnabled = false
        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) { removeButton?.isEnabled = DeviceNames.isRemoveConfirmed(s?.toString(), d.name) }
        })
    }

    /** The sheet's action button (last button in its action row). */
    private fun findRemoveButton(dialog: android.app.Dialog): android.widget.Button? {
        fun walk(v: View): android.widget.Button? {
            if (v is android.widget.Button && v.text == "Remove") return v
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))?.let { return it }
            return null
        }
        return dialog.window?.decorView?.let(::walk)
    }

    private fun newPairingCode(attempt: Int) {
        val r = repo ?: return
        if (attempt == 1) activeCode?.let { r.deletePairingCode(it) }
        val code = PairingCode.generate()
        activeCode = code
        pairedCountAtCode = devices.size
        pairCodeText.text = "Creating a code…"
        r.writePairingCode(this, code,
            onOk = { renderPairCode() },
            onError = { taken, msg ->
                if (taken && attempt < FamilyRepo.MAX_CODE_ATTEMPTS) newPairingCode(attempt + 1)
                else { activeCode = null; pairCodeText.text = msg; pairCodeText.setTextColor(Ui.RED) }
            })
    }

    private fun renderPairCode() {
        val code = activeCode
        pairCodeText.setTextColor(Ui.INK)
        if (code != null) pairCodeText.text = getString(R.string.pair_code_shown, code)
    }

    // --- Notifications ---

    private fun buildNotifications(body: LinearLayout) {
        listOf(
            FamilyPrefs.ALERT_SMS to "New SMS",
            FamilyPrefs.ALERT_MISSED to "Missed / rejected call",
            FamilyPrefs.ALERT_BATTERY to "Child battery below 15%",
            FamilyPrefs.ALERT_SILENT to "Child phone silent for 24 h"
        ).forEach { (key, label) ->
            body.addView(CheckBox(this).apply {
                text = label
                isChecked = FamilyPrefs.alert(this@SettingsActivity, key)
                setOnCheckedChangeListener { _, on ->
                    FamilyPrefs.setAlert(this@SettingsActivity, key, on)
                    AlertWorker.schedule(this@SettingsActivity)
                }
            })
        }
        body.addView(Ui.text(this, "Checked every 15 minutes for all signed-in accounts (Android's shortest background interval).", 12f, Ui.MUTED))
    }

    // --- SMS & history ---

    private fun buildSms(body: LinearLayout) {
        body.addView(Ui.text(this, "Open SMS as", 14f, Ui.INK, bold = true))
        val group = RadioGroup(this)
        val threads = RadioButton(this).apply { id = View.generateViewId(); text = getString(R.string.sms_mode_threads) }
        val all = RadioButton(this).apply { id = View.generateViewId(); text = getString(R.string.sms_mode_all) }
        group.addView(threads); group.addView(all)
        group.check(if (FamilyPrefs.threadsByDefault(this)) threads.id else all.id)
        group.setOnCheckedChangeListener { _, id -> FamilyPrefs.setThreadsByDefault(this, id == threads.id) }
        body.addView(group)
        body.addView(Ui.text(this, "Show last messages loaded per child", 14f, Ui.INK, bold = true))
        val spinner = Spinner(this)
        val values = FamilyPrefs.SMS_LIMITS
        spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, values.map { it.toString() })
        spinner.setSelection(values.indexOf(FamilyPrefs.smsLimit(this)).coerceAtLeast(0))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = FamilyPrefs.setSmsLimit(this@SettingsActivity, values[pos])
            override fun onNothingSelected(p: AdapterView<*>?) = Unit
        }
        body.addView(spinner)
        body.addView(Ui.text(this, "Applies the next time a child is opened.", 12f, Ui.MUTED))
    }

    private fun matchWidth() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    companion object {
        private const val KEY_OPEN = "open_group"
        private const val KEY_CODE = "active_pairing_code"
        private const val KEY_PAIRED_COUNT = "paired_count_at_code"
        const val EXTRA_OPEN = "open"
        const val GROUP_ACCOUNTS = "accounts"
        const val GROUP_CHILDREN = "children"
        const val GROUP_NOTIFICATIONS = "notifications"
        const val GROUP_SMS = "sms"
        const val GROUP_UPDATES = "updates"
    }
}
