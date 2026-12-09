package com.customadas.service

import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log

/**
 * Pemutar nada peringatan (v1.2: hanya pemutar; logika ada di [com.customadas.assist.AssistCenter]).
 * ToneGenerator dibuat sekali. Stream MUSIC: di head unit diarahkan ke speaker mobil & ikut di-mix dengan navigasi.
 */
class AlertSounder {
    private var tone: ToneGenerator? = null
    /** v1.9.3: generator kedua bervolume rendah (volume ToneGenerator tetap sejak dibuat). */
    private var quiet: ToneGenerator? = null

    fun start() {
        if (tone == null) tone = create(VOLUME)
        if (quiet == null) quiet = create(QUIET_VOLUME)
    }

    private fun create(volume: Int): ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_MUSIC, volume)
    } catch (t: RuntimeException) {
        Log.w(TAG, "ToneGenerator tidak tersedia: $t")
        null
    }

    fun stop() {
        tone?.release(); tone = null
        quiet?.release(); quiet = null
    }

    /** v1.9.3: nada pelan "siap-siap" yang tidak mengagetkan — mis. lampu merah sudah lama. */
    fun soft() { quiet?.startTone(ToneGenerator.TONE_PROP_PROMPT, 300) }

    fun play(t: AlertPolicy.Tone) {
        val g = tone ?: return
        when (t) {
            AlertPolicy.Tone.FCW_CRITICAL -> g.startTone(ToneGenerator.TONE_CDMA_HIGH_L, 450)
            AlertPolicy.Tone.FCW_CAUTION -> g.startTone(ToneGenerator.TONE_PROP_BEEP2, 300)
            AlertPolicy.Tone.LDW -> g.startTone(ToneGenerator.TONE_PROP_ACK, 350)
            AlertPolicy.Tone.NONE -> Unit
        }
    }

    /** Nada lembut untuk info (batas kecepatan, mobil depan jalan, istirahat). */
    fun chime() { tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 200) }

    private companion object {
        const val TAG = "AlertSounder"
        const val VOLUME = 90   // 0..100 relatif volume stream
        const val QUIET_VOLUME = 35
    }
}
