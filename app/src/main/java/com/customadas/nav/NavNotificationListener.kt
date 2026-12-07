package com.customadas.nav

import android.app.Notification
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Membaca notifikasi navigasi Google Maps / Waze (v1.0) → [ExternalNavHub].
 *
 * Hanya paket navigasi yang diproses; isi notifikasi TIDAK disimpan ke file dan TIDAK dikirim ke mana pun.
 * Izin: Pengaturan Android → Akses notifikasi, atau (head unit tanpa layar itu):
 * `adb shell cmd notification allow_listener com.customadas.teslakw/com.customadas.nav.NavNotificationListener`
 */
class NavNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        ExternalNavHub.listenerConnected = true
        Log.i(TAG, "listener notifikasi terhubung")
        try { activeNotifications?.forEach { handle(it) } } catch (e: Exception) { Log.w(TAG, "scan awal gagal: $e") }
    }

    override fun onListenerDisconnected() {
        ExternalNavHub.listenerConnected = false
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val cur = ExternalNavHub.latest.get() ?: return
        if (cur.key == sbn.key) ExternalNavHub.latest.compareAndSet(cur, null)
    }

    private fun handle(sbn: StatusBarNotification) {
        val src = NavNotificationParser.sourceOf(sbn.packageName) ?: return
        val n = sbn.notification ?: return
        if (!sbn.isOngoing && n.category != Notification.CATEGORY_NAVIGATION) return
        val ex = n.extras ?: return
        val p = NavNotificationParser.parse(
            ex.getCharSequence(Notification.EXTRA_TITLE),
            ex.getCharSequence(Notification.EXTRA_TEXT),
            ex.getCharSequence(Notification.EXTRA_SUB_TEXT),
            ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
        ) ?: return
        val prev = ExternalNavHub.latest.get()
        // ikon hanya didekode ulang bila notifikasi berganti instruksi (hemat CPU)
        val icon = if (prev != null && prev.key == sbn.key && prev.instruction == p.instruction) prev.icon else iconOf(n)
        ExternalNavHub.latest.set(
            ExternalNav(src, p.distanceM, p.instruction, p.roadName, p.maneuver, p.etaText, icon, SystemClock.elapsedRealtime(), sbn.key)
        )
    }

    private fun iconOf(n: Notification): Bitmap? = try {
        val d = n.getLargeIcon()?.loadDrawable(this)
        if (d == null) null else {
            val bmp = Bitmap.createBitmap(ICON_PX, ICON_PX, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, ICON_PX, ICON_PX)
            d.draw(Canvas(bmp))
            bmp
        }
    } catch (e: Exception) {
        null
    }

    private companion object {
        const val TAG = "NavNotif"
        const val ICON_PX = 128
    }
}
