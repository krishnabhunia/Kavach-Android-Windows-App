package com.krishna.kavach.family.data

import java.security.SecureRandom

/**
 * Pairing codes the parent reads out / types into Kavach Kid.
 *
 * 6 characters from an alphabet without look-alikes (no 0/O, 1/I/L), so a code
 * read off one phone and typed on another is hard to get wrong. Kavach Kid's
 * code field is upper-case, which matches this alphabet.
 */
object PairingCode {

    const val ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"
    const val LENGTH = 6

    private val random = SecureRandom()

    fun generate(rng: java.util.Random = random): String =
        buildString(LENGTH) {
            repeat(LENGTH) { append(ALPHABET[rng.nextInt(ALPHABET.length)]) }
        }

    fun isValid(code: String): Boolean =
        code.length == LENGTH && code.all { it in ALPHABET }
}
