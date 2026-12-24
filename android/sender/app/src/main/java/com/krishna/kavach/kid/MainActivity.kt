package com.krishna.kavach.kid

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.krishna.kavach.kid.capture.BatteryReader
import com.krishna.kavach.kid.capture.BatteryReceiver
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.kid.data.PairState
import com.krishna.kavach.kid.databinding.ActivityMainBinding
import com.krishna.kavach.kid.location.LocateResponder
import com.krishna.kavach.kid.sync.SentSmsSync
import com.krishna.kavach.kid.sync.SyncMode
import com.krishna.kavach.update.AutoUpdate
import com.krishna.kavach.update.UpdatePrefs
import com.krishna.kavach.update.Updater

/**
 * Discreet home screen: it looks like a plain "Device Services" system utility —
 * no mention of monitoring, a parent, SMS, calls or location, and (with the
 * default No-notification sync mode) no permanent notification. The parent
 * reaches pairing, permissions, sync mode, updates and About Us by
 * long-pressing the screen (hidden entry to Settings).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val repo = FirebaseRepo()
    private var batteryReceiver: BatteryReceiver? = null

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // A test build shows its full name (1.24.0-beta.95), as Settings > Updates does; a release its number.
        binding.versionText.text = AutoUpdate.shownVersion(BuildConfig.VERSION_NAME, BuildConfig.BUILD_LABEL)

        // Hidden entry: long-press anywhere opens Settings (pairing, permissions, …).
        binding.content.setOnLongClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
            true
        }

        if (savedInstanceState == null) requestPermissions()
        startSignIn()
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
                    if (s.level >= 0) repo.updateBattery(uid, s.level, s.charging, UpdatePrefs.lastUpdate(this)?.third)
                }
                refreshStatus(uid)
                SyncMode.apply(this)
                LocateResponder.checkOnce(this)
            },
            onError = ::showError
        )
    }

    override fun onStart() {
        super.onStart()
        batteryReceiver = BatteryReceiver.register(this)
        SyncMode.apply(this)
        UpdatePrefs.setMayNotify(this, SyncMode.load(this) == SyncMode.REALTIME)
        Updater.schedule(this, APP_KEY, getString(R.string.app_name))
        if (SentSmsSync.hasPermission(this)) {
            Thread { runCatching { SentSmsSync.run(this) } }.start()
        }
        repo.uid()?.let(::refreshStatus)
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

    /** Neutral status — the same wording whether paired or not, so nothing is revealed. */
    private fun renderStatus(paired: Boolean) {
        binding.statusText.text = getString(R.string.svc_running)
        binding.statusText.setTextColor(ContextCompat.getColor(this, R.color.kavach_muted))
        binding.statusDetail.text = getString(if (paired) R.string.svc_detail_ok else R.string.svc_detail_setup)
    }

    /** A backend failure stays quiet on screen (a toast only), to avoid revealing the app. */
    private fun showError(message: String) = runOnUiThread {
        Log.e(TAG, message)
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun requestPermissions() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.READ_SMS,
            Manifest.permission.READ_CALL_LOG,
            Manifest.permission.READ_PHONE_STATE,
            Manifest.permission.READ_CONTACTS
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
