package com.krishna.kavach.family

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import com.krishna.kavach.family.data.ChildDevice
import com.krishna.kavach.family.data.DeviceMerge
import com.krishna.kavach.family.data.MergeStep
import com.krishna.kavach.family.data.FamilyRepo
import com.krishna.kavach.family.data.PairingCode
import com.krishna.kavach.family.data.SmsItem
import com.krishna.kavach.family.data.SmsThreads
import com.krishna.kavach.family.databinding.ActivityMainBinding
import com.krishna.kavach.family.ui.BubbleAdapter
import com.krishna.kavach.family.ui.ConvoRow
import com.krishna.kavach.family.ui.SmsAdapter
import com.krishna.kavach.family.ui.ThreadAdapter
import com.krishna.kavach.update.UpdatePanel

/**
 * Kavach Family: sign in, pair a child, watch the child's SMS live, either as
 * conversations (one per contact, chat bubbles) or as the flat "All" feed.
 * Calls, battery, map and Locate now arrive in later slices.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private val repo = FamilyRepo()
    private val smsAdapter = SmsAdapter()
    private val threadAdapter = ThreadAdapter { openThread(it.key) }
    private val bubbleAdapter = BubbleAdapter()

    private var smsItems: List<SmsItem> = emptyList()
    private var showThreads = true          // Conversations (default) vs All
    private var openThreadKey: String? = null
    private var restoredChildId: String? = null   // child shown before a rotation
    private lateinit var updates: UpdatePanel
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val retryMerge = Runnable { if (!isDestroyed) maybeMergeDuplicates(devices) }

    // Receives merge progress, including a merge started by this activity's previous instance.
    private val mergeListener = object : FamilyRepo.MergeListener {
        override fun onMergeStep(step: MergeStep) {
            val name = devices.firstOrNull { it.childId == step.into }?.name ?: "the child phone"
            showMergeStatus(getString(R.string.merge_running, name))
        }

        override fun onMergeDone(error: String?, merged: Int, conflict: Boolean) {
            if (conflict) {
                showMergeStatus(error)
                if (!isDestroyed) maybeMergeDuplicates(devices)   // other pairs, if any (blocked pair is skipped)
                return
            }
            if (error == null) {
                showMergeStatus(null)
                // Pairings that arrived while the merge ran were skipped: plan again (only after
                // real work, so a stale list whose old record is already gone cannot loop).
                if (merged > 0 && !isDestroyed) maybeMergeDuplicates(devices)
                return
            }
            FamilyRepo.mergeRetryAt = SystemClock.elapsedRealtime() + MERGE_RETRY_MS
            showMergeStatus(getString(R.string.merge_failed, error))
            binding.root.removeCallbacks(retryMerge)
            binding.root.postDelayed(retryMerge, MERGE_RETRY_MS + 500)
        }
    }

    // Back closes an open conversation before it leaves the app.
    private val closeThreadOnBack = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = closeThread()
    }

    private var devicesReg: ListenerRegistration? = null
    private var smsReg: ListenerRegistration? = null
    private var devices: List<ChildDevice> = emptyList()
    private var selectedChildId: String? = null
    private var activeCode: String? = null
    private var pairedCountAtCode = 0

    // Picks up a sign-in that finished while the activity was being recreated
    // (e.g. rotation): the old instance's callback is dropped, this one fires.
    private val authListener = FirebaseAuth.AuthStateListener { fa ->
        if (fa.currentUser != null && binding.authGroup.visibility == View.VISIBLE) showHome()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.smsList.layoutManager = LinearLayoutManager(this)
        binding.smsList.adapter = threadAdapter
        updates = UpdatePanel(this, binding.updatesContainer, APP_KEY, getString(R.string.app_name), collapsible = true)
        // Lets the daily update check say when a new version is out (Android 13+ asks once).
        if (savedInstanceState == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        FamilyRepo.mergeListener = mergeListener
        onBackPressedDispatcher.addCallback(this, closeThreadOnBack)
        binding.convoBack.setOnClickListener { closeThread() }
        binding.smsModeGroup.addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            showThreads = id == R.id.modeThreads
            renderSms()
        }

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

        savedInstanceState?.let {
            activeCode = it.getString(KEY_CODE)
            pairedCountAtCode = it.getInt(KEY_PAIRED_COUNT)
            showThreads = it.getBoolean(KEY_SHOW_THREADS, true)
            openThreadKey = it.getString(KEY_OPEN_THREAD)
            restoredChildId = it.getString(KEY_CHILD)
        }
        binding.smsModeGroup.check(if (showThreads) R.id.modeThreads else R.id.modeAll)
        if (repo.uid() != null) showHome() else showAuth()
    }

    override fun onStart() {
        super.onStart()
        repo.addAuthListener(authListener)
        updates.onStart()
    }

    override fun onStop() {
        repo.removeAuthListener(authListener)
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        // Keep the live pairing code across rotation so it can still be retired.
        outState.putString(KEY_CODE, activeCode)
        outState.putInt(KEY_PAIRED_COUNT, pairedCountAtCode)
        outState.putBoolean(KEY_SHOW_THREADS, showThreads)
        outState.putString(KEY_OPEN_THREAD, openThreadKey)
        outState.putString(KEY_CHILD, selectedChildId)
    }

    override fun onDestroy() {
        if (FamilyRepo.mergeListener === mergeListener) FamilyRepo.mergeListener = null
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
        val onOk = {
            setAuthBusy(false)
            if (binding.authGroup.visibility == View.VISIBLE) showHome()
        }
        val onError = { msg: String -> setAuthBusy(false); showError(msg) }
        if (create) repo.createAccount(this, email, password, onOk, onError)
        else repo.signIn(this, email, password, onOk, onError)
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
        val code = activeCode
        if (code != null) {
            binding.pairCode.text = getString(R.string.pair_code_shown, code)
            binding.pairCode.visibility = View.VISIBLE
        } else {
            binding.pairCode.visibility = View.GONE
        }
        smsItems = emptyList()
        renderSms()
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
        maybeMergeDuplicates(list)
        binding.deviceSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, list.map { it.name }
        )
        binding.deviceRow.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        if (list.isEmpty()) {
            selectedChildId = null
            smsReg?.remove()
            smsReg = null
            smsItems = emptyList()
            openThreadKey = null
            renderSms()
            binding.emptyText.text = getString(R.string.no_children)
            binding.emptyText.visibility = View.VISIBLE
            return
        }
        val wanted = selectedChildId ?: restoredChildId
        restoredChildId = null
        val keep = list.indexOfFirst { it.childId == wanted }.takeIf { it >= 0 } ?: 0
        binding.deviceSpinner.setSelection(keep)
        selectChild(list[keep].childId)
    }

    private fun newPairingCode(attempt: Int = 1) {
        binding.pairButton.isEnabled = false
        if (attempt == 1) activeCode?.let { repo.deletePairingCode(it) }
        // Remember the code before the write so a rotation mid-write keeps it.
        val code = PairingCode.generate()
        activeCode = code
        pairedCountAtCode = devices.size
        repo.writePairingCode(
            this, code,
            onOk = {
                binding.pairButton.isEnabled = true
                binding.pairCode.text = getString(R.string.pair_code_shown, code)
                binding.pairCode.visibility = View.VISIBLE
            },
            onError = { taken, msg ->
                if (taken && attempt < FamilyRepo.MAX_CODE_ATTEMPTS) {
                    newPairingCode(attempt + 1)
                } else {
                    activeCode = null
                    binding.pairButton.isEnabled = true
                    binding.pairCode.visibility = View.GONE
                    showError(msg)
                }
            }
        )
    }

    // --- Duplicate pairing merge ---

    /** The same phone paired again: move the old record's history into the newest one, delete the old. */
    private fun maybeMergeDuplicates(list: List<ChildDevice>) {
        val wait = FamilyRepo.mergeRetryAt - SystemClock.elapsedRealtime()
        if (wait > 0) {
            // Waiting after a failure (possibly from before a rotation): come back when the wait is over.
            binding.root.removeCallbacks(retryMerge)
            binding.root.postDelayed(retryMerge, wait + 500)
            return
        }
        val steps = DeviceMerge.plan(list)
        if (steps.isEmpty()) { showMergeStatus(null); return }
        // false = a merge is already running (maybe from before a rotation); its result reaches mergeListener.
        repo.runMerges(steps)
    }

    private fun showMergeStatus(text: String?) {
        binding.mergeStatus.text = text.orEmpty()
        binding.mergeStatus.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    // --- SMS feed ---

    private fun selectChild(childId: String) {
        if (childId == selectedChildId && smsReg != null) return
        // A conversation from another child must not stay open (kept across rotation for the same child).
        if (selectedChildId != null && childId != selectedChildId) openThreadKey = null
        selectedChildId = childId
        smsReg?.remove()
        smsItems = emptyList()
        renderSms()
        binding.emptyText.text = getString(R.string.loading_sms)
        binding.emptyText.visibility = View.VISIBLE
        smsReg = repo.listenSms(childId, { items ->
            clearError()
            smsItems = items
            renderSms()
            binding.emptyText.text = getString(R.string.no_sms)
            binding.emptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        }, ::showError)
    }

    // --- Conversations ---

    private fun openThread(key: String) {
        openThreadKey = key
        renderSms(scrollToEnd = true)
    }

    private fun closeThread() {
        openThreadKey = null
        renderSms()
    }

    /** Shows the SMS in the current mode: All feed, conversation list, or one open conversation. */
    private fun renderSms(scrollToEnd: Boolean = false) {
        val list = binding.smsList
        if (!showThreads) {
            showConvoHeader(null)
            if (list.adapter !== smsAdapter) list.adapter = smsAdapter
            smsAdapter.submitList(smsItems)
            return
        }
        val threads = SmsThreads.group(smsItems)
        val open = threads.firstOrNull { it.key == openThreadKey }
        // Keep the key while the first snapshot is still loading; drop it once data shows it is gone.
        if (open == null && smsItems.isNotEmpty()) openThreadKey = null
        if (open == null) {
            showConvoHeader(null)
            if (list.adapter !== threadAdapter) list.adapter = threadAdapter
            threadAdapter.submitList(threads)
            return
        }
        showConvoHeader(getString(R.string.convo_title, open.address, open.count))
        val wasAtEnd = !list.canScrollVertically(1)
        val switched = list.adapter !== bubbleAdapter
        if (switched) list.adapter = bubbleAdapter
        val rows = ConvoRow.build(open.messages)
        bubbleAdapter.submitList(rows) {
            // Open at the newest message; follow new ones unless the parent scrolled up.
            if (scrollToEnd || switched || wasAtEnd) list.scrollToPosition(rows.size - 1)
        }
    }

    private fun showConvoHeader(title: String?) {
        binding.convoHeader.visibility = if (title == null) View.GONE else View.VISIBLE
        binding.convoTitle.text = title.orEmpty()
        closeThreadOnBack.isEnabled = title != null
    }

    private fun stopListeners() {
        smsReg?.remove(); smsReg = null
        devicesReg?.remove(); devicesReg = null
        selectedChildId = null
        openThreadKey = null
    }

    // --- Errors ---

    private fun showError(msg: String) {
        binding.errorText.text = msg
        binding.errorText.visibility = View.VISIBLE
    }

    private fun clearError() {
        binding.errorText.visibility = View.GONE
    }

    companion object {
        private const val KEY_CODE = "active_pairing_code"
        private const val KEY_PAIRED_COUNT = "paired_count_at_code"
        private const val KEY_SHOW_THREADS = "sms_show_threads"
        private const val KEY_OPEN_THREAD = "sms_open_thread"
        private const val KEY_CHILD = "selected_child"
        private const val MERGE_RETRY_MS = 30_000L
        private const val APP_KEY = "KavachFamily"   // name in the update feed (latest.json)
    }
}
