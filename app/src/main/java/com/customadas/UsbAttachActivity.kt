package com.customadas

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.customadas.service.AdasService

/**
 * v1.21.1: penerima USB_DEVICE_ATTACHED dashcam F-Vision, tanpa tampilan.
 *
 * Dulu filter ini ada di [MainActivity]: setiap kali dashcam terdaftar ulang di USB (mis. firmware macet lalu
 * reset tiap ±22 s), Android membawa layar Lajur ke depan menutupi app lain. Kini:
 *  - Lajur sudah berjalan ([AdasService.running]) → tidak membuka apa pun; worker pipeline menyambung sendiri.
 *  - Lajur belum berjalan (dashcam dicolok / head unit baru menyala) → buka [MainActivity] seperti dulu.
 * Izin USB "selalu gunakan" tersimpan per paket, jadi tetap berlaku setelah filter pindah ke activity ini.
 */
class UsbAttachActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdasService.running) {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        finish()
    }
}
