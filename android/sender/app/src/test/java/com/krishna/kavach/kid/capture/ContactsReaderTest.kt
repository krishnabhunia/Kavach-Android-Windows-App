package com.krishna.kavach.kid.capture

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pure number-normalisation; must match the receiver's shared/phone.js. */
class ContactsReaderTest {

    @Test fun stripsToDigits() {
        assertEquals("8652007894", ContactsReader.normalize("+91 86520 07894"))
    }

    @Test fun countryCodeMatchesPlainNationalNumber() {
        assertEquals(ContactsReader.normalize("8652007894"), ContactsReader.normalize("+918652007894"))
    }

    @Test fun leadingZeroTrunkPrefixMatches() {
        assertEquals("8652007894", ContactsReader.normalize("08652007894"))
    }

    @Test fun shortCodeKeepsItsDigits() {
        assertEquals("56767", ContactsReader.normalize("56767"))
    }

    @Test fun alphanumericSenderIdIsEmpty() {
        assertEquals("", ContactsReader.normalize("JK-DLHVRY-S"))
    }

    @Test fun nullIsEmpty() {
        assertEquals("", ContactsReader.normalize(null))
    }
}
