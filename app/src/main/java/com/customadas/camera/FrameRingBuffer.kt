package com.customadas.camera

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Ring buffer 3-slot untuk frame I420 1280x720 (AGENTS.md §2.3 — zero-allocation).
 *
 * Produsen (callback native kamera) menyalin frame ke slot bebas lewat
 * [write]; konsumen (worker ADAS/YOLO) mengambil frame TERBARU lewat
 * [acquireLatest] lalu wajib [release]. Frame lama otomatis terlewati (drop)
 * bila konsumen lebih lambat dari kamera — latensi tetap rendah.
 *
 * Semua buffer dialokasikan sekali di konstruktor. Hot path tidak membuat objek.
 */
class FrameRingBuffer(val frameSize: Int = I420_1280x720, slots: Int = 3) {

    private val buffers = Array(slots) { ByteArray(frameSize) }
    private val seq = LongArray(slots)
    private val readerSlot = AtomicInteger(-1)
    private val latestSlot = AtomicInteger(-1)
    private val counter = AtomicLong(0)
    private val lock = Any()

    /** Jumlah frame yang ditulis sejak start. */
    val written: Long get() = counter.get()

    /**
     * Salin frame ke slot bebas (bukan yang sedang dibaca, bukan yang terbaru).
     * @return false bila ukuran frame tidak sesuai.
     */
    fun write(frame: ByteArray): Boolean {
        if (frame.size < frameSize) return false
        val slot: Int
        synchronized(lock) {
            val reading = readerSlot.get()
            val latest = latestSlot.get()
            var s = 0
            while (s == reading || s == latest) s++
            slot = s
        }
        System.arraycopy(frame, 0, buffers[slot], 0, frameSize)
        synchronized(lock) {
            seq[slot] = counter.incrementAndGet()
            latestSlot.set(slot)
            (lock as Object).notifyAll()   // bangunkan konsumen yang menunggu di [awaitNewer]
        }
        return true
    }

    /**
     * Ambil slot terbaru yang lebih baru dari [lastSeq].
     * @return indeks slot, atau -1 jika belum ada frame baru.
     */
    fun acquireLatest(lastSeq: Long): Int {
        synchronized(lock) {
            val latest = latestSlot.get()
            if (latest < 0 || seq[latest] <= lastSeq) return -1
            readerSlot.set(latest)
            return latest
        }
    }

    /**
     * Salin frame terbaru ke [dst] (untuk konsumen sekunder, mis. kalibrasi checkerboard)
     * TANPA mengganggu slot pembaca worker. Disalin di dalam lock: produsen tunggal tidak
     * pernah menulis ke slot 'latest', jadi isi tidak berubah selama penyalinan (~0.3 ms).
     * @return nomor urut frame yang disalin, atau -1 bila belum ada frame.
     */
    fun copyLatest(dst: ByteArray): Long {
        require(dst.size >= frameSize)
        synchronized(lock) {
            val latest = latestSlot.get()
            if (latest < 0) return -1
            System.arraycopy(buffers[latest], 0, dst, 0, frameSize)
            return seq[latest]
        }
    }

    /** Nomor urut frame terbaru (0 = belum ada). Murah — dipakai untuk cek sebelum [copyLatest]. */
    fun latestSequence(): Long {
        synchronized(lock) {
            val latest = latestSlot.get()
            return if (latest < 0) 0L else seq[latest]
        }
    }

    /**
     * Blok sampai ada frame dengan nomor urut > [lastSeq] atau [timeoutMs] habis (pengganti polling
     * sleep 4 ms). Tanpa alokasi. @return true bila ada frame baru.
     */
    fun awaitNewer(lastSeq: Long, timeoutMs: Long): Boolean {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        synchronized(lock) {
            while (true) {
                val latest = latestSlot.get()
                if (latest >= 0 && seq[latest] > lastSeq) return true
                val remainingMs = (deadline - System.nanoTime()) / 1_000_000L
                if (remainingMs <= 0L) return false
                try {
                    (lock as Object).wait(remainingMs)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return false
                }
            }
        }
    }

    fun buffer(slot: Int): ByteArray = buffers[slot]

    fun sequence(slot: Int): Long = seq[slot]

    fun release(slot: Int) {
        synchronized(lock) {
            if (readerSlot.get() == slot) readerSlot.set(-1)
        }
    }

    companion object {
        /** 1280 * 720 * 3 / 2 = 1,382,400 = 0x151800 (ukuran frame ADAS F-Vision) */
        const val I420_1280x720 = 1280 * 720 * 3 / 2
    }
}
