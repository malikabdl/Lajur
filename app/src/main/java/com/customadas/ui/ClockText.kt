package com.customadas.ui

import com.customadas.util.I18n
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/** v1.5 (G3): teks jam HUD (murni; terpisah dari HUDOverlay yang memuat Typeface Android). */
object ClockText {
    /** "14.08" — 24 jam, pemisah titik seperti penulisan jam di Indonesia. */
    fun format(epochMs: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val c = Calendar.getInstance(tz).apply { timeInMillis = epochMs }
        return String.format(Locale.US, if (I18n.isId) "%02d.%02d" else "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }
}
