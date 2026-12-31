package dev.mseok.harugarden.system

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import dev.mseok.harugarden.workout.Tone
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** A soft plucked note per check. Each further check of the day is one step higher, and a full day plays a chord. */
object Chime {
    private const val RATE = 22_050
    private val scale = doubleArrayOf(523.25, 587.33, 659.25, 783.99, 880.0, 1046.5)
    private val chord = listOf(523.25 to 0.0, 659.25 to 0.09, 783.99 to 0.18, 1046.5 to 0.30)

    fun check(count: Int) = play(listOf(scale[(count - 1).coerceIn(scale.indices)] to 0.0), 0.7)
    fun bloom() = play(chord, 1.5)
    /** Workout signals. They play like navigation, at the media volume, because the ringer is often off. */
    fun tone(tone: Tone) = when (tone) {
        Tone.REP -> play(listOf(659.25 to 0.0), 0.25, true)
        Tone.TICK -> play(listOf(880.0 to 0.0), 0.25, true)
        Tone.LAST_REP -> play(listOf(987.77 to 0.0, 987.77 to 0.14), 0.5, true)
        Tone.GO -> play(listOf(1318.5 to 0.0), 0.5, true)
        Tone.DONE -> play(listOf(659.25 to 0.0, 880.0 to 0.12, 1318.5 to 0.24), 0.9, true)
    }

    fun samples(notes: List<Pair<Double, Double>>, seconds: Double): ShortArray = ShortArray((RATE * seconds).toInt()) { i ->
        val t = i.toDouble() / RATE
        val sum = notes.sumOf { (pitch, start) ->
            val u = t - start
            if (u < 0) 0.0 else minOf(u / 0.004, 1.0) * exp(-u * 5.5) * (sin(2 * PI * pitch * u) + 0.25 * sin(4 * PI * pitch * u) * exp(-u * 6))
        }
        val fadeOut = ((seconds - t) / 0.05).coerceIn(0.0, 1.0)
        (sum / (1.25 * maxOf(1, notes.size / 2)) * 0.30 * fadeOut * Short.MAX_VALUE).toInt().coerceIn(-32_768, 32_767).toShort()
    }

    private fun play(notes: List<Pair<Double, Double>>, seconds: Double, media: Boolean = false) {
        runCatching {
            val data = samples(notes, seconds)
            val track = AudioTrack.Builder()
                // Follows the ringer: silent mode keeps it silent.
                .setAudioAttributes(AudioAttributes.Builder().setUsage(if (media) AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(data.size * 2)
                .build()
            track.write(data, 0, data.size)
            track.notificationMarkerPosition = data.size - 1
            track.setPlaybackPositionUpdateListener(object : AudioTrack.OnPlaybackPositionUpdateListener {
                override fun onMarkerReached(t: AudioTrack) = t.release()
                override fun onPeriodicNotification(t: AudioTrack) = Unit
            })
            track.play()
        }
    }
}
