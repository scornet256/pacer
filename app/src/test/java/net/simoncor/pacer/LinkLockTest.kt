package net.simoncor.pacer

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import net.simoncor.pacer.seal.LinkLock
import net.simoncor.pacer.seal.ProfileKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LinkLockTest {
    @Serializable
    private class Side(val x: String, val y: String, val d: String, val publicKey: String)

    @Serializable
    private class Example(
        val secret: String,
        val browser: Side,
        val phone: Side,
        val code: String,
        val proof: String,
        val id: String,
        val box: String,
    )

    /** The same file is in pacer-server, for the website. */
    private val example: Example = Json.decodeFromString(javaClass.getResource("/lock-example.json")!!.readText())

    private fun pair(side: Side): KeyPair {
        fun number(text: String) = BigInteger(1, Base64.getUrlDecoder().decode(text))
        val curve = AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
            .getParameterSpec(ECParameterSpec::class.java)
        val keys = KeyFactory.getInstance("EC")
        return KeyPair(
            keys.generatePublic(ECPublicKeySpec(ECPoint(number(side.x), number(side.y)), curve)),
            keys.generatePrivate(ECPrivateKeySpec(number(side.d), curve)),
        )
    }

    @Test
    fun takesTheCodeFromTheWebsite() {
        val lock = LinkLock(example.secret, pair(example.phone))
        assertEquals(example.phone.publicKey, lock.publicKey)
        assertEquals(example.code, lock.take(example.browser.publicKey, example.box))
        // What the phone gives opens with the same lock.
        assertEquals("a code", lock.take(example.browser.publicKey, lock.give(example.browser.publicKey, "a code")))
    }

    @Test
    fun knowsACodeByItsProof() {
        val key = ProfileKey.of(example.code)!!
        assertEquals(example.proof, key.proof)
        assertEquals(example.id, key.id)
    }

    @Test
    fun withoutTheSecretOfTheQrCodeTheBoxStaysClosed() {
        val other = LinkLock("abcdefghijklmnopqrstug", pair(example.phone))
        assertThrows(GeneralSecurityException::class.java) { other.take(example.browser.publicKey, example.box) }
        val lock = LinkLock(example.secret, pair(example.phone))
        val offCurve = Base64.getEncoder().encodeToString(ByteArray(65) { 4 })
        listOf(example.phone.publicKey, "", "!", offCurve).forEach {
            assertThrows(it, GeneralSecurityException::class.java) { lock.take(it, example.box) }
        }
    }
}
