package com.customadas.util

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import java.io.File

/**
 * v1.20: Encoder MP4 H.264 berbasis hardware Android ([MediaCodec] + [MediaMuxer]).
 * 0 library eksternal, 100 % aman 32-bit `armeabi-v7a` (Unisoc UIS7862).
 * Menulis ke file `.tmp` lalu rename atomik ke `.mp4` agar pemadaman mesin mendadak tidak
 * meninggalkan file korup di galeri.
 */
object Mp4ClipEncoder {
    private const val TAG = "Mp4ClipEncoder"
    private const val MIME_AVC = MediaFormat.MIMETYPE_VIDEO_AVC
    const val DEFAULT_W = 1280
    const val DEFAULT_H = 720
    const val DEFAULT_BITRATE = 2_500_000   // 2,5 Mbps -> ±18-20 MB per menit (±4,5 jam dalam 5 GB)
    const val DEFAULT_FPS = 15

    /**
     * Konversi zero-alloc I420 (YYYY... U... V...) → NV12 (YYYY... UVUV...).
     * Dipakai saat hardware encoder Unisoc/Mali meminta `COLOR_FormatYUV420SemiPlanar`.
     * Murni (diuji JVM).
     */
    fun i420ToNv12(src: ByteArray, dst: ByteArray, w: Int, h: Int) {
        val ySize = w * h
        val uvSize = ySize / 4
        System.arraycopy(src, 0, dst, 0, ySize)
        var d = ySize
        val uOff = ySize
        val vOff = ySize + uvSize
        for (i in 0 until uvSize) {
            dst[d++] = src[uOff + i]
            dst[d++] = src[vOff + i]
        }
    }

    /** Konversi ARGB_8888 → I420 (BT.601 full-range) untuk mengonversi urutan JPEG kejadian menjadi MP4. */
    fun argbToI420(argb: IntArray, dst: ByteArray, w: Int, h: Int) {
        val ySize = w * h
        val uvW = w / 2
        var yi = 0
        var ui = ySize
        var vi = ySize + ySize / 4
        for (y in 0 until h) {
            val evenY = (y and 1) == 0
            for (x in 0 until w) {
                val c = argb[yi]
                val r = (c ushr 16) and 0xFF
                val g = (c ushr 8) and 0xFF
                val b = c and 0xFF
                val luma = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                dst[yi++] = luma.coerceIn(0, 255).toByte()
                if (evenY && (x and 1) == 0) {
                    val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                    val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                    dst[ui++] = u.coerceIn(0, 255).toByte()
                    dst[vi++] = v.coerceIn(0, 255).toByte()
                }
            }
        }
    }

    // ---- v1.20.4: pemilihan encoder (murni, diuji JVM) ----

    /** Format warna input yang bisa kita isi. FLEXIBLE = `COLOR_FormatYUV420Flexible` lewat `getInputImage()`. */
    @Suppress("DEPRECATION")
    const val CF_SEMI_PLANAR = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar   // 21 (NV12)
    @Suppress("DEPRECATION")
    const val CF_PLANAR = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar            // 19 (I420)
    const val CF_FLEXIBLE = MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible        // 0x7F420888

    /** Satu encoder H.264 seperti dilaporkan [MediaCodecList]. */
    data class EncoderInfo(val name: String, val hardware: Boolean, val colorFormats: IntArray)

    /** Encoder terpilih + format warna input yang akan dipakai. */
    data class EncoderChoice(val name: String, val colorFormat: Int, val hardware: Boolean) {
        val formatLabel: String get() = when (colorFormat) {
            CF_SEMI_PLANAR -> "NV12"
            CF_PLANAR -> "I420"
            CF_FLEXIBLE -> "Flexible"
            else -> "0x" + Integer.toHexString(colorFormat)
        }
    }

    /** Nama encoder software bawaan Android (Codec2 / OMX lama). */
    fun isSoftwareName(name: String): Boolean =
        name.startsWith("OMX.google.", true) || name.startsWith("c2.android.", true)

    /**
     * Pilih encoder: hardware lebih dulu (NV12 → I420 → Flexible), baru software. Dulu encoder hardware yang hanya
     * menawarkan Flexible (umum di Codec2 Android 12) dilewati → jatuh ke encoder software yang berat di CPU 32-bit.
     */
    fun chooseEncoder(list: List<EncoderInfo>): EncoderChoice? {
        for (hw in booleanArrayOf(true, false)) {
            for (cf in intArrayOf(CF_SEMI_PLANAR, CF_PLANAR, CF_FLEXIBLE)) {
                val e = list.firstOrNull { it.hardware == hw && it.colorFormats.contains(cf) } ?: continue
                return EncoderChoice(e.name, cf, hw)
            }
        }
        return null
    }

    /** Semua encoder H.264 di perangkat (untuk pemilihan & layar Diagnostik). */
    fun listEncoders(): List<EncoderInfo> {
        val out = ArrayList<EncoderInfo>()
        for (info in MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos) {
            if (!info.isEncoder) continue
            if (info.supportedTypes.none { it.equals(MIME_AVC, ignoreCase = true) }) continue
            val caps = try { info.getCapabilitiesForType(MIME_AVC) } catch (_: Exception) { continue }
            val hw = if (android.os.Build.VERSION.SDK_INT >= 29) info.isHardwareAccelerated else !isSoftwareName(info.name)
            out.add(EncoderInfo(info.name, hw && !isSoftwareName(info.name), caps.colorFormats.copyOf()))
        }
        return out
    }

    /** Encoder yang dipakai sesi terakhir yang berhasil dibuka (null = belum pernah). Untuk Diagnostik. */
    @Volatile var lastChoice: EncoderChoice? = null
        private set

    /** Sesi encoding streaming H.264 → MP4. Dipanggil hanya dari 1 thread background. */
    class Session private constructor(
        private val codec: MediaCodec,
        private val outFile: File,
        private val tmpFile: File,
        private val width: Int,
        private val height: Int,
        private val colorFormat: Int
    ) {
        private val bufInfo = MediaCodec.BufferInfo()
        private val nv12Buf = if (colorFormat == CF_SEMI_PLANAR) ByteArray(width * height * 3 / 2) else null
        private var muxer: MediaMuxer? = null
        private var trackIdx = -1
        private var muxerStarted = false
        private var framesWritten = 0
        /** Jumlah frame yang sudah dimasukkan ke encoder. */
        val frames: Int get() = framesWritten
        private var closed = false

        fun feedI420(i420: ByteArray, ptsUs: Long): Boolean {
            if (closed) return false
            val inIdx = codec.dequeueInputBuffer(10_000L)
            if (inIdx < 0) {
                drain(false)
                return false
            }
            val len: Int
            if (colorFormat == CF_FLEXIBLE) {
                // Tata letak ditentukan encoder (stride/pixelStride per bidang) → tulis lewat Image, tanpa alokasi
                val img = codec.getInputImage(inIdx) ?: return false
                writeI420ToImage(i420, img, width, height)
                len = width * height * 3 / 2
            } else {
                val payload = if (colorFormat == CF_SEMI_PLANAR) {
                    val dst = nv12Buf!!
                    i420ToNv12(i420, dst, width, height)
                    dst
                } else i420
                val inBuf = codec.getInputBuffer(inIdx) ?: return false
                inBuf.clear()
                len = minOf(payload.size, inBuf.capacity())
                inBuf.put(payload, 0, len)
            }
            codec.queueInputBuffer(inIdx, 0, len, ptsUs, 0)
            framesWritten++
            drain(false)
            return true
        }

        private fun drain(eos: Boolean) {
            if (eos) {
                val inIdx = codec.dequeueInputBuffer(50_000L)
                if (inIdx >= 0) {
                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
            }
            var spins = 0
            while (spins++ < 120) {
                val outIdx = codec.dequeueOutputBuffer(bufInfo, if (eos) 15_000L else 0L)
                when {
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!eos) break
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            val m = MediaMuxer(tmpFile.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                            trackIdx = m.addTrack(codec.outputFormat)
                            m.start()
                            muxer = m
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        val isConfig = (bufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0
                        if (outBuf != null && !isConfig && bufInfo.size > 0 && muxerStarted) {
                            outBuf.position(bufInfo.offset)
                            outBuf.limit(bufInfo.offset + bufInfo.size)
                            muxer?.writeSampleData(trackIdx, outBuf, bufInfo)
                        }
                        val done = (bufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                        codec.releaseOutputBuffer(outIdx, false)
                        if (done) break
                    }
                }
            }
        }

        /** Tutup encoder & muxer lalu rename atomik `.tmp` → `.mp4`. Mengembalikan true jika file valid. */
        fun finish(): Boolean {
            if (closed) return false
            closed = true
            var ok = false
            try {
                if (framesWritten > 0) drain(true)
            } catch (e: Exception) {
                Log.w(TAG, "drain EOS gagal: $e")
            }
            try { codec.stop() } catch (_: Exception) {}
            try { codec.release() } catch (_: Exception) {}
            try {
                if (muxerStarted) {
                    muxer?.stop()
                    ok = framesWritten > 0 && tmpFile.exists() && tmpFile.length() > 1024L
                }
            } catch (e: Exception) {
                Log.w(TAG, "muxer stop gagal: $e")
                ok = false
            }
            try { muxer?.release() } catch (_: Exception) {}
            muxer = null

            if (ok) {
                if (outFile.exists()) outFile.delete()
                ok = tmpFile.renameTo(outFile)
            }
            if (!ok) tmpFile.delete()
            return ok
        }

        companion object {
            fun open(outFile: File, width: Int = DEFAULT_W, height: Int = DEFAULT_H,
                     fps: Int = DEFAULT_FPS, bitrate: Int = DEFAULT_BITRATE): Session? {
                outFile.parentFile?.mkdirs()
                val tmp = File(outFile.parentFile, outFile.name + ".tmp")
                if (tmp.exists()) tmp.delete()
                val picked = chosen ?: (try { chooseEncoder(listEncoders()) } catch (_: Exception) { null })
                    .also { chosen = it } ?: return null
                return try {
                    val codec = MediaCodec.createByCodecName(picked.name)
                    val fmt = MediaFormat.createVideoFormat(MIME_AVC, width, height).apply {
                        setInteger(MediaFormat.KEY_COLOR_FORMAT, picked.colorFormat)
                        setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                        setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                    }
                    codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    codec.start()
                    lastChoice = picked
                    Session(codec, outFile, tmp, width, height, picked.colorFormat)
                } catch (e: Exception) {
                    Log.w(TAG, "open encoder gagal (${picked.name} ${picked.formatLabel}): $e")
                    tmp.delete()
                    null
                }
            }

            /** Hasil [chooseEncoder] di-cache per proses (daftar codec tidak berubah saat app hidup). */
            @Volatile private var chosen: EncoderChoice? = null
        }
    }

    /**
     * Salin I420 rapat ke [img] (input encoder Flexible) mengikuti `rowStride`/`pixelStride` tiap bidang.
     * Bidang 0 = Y, 1 = U (Cb), 2 = V (Cr) sesuai kontrak YUV_420_888. Tanpa alokasi.
     */
    fun writeI420ToImage(i420: ByteArray, img: android.media.Image, w: Int, h: Int) {
        val planes = img.planes
        val cw = w / 2
        val ch = h / 2
        copyPlane(i420, 0, w, h, planes[0].buffer, planes[0].rowStride, planes[0].pixelStride)
        copyPlane(i420, w * h, cw, ch, planes[1].buffer, planes[1].rowStride, planes[1].pixelStride)
        copyPlane(i420, w * h + cw * ch, cw, ch, planes[2].buffer, planes[2].rowStride, planes[2].pixelStride)
    }

    /** Salin satu bidang rapat (lebar [pw], tinggi [ph]) dari [src] mulai [srcOff] ke [dst] berstride. Murni (diuji JVM). */
    fun copyPlane(src: ByteArray, srcOff: Int, pw: Int, ph: Int, dst: java.nio.ByteBuffer, rowStride: Int, pixelStride: Int) {
        val base = dst.position()
        if (pixelStride == 1 && rowStride == pw) {
            dst.put(src, srcOff, pw * ph)
            dst.position(base)
            return
        }
        for (y in 0 until ph) {
            val s = srcOff + y * pw
            val rowBase = base + y * rowStride
            if (pixelStride == 1) {
                dst.position(rowBase)
                dst.put(src, s, pw)
            } else {
                // NV12/NV21 berselang: tulis byte demi byte (bidang U & V berbagi memori, bergeser 1 byte)
                val limit = dst.limit()
                var d = rowBase
                for (x in 0 until pw) {
                    if (d < limit) dst.put(d, src[s + x])
                    d += pixelStride
                }
            }
        }
        dst.position(base)
    }

    /** Hasil uji encoder singkat untuk Diagnostik. */
    data class BenchResult(val ok: Boolean, val msPerFrame: Float, val choice: EncoderChoice?, val error: String = "")

    /**
     * Encode [frames] frame abu-abu 1280×720 ke file sementara di [dir] lalu hapus. Mengukur waktu per frame (feed + drain).
     * Panggil dari thread latar. Bisa gagal bila encoder sedang dipakai perekam dashcam (instance terbatas).
     */
    fun benchmark(dir: File, frames: Int = 30): BenchResult {
        val out = File(dir, "lajur_enc_test.mp4")
        val s = Session.open(out, DEFAULT_W, DEFAULT_H, DEFAULT_FPS, DEFAULT_BITRATE)
            ?: return BenchResult(false, Float.NaN, lastChoice, "open")
        val buf = ByteArray(DEFAULT_W * DEFAULT_H * 3 / 2)
        java.util.Arrays.fill(buf, 0, DEFAULT_W * DEFAULT_H, 96.toByte())
        java.util.Arrays.fill(buf, DEFAULT_W * DEFAULT_H, buf.size, 128.toByte())
        var fed = 0
        val t0 = System.nanoTime()
        return try {
            for (i in 0 until frames) {
                buf[(i * 7919) % (DEFAULT_W * DEFAULT_H)] = (i * 13).toByte()   // sedikit berubah antar frame
                if (s.feedI420(buf, i * 1_000_000L / DEFAULT_FPS)) fed++
            }
            val ms = (System.nanoTime() - t0) / 1e6f / frames.coerceAtLeast(1)
            val ok = s.finish() && fed > 0
            BenchResult(ok, ms, lastChoice, if (ok) "" else "finish")
        } catch (e: Exception) {
            s.finish()
            BenchResult(false, Float.NaN, lastChoice, e.javaClass.simpleName)
        } finally {
            out.delete()
        }
    }

    /**
     * Mengonversi folder kejadian/sesi (`000001.jpg ...`) menjadi file `.mp4` H.264 siap putar.
     * Dipanggil di thread background.
     */
    fun encodeJpegDirToMp4(dir: File, outFile: File = File(dir, EVENT_CLIP_NAME), fps: Int = EventRecorder.FPS): Boolean {
        val jpgs = dir.listFiles { f -> f.isFile && f.name.endsWith(".jpg", ignoreCase = true) }
            ?.sortedBy { it.name } ?: return false
        if (jpgs.isEmpty()) return false
        val session = Session.open(outFile, DEFAULT_W, DEFAULT_H, fps = fps.coerceIn(2, 30), bitrate = 2_000_000)
            ?: return false
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
        }
        val argb = IntArray(DEFAULT_W * DEFAULT_H)
        val i420 = ByteArray(DEFAULT_W * DEFAULT_H * 3 / 2)
        val stepUs = 1_000_000L / fps.coerceIn(2, 30)
        var ptsUs = 0L
        return try {
            for (f in jpgs) {
                val bmp = BitmapFactory.decodeFile(f.path, opts) ?: continue
                if (bmp.width != DEFAULT_W || bmp.height != DEFAULT_H) continue
                opts.inBitmap = bmp
                bmp.getPixels(argb, 0, DEFAULT_W, 0, 0, DEFAULT_W, DEFAULT_H)
                argbToI420(argb, i420, DEFAULT_W, DEFAULT_H)
                session.feedI420(i420, ptsUs)
                ptsUs += stepUs
            }
            session.finish()
        } catch (e: Exception) {
            Log.w(TAG, "encodeJpegDirToMp4 gagal: $e")
            session.finish()
            false
        }
    }

    const val EVENT_CLIP_NAME = "clip.mp4"
}
