package net.simoncor.pacer.tracking

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import net.simoncor.pacer.domain.Cue

/**
 * Synthesises the cue sounds as soft chimes: each note has a smooth start, a few overtones that fade faster than the
 * base note (like glass or a small bell) and a natural ring-out; the notes of one cue overlap into a short phrase.
 * Plain JVM code, so it can be tested without a device.
 */
object Chime {
    const val RATE = 44_100

    private const val E5 = 659.25
    private const val A5 = 880.0
    private const val C5 = 523.25
    private const val G5 = 783.99
    private const val C6 = 1046.5

    /** Overtone ratio, loudness and ring time in seconds. */
    private val partials = listOf(Triple(1.0, 1.0, 0.42), Triple(2.0, 0.22, 0.20), Triple(3.0, 0.06, 0.11))

    /** The loudest sample of a chime, as a fraction of full scale: about half of what the old beeps used. */
    const val PEAK = 0.42

    private const val TICK_PEAK = 0.28

    private val sounds = ConcurrentHashMap<Cue, ShortArray>()

    /** The samples of a cue; made once, then kept. */
    fun pcm(cue: Cue): ShortArray = sounds.getOrPut(cue) { synthesise(cue) }

    private fun synthesise(cue: Cue): ShortArray = when (cue) {
        Cue.RUN -> phrase(listOf(E5 to 0.55, A5 to 0.9), step = 0.13)
        Cue.WALK -> phrase(listOf(A5 to 0.55, E5 to 0.9), step = 0.13)
        Cue.DONE -> phrase(listOf(C5 to 0.6, E5 to 0.6, G5 to 0.6, C6 to 1.3), step = 0.12)
        Cue.TICK -> tick()
    }

    /** Notes as (frequency, ring seconds); each next note starts [step] seconds after the previous one. */
    private fun phrase(notes: List<Pair<Double, Double>>, step: Double): ShortArray {
        val total = notes.withIndex().maxOf { (i, n) -> i * step + n.second }
        val mix = DoubleArray((RATE * total).toInt() + 1)
        notes.forEachIndexed { i, (freq, ring) ->
            val start = (RATE * i * step).toInt()
            note(freq, ring).forEachIndexed { k, v -> mix[start + k] += v }
        }
        val loudest = mix.maxOf { abs(it) }
        return toPcm(mix, PEAK / loudest)
    }

    private fun note(freq: Double, ring: Double): DoubleArray {
        val n = (RATE * ring).toInt()
        return DoubleArray(n) { i ->
            val t = i.toDouble() / RATE
            var x = 0.0
            for ((ratio, amp, tau) in partials) x += amp * exp(-t / tau) * sin(2 * PI * freq * ratio * t)
            x * smoothStart(t, 0.006) * min(1.0, (ring - t) / 0.04)
        }
    }

    /** A soft wooden "tock": one short note without overtones, quieter than the chimes. */
    private fun tick(): ShortArray {
        val n = (RATE * 0.09).toInt()
        val samples = DoubleArray(n) { i ->
            val t = i.toDouble() / RATE
            exp(-t / 0.018) * sin(2 * PI * 880.0 * t) * smoothStart(t, 0.003)
        }
        return toPcm(samples, TICK_PEAK)
    }

    /** Rises from 0 to 1 over [seconds] along half a cosine, so a note never starts with a click. */
    private fun smoothStart(t: Double, seconds: Double) = 0.5 - 0.5 * cos(PI * min(1.0, t / seconds))

    private fun toPcm(samples: DoubleArray, gain: Double) = ShortArray(samples.size) {
        (samples[it] * gain).coerceIn(-1.0, 1.0).times(Short.MAX_VALUE).toInt().toShort()
    }
}
