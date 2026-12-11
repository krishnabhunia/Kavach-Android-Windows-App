package com.krishna.kavach.kid

import android.Manifest
import android.os.Build
import android.provider.Settings
import android.widget.RadioGroup
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import android.annotation.SuppressLint
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.krishna.kavach.kid.capture.BatteryReader
import com.krishna.kavach.kid.capture.BatteryReceiver
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.kid.sync.SentSmsSync
import com.krishna.kavach.kid.sync.SyncMode
import com.krishna.kavach.kid.databinding.ActivityMainBinding
import com.krishna.kavach.update.UpdatePanel
import com.krishna.kavach.update.UpdatePrefs

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val repo = FirebaseRepo()
    private var batteryReceiver: BatteryReceiver? = null
    private lateinit var updates: UpdatePanel

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        requestPermissions()
        startSignIn()
        setupSyncModeUi()
        updates = UpdatePanel(this, binding.updatesContainer, APP_KEY, getString(R.string.app_name))

        binding.pairButton.setOnClickListener {
            val code = binding.codeInput.text.toString().trim()
            val uid = repo.uid()
            if (uid == null) {
                // Sign-in never completed (or failed) — retry and surface any error.
                startSignIn()
                toast("Signing in — try again in a moment")
                return@setOnClickListener
            }
            repo.pairWithCode(uid, code) { ok ->
                runOnUiThread {
                    toast(if (ok) "Paired" else "Could not pair with that code")
                    refreshStatus(uid)
                }
            }
        }
    }

    private fun startSignIn() {
        repo.ensureSignedIn(
            onReady = { uid ->
                repo.ensureDeviceDoc(uid, androidId(), onError = ::showError)
                FirebaseMessaging.getInstance().token
                    .addOnSuccessListener { token -> repo.updateFcmToken(uid, token) }
                    .addOnFailureListener { e -> Log.e(TAG, "FCM token fetch failed", e) }
                // Push an initial battery snapshot so the parent sees it without a plug event.
                BatteryReader.read(this)?.let { s ->
                    if (s.level >= 0) repo.updateBattery(uid, s.level, s.charging)
                }
                refreshStatus(uid)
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
        syncUpdateNotifications()
        updates.onStart()
        if (SentSmsSync.hasPermission(this)) {
            Thread { runCatching { SentSmsSync.run(this) } }.start()
        }
    }

    @SuppressLint("HardwareIds")
    private fun androidId(): String? =
        runCatching { Settings.Secure.getString(contentResolver, Settings.Secure.ANDROID_ID) }.getOrNull()

    /** "No notification" sync mode also silences the update notification. */
    private fun syncUpdateNotifications() =
        UpdatePrefs.setMayNotify(this, SyncMode.load(this) == SyncMode.REALTIME)

    private fun setupSyncModeUi() {
        val saved = SyncMode.load(this)
        binding.syncModeGroup.check(
            if (saved == SyncMode.REALTIME) R.id.syncRealtime else R.id.syncPeriodic
        )
        binding.syncModeGroup.setOnCheckedChangeListener { _: RadioGroup, id: Int ->
            val mode = if (id == R.id.syncPeriodic) SyncMode.PERIODIC else SyncMode.REALTIME
            SyncMode.save(this, mode)
            SyncMode.apply(this)
            syncUpdateNotifications()
            binding.syncModeHint.text = getString(
                if (mode == SyncMode.REALTIME) R.string.sync_hint_realtime else R.string.sync_hint_periodic
            )
        }
        binding.syncModeHint.text = getString(
            if (saved == SyncMode.REALTIME) R.string.sync_hint_realtime else R.string.sync_hint_periodic
        )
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
                runOnUiThread {
                    binding.statusText.text = getString(
                        if (paired) R.string.status_active else R.string.status_unpaired
                    )
                    binding.statusText.setTextColor(ContextCompat.getColor(this, R.color.kavach_green))
                    binding.pairRow.visibility = if (paired) View.GONE else View.VISIBLE
                }
            },
            onError = ::showError
        )
    }

    /** Shows a backend failure on screen instead of failing silently. */
    private fun showError(message: String) = runOnUiThread {
        binding.statusText.text = message
        binding.statusText.setTextColor(ContextCompat.getColor(this, R.color.kavach_error))
        toast(message)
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

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private companion object {
        const val TAG = "KavachMain"
        const val APP_KEY = "KavachKid"   // name in the update feed (latest.json)
    }
}
