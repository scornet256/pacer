package net.simoncor.pacer.tracking

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin
import net.simoncor.pacer.domain.Cue
import net.simoncor.pacer.settings.AlarmMode

/**
 * The only sounds Pacer makes: a rising two-tone to start running, a falling one for a break, three notes when the
 * schedule is done, and a short tick in the last seconds before a change. Each comes with a vibration pattern.
 */
class CuePlayer(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private val vibrator: Vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java).defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)
        }

    fun play(cue: Cue, mode: AlarmMode) {
        if (mode != AlarmMode.VIBRATION) runCatching { tone(cue) }
        if (mode != AlarmMode.SOUND) vibrate(cue)
    }

    private fun tone(cue: Cue) {
        val notes = when (cue) {
            Cue.RUN -> listOf(660.0 to 160, 990.0 to 260)
            Cue.WALK -> listOf(990.0 to 160, 660.0 to 260)
            Cue.DONE -> listOf(660.0 to 160, 830.0 to 160, 990.0 to 360)
            Cue.TICK -> listOf(1200.0 to 60)
        }
        val pcm = synth(notes)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .build()
        audio.requestAudioFocus(focus)
        val track = AudioTrack.Builder()
            .setAudioAttributes(attributes)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()
        track.write(pcm, 0, pcm.size)
        track.play()
        val millis = pcm.size * 1000L / RATE
        handler.postDelayed({
            track.release()
            audio.abandonAudioFocusRequest(focus)
        }, millis + 400)
    }

    private fun vibrate(cue: Cue) {
        val pattern = when (cue) {
            Cue.RUN -> longArrayOf(0, 700)
            Cue.WALK -> longArrayOf(0, 180, 120, 180)
            Cue.DONE -> longArrayOf(0, 250, 150, 250, 150, 250)
            Cue.TICK -> longArrayOf(0, 40)
        }
        val effect = VibrationEffect.createWaveform(pattern, -1)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            vibrator.vibrate(effect)
        }
    }

    private fun synth(notes: List<Pair<Double, Int>>): ShortArray {
        val gap = RATE * 30 / 1000
        val total = notes.sumOf { RATE * it.second / 1000 + gap }
        val out = ShortArray(total)
        var offset = 0
        for ((freq, ms) in notes) {
            val n = RATE * ms / 1000
            val fade = RATE * 8 / 1000
            for (i in 0 until n) {
                val envelope = min(1.0, min(i, n - i).toDouble() / fade)
                out[offset + i] = (sin(2 * PI * freq * i / RATE) * envelope * 0.8 * Short.MAX_VALUE).toInt().toShort()
            }
            offset += n + gap
        }
        return out
    }

    private companion object {
        const val RATE = 44_100
    }
}
