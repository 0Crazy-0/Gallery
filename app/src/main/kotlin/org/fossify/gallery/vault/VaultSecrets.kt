package org.fossify.gallery.vault

import java.math.BigInteger
import java.util.Locale

internal object VaultPin {
    const val MIN_LENGTH = 4
    const val MAX_LENGTH = 6

    fun isValid(pin: CharArray): Boolean = pin.size in MIN_LENGTH..MAX_LENGTH && pin.all { it in '0'..'9' }
}

/** A random 128 bit code, written in an alphabet without the easily confused I, L, O and U. */
internal object VaultRecoveryCode {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    private const val ENTROPY_BYTES = 16
    private const val LENGTH = 26
    private const val BITS_PER_CHAR = 5
    private const val GROUP_SIZE = 4

    fun generate(): String {
        val value = BigInteger(1, VaultCrypto.randomBytes(ENTROPY_BYTES))
        val mask = ALPHABET.length - 1
        return (LENGTH - 1 downTo 0)
            .map { position -> ALPHABET[value.shiftRight(position * BITS_PER_CHAR).toInt() and mask] }
            .joinToString("")
    }

    fun format(code: String): String = code.chunked(GROUP_SIZE).joinToString("-")

    /** Accepts the code as a person would type it. Returns null if it cannot be a recovery code. */
    fun normalize(input: String): String? {
        val code = input.uppercase(Locale.ROOT)
            .filterNot { it == '-' || it.isWhitespace() }
            .replace('O', '0')
            .replace('I', '1')
            .replace('L', '1')

        return code.takeIf { it.length == LENGTH && it.all { char -> char in ALPHABET } }
    }
}
