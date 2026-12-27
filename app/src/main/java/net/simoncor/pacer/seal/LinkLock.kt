package net.simoncor.pacer.seal

import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.KeyAgreement

/**
 * The phone's side of handing over a recovery code to a browser, or getting it from one. The [secret] is only in the QR
 * code, so the server, that passes on the public keys and the box, cannot get in between. The website has the other side
 * in `seal.js`; `lock-example.json` keeps the two in step.
 */
class LinkLock(secret: String, private val pair: KeyPair = newPair()) {
    private val secret = Base64.getUrlDecoder().decode(secret)
    private val mine = raw(pair.public as ECPublicKey)

    val publicKey: String = Base64.getEncoder().encodeToString(mine)

    fun give(browserKey: String, code: String): String =
        Base64.getEncoder().encodeToString(with(browserKey).seal(KIND, LINK, code))

    /**
     * Throws [GeneralSecurityException] for a box that is not from the browser that showed the QR code, and an
     * [java.io.IOException] for one that does not unpack.
     */
    fun take(browserKey: String, box: String): String = with(browserKey).open(KIND, LINK, bytes(box))

    internal fun with(browserKey: String): Sealer {
        val theirs = bytes(browserKey)
        if (theirs.size != 1 + 2 * COORDINATE || theirs[0] != UNCOMPRESSED) {
            throw GeneralSecurityException("not a public key")
        }
        val params = (pair.public as ECPublicKey).params
        val x = BigInteger(1, theirs.copyOfRange(1, 1 + COORDINATE))
        val y = BigInteger(1, theirs.copyOfRange(1 + COORDINATE, theirs.size))
        val key = KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), params))
        val shared = KeyAgreement.getInstance("ECDH").run {
            init(pair.private)
            doPhase(key, true)
            generateSecret()
        }
        return Sealer(hkdf(shared + secret, "$PREFIX link ".toByteArray() + theirs + mine))
    }

    private companion object {
        const val KIND = "key"
        const val LINK = "link"
        const val COORDINATE = 32
        const val UNCOMPRESSED: Byte = 4

        fun newPair(): KeyPair =
            KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

        fun bytes(base64: String): ByteArray = try {
            Base64.getDecoder().decode(base64)
        } catch (e: IllegalArgumentException) {
            throw GeneralSecurityException("not base64", e)
        }

        fun raw(key: ECPublicKey): ByteArray = byteArrayOf(UNCOMPRESSED) + fixed(key.w.affineX) + fixed(key.w.affineY)

        /** Exactly 32 bytes, whatever zeros the number begins with. */
        fun fixed(number: BigInteger): ByteArray {
            val bytes = number.toByteArray().takeLast(COORDINATE).toByteArray()
            return ByteArray(COORDINATE - bytes.size) + bytes
        }
    }
}
