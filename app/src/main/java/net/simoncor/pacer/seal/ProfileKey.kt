package net.simoncor.pacer.seal

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * What only the phones and browsers of a profile have, never the server. Everything follows from one [secret], which the
 * user can write down as [code]. The website has the same in `seal.js`; `seal-examples.json` keeps the two in step.
 */
class ProfileKey private constructor(private val secret: ByteArray) {
    private val key by lazy { SecretKeySpec(derive("seal"), "AES") }

    /** Proves to the server that someone has the code; it does not lead back to the code or the key. */
    val login: ByteArray by lazy { derive("login") }

    /** 28 characters in groups of four. The last 12 bits are a check, so a typing error is noticed. */
    val code: String
        get() {
            val bits = secret + check(secret)
            return (0 until CODE_LENGTH).map { i -> ALPHABET[fiveBits(bits, i * 5)] }
                .chunked(GROUP).joinToString("-") { it.joinToString("") }
        }

    /** Compresses and seals [text]. It only opens again as the same [kind] of the same [run]. */
    fun seal(kind: String, run: String, text: String): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        return byteArrayOf(VERSION) + nonce + cipher(Cipher.ENCRYPT_MODE, nonce, kind, run).doFinal(pack(text))
    }

    /** Throws [GeneralSecurityException] for a box of another key, run or kind, or one that was changed. */
    fun open(kind: String, run: String, box: ByteArray): String {
        if (box.size <= 1 + NONCE_BYTES || box[0] != VERSION) throw GeneralSecurityException("not a box of version 1")
        val nonce = box.copyOfRange(1, 1 + NONCE_BYTES)
        val packed = cipher(Cipher.DECRYPT_MODE, nonce, kind, run).doFinal(
            box,
            1 + NONCE_BYTES,
            box.size - 1 - NONCE_BYTES,
        )
        return unpack(packed)
    }

    /** Its length in 4 bytes, the compressed text, and zeros. */
    private fun pack(text: String): ByteArray {
        val small = ByteArrayOutputStream().also { out ->
            GZIPOutputStream(out).use { it.write(text.toByteArray()) }
        }.toByteArray()
        val size = (4 + small.size + STEP - 1) / STEP * STEP
        return ByteBuffer.allocate(size).putInt(small.size).put(small).array()
    }

    private fun unpack(packed: ByteArray): String {
        val length = ByteBuffer.wrap(packed).getInt()
        if (length !in 0..packed.size - 4) throw GeneralSecurityException("cut off")
        return GZIPInputStream(ByteArrayInputStream(packed, 4, length)).use { it.readBytes().decodeToString() }
    }

    private fun cipher(mode: Int, nonce: ByteArray, kind: String, run: String) =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, key, GCMParameterSpec(TAG_BITS, nonce))
            updateAAD("$PREFIX $kind $run".toByteArray())
        }

    /** HKDF-SHA256 without a salt, for 32 bytes: the secret is random already. */
    private fun derive(purpose: String): ByteArray =
        hmac(hmac(ByteArray(HASH_BYTES), secret), "$PREFIX $purpose".toByteArray() + 1)

    companion object {
        private const val PREFIX = "pacer/v1"
        private const val VERSION: Byte = 1
        private const val SECRET_BYTES = 16
        private const val HASH_BYTES = 32
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128

        /** Sizes are rounded up to this, so they tell little about what is inside. */
        private const val STEP = 1024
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

        private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
            Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)
    }
}
