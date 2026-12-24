package com.krishna.kavach.kid

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.util.Log
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.kid.data.PairState
import com.krishna.kavach.kid.data.Permissions
import com.krishna.kavach.kid.sync.SentSmsSync
import com.krishna.kavach.kid.sync.SyncMode
import com.krishna.kavach.ui.AboutUs
import com.krishna.kavach.ui.Accordion
import com.krishna.kavach.ui.Ui
import com.krishna.kavach.update.UpdatePanel
import com.krishna.kavach.update.AutoUpdate
import com.krishna.kavach.update.UpdatePrefs
import com.krishna.kavach.update.VersionsPanel

/**
 * Kavach Kid Settings: Permissions check first (what makes Locate and sync
 * work), then Sync mode, Pairing and Updates; About Us last, always open.
 * One group open at a time.
 */
class SettingsActivity : AppCompatActivity() {

    private val repo = FirebaseRepo()
    private lateinit var accordion: Accordion
    private lateinit var permSection: Accordion.Section
    private lateinit var pairSection: Accordion.Section
    private lateinit var syncSection: Accordion.Section
    private lateinit var updates: UpdatePanel
    private lateinit var versions: VersionsPanel

    private val askPermissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            renderPermissions()
            if (result.values.any { !it }) openAppSettings()   // "Don't ask again": only Android Settings can change it
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = Ui.column(this).apply { setPadding(Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 12), Ui.dp(this@SettingsActivity, 16), Ui.dp(this@SettingsActivity, 32)) }
        setContentView(ScrollView(this).apply { addView(root) })

        root.addView(Ui.text(this, "←  Settings", 20f, Ui.BLUE, bold = true).apply {
            setPadding(0, Ui.dp(this@SettingsActivity, 8), 0, Ui.dp(this@SettingsActivity, 8))
            setOnClickListener { finish() }
        })

        accordion = Accordion(this, root)
        permSection = accordion.section(GROUP_PERMISSIONS, "Permissions check")
        syncSection = accordion.section(GROUP_SYNC, "Sync mode")
        pairSection = accordion.section(GROUP_PAIRING, "Pairing")
        val updSection = accordion.section(GROUP_UPDATES, "Updates")

        buildSync(syncSection.body)
        updates = UpdatePanel(this, updSection.body, MainActivity.APP_KEY, getString(R.string.app_name),
            buildLabel = BuildConfig.BUILD_LABEL,
            onAutoChanged = { auto -> versions.setVisible(!auto, loadNow = !auto) })
        versions = VersionsPanel(this, updSection.body, MainActivity.APP_KEY, getString(R.string.app_name),
            "Kavach Kid: pair again afterwards; the parent apps merge the old entry automatically.")
        // Updating or downgrading by hand is only for the unticked "Update automatically" box.
        versions.setVisible(!UpdatePrefs.isAuto(this))
        accordion.onOpen = { key -> if (key == GROUP_UPDATES && !UpdatePrefs.isAuto(this)) versions.load() }

        AboutUs.build(
            this, root, getString(R.string.app_name),
            AutoUpdate.shownVersion(BuildConfig.VERSION_NAME, BuildConfig.BUILD_LABEL), BuildConfig.VERSION_CODE, BuildConfig.RELEASE_DATE
        )

        accordion.open(savedInstanceState?.getString(KEY_OPEN) ?: intent.getStringExtra(EXTRA_OPEN))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_OPEN, accordion.openKey)
    }

    override fun onStart() {
        super.onStart()
        updates.onStart()
    }

    override fun onResume() {
        super.onResume()
        renderPermissions()   // the user may come back from Android Settings
        renderPairing()
    }

    // --- Permissions check ---

    private fun renderPermissions() {
        val items = Permissions.check(this)
        val need = Permissions.needAttention(items)
        permSection.setTitle(if (need == 0) "Permissions check · all allowed" else "Permissions check · $need to fix")
        val body = permSection.body
        body.removeAllViews()
        items.forEach { item ->
            val row = Ui.row(this).apply { setPadding(0, Ui.dp(this@SettingsActivity, 6), 0, Ui.dp(this@SettingsActivity, 6)) }
            val text = Ui.column(this)
            text.addView(Ui.text(this, item.label, 15f, Ui.INK, bold = true))
            if (item.hint.isNotEmpty() && !item.ok) text.addView(Ui.text(this, item.hint, 12f, Ui.MUTED))
            row.addView(text, Ui.weighted())
            if (item.ok) row.addView(Ui.text(this, "✓", 18f, Ui.GREEN, bold = true))
            else row.addView(Ui.button(this, "Fix", filled = true) { fix(item.key) })
            body.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    private fun fix(key: String) {
        when (key) {
            Permissions.SMS -> askPermissions.launch(arrayOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS))
            Permissions.CALLS -> askPermissions.launch(arrayOf(Manifest.permission.READ_CALL_LOG, Manifest.permission.READ_PHONE_STATE))
            Permissions.CONTACTS -> askPermissions.launch(arrayOf(Manifest.permission.READ_CONTACTS))
            Permissions.LOCATION ->
                if (!Permissions.foregroundLocation(this)) {
                    askPermissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Android shows its own page with "Allow all the time".
                    askPermissions.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                }
            Permissions.INSTALL -> open(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            Permissions.BATTERY -> open(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            Permissions.NOTIFICATIONS ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    !Permissions.granted(this, Manifest.permission.POST_NOTIFICATIONS)) {
                    askPermissions.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
                } else {
                    open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
                }
        }
    }

    private fun openAppSettings() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "Settings page not available: ${intent.action}", e)
            try { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            catch (e2: ActivityNotFoundException) { Log.e(TAG, "App settings not available", e2) }
        }
    }

    // --- Sync mode ---

    private fun buildSync(body: LinearLayout) {
        val group = RadioGroup(this)
        val realtime = RadioButton(this).apply { id = ViewGroup.generateViewId(); text = getString(R.string.sync_realtime) }
        val periodic = RadioButton(this).apply { id = ViewGroup.generateViewId(); text = getString(R.string.sync_periodic) }
        group.addView(realtime)
        group.addView(periodic)
        val hint = Ui.text(this, "", 13f, Ui.MUTED)
        fun render(mode: SyncMode) {
            hint.text = getString(if (mode == SyncMode.REALTIME) R.string.sync_hint_realtime else R.string.sync_hint_periodic)
            syncSection.setTitle("Sync mode · " + if (mode == SyncMode.REALTIME) "Real-time" else "No notification")
        }
        val saved = SyncMode.load(this)
        group.check(if (saved == SyncMode.REALTIME) realtime.id else periodic.id)
        render(saved)
        group.setOnCheckedChangeListener { _, id ->
            val mode = if (id == periodic.id) SyncMode.PERIODIC else SyncMode.REALTIME
            SyncMode.save(this, mode)
            SyncMode.apply(this)
            UpdatePrefs.setMayNotify(this, mode == SyncMode.REALTIME)   // "No notification" also silences update alerts
            render(mode)
        }
        body.addView(group)
        body.addView(hint)
    }

    // --- Pairing ---

    private fun renderPairing() {
        val body = pairSection.body
        body.removeAllViews()
        val uid = repo.uid()
        if (uid == null) {
            pairSection.setTitle("Pairing")
            body.addView(Ui.text(this, "Signing in… open this again in a moment.", 14f, Ui.MUTED))
            return
        }
        repo.isPaired(uid, onResult = { paired -> runOnUiThread { showPairing(paired) } },
            onError = { msg -> runOnUiThread { body.removeAllViews(); body.addView(Ui.text(this, msg, 14f, Ui.RED)) } })
    }

    private fun showPairing(paired: Boolean) {
        if (isDestroyed) return
        PairState.set(this, paired)
        val body = pairSection.body
        body.removeAllViews()
        pairSection.setTitle(if (paired) "Pairing · paired" else "Pairing · not paired")
        if (paired) {
            body.addView(Ui.text(this, "This phone is paired. Unpairing is done from the parent app (Settings › Children & devices › Remove).", 14f, Ui.INK))
            return
        }
        body.addView(Ui.text(this, "Enter the 6-character code shown in the parent app.", 14f, Ui.INK))
        val input = EditText(this).apply {
            hint = getString(R.string.pair_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            filters = arrayOf(InputFilter.LengthFilter(6), InputFilter.AllCaps())
        }
        body.addView(input)
        body.addView(Ui.button(this, getString(R.string.pair_button), filled = true) {
            val uid = repo.uid() ?: return@button toast("Signing in — try again in a moment")
            repo.pairWithCode(uid, input.text.toString().trim()) { ok ->
                runOnUiThread {
                    if (ok) {
                        SentSmsSync.resetForNewPairing(this)   // a new pairing never sends the gap
                        PairState.set(this, true)
                        SyncMode.apply(this)
                    }
                    toast(if (ok) "Paired" else "Could not pair with that code")
                    renderPairing()
                }
            }
        })
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val TAG = "KavachKidSettings"
        private const val KEY_OPEN = "open_group"
        const val EXTRA_OPEN = "open"
        const val GROUP_PERMISSIONS = "permissions"
        const val GROUP_SYNC = "sync"
        const val GROUP_PAIRING = "pairing"
        const val GROUP_UPDATES = "updates"
    }
}
