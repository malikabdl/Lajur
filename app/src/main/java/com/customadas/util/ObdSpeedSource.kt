package com.customadas.util

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.os.Process
import android.os.SystemClock
import android.util.Log
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Kecepatan dari adaptor OBD-II ELM327 Bluetooth (SPP) — Fase 4.
 *
 * Lebih akurat & responsif dibanding GPS (tanpa lag, jalan di terowongan/parkiran,
 * akurat di kecepatan rendah). Thread sendiri: connect -> init AT -> polling "010D" ~5 Hz,
 * reconnect otomatis tiap [RETRY_MS] bila putus. Perangkat dipilih dari daftar paired:
 * alamat MAC tersimpan, atau otomatis berdasarkan nama (OBD/ELM/V-LINK/...).
 *
 * targetSdk 29: izin BLUETOOTH + BLUETOOTH_ADMIN (normal) cukup; adaptor harus sudah
 * di-pair dari Pengaturan Bluetooth head unit (PIN biasanya 1234 / 0000).
 */
class ObdSpeedSource {

    enum class Status { OFF, NO_ADAPTER, NOT_PAIRED, CONNECTING, CONNECTED, NO_DATA, ERROR }

    @Volatile var status = Status.OFF
        private set
    @Volatile var deviceName = ""
        private set
    @Volatile var speedKmh = 0f
        private set
    @Volatile var lastUpdateMs = 0L
        private set

    // ---- v1.9 data mesin (dibaca jarang, di sela polling kecepatan) ----
    /** Suhu cairan pendingin °C; [Int.MIN_VALUE] = belum/tidak didukung. */
    @Volatile var coolantC = Int.MIN_VALUE
        private set
    /** Putaran mesin rpm; −1 = belum/tidak didukung. */
    @Volatile var rpm = -1
        private set
    /** Tegangan aki di soket OBD (ATRV); NaN = belum. */
    @Volatile var voltage = Float.NaN
        private set
    /** Kode kerusakan tersimpan (mode 03); null = belum dibaca. */
    @Volatile var dtcs: List<String>? = null
        private set
    /** v1.20.4: PID mode 01 yang didukung ECU (dari 0100/0120 saat sambung); null = belum dibaca / tak dijawab. */
    @Volatile var supportedPids: IntArray? = null
        private set
    /** Waktu (elapsedRealtime) data mesin terakhir; dipakai untuk menolak nilai basi. */
    @Volatile var engineUpdateMs = 0L
        private set

    /** MAC adaptor pilihan; kosong = pilih otomatis dari nama. */
    @Volatile var preferredAddress: String = ""

    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile private var socket: BluetoothSocket? = null

    val isFresh: Boolean get() = status == Status.CONNECTED && SystemClock.elapsedRealtime() - lastUpdateMs < FRESH_MS

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "ObdSpeed").apply { start() }
    }

    fun stop() {
        running = false
        closeSocket()
        thread?.interrupt()
        thread?.join(1500)
        thread = null
        status = Status.OFF
        coolantC = Int.MIN_VALUE; rpm = -1; voltage = Float.NaN; dtcs = null
    }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        while (running) {
            try {
                session()
            } catch (_: InterruptedException) {
                break
            } catch (t: Throwable) {
                if (running) {
                    status = Status.ERROR
                    Log.w(TAG, "OBD: $t")
                }
            } finally {
                closeSocket()
            }
            if (!running) break
            try {
                Thread.sleep(RETRY_MS)
            } catch (_: InterruptedException) {
                break
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun session() {
        @Suppress("DEPRECATION")
        val adapter = BluetoothAdapter.getDefaultAdapter()
        if (adapter == null || !adapter.isEnabled) {
            status = Status.NO_ADAPTER
            return
        }
        val device = pickDevice(adapter.bondedDevices ?: emptySet())
        if (device == null) {
            status = Status.NOT_PAIRED
            return
        }
        deviceName = device.name ?: device.address
        status = Status.CONNECTING
        adapter.cancelDiscovery()
        val s = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
        socket = s
        s.connect()
        val input = s.inputStream
        val output = s.outputStream
        for (cmd in Elm327.INIT_COMMANDS) {
            command(output, input, cmd, if (cmd == "ATZ") 3000L else 1500L)
        }
        val can = Elm327.isCanProtocol(command(output, input, Elm327.PROTOCOL_CMD, 1500L))
        // v1.20.4: daftar PID yang didukung ECU → layar Diagnostik (sekali per sambungan)
        Elm327.parseSupportedPids(command(output, input, Elm327.SUPPORTED_PIDS_CMD, 3000L), 0)?.let { a ->
            val b = if (0x20 in a) Elm327.parseSupportedPids(command(output, input, Elm327.SUPPORTED_PIDS_CMD_2, 2000L), 0x20) else null
            supportedPids = if (b == null) a else a + b
        }
        Log.i(TAG, "OBD terhubung: $deviceName (CAN=$can, pid=${supportedPids?.size ?: -1})")
        var misses = 0
        var loopN = 0
        var lastDtcMs = Long.MIN_VALUE / 2
        while (running) {
            val t0 = SystemClock.elapsedRealtime()
            loopN++
            // data mesin: rpm tiap 5 putaran (1 s), suhu tiap 10 (2 s), tegangan tiap 25 (5 s), DTC saat sambung + tiap 5 menit
            if (loopN % 5 == 0) Elm327.parseRpm(command(output, input, Elm327.RPM_PID, 1500L))?.let { rpm = it; engineUpdateMs = t0 }
            if (loopN % 10 == 3) Elm327.parseCoolantC(command(output, input, Elm327.COOLANT_PID, 1500L))?.let { coolantC = it; engineUpdateMs = t0 }
            if (loopN % 25 == 7) Elm327.parseVoltage(command(output, input, Elm327.VOLTAGE_CMD, 1500L))?.let { voltage = it; engineUpdateMs = t0 }
            if (t0 - lastDtcMs >= DTC_PERIOD_MS && loopN > 2) {
                lastDtcMs = t0
                Elm327.parseDtcs(command(output, input, Elm327.DTC_CMD, 4000L), can)?.let { dtcs = it }
            }
            val v = Elm327.parseSpeedKmh(command(output, input, Elm327.SPEED_PID, 2000L))
            if (v != null) {
                speedKmh = v.toFloat()
                lastUpdateMs = SystemClock.elapsedRealtime()
                status = Status.CONNECTED
                misses = 0
            } else if (++misses >= 10) {
                status = Status.NO_DATA   // ECU tidak menjawab (kunci kontak OFF?)
            }
            val wait = POLL_MS - (SystemClock.elapsedRealtime() - t0)
            if (wait > 0) Thread.sleep(wait)
        }
    }

    @SuppressLint("MissingPermission")
    private fun pickDevice(bonded: Set<BluetoothDevice>): BluetoothDevice? {
        val pref = preferredAddress
        if (pref.isNotEmpty()) bonded.firstOrNull { it.address.equals(pref, ignoreCase = true) }?.let { return it }
        return bonded.firstOrNull { Elm327.looksLikeObd(it.name) }
    }

    /** Kirim perintah, baca sampai prompt '>' atau timeout. */
    private fun command(out: OutputStream, input: InputStream, cmd: String, timeoutMs: Long): String {
        out.write((cmd + "\r").toByteArray(Charsets.US_ASCII))
        out.flush()
        val sb = StringBuilder(64)
        val deadline = SystemClock.elapsedRealtime() + timeoutMs
        while (SystemClock.elapsedRealtime() < deadline) {
            if (input.available() > 0) {
                val c = input.read()
                if (c < 0) throw java.io.IOException("stream tertutup")
                if (c == '>'.code) break
                sb.append(c.toChar())
            } else {
                Thread.sleep(5)
            }
        }
        return sb.toString()
    }

    private fun closeSocket() {
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        socket = null
    }

    companion object {
        private const val TAG = "ObdSpeed"
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
        private const val POLL_MS = 200L
        private const val RETRY_MS = 5000L
        const val FRESH_MS = 1500L
        private const val DTC_PERIOD_MS = 5 * 60_000L

        /** Daftar perangkat paired (nama, alamat) untuk dipilih di Pengaturan. */
        @SuppressLint("MissingPermission")
        fun pairedDevices(): List<Pair<String, String>> = try {
            @Suppress("DEPRECATION")
            BluetoothAdapter.getDefaultAdapter()?.bondedDevices
                ?.map { (it.name ?: it.address) to it.address }
                ?.sortedByDescending { Elm327.looksLikeObd(it.first) }
                ?: emptyList()
        } catch (_: SecurityException) {
            emptyList()
        }
    }
}
