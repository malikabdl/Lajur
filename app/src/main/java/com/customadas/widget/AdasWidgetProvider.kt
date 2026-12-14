package com.customadas.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import com.customadas.service.AdasService

/**
 * Widget homescreen 4×2 (v1.1) — cadangan bila launcher tidak bisa menampilkan app di kartu.
 * Isi didorong [WidgetUpdater] dari [AdasService] (≤ 1 Hz, hanya saat berubah); di sini hanya keadaan awal / mati.
 */
class AdasWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        if (AdasService.running) {
            WidgetUpdater.invalidate()        // service mengirim isi lengkap pada tick berikutnya
        } else {
            WidgetRenderer.push(context, manager, appWidgetIds, WidgetModel.OFF)
        }
    }

    /** v1.21: ukuran widget diubah → kirim ulang (API < 31 memilih penuh/ringkas dari ukuran baru). */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, appWidgetId: Int, newOptions: android.os.Bundle) {
        onUpdate(context, manager, intArrayOf(appWidgetId))
    }
}
