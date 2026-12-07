package com.customadas

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import org.tensorflow.lite.gpu.GpuDelegateFactory
import org.tensorflow.lite.nnapi.NnApiDelegate
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.concurrent.thread

/**
 * Benchmark backend YOLO di perangkat (build debug saja).
 * Tiap konfigurasi: buat interpreter, 5 warm-up, 20 run terukur -> median/rata-rata/min ke logcat "YoloBench".
 * Extra opsional: --es models "a.tflite,b.tflite"  --ei runs 20
 */
class YoloBenchActivity : Activity() {

    private lateinit var view: TextView
    private val sb = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        view = TextView(this).apply { textSize = 16f; setPadding(24, 24, 24, 24) }
        setContentView(view)
        val models = intent.getStringExtra("models")?.split(',')?.map { it.trim() }
            ?: listOf("yolov8n_int8_416.tflite", "yolov8n_int8_256x416.tflite", "yolov8n_int8_384x640.tflite")
        val runs = intent.getIntExtra("runs", 20).coerceIn(3, 200)
        thread(name = "YoloBench") { runAll(models, runs) }
    }

    private fun emit(line: String) {
        Log.i(TAG, line)
        runOnUiThread { sb.appendLine(line); view.text = sb }
    }

    private fun runAll(models: List<String>, runs: Int) {
        emit("BENCH mulai runs=$runs cores=${Runtime.getRuntime().availableProcessors()}")
        for (m in models) {
            val buf = try { load(m) } catch (e: Exception) { emit("$m: gagal dimuat $e"); continue }
            val configs = listOf(
                "GPU fast-single" to { gpu(GpuDelegateFactory.Options.INFERENCE_PREFERENCE_FAST_SINGLE_ANSWER) },
                "GPU sustained" to { gpu(GpuDelegateFactory.Options.INFERENCE_PREFERENCE_SUSTAINED_SPEED) },
                "XNNPACK 1t" to { cpu(1) },
                "XNNPACK 2t" to { cpu(2) },
                "XNNPACK 4t" to { cpu(4) },
                "XNNPACK 6t" to { cpu(6) },
                "XNNPACK 8t" to { cpu(8) },
                "NNAPI fp16" to { nnapi() }
            )
            for ((name, make) in configs) {
                var closer: AutoCloseable? = null
                var interp: Interpreter? = null
                try {
                    val (opts, c) = make()
                    closer = c
                    val t0 = System.nanoTime()
                    interp = Interpreter(buf, opts)
                    val initMs = (System.nanoTime() - t0) / 1e6
                    val inT = interp.getInputTensor(0)
                    val outT = interp.getOutputTensor(0)
                    val input = ByteBuffer.allocateDirect(inT.numBytes()).order(ByteOrder.nativeOrder())
                    val output = ByteBuffer.allocateDirect(outT.numBytes()).order(ByteOrder.nativeOrder())
                    // isi input semi-acak (konten tidak memengaruhi latensi YOLO secara berarti)
                    var seed = 12345
                    val isFloat = inT.dataType().byteSize() == 4
                    while (input.remaining() >= (if (isFloat) 4 else 1)) {
                        seed = seed * 1103515245 + 12345
                        if (isFloat) input.putFloat(((seed ushr 16) and 255) / 255f)
                        else input.put((seed ushr 16).toByte())
                    }
                    val times = DoubleArray(runs)
                    repeat(5) { input.rewind(); output.rewind(); interp.run(input, output) }
                    for (i in 0 until runs) {
                        input.rewind(); output.rewind()
                        val s = System.nanoTime()
                        interp.run(input, output)
                        times[i] = (System.nanoTime() - s) / 1e6
                    }
                    times.sort()
                    emit(String.format(java.util.Locale.US, "%-26s %-16s median %6.1f ms  mean %6.1f  min %6.1f  init %6.0f ms",
                        m, name, times[runs / 2], times.average(), times[0], initMs))
                } catch (t: Throwable) {
                    emit("$m $name: GAGAL ${t.javaClass.simpleName}: ${t.message?.take(120)}")
                } finally {
                    interp?.close()
                    try { closer?.close() } catch (_: Throwable) {}
                }
            }
        }
        emit("BENCH selesai")
    }

    private fun gpu(pref: Int): Pair<Interpreter.Options, AutoCloseable> {
        val o = GpuDelegateFactory.Options().setInferencePreference(pref).setPrecisionLossAllowed(true)
            .setQuantizedModelsAllowed(true)
        val d = GpuDelegate(o)
        return Interpreter.Options().addDelegate(d) to d
    }

    private fun cpu(threads: Int): Pair<Interpreter.Options, AutoCloseable> =
        Interpreter.Options().setNumThreads(threads).setUseXNNPACK(true) to AutoCloseable {}

    private fun nnapi(): Pair<Interpreter.Options, AutoCloseable> {
        val d = NnApiDelegate(NnApiDelegate.Options().setAllowFp16(true)
            .setExecutionPreference(NnApiDelegate.Options.EXECUTION_PREFERENCE_SUSTAINED_SPEED))
        return Interpreter.Options().addDelegate(d) to d
    }

    private fun load(name: String): MappedByteBuffer =
        assets.openFd(name).use { fd ->
            FileInputStream(fd.fileDescriptor).use { fis ->
                fis.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
            }
        }

    companion object {
        private const val TAG = "YoloBench"
    }
}
