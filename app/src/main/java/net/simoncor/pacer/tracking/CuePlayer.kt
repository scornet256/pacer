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
import android.util.Log
import net.simoncor.pacer.domain.Cue
import net.simoncor.pacer.settings.AlarmMode

/**
 * The only sounds Pacer makes: a rising chime to start running, a falling one for a walk, a four-note chime when the
 * schedule is done, and a soft tick in each of the last seconds before a change. Each comes with a vibration
 * pattern. The sounds are synthesised by [Chime].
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
        if (mode != AlarmMode.VIBRATION) {
            try {
                tone(cue)
            } catch (e: Exception) {
                // No sound (audio busy or unavailable) must never stop the run; the vibration still comes.
                Log.w("Pacer", "Cue sound failed", e)
            }
        }
        if (mode != AlarmMode.SOUND) vibrate(cue)
    }

    private fun tone(cue: Cue) {
        val pcm = Chime.pcm(cue)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .build()
        audio.requestAudioFocus(focus)
        var track: AudioTrack? = null
        fun done() {
            track?.release()
            audio.abandonAudioFocusRequest(focus)
        }
        try {
            track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(Chime.RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track.write(pcm, 0, pcm.size)
            track.play()
        } catch (e: Exception) {
            // Without this, music would stay turned down.
            done()
            throw e
        }
        handler.postDelayed(::done, pcm.size * 1000L / Chime.RATE + 400)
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
}
