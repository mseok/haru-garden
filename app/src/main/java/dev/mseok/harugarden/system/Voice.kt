package dev.mseok.harugarden.system

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import dev.mseok.harugarden.workout.Cue
import dev.mseok.harugarden.workout.Tone
import java.util.Locale
import java.util.concurrent.Executors

/** What a workout sounds like: spoken cues in Korean, or only tones when [speak] is off or the phone has no Korean voice. */
class Voice(context: Context, private val speak: Boolean) {
    private val audio = context.getSystemService(AudioManager::class.java)
    // Plays at the media volume, so it is heard with the ringer off and in the same ear as the music.
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(attributes).build()
    private val tones = Executors.newSingleThreadExecutor()
    private var ready = false
    /** Said as soon as the speech engine is ready, which is a moment after the workout starts. */
    private var waiting: String? = null
    @Volatile private var latest = 0
    /** True during a set: the music stays quiet the whole time instead of going up and down with every number. */
    @Volatile var quiet = false
        set(on) {
            if (field == on) return
            field = on
            if (on) audio.requestAudioFocus(focus) else if (!ready || !speech.isSpeaking) audio.abandonAudioFocusRequest(focus)
        }
    private lateinit var speech: TextToSpeech
    val muted: Boolean get() = audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0
    /** Turns the sound up to a third, with the phone's own slider showing it. */
    fun louder() = audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) / 3, AudioManager.FLAG_SHOW_UI)

    init {
        speech = TextToSpeech(context) { status ->
            ready = speak && status == TextToSpeech.SUCCESS && speech.setLanguage(Locale.KOREAN) >= TextToSpeech.LANG_AVAILABLE
            if (ready) { speech.setAudioAttributes(attributes); waiting?.let(::say) }
            waiting = null
        }
        speech.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) = release(id)
            override fun onStop(id: String, interrupted: Boolean) = release(id)
            @Deprecated("Deprecated in Java") override fun onError(id: String) = release(id)
        })
    }

    fun play(cue: Cue) {
        val spoken = cue.say != null && ready
        if (cue.tone != null && (!spoken || cue.tone == Tone.TICK || cue.tone == Tone.DONE)) tones.execute { Chime.tone(cue.tone) }
        cue.say?.let(::say)
    }

    fun say(text: String) {
        if (!ready) { waiting = text; return }
        latest++
        audio.requestAudioFocus(focus)
        speech.speak(text, TextToSpeech.QUEUE_FLUSH, null, "$latest")
    }

    fun hush() { waiting = null; if (ready) speech.stop() }
    fun close() { quiet = false; speech.shutdown(); tones.shutdown(); audio.abandonAudioFocusRequest(focus) }

    /** A cue cut off by the next one must not turn the music up again in the middle of that next one. */
    private fun release(id: String) { if (id == "$latest" && !quiet) audio.abandonAudioFocusRequest(focus) }
}
