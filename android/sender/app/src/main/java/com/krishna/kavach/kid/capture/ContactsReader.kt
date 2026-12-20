package com.krishna.kavach.kid.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Reads the phone's saved contacts into a normalised-number -> name map, so the
 * parent apps (Kavach Family / Desktop) can show names beside call and SMS
 * numbers. The [normalize] rule mirrors the receiver's shared/phone.js, so a
 * call number and a stored contact resolve to the same key.
 */
object ContactsReader {

    /** Keep the uploaded doc comfortably under Firestore's 1 MB document limit. */
    const val MAX_CONTACTS = 5000

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    /** Digits only; last 10 when 11+ (drops +91 / a leading 0); "" when no digits. */
    fun normalize(raw: String?): String {
        val digits = (raw ?: "").filter { it.isDigit() }
        return if (digits.length >= 11) digits.takeLast(10) else digits
    }

    /** Normalised number -> display name. Empty on denied permission or error. */
    fun read(context: Context): Map<String, String> {
        if (!hasPermission(context)) return emptyMap()
        val out = HashMap<String, String>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
        )
        try {
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection, null, null, null
            )?.use { c ->
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                if (numIdx < 0 || nameIdx < 0) return emptyMap()
                while (c.moveToNext() && out.size < MAX_CONTACTS) {
                    val key = normalize(c.getString(numIdx))
                    val name = c.getString(nameIdx)
                    if (key.isNotEmpty() && !name.isNullOrBlank() && !out.containsKey(key)) {
                        out[key] = name.trim()
                    }
                }
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Contacts read denied", e)
        } catch (e: Exception) {
            Log.e(TAG, "Contacts read failed", e)
        }
        return out
    }

    private const val TAG = "KavachContacts"
}
