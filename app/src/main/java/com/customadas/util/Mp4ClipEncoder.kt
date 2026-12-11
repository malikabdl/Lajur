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

    /** Sesi encoding streaming H.264 → MP4. Dipanggil hanya dari 1 thread background. */
    class Session private constructor(
        private val codec: MediaCodec,
        private val outFile: File,
        private val tmpFile: File,
        private val width: Int,
        private val height: Int,
        private val semiPlanar: Boolean
    ) {
        private val bufInfo = MediaCodec.BufferInfo()
        private val nv12Buf = if (semiPlanar) ByteArray(width * height * 3 / 2) else null
        private var muxer: MediaMuxer? = null
        private var trackIdx = -1
        private var muxerStarted = false
        private var framesWritten = 0
        private var closed = false

        fun feedI420(i420: ByteArray, ptsUs: Long): Boolean {
            if (closed) return false
            val payload = if (semiPlanar) {
                val dst = nv12Buf!!
                i420ToNv12(i420, dst, width, height)
                dst
            } else i420

            val inIdx = codec.dequeueInputBuffer(10_000L)
            if (inIdx < 0) {
                drain(false)
                return false
            }
            val inBuf = codec.getInputBuffer(inIdx) ?: return false
            inBuf.clear()
            val len = minOf(payload.size, inBuf.capacity())
            inBuf.put(payload, 0, len)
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
                val picked = pickEncoder() ?: return null
                return try {
                    val codec = MediaCodec.createByCodecName(picked.first)
                    val fmt = MediaFormat.createVideoFormat(MIME_AVC, width, height).apply {
                        setInteger(MediaFormat.KEY_COLOR_FORMAT, picked.second)
                        setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                        setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
                    }
                    codec.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    codec.start()
                    val semi = picked.second == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                    Session(codec, outFile, tmp, width, height, semi)
                } catch (e: Exception) {
                    Log.w(TAG, "open encoder gagal (${picked.first}): $e")
                    tmp.delete()
                    null
                }
            }

            @Suppress("DEPRECATION")
            private fun pickEncoder(): Pair<String, Int>? {
                val list = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                var fallback: Pair<String, Int>? = null
                for (info in list) {
                    if (!info.isEncoder) continue
                    if (info.supportedTypes.none { it.equals(MIME_AVC, ignoreCase = true) }) continue
                    val caps = try { info.getCapabilitiesForType(MIME_AVC) } catch (_: Exception) { continue }
                    val fmts = caps.colorFormats
                    val cf = when {
                        fmts.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) ->
                            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
                        fmts.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) ->
                            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
                        else -> continue
                    }
                    val isSw = info.name.startsWith("OMX.google.", true) || info.name.startsWith("c2.android.", true)
                    if (!isSw) return info.name to cf
                    if (fallback == null) fallback = info.name to cf
                }
                return fallback
            }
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
