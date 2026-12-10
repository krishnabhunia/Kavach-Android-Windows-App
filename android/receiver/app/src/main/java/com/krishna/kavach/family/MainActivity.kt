package com.krishna.kavach.family

import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.firebase.firestore.ListenerRegistration
import com.krishna.kavach.family.data.ChildDevice
import com.krishna.kavach.family.data.FamilyRepo
import com.krishna.kavach.family.databinding.ActivityMainBinding
import com.krishna.kavach.family.ui.SmsAdapter

/**
 * Kavach Family, slice 1: sign in, pair a child, watch the child's SMS live.
 * Calls, battery, map and Locate now arrive in later slices.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val repo = FamilyRepo()
    private val smsAdapter = SmsAdapter()

    private var devicesReg: ListenerRegistration? = null
    private var smsReg: ListenerRegistration? = null
    private var devices: List<ChildDevice> = emptyList()
    private var selectedChildId: String? = null
    private var activeCode: String? = null
    private var pairedCountAtCode = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.smsList.layoutManager = LinearLayoutManager(this)
        binding.smsList.adapter = smsAdapter

        binding.signInButton.setOnClickListener { authenticate(create = false) }
        binding.createButton.setOnClickListener { authenticate(create = true) }
        binding.signOutButton.setOnClickListener { signOut() }
        binding.pairButton.setOnClickListener { newPairingCode() }

        binding.deviceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                devices.getOrNull(position)?.let { selectChild(it.childId) }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        if (repo.uid() != null) showHome() else showAuth()
    }

    override fun onDestroy() {
        stopListeners()
        super.onDestroy()
    }

    // --- Auth ---

    private fun authenticate(create: Boolean) {
        val email = binding.emailInput.text.toString().trim()
        val password = binding.passwordInput.text.toString()
        if (email.isEmpty() || password.isEmpty()) {
            showError(getString(R.string.error_need_email_password))
            return
        }
        setAuthBusy(true)
        val onOk = { setAuthBusy(false); showHome() }
        val onError = { msg: String -> setAuthBusy(false); showError(msg) }
        if (create) repo.createAccount(email, password, onOk, onError)
        else repo.signIn(email, password, onOk, onError)
    }

    private fun setAuthBusy(busy: Boolean) {
        binding.signInButton.isEnabled = !busy
        binding.createButton.isEnabled = !busy
    }

    private fun signOut() {
        activeCode?.let { repo.deletePairingCode(it) }
        activeCode = null
        stopListeners()
        repo.signOut()
        showAuth()
    }

    // --- Screens ---

    private fun showAuth() {
        clearError()
        binding.authGroup.visibility = View.VISIBLE
        binding.homeGroup.visibility = View.GONE
        binding.passwordInput.setText("")
    }

    private fun showHome() {
        clearError()
        binding.authGroup.visibility = View.GONE
        binding.homeGroup.visibility = View.VISIBLE
        binding.signedInAs.text = getString(R.string.signed_in_as, repo.email() ?: "")
        binding.pairCode.visibility = View.GONE
        smsAdapter.submitList(emptyList())
        devicesReg?.remove()
        devicesReg = repo.listenDevices(::onDevices, ::showError)
    }

    // --- Devices + pairing ---

    private fun onDevices(list: List<ChildDevice>) {
        clearError()
        val code = activeCode
        if (code != null && list.size > pairedCountAtCode) {
            // A new child used the code: retire it so it cannot bind another device.
            repo.deletePairingCode(code)
            activeCode = null
            binding.pairCode.text = getString(R.string.pair_done)
        }
        devices = list
        binding.deviceSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, list.map { it.name }
        )
        binding.deviceRow.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        if (list.isEmpty()) {
            selectedChildId = null
            smsReg?.remove()
            smsReg = null
            smsAdapter.submitList(emptyList())
            binding.emptyText.text = getString(R.string.no_children)
            binding.emptyText.visibility = View.VISIBLE
            return
        }
        val keep = list.indexOfFirst { it.childId == selectedChildId }.takeIf { it >= 0 } ?: 0
        binding.deviceSpinner.setSelection(keep)
        selectChild(list[keep].childId)
    }

    private fun newPairingCode() {
        binding.pairButton.isEnabled = false
        activeCode?.let { repo.deletePairingCode(it) }
        repo.createPairingCode(
            onCode = { code ->
                binding.pairButton.isEnabled = true
                activeCode = code
                pairedCountAtCode = devices.size
                binding.pairCode.text = getString(R.string.pair_code_shown, code)
                binding.pairCode.visibility = View.VISIBLE
            },
            onError = { msg ->
                binding.pairButton.isEnabled = true
                showError(msg)
            }
        )
    }

    // --- SMS feed ---

    private fun selectChild(childId: String) {
        if (childId == selectedChildId && smsReg != null) return
        selectedChildId = childId
        smsReg?.remove()
        smsAdapter.submitList(emptyList())
        binding.emptyText.text = getString(R.string.loading_sms)
        binding.emptyText.visibility = View.VISIBLE
        smsReg = repo.listenSms(childId, { items ->
            clearError()
            smsAdapter.submitList(items)
            binding.emptyText.text = getString(R.string.no_sms)
            binding.emptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        }, ::showError)
    }

    private fun stopListeners() {
        smsReg?.remove(); smsReg = null
        devicesReg?.remove(); devicesReg = null
        selectedChildId = null
    }

    // --- Errors ---

    private fun showError(msg: String) {
        binding.errorText.text = msg
        binding.errorText.visibility = View.VISIBLE
    }

    private fun clearError() {
        binding.errorText.visibility = View.GONE
    }
}
