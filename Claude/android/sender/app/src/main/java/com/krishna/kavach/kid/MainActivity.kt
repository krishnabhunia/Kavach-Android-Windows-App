package com.krishna.kavach.kid

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.krishna.kavach.kid.capture.BatteryReader
import com.krishna.kavach.kid.capture.BatteryReceiver
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.kid.data.PairState
import com.krishna.kavach.kid.data.Permissions
import com.krishna.kavach.kid.databinding.ActivityMainBinding
import com.krishna.kavach.kid.location.LocateResponder
import com.krishna.kavach.kid.sync.SentSmsSync
import com.krishna.kavach.kid.sync.SyncMode
import com.krishna.kavach.update.UpdatePrefs
import com.krishna.kavach.update.Updater

/**
 * Kavach Kid main screen: status only (paired or not, what is shared), the
 * consent notice and a permissions summary. Everything else is in Settings (⚙).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val repo = FirebaseRepo()
    private var batteryReceiver: BatteryReceiver? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { renderPermissions() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (savedInstanceState == null) requestPermissions()
        startSignIn()
        binding.settingsButton.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        binding.openPairButton.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_OPEN, SettingsActivity.GROUP_PAIRING))
        }
        binding.permSummary.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_OPEN, SettingsActivity.GROUP_PERMISSIONS))
        }
    }

    private fun startSignIn() {
        repo.ensureSignedIn(
            onReady = { uid ->
                repo.ensureDeviceDoc(uid, PairState.androidId(this), onError = ::showError)
                FirebaseMessaging.getInstance().token
                    .addOnSuccessListener { token -> repo.updateFcmToken(uid, token) }
                    .addOnFailureListener { e -> Log.e(TAG, "FCM token fetch failed", e) }
                // Push an initial battery snapshot so the parent sees it without a plug event.
                BatteryReader.read(this)?.let { s ->
                    if (s.level >= 0) repo.updateBattery(uid, s.level, s.charging)
                }
                refreshStatus(uid)
                // Signed in now: let the real-time service attach its listeners.
                SyncMode.apply(this)
                // Answer any "Locate now" that waited while the phone was idle.
                LocateResponder.checkOnce(this)
            },
            onError = ::showError
        )
    }

    override fun onStart() {
        super.onStart()
        // Plug/unplug can't be caught in the manifest on Android 8+, so register live.
        batteryReceiver = BatteryReceiver.register(this)
        // Start/stop the chosen sync mode, and catch up on sent SMS in the background.
        SyncMode.apply(this)
        UpdatePrefs.setMayNotify(this, SyncMode.load(this) == SyncMode.REALTIME)
        Updater.schedule(this, APP_KEY, getString(R.string.app_name))
        if (SentSmsSync.hasPermission(this)) {
            Thread { runCatching { SentSmsSync.run(this) } }.start()
        }
        repo.uid()?.let(::refreshStatus)
        renderPermissions()
    }

    override fun onStop() {
        super.onStop()
        batteryReceiver?.let {
            runCatching { unregisterReceiver(it) }
            batteryReceiver = null
        }
    }

    private fun refreshStatus(uid: String) {
        repo.isPaired(
            uid,
            onResult = { paired ->
                PairState.set(this, paired)
                runOnUiThread { renderStatus(paired) }
            },
            onError = ::showError
        )
    }

    private fun renderStatus(paired: Boolean) {
        binding.statusText.text = getString(if (paired) R.string.status_active else R.string.status_unpaired)
        binding.statusText.setTextColor(ContextCompat.getColor(this, if (paired) R.color.kavach_green else R.color.kavach_muted))
        binding.statusDetail.text = getString(
            when {
                !paired -> R.string.detail_unpaired
                SyncMode.load(this) == SyncMode.REALTIME -> R.string.detail_active_realtime
                else -> R.string.detail_active_periodic
            }
        )
        binding.openPairButton.visibility = if (paired) View.GONE else View.VISIBLE
    }

    private fun renderPermissions() {
        val need = Permissions.needAttention(Permissions.check(this))
        binding.permSummary.text = if (need == 0) getString(R.string.perm_all_ok) else getString(R.string.perm_need, need)
        binding.permSummary.setTextColor(ContextCompat.getColor(this, if (need == 0) R.color.kavach_green else R.color.kavach_error))
    }

    /** Shows a backend failure on screen instead of failing silently. */
    private fun showError(message: String) = runOnUiThread {
        binding.statusText.text = message
        binding.statusText.setTextColor(ContextCompat.getColor(this, R.color.kavach_error))
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun requestPermissions() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    companion object {
        private const val TAG = "KavachMain"
        const val APP_KEY = "KavachKid"   // name in the update feed (latest.json)
    }
}
