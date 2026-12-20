package com.krishna.kavach.kid.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FailureTextTest {

    @Test
    fun disabledProviderPointsToSignInMethodSetting() {
        val msg = FailureText.message(FailureKind.AUTH_PROVIDER_DISABLED, null)
        assertTrue(msg.contains("Anonymous sign-in is disabled"))
        assertTrue(msg.contains("Sign-in method"))
    }

    @Test
    fun networkFailureMentionsInternet() {
        assertTrue(FailureText.message(FailureKind.NETWORK, "x").contains("internet"))
    }

    @Test
    fun permissionDeniedPointsToRulesDeploy() {
        assertTrue(FailureText.message(FailureKind.PERMISSION_DENIED, null).contains("firestore:rules"))
    }

    @Test
    fun missingDatabasePointsToConsole() {
        assertTrue(FailureText.message(FailureKind.DATABASE_MISSING, null).contains("database not found"))
    }

    @Test
    fun otherIncludesDetail() {
        assertEquals("Something went wrong: boom", FailureText.message(FailureKind.OTHER, "boom"))
    }

    @Test
    fun otherWithNullOrBlankDetailFallsBack() {
        assertEquals("Something went wrong: unknown error", FailureText.message(FailureKind.OTHER, null))
        assertEquals("Something went wrong: unknown error", FailureText.message(FailureKind.OTHER, "  "))
    }

    @Test
    fun everyKindHasNonBlankMessage() {
        FailureKind.values().forEach { kind ->
            assertTrue(kind.name, FailureText.message(kind, null).isNotBlank())
        }
    }
}
