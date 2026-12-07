package com.customadas.util

import androidx.compose.runtime.mutableStateOf
import java.util.Locale

/** Bahasa tampilan + suara app. Default [EN]; dipilih di Pengaturan → Tampilan. */
enum class AppLang(val tag: String, val locale: Locale) {
    EN("en", Locale.US),
    ID("id", Locale("id", "ID"));

    companion object {
        fun of(tag: String?): AppLang = values().firstOrNull { it.tag == tag } ?: EN
    }
}

/**
 * v1.8: bahasa aktif. Disimpan sebagai snapshot state Compose → setiap composable yang memanggil [tr] saat
 * tersusun otomatis tersusun ulang bila bahasa diganti (tanpa membuat ulang activity / surface GL).
 * Dibaca juga dari thread lain (suara, navigasi, widget) — baca snapshot global aman lintas thread.
 */
object I18n {
    private val state = mutableStateOf(AppLang.EN)

    var lang: AppLang
        get() = state.value
        set(v) { if (state.value != v) state.value = v }

    val isId: Boolean get() = lang == AppLang.ID

    /** Locale untuk angka/tanggal (desimal koma di ID, titik di EN). */
    val locale: Locale get() = lang.locale

    /** Format jam HUD: 14.05 (ID) / 14:05 (EN). */
    val clockPattern: String get() = if (isId) "HH.mm" else "HH:mm"
}

/** Teks dalam bahasa aktif. Setiap teks yang dilihat pengguna ditulis dalam KEDUA bahasa di tempat ia dipakai. */
fun tr(en: String, id: String): String = if (I18n.lang == AppLang.ID) id else en

/** `String.format` dengan locale bahasa aktif. */
fun fmt(format: String, vararg args: Any?): String = String.format(I18n.locale, format, *args)
