package com.krishna.kavach.family.data

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.WriteBatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A paired child device owned by the signed-in parent. hwId (Android ID),
 * pairedAt and lastSeen (epoch millis) let duplicate pairings be recognised.
 */
data class ChildDevice(
    val childId: String,
    val name: String,
    val hwId: String? = null,
    val pairedAt: Long? = null,
    val lastSeen: Long? = null,
    /** The phone's model as Kavach Kid reports it (name is the parent's rename, if any). */
    val model: String = name,
    val batteryLevel: Int? = null,
    val charging: Boolean = false,
    /** What Kavach Kid says about its own build (1.20.0+ sends appVersion, 1.23.0+ the rest). */
    val appVersion: String? = null,
    val appBuild: String? = null,
    val appChannel: String? = null,
    val appVersionCode: Long? = null,
    val appBuiltOn: String? = null,
    val appUpdatedAt: Long? = null
)

/** One call-log entry. */
data class CallItem(val id: String, val number: String, val type: String, val duration: Long, val ts: Long?)

/** One location fix. */
data class LocationFix(val id: String, val lat: Double, val lng: Double, val accuracy: Double?, val ts: Long?, val fixAgeSec: Long?)

/**
 * Firebase Auth + Firestore for the Kavach Family parent app (SMS slice).
 *
 * The parent signs in with email + password. Its auth uid is the ownerUid that
 * pairing writes onto the child's devices/{childId} record; the Firestore rules
 * only let that ownerUid read the device and its sms subcollection.
 */
class FamilyRepo(val accountKey: String) {

    private val auth get() = Accounts.auth(accountKey)
    private val db get() = Accounts.db(accountKey)

    fun uid(): String? = auth.currentUser?.uid
    fun email(): String? = auth.currentUser?.email

    // Auth callbacks are scoped to the activity, so a result that lands after a
    // rotation never reaches the destroyed instance; the new instance learns the
    // outcome from its AuthStateListener instead.
    fun signIn(activity: Activity, email: String, password: String, onOk: () -> Unit, onError: (String) -> Unit) {
        auth.signInWithEmailAndPassword(email, password)
            .addOnSuccessListener(activity) { onOk() }
            .addOnFailureListener(activity) { e -> onError(describe("Sign-in", e)) }
    }

    fun createAccount(activity: Activity, email: String, password: String, onOk: () -> Unit, onError: (String) -> Unit) {
        auth.createUserWithEmailAndPassword(email, password)
            .addOnSuccessListener(activity) { onOk() }
            .addOnFailureListener(activity) { e -> onError(describe("Create account", e)) }
    }

    fun sendPasswordReset(email: String, onOk: () -> Unit, onError: (String) -> Unit) {
        auth.sendPasswordResetEmail(email)
            .addOnSuccessListener { onOk() }
            .addOnFailureListener { e -> onError(describe("Password reset", e)) }
    }


    /**
     * Writes pairingCodes/{code} = { ownerUid, createdAt }. The caller picks the
     * code (and remembers it before the write, so it survives a rotation). A code
     * that already belongs to someone else is rejected by the rules (it would be
     * an update): onError gets taken = true so the caller can retry with another.
     */
    fun writePairingCode(
        activity: Activity,
        code: String,
        onOk: () -> Unit,
        onError: (taken: Boolean, message: String) -> Unit
    ) {
        val owner = uid() ?: return onError(false, "Sign in first.")
        db.collection("pairingCodes").document(code)
            .set(mapOf("ownerUid" to owner, "createdAt" to FieldValue.serverTimestamp()))
            .addOnSuccessListener(activity) { onOk() }
            .addOnFailureListener(activity) { e ->
                val taken = (e as? FirebaseFirestoreException)?.code ==
                    FirebaseFirestoreException.Code.PERMISSION_DENIED
                onError(taken, describe("Pairing code", e))
            }
    }

    /** Removes a used / replaced pairing code so it cannot bind another device. */
    fun deletePairingCode(code: String) {
        db.collection("pairingCodes").document(code).delete()
            .addOnFailureListener { e -> Log.w(TAG, "Pairing code delete failed", e) }
    }

    /** Live list of children paired to this parent. */
    fun listenDevices(onDevices: (List<ChildDevice>) -> Unit, onError: (String) -> Unit): ListenerRegistration? {
        val owner = uid() ?: return null
        return db.collection("devices")
            .whereEqualTo("ownerUid", owner)
            .addSnapshotListener { snap, e ->
                if (e != null) {
                    onError(describe("Loading devices", e))
                    return@addSnapshotListener
                }
                val list = snap?.documents.orEmpty().map { d -> toDevice(d) }.sortedBy { it.name.lowercase() }
                onDevices(list)
            }
    }

    private fun toDevice(d: DocumentSnapshot): ChildDevice {
        val model = d.getString("name")?.takeIf { it.isNotBlank() } ?: d.id.take(8)
        val battery = d.get("battery") as? Map<*, *>
        return ChildDevice(
            childId = d.id,
            name = DeviceNames.display(d.getString("alias"), d.getString("name"), d.id),
            hwId = d.getString("hwId"),
            pairedAt = d.getTimestamp("pairedAt")?.toDate()?.time,
            lastSeen = d.getTimestamp("lastSeen")?.toDate()?.time,
            model = model,
            batteryLevel = (battery?.get("level") as? Number)?.toInt(),
            charging = battery?.get("charging") == true,
            appVersion = d.get("appVersion") as? String,
            appBuild = d.get("appBuild") as? String,
            appChannel = d.get("appChannel") as? String,
            appVersionCode = (d.get("appVersionCode") as? Number)?.toLong(),
            appBuiltOn = d.get("appBuiltOn") as? String,
            appUpdatedAt = (d.get("appUpdatedAt") as? com.google.firebase.Timestamp)?.toDate()?.time
        )
    }

    /** One read of this account's children (used by the alert check). */
    fun devicesOnce(): List<ChildDevice> {
        val owner = uid() ?: return emptyList()
        return Tasks.await(db.collection("devices").whereEqualTo("ownerUid", owner).get(), 30, TimeUnit.SECONDS)
            .documents.map { toDevice(it) }
    }

    /** The parent's own name for a child phone (Kavach Kid never overwrites it). */
    fun renameDevice(childId: String, alias: String, onDone: (String?) -> Unit) {
        val clean = DeviceNames.cleanAlias(alias) ?: return onDone("A name needs 1 to 40 characters.")
        db.collection("devices").document(childId).set(mapOf("alias" to clean), SetOptions.merge())
            .addOnSuccessListener { onDone(null) }
            .addOnFailureListener { e -> onDone(describe("Rename", e)) }
    }

    /**
     * Remove a phone: deletes its SMS, calls, locations and Locate requests,
     * then its record. Kavach Kid then shows "Not paired" and stops reporting.
     * Runs on a background thread; [onDone] (main thread) gets an error or null.
     */
    fun removeDevice(childId: String, onDone: (String?) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        MERGE_EXECUTOR.execute {
            val error = try {
                val device = db.collection("devices").document(childId)
                for (coll in REMOVE_COLLECTIONS) {
                    try {
                        deleteAll(device.collection(coll))
                    } catch (e: Exception) {
                        // Locate requests are best effort: rules published before 1.11.0 refuse
                        // deleting them, and a leftover under a removed phone is unreadable anyway.
                        val denied = ((e.cause ?: e) as? FirebaseFirestoreException)?.code ==
                            FirebaseFirestoreException.Code.PERMISSION_DENIED
                        if (coll == "commands" && denied) Log.w(TAG, "Locate requests not deleted (older rules)", e)
                        else throw e
                    }
                }
                await(device.delete())
                null
            } catch (e: Exception) {
                describe("Removing the phone", (e.cause as? Exception) ?: e) + " Part of its history may already be deleted; try again to finish."
            }
            main.post { onDone(error) }
        }
    }

    private fun deleteAll(coll: com.google.firebase.firestore.CollectionReference) {
        while (true) {
            val page = await(coll.limit(REMOVE_PAGE).get(Source.SERVER)).documents
            if (page.isEmpty()) return
            val commits = page.chunked(REMOVE_BATCH).map { chunk ->
                db.batch().also { b -> chunk.forEach { b.delete(it.reference) } }.commit()
            }
            await(Tasks.whenAll(commits))
        }
    }

    fun listenCalls(childId: String, onCalls: (List<CallItem>) -> Unit, onError: (String) -> Unit): ListenerRegistration =
        db.collection("devices").document(childId).collection("calls")
            .orderBy("ts", Query.Direction.DESCENDING).limit(CALL_LIMIT)
            .addSnapshotListener { snap, e ->
                if (e != null) { onError(describe("Loading calls", e)); return@addSnapshotListener }
                onCalls(snap?.documents.orEmpty().map { d ->
                    CallItem(d.id, d.getString("number").orEmpty(), d.getString("type").orEmpty(),
                        (d.get("duration") as? Number)?.toLong() ?: 0L, d.getTimestamp("ts")?.toDate()?.time)
                })
            }

    fun listenLocations(childId: String, onFixes: (List<LocationFix>) -> Unit, onError: (String) -> Unit): ListenerRegistration =
        db.collection("devices").document(childId).collection("locations")
            .orderBy("ts", Query.Direction.DESCENDING).limit(LOCATION_LIMIT)
            .addSnapshotListener { snap, e ->
                if (e != null) { onError(describe("Loading locations", e)); return@addSnapshotListener }
                onFixes(snap?.documents.orEmpty().mapNotNull { d ->
                    val lat = d.getDouble("lat") ?: return@mapNotNull null
                    val lng = d.getDouble("lng") ?: return@mapNotNull null
                    LocationFix(d.id, lat, lng, d.getDouble("accuracy"), d.getTimestamp("ts")?.toDate()?.time,
                        (d.get("fixAgeSec") as? Number)?.toLong())
                })
            }

    /** Locate now: writes a request Kavach Kid answers itself; [onStatus] follows it (status, reason). */
    fun requestLocate(childId: String, onStatus: (String, String?) -> Unit, onError: (String) -> Unit): (() -> Unit) {
        var reg: ListenerRegistration? = null
        var cancelled = false
        db.collection("devices").document(childId).collection("commands")
            .add(mapOf("type" to "locate", "status" to "pending", "requestedAt" to FieldValue.serverTimestamp()))
            .addOnSuccessListener { ref ->
                if (cancelled) return@addOnSuccessListener
                onStatus("pending", null)
                reg = ref.addSnapshotListener { snap, e ->
                    if (e != null) { onError(describe("Watching the Locate request", e)); return@addSnapshotListener }
                    val status = snap?.getString("status") ?: return@addSnapshotListener
                    if (status != "pending") onStatus(status, snap.getString("reason"))
                }
            }
            .addOnFailureListener { e -> if (!cancelled) onError(describe("Locate now", e)) }
        return { cancelled = true; reg?.remove() }
    }

    /** Live SMS feed for one child, newest first. */
    fun listenSms(childId: String, onSms: (List<SmsItem>) -> Unit, onError: (String) -> Unit, limit: Long = SMS_LIMIT): ListenerRegistration =
        db.collection("devices").document(childId).collection("sms")
            .orderBy("ts", Query.Direction.DESCENDING)
            .limit(limit)
            .addSnapshotListener { snap, e ->
                if (e != null) {
                    onError(describe("Loading SMS", e))
                    return@addSnapshotListener
                }
                val items = snap?.documents.orEmpty().map { d ->
                    SmsItem(
                        id = d.id,
                        address = d.getString("address").orEmpty(),
                        body = d.getString("body").orEmpty(),
                        type = d.getString("type").orEmpty(),
                        ts = d.getTimestamp("ts")?.toDate()?.time
                    )
                }
                onSms(items)
            }

    // --- Duplicate pairing merge ---

    /** Data under the new pairing differs from the old record's: retrying will not help. */
    class MergeConflict(val step: MergeStep, n: Int) :
        Exception("$n record(s) under the new pairing differ from the old ones, so the older pairing was kept as it is.")

    /** Progress of a running merge. Lifecycle-independent: whichever activity is current receives it. */
    interface MergeListener {
        fun onMergeStep(step: MergeStep)
        /** [merged] = how many old records were actually merged (0 when they were already gone). */
        fun onMergeDone(error: String?, merged: Int, conflict: Boolean)
    }

    /**
     * Moves each [MergeStep.from] record's sms/calls/locations into [MergeStep.into]
     * page by page (server reads only; ids already present are skipped; copies
     * carry mergedFrom), deletes each copied page, then deletes the old record.
     * Runs on a background thread; at most one merge runs per app process.
     * Progress goes to [mergeListener] on the main thread, read at delivery time,
     * so an activity recreated mid-merge still hears the result.
     * Safe to interrupt and re-run. Returns false if nothing was started.
     */
    fun runMerges(all: List<MergeStep>): Boolean {
        val owner = uid() ?: return false
        val steps = all.filter { it !in MERGE_BLOCKED }
        if (steps.isEmpty() || !MERGE_RUNNING.compareAndSet(false, true)) return false
        val main = Handler(Looper.getMainLooper())
        val alive = { auth.currentUser?.uid == owner }
        MERGE_EXECUTOR.execute {
            var error: String? = null
            var merged = 0
            var conflict = false
            try {
                for (step in steps) {
                    if (!alive()) break
                    main.post { mergeListener?.onMergeStep(step) }
                    if (mergeOne(step, alive)) merged++
                }
            } catch (e: MergeConflict) {
                // Not something a retry fixes: leave this pair alone for the rest of this app session.
                MERGE_BLOCKED += e.step
                error = "Merging an older pairing stopped: ${e.message}"
                Log.e(TAG, "Merge conflict", e)
                conflict = true
            } catch (e: Exception) {
                error = describe("Merging an older pairing", (e.cause as? Exception) ?: e)
            } finally {
                MERGE_RUNNING.set(false)
                val done = merged
                val noRetry = conflict
                main.post { mergeListener?.onMergeDone(error, done, noRetry) }
            }
        }
        return true
    }

    private fun <T> await(task: Task<T>): T = Tasks.await(task, MERGE_TIMEOUT_S, TimeUnit.SECONDS)

    /**
     * Cross-client safety (Family and Desktop may both be merging): the target
     * must exist and must not itself be on its way into a newer pairing. It is
     * re-checked after every copied page; if it changed, the page is NOT
     * deleted from the source, so no history ends up under a deleted record.
     */
    private fun assertTargetStays(into: String) {
        val t = await(db.collection("devices").document(into).get(Source.SERVER))
        if (!t.exists() || t.get("mergedInto") != null) {
            throw IllegalStateException("the newest pairing changed while merging; will re-check")
        }
    }

    /** Returns false when there was nothing to do (the old record is already gone). */
    private fun mergeOne(step: MergeStep, alive: () -> Boolean): Boolean {
        val devices = db.collection("devices")
        val source = try {
            await(devices.document(step.from).get(Source.SERVER))
        } catch (e: java.util.concurrent.ExecutionException) {
            // The read rule checks the record's own ownerUid, so a deleted record reads as permission-denied.
            val fe = e.cause as? FirebaseFirestoreException
            if (fe?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) return false
            throw e
        }
        if (!source.exists()) return false
        assertTargetStays(step.into)
        await(devices.document(step.from).set(mapOf("mergedInto" to step.into), SetOptions.merge()))
        for (coll in DeviceMerge.COLLECTIONS) {
            val src = devices.document(step.from).collection(coll)
            val dst = devices.document(step.into).collection(coll)
            while (alive()) {
                val page = await(src.orderBy(FieldPath.documentId()).limit(MERGE_PAGE).get(Source.SERVER)).documents
                if (page.isEmpty()) break
                val present = HashMap<String, Map<String, Any?>>()
                page.map { it.id }.chunked(30).forEach { chunk ->
                    await(dst.whereIn(FieldPath.documentId(), chunk).get(Source.SERVER)).documents
                        .forEach { present[it.id] = it.data.orEmpty() }
                }
                // An id already under the new pairing counts as moved only if its data is identical;
                // otherwise stop and keep the old history (never delete it for a record that says something else).
                val differing = page.count { d -> present[d.id]?.let { !DeviceMerge.sameRecord(d.data.orEmpty(), it) } ?: false }
                if (differing > 0) throw MergeConflict(step, differing)
                val copies = page.filter { it.id !in present }
                commitInBatches(copies) { b, d ->
                    b.set(dst.document(d.id), (d.data ?: emptyMap()) + ("mergedFrom" to step.from))
                }
                assertTargetStays(step.into)
                commitInBatches(page) { b, d -> b.delete(d.reference) }
            }
        }
        if (!alive()) return false
        await(devices.document(step.from).delete())
        return true
    }

    // Firestore rules allow 20 document lookups per batch and the merge-copy rule
    // needs 3 per write (new record, old record, old document), so batches hold at most MERGE_BATCH (6) writes.
    private fun commitInBatches(docs: List<DocumentSnapshot>, add: (WriteBatch, DocumentSnapshot) -> Unit) {
        val commits = docs.chunked(MERGE_BATCH).map { chunk ->
            db.batch().also { b -> chunk.forEach { add(b, it) } }.commit()
        }
        if (commits.isNotEmpty()) await(Tasks.whenAll(commits))
    }

    private fun describe(what: String, e: Exception): String {
        Log.e(TAG, "$what failed", e)
        val reason = when {
            e is FirebaseNetworkException -> "no internet connection"
            e is FirebaseAuthException -> e.message ?: e.errorCode
            e is FirebaseFirestoreException &&
                e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                "permission denied by Firestore rules"
            else -> e.message ?: e.javaClass.simpleName
        }
        return "$what failed: $reason"
    }

    companion object {
        private const val TAG = "KavachFamily"
        const val MAX_CODE_ATTEMPTS = 3
        const val SMS_LIMIT = 500L
        const val CALL_LIMIT = 200L
        const val LOCATION_LIMIT = 20L
        // Removing a phone: small batches stay well inside Firestore's 20 rule look-ups per batch.
        private const val REMOVE_PAGE = 200L
        private const val REMOVE_BATCH = 10
        private val REMOVE_COLLECTIONS = listOf("sms", "calls", "locations", "commands")
        private const val MERGE_PAGE = 50L
        private const val MERGE_BATCH = 6
        private const val MERGE_TIMEOUT_S = 60L
        private val MERGE_RUNNING = AtomicBoolean(false)
        private val MERGE_EXECUTOR = Executors.newSingleThreadExecutor()

        /** Set by the current activity; survives activity recreation. */
        @Volatile var mergeListener: MergeListener? = null

        /** elapsedRealtime before which a failed merge is not retried (process-wide). */
        @Volatile var mergeRetryAt = 0L

        /** Pairs that hit a data conflict; not retried in this app session. */
        private val MERGE_BLOCKED: MutableSet<MergeStep> = java.util.Collections.synchronizedSet(HashSet())
    }
}
