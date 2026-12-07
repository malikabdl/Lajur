package com.customadas.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

/**
 * Suara Indonesia bersama (v1.0 navigasi → v1.2 juga peringatan) lewat TextToSpeech Android.
 * Audio focus TRANSIENT_MAY_DUCK (musik dikecilkan). Dibuat sekali oleh AdasService (main thread).
 *  - [speakUrgent]: peringatan keselamatan — memotong apa pun yang sedang diucapkan.
 *  - [speak]: navigasi/info — dilewati selama [URGENT_HOLD_MS] setelah peringatan agar tidak menimpanya.
 */
class Voice(context: Context) {
    private val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attrs)
        .build()

    @Volatile var ready = false
        private set
    /** false = paket suara Indonesia tidak ada di perangkat (tetap bicara dengan suara bawaan). */
    @Volatile var indonesian = false
        private set

    private var tts: TextToSpeech? = null

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val t = tts ?: return@TextToSpeech
            if (status != TextToSpeech.SUCCESS) { Log.w(TAG, "TTS gagal init ($status)"); return@TextToSpeech }
            val r = t.setLanguage(Locale("id", "ID"))
            indonesian = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED
            if (!indonesian) Log.w(TAG, "Suara bahasa Indonesia tidak tersedia; pakai suara bawaan")
            t.setAudioAttributes(attrs)
            t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) = Unit
                override fun onDone(id: String?) { am.abandonAudioFocusRequest(focus) }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { am.abandonAudioFocusRequest(focus) }
            })
            ready = true
        }
    }

    @Volatile private var urgentUntil = 0L

    fun speak(text: String) {
        val t = tts ?: return
        if (!ready || text.isEmpty()) return
        if (SystemClock.elapsedRealtime() < urgentUntil) return
        am.requestAudioFocus(focus)
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "nav")
    }

    /** @return false bila TTS belum siap (pemanggil memakai nada sebagai gantinya). */
    fun speakUrgent(text: String): Boolean {
        val t = tts ?: return false
        if (!ready || text.isEmpty()) return false
        urgentUntil = SystemClock.elapsedRealtime() + URGENT_HOLD_MS
        am.requestAudioFocus(focus)
        t.speak(text, TextToSpeech.QUEUE_FLUSH, null, "alert")
        return true
    }

    fun stop() {
        tts?.stop()
        am.abandonAudioFocusRequest(focus)
    }

    fun release() {
        tts?.shutdown()
        tts = null
        ready = false
    }

    private companion object {
        const val TAG = "Voice"
        const val URGENT_HOLD_MS = 3000L
    }
}
