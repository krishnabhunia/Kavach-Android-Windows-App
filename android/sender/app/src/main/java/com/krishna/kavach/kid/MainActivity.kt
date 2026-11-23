package com.krishna.kavach.kid

import android.Manifest
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.messaging.FirebaseMessaging
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.kid.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val repo = FirebaseRepo()

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        requestPermissions()

        repo.ensureSignedIn { uid ->
            repo.ensureDeviceDoc(uid)
            FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
                repo.updateFcmToken(uid, token)
            }
            refreshStatus(uid)
        }

        binding.pairButton.setOnClickListener {
            val code = binding.codeInput.text.toString().trim()
            val uid = repo.uid()
            if (uid == null) {
                toast("Still signing in — try again in a moment")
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

    private fun refreshStatus(uid: String) {
        repo.isPaired(uid) { paired ->
            runOnUiThread {
                binding.statusText.text = getString(
                    if (paired) R.string.status_active else R.string.status_unpaired
                )
                binding.pairRow.visibility = if (paired) android.view.View.GONE else android.view.View.VISIBLE
            }
        }
    }

    private fun requestPermissions() {
        val perms = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
