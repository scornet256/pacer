package net.simoncor.pacer.seal

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import net.simoncor.pacer.sync.LimitedStream

internal const val PREFIX = "pacer/v1"

private const val VERSION: Byte = 1
private const val HASH_BYTES = 32
private const val NONCE_BYTES = 12
private const val TAG_BITS = 128

/** Sizes are rounded up to this, so they tell little about what is inside. */
private const val STEP = 1024

/** AES-256-GCM with a [key] of 32 bytes. */
internal class Sealer(private val key: ByteArray) {
    private val random = SecureRandom()

    /** Compresses and seals [text]. It only opens again as the same [kind] of the same [run]. */
    fun seal(kind: String, run: String, text: String): ByteArray = sealed(kind, run, pack(text))

    internal fun sealed(kind: String, run: String, packed: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        return byteArrayOf(VERSION) + nonce + cipher(Cipher.ENCRYPT_MODE, nonce, kind, run).doFinal(packed)
    }

    /**
     * Throws [GeneralSecurityException] for a box of another key, run or kind, or one that was changed, and an
     * [java.io.IOException] for one that does not unpack, or to more than fits.
     */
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
        val length = if (packed.size < 4) -1 else ByteBuffer.wrap(packed).getInt()
        if (length !in 0..packed.size - 4) throw GeneralSecurityException("cut off")
        val unzipped = LimitedStream(GZIPInputStream(ByteArrayInputStream(packed, 4, length)))
        return unzipped.use { it.readBytes().decodeToString() }
    }

    private fun cipher(mode: Int, nonce: ByteArray, kind: String, run: String) =
        Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD("$PREFIX $kind $run".toByteArray())
        }
}

/** HKDF-SHA256 without a salt, for 32 bytes: what goes in is random already. */
internal fun hkdf(secret: ByteArray, info: ByteArray): ByteArray = hmac(hmac(ByteArray(HASH_BYTES), secret), info + 1)

private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
    Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)
