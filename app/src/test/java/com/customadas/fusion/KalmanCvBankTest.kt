package com.customadas.fusion

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Monte-Carlo: noise monokular YOLO (0.5 m + 6%·jarak) @12 Hz. Batas RMS diambil dari
 * simulasi tuning (scratch tune_kf.py) + margin; filter yang salah/divergen pasti gagal.
 */
class KalmanCvBankTest {

    private val dt = 1f / 12f
    private fun sigma(y: Float) = PerceptionFusion.rangeSigma(PerceptionFusion.SOURCE_YOLO, y)

    /** @return RMS galat kecepatan pada t > tMin. */
    private fun rmsVelError(seconds: Float, seed: Int, tMin: Float, pos: (Float) -> Float, vel: (Float) -> Float): Float {
        val rnd = Random(seed)
        val k = KalmanCvBank(1, 4f)
        k.init(0, pos(0f), sigma(pos(0f)))
        var t = 0f
        var sq = 0.0
        var n = 0
        while (t < seconds) {
            t += dt
            k.predict(0, dt)
            val y = pos(t)
            val noise = (rnd.nextDouble() + rnd.nextDouble() + rnd.nextDouble() - 1.5).toFloat() * 2f * sigma(y)
            k.update(0, y + noise, sigma(y))
            if (t > tMin) {
                val e = k.vel[0] - vel(t)
                sq += e * e; n++
            }
        }
        return sqrt(sq / n).toFloat()
    }

    private fun assertRms(name: String, limitEach: Float, limitMean: Float, f: (Int) -> Float) {
        val r = (1..30).map(f)
        assertTrue("$name max ${r.max()}", r.max() < limitEach)
        assertTrue("$name mean ${r.average()}", r.average() < limitMean)
    }

    @Test
    fun approachingCar() = assertRms("approach", 2.2f, 1.0f) { s ->
        rmsVelError(4f, s, 2f, { 40f - 5f * it }, { -5f })
    }

    @Test
    fun stationaryObject() = assertRms("static", 1.3f, 0.8f) { s ->
        rmsVelError(5f, s, 1.5f, { 20f }, { 0f })
    }

    @Test
    fun suddenBraking() = assertRms("brake", 3.5f, 2.4f) { s ->
        // jarak tetap 25 m, lalu relatif -6 m/s² selama 1.5 s (-> -9 m/s)
        rmsVelError(4.5f, s, 3.8f,
            { t -> if (t < 2f) 25f else { val u = (t - 2f).coerceAtMost(1.5f); 25f - 3f * u * u - 9f * (t - 2f - u) } },
            { t -> if (t < 2f) 0f else -6f * (t - 2f).coerceAtMost(1.5f) })
    }

    @Test
    fun filter_isMuchSmootherThanFiniteDifference() {
        val rnd = Random(7)
        val k = KalmanCvBank(1, 4f)
        k.init(0, 30f, sigma(30f))
        var prev = 30f
        var sqK = 0.0
        var sqFd = 0.0
        for (i in 1..120) {
            k.predict(0, dt)
            val z = 30f + (rnd.nextDouble() - 0.5).toFloat() * 2f * sigma(30f)
            k.update(0, z, sigma(30f))
            if (i > 24) {
                sqK += k.vel[0] * k.vel[0]
                sqFd += ((z - prev) / dt).let { it * it }
            }
            prev = z
        }
        assertTrue("kalman ${sqrt(sqK)} vs fd ${sqrt(sqFd)}", sqK < sqFd / 100)
    }
}
