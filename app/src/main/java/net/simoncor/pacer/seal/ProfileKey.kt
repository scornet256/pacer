package net.simoncor.pacer.seal

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * What only the phones and browsers of a profile have, never the server. Everything follows from one [secret], which the
 * user can write down as [code]. The website has the same in `seal.js`; `seal-examples.json` keeps the two in step.
 */
class ProfileKey private constructor(private val secret: ByteArray) {
    private val sealer by lazy { Sealer(derive("seal")) }

    /** Proves to the server that someone has the code; it does not lead back to the code or the key. */
    val login: ByteArray by lazy { derive("login") }

    /** 28 characters in groups of four. The last 12 bits are a check, so a typing error is noticed. */
    val code: String
        get() {
            val bits = secret + check(secret)
            return (0 until CODE_LENGTH).map { i -> ALPHABET[fiveBits(bits, i * 5)] }
                .chunked(GROUP).joinToString("-") { it.joinToString("") }
        }

    /** What the server knows: that someone has the code. */
    val proof: String get() = Base64.getEncoder().encodeToString(login)

    /** The short name of this key, which the server knows as well. */
    val id: String
        get() = MessageDigest.getInstance("SHA-256").digest(proof.toByteArray()).take(ID_BYTES)
            .joinToString("") { "%02x".format(it) }

    /** See [Sealer.seal]. */
    fun seal(kind: String, run: String, text: String): ByteArray = sealer.seal(kind, run, text)

    /** See [Sealer.open]. */
    fun open(kind: String, run: String, box: ByteArray): String = sealer.open(kind, run, box)

    private fun derive(purpose: String): ByteArray = hkdf(secret, "$PREFIX $purpose".toByteArray())

    companion object {
        private const val ID_BYTES = 8
        private const val SECRET_BYTES = 16
        private const val CODE_LENGTH = 28
        private const val GROUP = 4

        // Without the letters I, L, O and U, which look like something else.
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private val random = SecureRandom()

        fun new() = ProfileKey(ByteArray(SECRET_BYTES).also(random::nextBytes))

        /** Null for a code with a typing error. Capitals, spaces and dashes do not matter. */
        fun of(code: String): ProfileKey? {
            val digits = code.uppercase().filterNot { it == '-' || it.isWhitespace() }
                .map { ALPHABET.indexOf(LOOKALIKES[it] ?: it) }
            if (digits.size != CODE_LENGTH || digits.any { it < 0 }) return null
            val bits = ByteArray(SECRET_BYTES + 2)
            digits.forEachIndexed { i, digit ->
                repeat(5) { b ->
                    val at = i * 5 + b
                    if (digit shr (4 - b) and 1 ==
                        1
                    ) {
                        bits[at / 8] = (bits[at / 8].toInt() or (0x80 shr at % 8)).toByte()
                    }
                }
            }
            val secret = bits.copyOf(SECRET_BYTES)
            return ProfileKey(secret).takeIf { check(secret).contentEquals(bits.copyOfRange(SECRET_BYTES, bits.size)) }
        }

        private val LOOKALIKES = mapOf('O' to '0', 'I' to '1', 'L' to '1')

        /** 12 bits, in two bytes. */
        private fun check(secret: ByteArray): ByteArray {
            val hash = MessageDigest.getInstance("SHA-256").digest("$PREFIX check".toByteArray() + secret)
            return byteArrayOf(hash[0], (hash[1].toInt() and 0xF0).toByte())
        }

        private fun fiveBits(bytes: ByteArray, from: Int) = (0 until 5).fold(0) { value, b ->
            val at = from + b
            value shl 1 or (bytes[at / 8].toInt() shr (7 - at % 8) and 1)
        }
    }
}
