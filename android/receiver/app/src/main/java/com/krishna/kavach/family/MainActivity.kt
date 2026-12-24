package com.krishna.kavach.family

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.PopupMenu
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import com.krishna.kavach.family.alerts.AlertWorker
import com.krishna.kavach.family.data.Accounts
import com.krishna.kavach.family.data.CallItem
import com.krishna.kavach.family.data.ChildDevice
import com.krishna.kavach.family.data.FamilyPrefs
import com.krishna.kavach.family.data.FamilyText
import com.krishna.kavach.family.data.LocationFix
import com.krishna.kavach.family.data.DeviceMerge
import com.krishna.kavach.family.data.MergeStep
import com.krishna.kavach.family.data.FamilyRepo
import com.krishna.kavach.family.data.SmsFormat
import com.krishna.kavach.family.data.SmsItem
import com.krishna.kavach.family.data.SmsThreads
import com.krishna.kavach.family.databinding.ActivityMainBinding
import com.krishna.kavach.family.ui.BubbleAdapter
import com.krishna.kavach.family.ui.CallAdapter
import com.krishna.kavach.family.ui.ConvoRow
import com.krishna.kavach.family.ui.SmsAdapter
import com.krishna.kavach.family.ui.ThreadAdapter
import com.krishna.kavach.ui.Ui
import com.krishna.kavach.update.AutoUpdate
import com.krishna.kavach.update.UpdatePrefs
import com.krishna.kavach.update.Updater
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon

/**
 * Kavach Family: the shown account's children — SMS (conversations or the flat
 * "All" feed), calls, and Locate now with a map. Accounts, pairing, removing a
 * phone, alerts, updates and About Us live in Settings (⚙).
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var repo: FamilyRepo? = null
    private var addingKey: String? = null    // Firebase app being signed in from "Add account"
    private val smsAdapter = SmsAdapter()
    private val callAdapter = CallAdapter()
    private var callsReg: ListenerRegistration? = null
    private var locationsReg: ListenerRegistration? = null
    private var stopLocate: (() -> Unit)? = null
    private var locateAskedAt = 0L
    private var latestFix: LocationFix? = null
    private var tab = TAB_SMS
    private val threadAdapter = ThreadAdapter { openThread(it.key) }
    private val bubbleAdapter = BubbleAdapter()

    private var smsItems: List<SmsItem> = emptyList()
    private var showThreads = true          // Conversations (default) vs All
    private var openThreadKey: String? = null
    private var restoredChildId: String? = null   // child shown before a rotation / from an alert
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

    // Picks up a sign-in that finished while the activity was being recreated
    // (e.g. rotation): the old instance's callback is dropped, this one fires.
    private val authListener = FirebaseAuth.AuthStateListener { fa ->
        if (fa.currentUser != null && binding.authGroup.visibility == View.VISIBLE) onSignedIn()
    }
    private var listeningAuth: FirebaseAuth? = null
    private val locateHint = Runnable { if (locateAskedAt > 0) binding.locateStatus.text = FamilyText.LOCATE_SLOW_HINT }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Accounts.ensure(this)
        Configuration.getInstance().apply {
            userAgentValue = "KavachFamily/" + Updater.currentVersion(this@MainActivity)
            // Map tiles are cached inside the app (no storage permission needed).
            osmdroidBasePath = java.io.File(cacheDir, "osmdroid")
            osmdroidTileCache = java.io.File(cacheDir, "osmdroid/tiles")
        }
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.smsList.layoutManager = LinearLayoutManager(this)
        binding.smsList.adapter = threadAdapter
        binding.callsList.layoutManager = LinearLayoutManager(this)
        binding.callsList.adapter = callAdapter
        binding.map.setTileSource(TileSourceFactory.MAPNIK)
        binding.map.setMultiTouchControls(true)
        binding.map.controller.setZoom(4.0)
        binding.map.controller.setCenter(GeoPoint(20.59, 78.96))
        // Alerts and the daily update check need notifications (Android 13+ asks once).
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
        binding.tabGroup.addOnButtonCheckedListener { _, id, checked ->
            if (checked) showTab(when (id) { R.id.tabCalls -> TAB_CALLS; R.id.tabLocation -> TAB_LOCATION; else -> TAB_SMS })
        }

        binding.signInButton.setOnClickListener { authenticate(create = false) }
        binding.createButton.setOnClickListener { authenticate(create = true) }
        binding.forgotButton.setOnClickListener { sendReset() }
        binding.cancelAddButton.setOnClickListener { cancelAdd() }
        binding.settingsButton.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        binding.accountChip.setOnClickListener { showAccountMenu() }
        binding.locateButton.setOnClickListener { locateNow() }
        binding.mapsButton.setOnClickListener { openInMaps() }

        binding.deviceSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                devices.getOrNull(position)?.let { selectChild(it.childId) }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        showThreads = FamilyPrefs.threadsByDefault(this)
        savedInstanceState?.let {
            showThreads = it.getBoolean(KEY_SHOW_THREADS, showThreads)
            openThreadKey = it.getString(KEY_OPEN_THREAD)
            restoredChildId = it.getString(KEY_CHILD)
            addingKey = it.getString(KEY_ADDING)
            tab = it.getInt(KEY_TAB, TAB_SMS)
        }
        binding.smsModeGroup.check(if (showThreads) R.id.modeThreads else R.id.modeAll)
        binding.tabGroup.check(when (tab) { TAB_CALLS -> R.id.tabCalls; TAB_LOCATION -> R.id.tabLocation; else -> R.id.tabSms })
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** From an alert (account + child), from Settings (add account), or a normal start. */
    private fun handleIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_ACCOUNT)?.let { key ->
            if (Accounts.list(this).any { it.key == key }) Accounts.setActive(this, key)
            restoredChildId = intent.getStringExtra(EXTRA_CHILD)
            intent.removeExtra(EXTRA_ACCOUNT)
        }
        if (intent?.getBooleanExtra(EXTRA_ADD_ACCOUNT, false) == true) {
            intent.removeExtra(EXTRA_ADD_ACCOUNT)
            startAddAccount()
            return
        }
        addingKey?.let { key ->
            // Restored after a rotation: listen again, and pick up a sign-in that finished meanwhile.
            listenAuth(key)
            if (Accounts.auth(key).currentUser != null) onSignedIn() else showAuth(adding = true)
            return
        }
        showActive()
    }

    override fun onStart() {
        super.onStart()
        AlertWorker.schedule(this)
        Updater.schedule(this, APP_KEY, getString(R.string.app_name), waitWhileOnScreen = true)
        // Back from Settings: the account may have been switched or signed out.
        if (addingKey == null && binding.authGroup.visibility != View.VISIBLE &&
            Accounts.activeKey(this) != repo?.accountKey) showActive()
        else if (addingKey == null && binding.authGroup.visibility == View.VISIBLE && Accounts.list(this).isNotEmpty()) showActive()
    }

    override fun onResume() {
        super.onResume()
        binding.map.onResume()
    }

    override fun onPause() {
        binding.map.onPause()
        super.onPause()
    }

    override fun onStop() {
        listeningAuth?.removeAuthStateListener(authListener)
        listeningAuth = null
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_SHOW_THREADS, showThreads)
        outState.putString(KEY_OPEN_THREAD, openThreadKey)
        outState.putString(KEY_CHILD, selectedChildId)
        outState.putString(KEY_ADDING, addingKey)
        outState.putInt(KEY_TAB, tab)
    }

    override fun onDestroy() {
        if (FamilyRepo.mergeListener === mergeListener) FamilyRepo.mergeListener = null
        binding.root.removeCallbacks(locateHint)
        stopListeners()
        super.onDestroy()
    }

    // --- Accounts + auth ---

    /** Shows the active account, or the sign-in form when none is signed in. */
    private fun showActive() {
        val key = Accounts.activeKey(this)
        if (key == null) { repo = null; stopListeners(); showAuth(adding = false); return }
        if (repo?.accountKey != key || binding.homeGroup.visibility != View.VISIBLE) {
            stopListeners()
            repo = FamilyRepo(key)
            showHome()
        }
    }

    private fun authRepo(): FamilyRepo {
        val key = addingKey ?: Accounts.newSlot(this).also { addingKey = it }
        return FamilyRepo(key)
    }

    private fun startAddAccount() {
        if (addingKey == null) addingKey = Accounts.newSlot(this)
        showAuth(adding = true)
    }

    private fun cancelAdd() {
        addingKey?.let { key -> if (Accounts.list(this).none { it.key == key }) Accounts.discard(this, key) }
        addingKey = null
        showActive()
    }

    private fun authenticate(create: Boolean) {
        val email = binding.emailInput.text.toString().trim()
        val password = binding.passwordInput.text.toString()
        if (email.isEmpty() || password.isEmpty()) {
            showError(getString(R.string.error_need_email_password))
            return
        }
        setAuthBusy(true)
        val r = authRepo()
        listenAuth(r.accountKey)
        val onOk = {
            setAuthBusy(false)
            if (binding.authGroup.visibility == View.VISIBLE) onSignedIn()
        }
        val onError = { msg: String -> setAuthBusy(false); showError(msg) }
        if (create) r.createAccount(this, email, password, onOk, onError)
        else r.signIn(this, email, password, onOk, onError)
    }

    private fun listenAuth(key: String) {
        listeningAuth?.removeAuthStateListener(authListener)
        listeningAuth = Accounts.auth(key).also { it.addAuthStateListener(authListener) }
    }

    /** A sign-in finished in [addingKey]: remember the account and show it. */
    private fun onSignedIn() {
        val key = addingKey ?: return
        val acc = Accounts.remember(this, key)
        addingKey = null
        if (acc != null && acc.key != key) toast("${acc.email} is already signed in — switched to it.")
        showActive()
    }

    private fun sendReset() {
        val email = binding.emailInput.text.toString().trim()
        if (email.isEmpty()) { showError("Type your email first, then tap \"Forgot password?\"."); return }
        authRepo().sendPasswordReset(email, onOk = { toast("Password reset email sent to $email.") }, onError = ::showError)
    }

    private fun setAuthBusy(busy: Boolean) {
        binding.signInButton.isEnabled = !busy
        binding.createButton.isEnabled = !busy
    }

    private fun showAccountMenu() {
        val accounts = Accounts.list(this)
        val menu = PopupMenu(this, binding.accountChip)
        accounts.forEachIndexed { i, a ->
            menu.menu.add(0, i, i, (if (a.key == repo?.accountKey) "✓ " else "") + a.email.ifBlank { a.uid })
        }
        menu.menu.add(0, MENU_MANAGE, accounts.size, "Manage accounts…")
        menu.setOnMenuItemClickListener { item ->
            if (item.itemId == MENU_MANAGE) {
                startActivity(Intent(this, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_OPEN, SettingsActivity.GROUP_ACCOUNTS))
            } else accounts.getOrNull(item.itemId)?.let { a ->
                if (a.key != repo?.accountKey) { Accounts.setActive(this, a.key); showActive() }
            }
            true
        }
        menu.show()
    }

    // --- Screens ---

    private fun showAuth(adding: Boolean) {
        clearError()
        binding.authGroup.visibility = View.VISIBLE
        binding.homeGroup.visibility = View.GONE
        binding.accountChip.visibility = View.INVISIBLE
        binding.passwordInput.setText("")
        binding.authTitle.text = getString(if (adding && Accounts.list(this).isNotEmpty()) R.string.add_account_title else R.string.sign_in)
        binding.authIntro.text = getString(if (adding && Accounts.list(this).isNotEmpty()) R.string.add_account_intro else R.string.auth_intro)
        binding.cancelAddButton.visibility = if (adding && Accounts.list(this).isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun showHome() {
        val r = repo ?: return
        clearError()
        binding.authGroup.visibility = View.GONE
        binding.homeGroup.visibility = View.VISIBLE
        binding.accountChip.visibility = View.VISIBLE
        binding.accountChip.text = (r.email() ?: "Account") + " ▾"
        smsItems = emptyList()
        renderSms()
        devicesReg?.remove()
        devicesReg = r.listenDevices(::onDevices, ::showError)
    }

    // --- Devices + pairing ---

    private fun onDevices(list: List<ChildDevice>) {
        clearError()
        devices = list
        maybeMergeDuplicates(list)
        binding.deviceSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, list.map { it.name }
        )
        binding.deviceRow.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        binding.noChildren.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        if (list.isEmpty()) {
            selectedChildId = null
            stopChildListeners()
            smsItems = emptyList()
            openThreadKey = null
            renderSms()
            binding.emptyText.visibility = View.GONE
            return
        }
        val wanted = selectedChildId ?: restoredChildId
        restoredChildId = null
        val keep = list.indexOfFirst { it.childId == wanted }.takeIf { it >= 0 } ?: 0
        binding.deviceSpinner.setSelection(keep)
        selectChild(list[keep].childId)
        renderDeviceInfo()
    }

    private fun renderDeviceInfo() {
        val d = devices.firstOrNull { it.childId == selectedChildId }
        if (d == null) {
            binding.deviceInfo.text = ""
            return
        }
        val line = SpannableStringBuilder(
            listOf(
                FamilyText.battery(d.batteryLevel, d.charging),
                FamilyText.ago(d.lastSeen, System.currentTimeMillis())
            ).filter { it.isNotEmpty() }.joinToString(" · ")
        )
        // The Kid's version, with its beta name; red and bold when it is not the latest (as in Settings).
        val kid = FamilyText.kidShort(d.appVersion, d.appBuild, d.appChannel)
        if (kid.isNotEmpty()) {
            if (line.isNotEmpty()) line.append(" · ")
            val from = line.length
            line.append(kid)
            // A beta build of this app does not prove that its version was released.
            val ownRelease = BuildConfig.VERSION_NAME.takeIf { AutoUpdate.channel(BuildConfig.BUILD_LABEL) == "Release" }
            val newest = FamilyText.newestKnown(ownRelease, UpdatePrefs.latestVersion(this))
            if (FamilyText.kidBehind(d.appVersion, d.appBuild, d.appChannel, newest)) {
                line.setSpan(ForegroundColorSpan(Ui.RED), from, line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                line.setSpan(StyleSpan(Typeface.BOLD), from, line.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        binding.deviceInfo.text = line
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
        repo?.runMerges(steps)
    }

    private fun showMergeStatus(text: String?) {
        binding.mergeStatus.text = text.orEmpty()
        binding.mergeStatus.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    // --- SMS feed ---

    private fun selectChild(childId: String) {
        val r = repo ?: return
        if (childId == selectedChildId && smsReg != null) { renderDeviceInfo(); return }
        // A conversation from another child must not stay open (kept across rotation for the same child).
        if (selectedChildId != null && childId != selectedChildId) openThreadKey = null
        selectedChildId = childId
        stopChildListeners()
        smsItems = emptyList()
        renderSms()
        renderDeviceInfo()
        binding.emptyText.text = getString(R.string.loading_sms)
        binding.emptyText.visibility = View.VISIBLE
        smsReg = r.listenSms(childId, { items ->
            clearError()
            smsItems = items
            renderSms()
            binding.emptyText.text = getString(R.string.no_sms)
            binding.emptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        }, ::showError, FamilyPrefs.smsLimit(this))
        binding.callsEmpty.text = "Loading calls…"
        callsReg = r.listenCalls(childId, ::onCalls, ::showError)
        locationsReg = r.listenLocations(childId, ::onFixes, ::showError)
    }

    private fun stopChildListeners() {
        smsReg?.remove(); smsReg = null
        callsReg?.remove(); callsReg = null
        locationsReg?.remove(); locationsReg = null
        stopLocate?.invoke(); stopLocate = null
        locateAskedAt = 0
        latestFix = null
        binding.root.removeCallbacks(locateHint)
        binding.locateStatus.text = ""
        binding.lastFix.text = ""
        binding.mapsButton.isEnabled = false
        binding.map.overlays.clear()
        binding.map.invalidate()
        callAdapter.submitList(emptyList())
    }

    // --- Tabs: calls, location ---

    private fun showTab(t: Int) {
        tab = t
        binding.smsPanel.visibility = if (t == TAB_SMS) View.VISIBLE else View.GONE
        binding.callsPanel.visibility = if (t == TAB_CALLS) View.VISIBLE else View.GONE
        binding.locationPanel.visibility = if (t == TAB_LOCATION) View.VISIBLE else View.GONE
        closeThreadOnBack.isEnabled = t == TAB_SMS && binding.convoHeader.visibility == View.VISIBLE
    }

    private fun onCalls(items: List<CallItem>) {
        callAdapter.submitList(items)
        binding.callsEmpty.text = if (items.isEmpty()) "No calls yet. Calls on the child's phone appear here." else ""
        binding.callsEmpty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun onFixes(fixes: List<LocationFix>) {
        val map = binding.map
        map.overlays.clear()
        val latest = fixes.firstOrNull()
        latestFix = latest
        binding.mapsButton.isEnabled = latest != null
        if (latest == null) {
            binding.lastFix.text = "No location yet. Tap \"Locate now\"."
            map.invalidate()
            return
        }
        val now = System.currentTimeMillis()
        val acc = latest.accuracy?.let { " · within ${it.toInt()} m" }.orEmpty()
        val old = latest.fixAgeSec?.let { " · fix was ${it / 60} min old" }.orEmpty()
        binding.lastFix.text = "Last location: ${SmsFormat.time(latest.ts)} (${FamilyText.ago(latest.ts, now)})$acc$old"
        if (locateAskedAt > 0 && (latest.ts ?: 0) >= locateAskedAt) {
            binding.locateStatus.text = FamilyText.locateStatus("done", null)
            locateAskedAt = 0
        }
        fixes.drop(1).reversed().forEach { f ->
            map.overlays.add(Marker(map).apply {
                position = GeoPoint(f.lat, f.lng)
                title = SmsFormat.time(f.ts)
                alpha = 0.45f
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
            })
        }
        val here = GeoPoint(latest.lat, latest.lng)
        latest.accuracy?.takeIf { it > 0 }?.let { r ->
            map.overlays.add(Polygon(map).apply {
                points = Polygon.pointsAsCircle(here, r)
                fillPaint.color = 0x22C00000
                outlinePaint.color = 0xFFC00000.toInt()
                outlinePaint.strokeWidth = 2f
            })
        }
        map.overlays.add(Marker(map).apply {
            position = here
            title = "Latest: " + SmsFormat.time(latest.ts)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
        })
        if (map.zoomLevelDouble < 15.0) map.controller.setZoom(16.0)
        map.controller.animateTo(here)
        map.invalidate()
    }

    private fun locateNow() {
        val r = repo ?: return
        val childId = selectedChildId ?: return
        stopLocate?.invoke()
        binding.locateButton.isEnabled = false
        binding.root.postDelayed({ binding.locateButton.isEnabled = true }, 10_000)
        locateAskedAt = System.currentTimeMillis() - 5_000   // allow for clock skew
        binding.locateStatus.text = FamilyText.locateStatus("pending", null)
        binding.root.removeCallbacks(locateHint)
        binding.root.postDelayed(locateHint, LOCATE_HINT_MS)
        stopLocate = r.requestLocate(childId, onStatus = { status, reason ->
            if (childId != selectedChildId) return@requestLocate
            if (status != "pending") {
                binding.root.removeCallbacks(locateHint)
                binding.locateStatus.text = FamilyText.locateStatus(status, reason)
                if (status != "done") locateAskedAt = 0
            }
        }, onError = { msg -> locateAskedAt = 0; binding.root.removeCallbacks(locateHint); showError(msg) })
    }

    private fun openInMaps() {
        val f = latestFix ?: return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(FamilyText.mapsUrl(f.lat, f.lng))))
        } catch (e: ActivityNotFoundException) {
            showError("No app can open maps on this phone.")
        }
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
        closeThreadOnBack.isEnabled = title != null && tab == TAB_SMS
    }

    private fun stopListeners() {
        stopChildListeners()
        devicesReg?.remove(); devicesReg = null
        devices = emptyList()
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

    private fun toast(msg: String) = android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()

    companion object {
        const val EXTRA_ACCOUNT = "account"
        const val EXTRA_CHILD = "child"
        const val EXTRA_ADD_ACCOUNT = "add_account"
        private const val KEY_ADDING = "adding_account"
        private const val KEY_TAB = "tab"
        private const val TAB_SMS = 0
        private const val TAB_CALLS = 1
        private const val TAB_LOCATION = 2
        private const val MENU_MANAGE = 9999
        private const val LOCATE_HINT_MS = 60_000L
        private const val KEY_SHOW_THREADS = "sms_show_threads"
        private const val KEY_OPEN_THREAD = "sms_open_thread"
        private const val KEY_CHILD = "selected_child"
        private const val MERGE_RETRY_MS = 30_000L
        const val APP_KEY = "KavachFamily"   // name in the update feed (latest.json)
    }
}
