package com.krishna.kavach.kid.sync

import android.content.Context
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.krishna.kavach.kid.capture.ContactsReader

/**
 * Uploads the child's contacts (normalised number -> name) to
 * devices/{uid}/contacts/book, so the parent apps can show contact names beside
 * numbers. No-op without the Contacts permission or sign-in. Called once per
 * service start (names change rarely).
 */
object ContactsSync {

    fun run(context: Context) {
        if (!ContactsReader.hasPermission(context)) return
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val names = ContactsReader.read(context)
        if (names.isEmpty()) return
        FirebaseFirestore.getInstance()
            .collection("devices").document(uid)
            .collection("contacts").document("book")
            .set(mapOf("names" to names, "updatedAt" to FieldValue.serverTimestamp()))
            .addOnFailureListener { e -> Log.e(TAG, "Contacts upload failed", e) }
    }

    private const val TAG = "KavachContactsSync"
}
