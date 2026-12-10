package com.krishna.kavach.kid.data

/** What kind of backend failure happened, independent of Firebase classes (testable). */
enum class FailureKind { AUTH_PROVIDER_DISABLED, NETWORK, PERMISSION_DENIED, DATABASE_MISSING, OTHER }

/** User-facing text for each failure kind. Pure — covered by JVM unit tests. */
object FailureText {
    fun message(kind: FailureKind, detail: String?): String = when (kind) {
        FailureKind.AUTH_PROVIDER_DISABLED ->
            "Sign-in failed: Anonymous sign-in is disabled. Enable it in Firebase → Authentication → Sign-in method."
        FailureKind.NETWORK ->
            "No internet connection. Connect and reopen the app."
        FailureKind.PERMISSION_DENIED ->
            "Firestore denied access. Deploy the security rules (firebase deploy --only firestore:rules)."
        FailureKind.DATABASE_MISSING ->
            "Firestore database not found. Create it in the Firebase console."
        FailureKind.OTHER ->
            "Something went wrong: " + (detail?.takeIf { it.isNotBlank() } ?: "unknown error")
    }
}
