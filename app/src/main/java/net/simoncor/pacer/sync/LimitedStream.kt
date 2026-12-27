package net.simoncor.pacer.sync

import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Stops after [most] bytes, as a small file can unpack to more than fits in the memory of a phone. [refill] starts
 * counting again, for what is read in parts.
 */
class LimitedStream(input: InputStream, private val most: Long = MOST) : FilterInputStream(input) {
    class TooLarge : IOException("more than fits")

    private var left = most

    fun refill() {
        left = most
    }

    override fun read(): Int = super.read().also { if (it >= 0) count(1) }

    override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) count(it) }

    override fun skip(n: Long): Long = super.skip(n).also { count(it.toInt()) }

    override fun markSupported() = false

    private fun count(bytes: Int) {
        left -= bytes
        if (left < 0) throw TooLarge()
    }

    private companion object {
        /** A run of an hour is about 0.3 MB. */
        const val MOST = 12L shl 20
    }
}
