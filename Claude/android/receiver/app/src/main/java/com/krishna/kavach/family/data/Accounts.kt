package com.krishna.kavach.family.data

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import org.json.JSONArray
import org.json.JSONObject

/** A parent account signed in on this phone. [key] names its Firebase app. */
data class Account(val key: String, val email: String, val uid: String)

/**
 * Several parent accounts can be signed in at once: each gets its own named
 * Firebase app (its own sign-in, kept by Firebase). One account is shown at a
 * time; alerts come from all of them. Sign out is per account, in Settings.
 */
object Accounts {

    private const val TAG = "KavachAccounts"
    private const val PREFS = "kavach_accounts"
    private const val KEY_LIST = "accounts"
    private const val KEY_ACTIVE = "active"
    const val DEFAULT = "[DEFAULT]"

    @Volatile private var ctx: Context? = null

    /** Opens every remembered account's Firebase app. Call before any other method. */
    @Synchronized
    fun ensure(context: Context) {
        val app = context.applicationContext
        ctx = app
        stored(app).forEach { a -> runCatching { firebaseApp(app, a.key) }.onFailure { e -> Log.e(TAG, "Opening ${a.key} failed", e) } }
    }

    @Synchronized
    fun firebaseApp(context: Context, key: String): FirebaseApp {
        if (key == DEFAULT) return FirebaseApp.getInstance()
        return FirebaseApp.getApps(context).firstOrNull { it.name == key }
            ?: FirebaseApp.initializeApp(context.applicationContext, FirebaseApp.getInstance().options, key)
    }

    fun auth(key: String): FirebaseAuth = FirebaseAuth.getInstance(firebaseApp(requireCtx(), key))
    fun db(key: String): FirebaseFirestore = FirebaseFirestore.getInstance(firebaseApp(requireCtx(), key))

    private fun requireCtx(): Context = ctx ?: throw IllegalStateException("Accounts.ensure() was not called")

    /** Signed-in accounts on this phone (an account whose sign-in ended is dropped). */
    fun list(context: Context): List<Account> {
        ensure(context)
        val live = stored(context).mapNotNull { a ->
            val user = runCatching { auth(a.key).currentUser }.getOrNull() ?: return@mapNotNull null
            Account(a.key, user.email ?: a.email, user.uid)
        }.toMutableList()
        // An install from before multiple accounts: its account lives in the default app.
        val legacy = runCatching { auth(DEFAULT).currentUser }.getOrNull()
        if (legacy != null && live.none { it.key == DEFAULT }) live.add(0, Account(DEFAULT, legacy.email.orEmpty(), legacy.uid))
        if (live != stored(context)) save(context, live)
        return live
    }

    fun activeKey(context: Context): String? {
        val all = list(context)
        val chosen = prefs(context).getString(KEY_ACTIVE, null)
        return all.firstOrNull { it.key == chosen }?.key ?: all.firstOrNull()?.key
    }

    fun setActive(context: Context, key: String) {
        prefs(context).edit().putString(KEY_ACTIVE, key).apply()
    }

    /** The Firebase app to sign the next account into: the default one if it is free. */
    fun newSlot(context: Context): String {
        ensure(context)
        if (runCatching { auth(DEFAULT).currentUser }.getOrNull() == null) return DEFAULT
        return "acct-" + System.currentTimeMillis().toString(36)
    }

    /**
     * After a successful sign-in in [key]: remembers the account and makes it
     * active. If the same account was already signed in under another key, the
     * new sign-in is undone and the existing one is returned.
     */
    fun remember(context: Context, key: String): Account? {
        val user = auth(key).currentUser ?: return null
        val existing = list(context).firstOrNull { it.uid == user.uid && it.key != key }
        if (existing != null) {
            discard(context, key)
            setActive(context, existing.key)
            return existing
        }
        val acc = Account(key, user.email.orEmpty(), user.uid)
        save(context, AccountList.upsert(stored(context), acc))
        setActive(context, key)
        return acc
    }

    /** Signs one account out on this phone. */
    fun signOut(context: Context, key: String) {
        runCatching { auth(key).signOut() }.onFailure { e -> Log.e(TAG, "Sign-out failed", e) }
        save(context, AccountList.remove(stored(context), key))
        if (key != DEFAULT) runCatching { firebaseApp(context, key).delete() }.onFailure { e -> Log.e(TAG, "Closing $key failed", e) }
    }

    /** An abandoned "Add account": forget the unused app. */
    fun discard(context: Context, key: String) {
        if (key == DEFAULT) { runCatching { auth(key).signOut() }; return }
        runCatching { auth(key).signOut() }
        runCatching { firebaseApp(context, key).delete() }.onFailure { e -> Log.e(TAG, "Closing $key failed", e) }
    }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun stored(c: Context): List<Account> = AccountList.parse(prefs(c).getString(KEY_LIST, null))

    private fun save(c: Context, list: List<Account>) {
        prefs(c).edit().putString(KEY_LIST, AccountList.format(list)).apply()
    }
}

/** Pure list helpers (unit-tested). One entry per Firebase user. */
object AccountList {
    fun upsert(list: List<Account>, acc: Account): List<Account> =
        list.filter { it.key != acc.key && it.uid != acc.uid } + acc

    fun remove(list: List<Account>, key: String): List<Account> = list.filter { it.key != key }

    fun parse(json: String?): List<Account> = try {
        val arr = JSONArray(json ?: "[]")
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val key = o.optString("key")
            val uid = o.optString("uid")
            if (key.isBlank() || uid.isBlank()) null else Account(key, o.optString("email"), uid)
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun format(list: List<Account>): String = JSONArray().apply {
        list.forEach { put(JSONObject().put("key", it.key).put("email", it.email).put("uid", it.uid)) }
    }.toString()
}
