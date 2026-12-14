package com.customadas.assist

import com.customadas.util.tr

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.customadas.CustomAdasApplication
import com.customadas.map.FeatureKind
import com.customadas.map.RoadGeometry
import com.customadas.map.RoadLaneMatcher
import com.customadas.service.AlertPolicy
import com.customadas.service.AlertSounder
import com.customadas.util.EventRecorder
import com.customadas.util.Voice
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/**
 * Koordinator asisten (v1.2), dijalankan [com.customadas.service.AdasService] di main thread 10 Hz — di luar hot path.
 * Menggabungkan: nada/suara FCW-LDW ([AlertPolicy]), batas kecepatan OSM, "mobil depan sudah jalan", rekam kejadian,
 * pengingat istirahat, dan pelacak perjalanan. Semua logika keputusan ada di kelas murni paket ini (diuji JVM).
 */
class AssistCenter(private val app: CustomAdasApplication) {

    val state = AtomicReference(AssistState())
    val trips = TripStore(
        File(app.filesDir, "trips.jsonl"),
        File(android.os.Environment.getExternalStorageDirectory(), "CustomAdas/trips.jsonl")
    )
    val events = EventRecorder(
        app.pipeline.ring, { app.pipeline.egoSpeedKmh }, app.pipeline.latestWorld,
        paused = { app.thermal.sustainedHot || app.pipeline.replay.isRunning || app.pipeline.demoMode },
        isDark = { com.customadas.util.NightBoostLut.shouldBoost(app.pipeline.frameLuma, !com.customadas.util.SunCalc.isDay(System.currentTimeMillis(), app.speed.lat, app.speed.lon)) },
        fcwCause = { app.pipeline.fcwRule }
    )

    private val handler = Handler(Looper.getMainLooper())
    private val sounder = AlertSounder()
    private var voice: Voice? = null
    private var running = false
    private var n = 0
    private var prevFcwLog = 0

    private val policy = AlertPolicy()
    private val limitTracker = SpeedLimitTracker()
    private val overspeed = OverspeedPolicy()
    private val lead = LeadDeparture()
    private val trigger = EventTrigger()
    private val fatigue = FatigueMonitor()
    private val trip = TripTracker()
    private val lights = TrafficLightMonitor()
    private val cameraAlerter = SpeedCameraAlerter()
    private val engine = EngineMonitor()
    private val camDist = FloatArray(1)
    private val tollAlerter = TollGateAlerter()
    private val tollDist = FloatArray(1)
    // v1.11: peringatan titik OSM (indeks = FeatureKind)
    private val featAlerters = Array(FeatureKind.COUNT) { FeatureAlerts.alerter(it) }
    private val featDist = FloatArray(1)
    private val sigDist = FloatArray(1)
    // v1.16: peringatan konteks ruas jalan OSM (turunan/tanjakan curam, jalan rusak, bundaran)
    private val roadMatcher = RoadLaneMatcher()
    private val roadCtxAlerter = RoadContextAlerter()
    private var leadFiredMs = Long.MIN_VALUE / 2
    private var prevFcw = 0
    private var prevLdw = 0
    private var bannerText = ""
    private var bannerKind = AssistState.BANNER_NONE
    private var bannerUntil = 0L
    // v1.18: badge zona pasif & pil Rest Area di HUD
    private var zoneBadge = AssistState.BADGE_NONE
    private var zoneBadgeText = ""
    private var restTag = ""
    @Volatile private var manualPending = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            try { update() } catch (e: Exception) { Log.w(TAG, "tick gagal: $e") }
            handler.postDelayed(this, PERIOD_MS)
        }
    }

    fun start(v: Voice) {
        if (running) return
        voice = v
        running = true
        sounder.start()
        policy.reset(); limitTracker.reset(); lead.reset(); trigger.reset()
        lights.reset(); cameraAlerter.reset(); engine.reset()
        roadMatcher.reset(); roadCtxAlerter.reset()
        events.start()
        handler.post(tick)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tick)
        trip.finish(System.currentTimeMillis())?.let { trips.add(it) }
        events.stop()
        sounder.stop()
        voice = null
        state.set(AssistState())
    }

    /** Tombol "Simpan kejadian" (thread apa saja). */
    fun manualEvent() { manualPending = true }

    private fun update() {
        val now = SystemClock.elapsedRealtime()
        val epoch = System.currentTimeMillis()
        val prefs = app.settings.current
        val p = app.pipeline
        val sp = app.speed
        val w = p.latestWorld.get()
        val ego = if (p.demoMode) w.egoSpeedKmh else p.egoSpeedKmh
        val fcw = w.fcwAlertState
        val ldw = w.ldwAlertState
        val fcwRose = fcw > prevFcw
        val ldwStarted = ldw != 0 && prevLdw == 0
        prevFcw = fcw; prevLdw = ldw
        n++

        // ---- 1. FCW / LDW: nada + suara ----
        val tone = policy.update(fcw, ldw, now)
        if (tone != AlertPolicy.Tone.NONE && prefs.alertSound) playAlert(tone, fcwRose, ldw, prefs.alertVoice)
        if (fcwRose && fcw == 2) trip.onFcwCritical() else if (fcwRose && fcw == 1) trip.onFcwCaution()
        if (ldwStarted) trip.onLdw()

        // ---- 2. batas kecepatan (2 Hz) ----
        if (prefs.speedLimit) {
            if (n % 5 == 0) updateLimit(ego, now)
            if (n % 20 == 0 && sp.hasLocation) {
                // jalan peta juga dibutuhkan saat app tidak tampil; unduh hanya bila peta diizinkan
                app.mapRoads.update(sp.lat, sp.lon, allowDownload = prefs.mapEnabled && !app.thermal.level.lowPoly, bearingDeg = sp.bearingDeg, speedKmh = sp.speedKmh)
            }
        } else limitTracker.reset()
        val limit = if (prefs.speedLimit) limitTracker.current else 0
        if (overspeed.update(ego, limit, prefs.speedTolerance, now) && prefs.alertSound && fcw == 0) {
            logAlert("lewat-batas $limit km/h ego ${ego.toInt()}")
            sounder.chime()
            if (prefs.alertVoice) voice?.speak(AlertPhrases.speedLimit(limit))
        }

        // ---- 3. mobil depan sudah jalan ----
        if (prefs.leadDeparture) {
            val li = LeadDeparture.pick(w.objects, lead.targetId)
            val lo = if (li >= 0) w.objects[li] else null
            if (lead.update(ego, lo?.id ?: -1, lo?.distanceM ?: -1f, fcw, now)) {
                if (prefs.alertSound) { sounder.chime(); if (prefs.alertVoice) voice?.speak(AlertPhrases.LEAD_DEPARTED) }
                logAlert("mobil-depan-jalan"); banner(AlertPhrases.LEAD_DEPARTED, AssistState.BANNER_LEAD, now, 4000L)
                leadFiredMs = now
            }
        }

        // ---- 3a'. v1.21: lampu lalu lintas OSM terdekat (2 Hz) — saksi kedua untuk deteksi kamera ----
        if (n % 5 == 2) {
            val fpSig = if (sp.hasLocation) app.mapRoads.features.get() else null
            p.osmSignalM = if (fpSig == null) Float.NaN else OsmSignal.nearest(
                fpSig[FeatureKind.SIGNAL],
                RoadGeometry.eastM(sp.lon, fpSig.originLon, fpSig.originLat).toFloat(),
                RoadGeometry.northM(sp.lat, fpSig.originLat).toFloat(),
                sp.bearingDeg, sp.hasBearing && ego >= 5f, sigDist)
        }

        // ---- 3b. lampu lalu lintas (v1.9) ----
        if (prefs.greenLight || prefs.redLightWarning || prefs.longRedReminder) {
            val fresh = System.nanoTime() - p.lightNs < LIGHT_STALE_NS && !p.replay.isRunning
            // v1.21: bila peta ada tetapi OSM tidak mencatat lampu ≤ 100 m, warna kamera diabaikan (rambu/papan bukan lampu)
            val color = if (fresh && OsmSignal.confirms(p.osmSignalM)) p.lightColor else TrafficLightColor.NONE
            when (lights.update(color, if (fresh) p.lightHeight else 0f, ego, prefs.redLightWarning, now, prefs.longRedReminder)) {
                // v1.9.3: merah sudah ±60 s → nada pelan saja (tanpa suara), banner singkat
                TrafficLightMonitor.Alert.LONG_RED -> if (fcw == 0) {
                    if (prefs.alertSound) sounder.soft()
                    logAlert("lampu-merah-lama"); banner(AlertPhrases.LONG_RED, AssistState.BANNER_LIGHT, now, 4000L)
                }
                TrafficLightMonitor.Alert.GREEN_GO -> if (prefs.greenLight && now - leadFiredMs > 5000L) {
                    if (prefs.alertSound) { sounder.chime(); if (prefs.alertVoice) voice?.speak(AlertPhrases.GREEN_LIGHT) }
                    logAlert("lampu-hijau"); banner(AlertPhrases.GREEN_LIGHT, AssistState.BANNER_LIGHT, now, 4000L)
                }
                TrafficLightMonitor.Alert.RED_AHEAD -> if (fcw == 0) {
                    if (prefs.alertSound) { sounder.chime(); if (prefs.alertVoice) voice?.speak(AlertPhrases.RED_LIGHT) }
                    logAlert("lampu-merah-depan"); banner(AlertPhrases.RED_LIGHT, AssistState.BANNER_ENGINE, now, 3000L)
                }
                TrafficLightMonitor.Alert.NONE -> Unit
            }
        } else lights.reset()

        // ---- 3c. kamera kecepatan OSM (v1.9, 2 Hz) ----
        if (prefs.speedCameras && n % 5 == 2 && sp.hasLocation && sp.hasBearing && ego >= SpeedCameraAlerter.MIN_KMH) {
            if (!prefs.speedLimit && n % 20 == 2) {
                app.mapRoads.update(sp.lat, sp.lon, allowDownload = prefs.mapEnabled && !app.thermal.level.lowPoly, bearingDeg = sp.bearingDeg, speedKmh = sp.speedKmh)
            }
            val cams = app.mapRoads.cameras.get()
            if (cams != null && cams.count > 0) {
                val i = SpeedCameraMatcher.ahead(cams,
                    RoadGeometry.eastM(sp.lon, cams.originLon, cams.originLat).toFloat(),
                    RoadGeometry.northM(sp.lat, cams.originLat).toFloat(), sp.bearingDeg, camDist)
                if (i >= 0 && cameraAlerter.update(cams.lat[i], cams.lon[i], camDist[0], ego, now) && fcw == 0) {
                    val text = AlertPhrases.speedCamera(camDist[0].toInt(), cams.maxKmh[i])
                    logAlert("kamera-kecepatan ${camDist[0].toInt()} m")
                    if (prefs.alertSound) { sounder.chime(); if (prefs.alertVoice) voice?.speak(text) }
                    banner(text, AssistState.BANNER_CAMERA, now, 6000L)
                }
            }
        }

        // ---- 3c'. gerbang tol OSM (v1.10, 2 Hz) ----
        if (prefs.tollGates && n % 5 == 3 && sp.hasLocation && sp.hasBearing && ego >= TollGateAlerter.MIN_KMH) {
            if (!prefs.speedLimit && !prefs.speedCameras && n % 20 == 3) {
                app.mapRoads.update(sp.lat, sp.lon, allowDownload = prefs.mapEnabled && !app.thermal.level.lowPoly, bearingDeg = sp.bearingDeg, speedKmh = sp.speedKmh)
            }
            val t = app.mapRoads.tolls.get()
            if (t != null && t.count > 0) {
                val i = SpeedCameraMatcher.ahead(t.x, t.y, t.count,
                    RoadGeometry.eastM(sp.lon, t.originLon, t.originLat).toFloat(),
                    RoadGeometry.northM(sp.lat, t.originLat).toFloat(), sp.bearingDeg, tollDist)
                if (i >= 0 && tollAlerter.update(t.lat[i], t.lon[i], tollDist[0], ego, now) && fcw == 0) {
                    val text = AlertPhrases.tollGate(tollDist[0].toInt(), t.name[i])
                    logAlert("gerbang-tol ${tollDist[0].toInt()} m")
                    if (prefs.alertSound) { sounder.chime(); if (prefs.alertVoice) voice?.speak(text) }
                    banner(text, AssistState.BANNER_CAMERA, now, 6000L)
                }
            }
        }

        // ---- 3e. titik OSM: kereta, hazard, sekolah, polisi tidur, lampu, exit, rest area (v1.11 / v1.17, 2 Hz) ----
        if (n % 5 == 4 && sp.hasLocation && sp.hasBearing) {
            val wanted = prefs.railAlerts || prefs.signalAhead || prefs.restAreaAlerts || prefs.bumpAlerts || prefs.exitAlerts ||
                prefs.schoolZoneAlerts || prefs.hazardAlerts
            if (wanted && !prefs.speedLimit && !prefs.speedCameras && !prefs.tollGates && n % 20 == 4) {
                app.mapRoads.update(sp.lat, sp.lon, allowDownload = prefs.mapEnabled && !app.thermal.level.lowPoly, bearingDeg = sp.bearingDeg, speedKmh = sp.speedKmh)
            }
            val fp = if (wanted) app.mapRoads.features.get() else null
            if (fp != null) {
                val x = RoadGeometry.eastM(sp.lon, fp.originLon, fp.originLat).toFloat()
                val y = RoadGeometry.northM(sp.lat, fp.originLat).toFloat()
                for (kind in FEATURE_ORDER) {
                    val on = when (kind) {
                        FeatureKind.RAIL -> prefs.railAlerts
                        FeatureKind.SIGNAL -> prefs.signalAhead
                        FeatureKind.REST -> prefs.restAreaAlerts
                        FeatureKind.BUMP -> prefs.bumpAlerts
                        FeatureKind.SCHOOL -> prefs.schoolZoneAlerts && FeatureAlerts.isSchoolHours(epoch)
                        FeatureKind.HAZARD -> prefs.hazardAlerts
                        else -> prefs.exitAlerts
                    }
                    val kp = fp[kind]
                    if (!on || kp.count == 0) continue
                    val i = FeatureAlerts.ahead(kind, kp, x, y, sp.bearingDeg, featDist)
                    if (i < 0 || !featAlerters[kind].update(kp.lat[i], kp.lon[i], featDist[0], ego, now) || fcw != 0) continue
                    val d = featDist[0].toInt()
                    logAlert("${FEATURE_TAG[kind]} $d m")
                    val text = when (kind) {
                        FeatureKind.RAIL -> AlertPhrases.railCrossing(d)
                        FeatureKind.SIGNAL -> AlertPhrases.signalAhead(d)
                        FeatureKind.REST -> AlertPhrases.restArea(d, kp.text[i])
                        FeatureKind.BUMP -> AlertPhrases.SPEED_BUMP
                        FeatureKind.SCHOOL -> AlertPhrases.SCHOOL_ZONE
                        FeatureKind.HAZARD -> AlertPhrases.hazard(kp.text[i])
                        else -> AlertPhrases.exitAhead(d, kp.text[i])
                    }
                    if (prefs.alertSound) { sounder.chime(); if (prefs.alertVoice) voice?.speak(text) }
                    val kindBanner = if (kind == FeatureKind.REST || kind == FeatureKind.EXIT) AssistState.BANNER_REST else AssistState.BANNER_CAMERA
                    banner(text, kindBanner, now, 6000L)
                    break                                   // satu pengumuman per putaran
                }
                // v1.18: perbarui badge pasif zona aktif & pil Rest Area (tanpa alokasi)
                var zb = AssistState.BADGE_NONE; var zt = ""; var rt = ""
                if (prefs.vehicleHeightM > 0f && roadMatcher.matched && FeatureAlerts.maxHeightExceeded(roadMatcher.egoMaxHeightM, prefs.vehicleHeightM)) {
                    zb = AssistState.BADGE_MAXHEIGHT; zt = "MAX ${"%.1f".format(roadMatcher.egoMaxHeightM)} m"
                } else if (prefs.schoolZoneAlerts && FeatureAlerts.isSchoolHours(epoch) && fp[FeatureKind.SCHOOL].count > 0 &&
                    FeatureAlerts.ahead(FeatureKind.SCHOOL, fp[FeatureKind.SCHOOL], x, y, sp.bearingDeg, featDist) >= 0) {
                    zb = AssistState.BADGE_SCHOOL
                } else if (prefs.hazardAlerts && fp[FeatureKind.HAZARD].count > 0 &&
                    FeatureAlerts.ahead(FeatureKind.HAZARD, fp[FeatureKind.HAZARD], x, y, sp.bearingDeg, featDist) >= 0) {
                    zb = AssistState.BADGE_HAZARD
                } else if (prefs.speedCameras) {
                    val cp = app.mapRoads.cameras.get()
                    if (cp != null && cp.count > 0 &&
                        SpeedCameraMatcher.ahead(cp.x, cp.y, cp.count,
                            RoadGeometry.eastM(sp.lon, cp.originLon, cp.originLat).toFloat(),
                            RoadGeometry.northM(sp.lat, cp.originLat).toFloat(), sp.bearingDeg, camDist, 250f, 30f) >= 0) {
                        zb = AssistState.BADGE_ETLE
                    }
                }
                if (zb == AssistState.BADGE_NONE && roadMatcher.matched) {
                    if (prefs.inclineAlerts && roadMatcher.steepIncline != 0) zb = AssistState.BADGE_INCLINE
                    else if (prefs.roughRoadAlerts && roadMatcher.isRoughRoad) zb = AssistState.BADGE_ROUGH
                }
                if (prefs.restAreaAlerts && fp[FeatureKind.REST].count > 0) {
                    val ri = FeatureAlerts.ahead(FeatureKind.REST, fp[FeatureKind.REST], x, y, sp.bearingDeg, featDist)
                    if (ri >= 0 && featDist[0] <= 1000f) {
                        val nm = fp[FeatureKind.REST].text[ri].trim()
                        val dm = ((featDist[0] / 50f).toInt() * 50).coerceAtLeast(50)
                        rt = if (nm.isNotEmpty()) "REST AREA · $nm · $dm m" else "REST AREA · $dm m"
                    }
                }
                zoneBadge = zb; zoneBadgeText = zt; restTag = rt
            }
        }

        // ---- 3f. konteks ruas jalan OSM: batas tinggi, turunan/tanjakan curam, jalan rusak, bundaran (v1.16/v1.17, 2 Hz) ----
        if (n % 5 == 1 && sp.hasLocation && sp.hasBearing && fcw == 0 &&
            (prefs.inclineAlerts || prefs.roughRoadAlerts || prefs.roundaboutAlerts || prefs.vehicleHeightM > 0f)) {
            val segs = app.mapRoads.snapSegments.get()
            if (segs != null && segs.count > 0) {
                val rx = RoadGeometry.eastM(sp.lon, segs.originLon, segs.originLat).toFloat()
                val ry = RoadGeometry.northM(sp.lat, segs.originLat).toFloat()
                roadMatcher.update(segs, rx, ry, sp.bearingDeg, 0.5f, 3.2f)
                if (roadMatcher.matched) {
                    val kind = roadCtxAlerter.update(ego, now,
                        roadMatcher.steepIncline, prefs.inclineAlerts,
                        roadMatcher.isRoughRoad, prefs.roughRoadAlerts,
                        roadMatcher.isRoundabout, prefs.roundaboutAlerts,
                        roadMatcher.egoMaxHeightM, prefs.vehicleHeightM)
                    val text = when (kind) {
                        RoadContextAlerter.KIND_MAX_HEIGHT -> AlertPhrases.maxHeight(roadMatcher.egoMaxHeightM)
                        RoadContextAlerter.KIND_STEEP_DOWN -> AlertPhrases.STEEP_DESCENT
                        RoadContextAlerter.KIND_STEEP_UP -> AlertPhrases.STEEP_ASCENT
                        RoadContextAlerter.KIND_ROUGH -> AlertPhrases.ROUGH_ROAD
                        RoadContextAlerter.KIND_ROUNDABOUT -> AlertPhrases.ROUNDABOUT
                        else -> null
                    }
                    if (text != null) {
                        logAlert("ruas-$kind")
                        if (prefs.alertSound) { sounder.chime(); if (prefs.alertVoice) voice?.speak(text) }
                        banner(text, AssistState.BANNER_CAMERA, now, 5000L)
                    }
                }
            }
        }

        // ---- 3d. mesin dari OBD (v1.9, 1 Hz) ----
        if (prefs.engineAlerts && prefs.obdEnabled && n % 10 == 4) {
            val o = sp.obd
            val stale = android.os.SystemClock.elapsedRealtime() - o.engineUpdateMs > ENGINE_STALE_MS
            val a = engine.update(if (stale) Int.MIN_VALUE else o.coolantC, if (stale) -1 else o.rpm,
                if (stale) Float.NaN else o.voltage, o.dtcs, now)
            val text = when (a) {
                is EngineMonitor.Alert.Hot -> AlertPhrases.coolantHot(a.celsius)
                EngineMonitor.Alert.ChargingLow -> AlertPhrases.CHARGING_LOW
                EngineMonitor.Alert.BatteryLow -> AlertPhrases.BATTERY_LOW
                is EngineMonitor.Alert.Dtc -> AlertPhrases.checkEngine(a.code)
                null -> null
            }
            if (text != null && fcw == 0) {
                if (prefs.alertSound) { sounder.chime(); if (prefs.alertVoice) voice?.speak(text) }
                logAlert("mesin"); banner(text, AssistState.BANNER_ENGINE, now, 8000L)
            }
        }

        // ---- 4. rekam kejadian ----
        events.enabled = prefs.eventRec
        events.keep = prefs.eventKeep
        events.nightBoost = prefs.nightBoost
        val fresh = p.demoMode || sp.source == "OBD" || sp.source == "GPS"
        val reason = if (manualPending) { manualPending = false; EventTrigger.Reason.MANUAL }
            else trigger.update(ego, fresh, fcw, now)
        // v1.20.5: klip dashcam loop yang memuat kejadian dikunci (tidak ikut terhapus kuota), juga bila rekam kejadian mati.
        if (fcw >= 2 && prevFcwLog < 2) {
            val r = app.pipeline.fcwRule
            com.customadas.util.FileLog.i("FCW", String.format(java.util.Locale.US, "kritis alasan=%s kelas=%d d=%.1f rv=%.1f x=%.2f ego=%.1f",
                com.customadas.fusion.FcwRule.reasonTag(r.reason), r.objClass, r.objDist, r.objRelKmh, r.objX, ego))
        }
        prevFcwLog = fcw
        if (reason != null) com.customadas.util.FileLog.i("EVENT", reason.tag)
        if (reason != null) app.dashcam.protectEvent()
        if (reason != null && prefs.eventRec) {
            val wasRecording = events.recording
            events.trigger(reason.tag)
            if (!wasRecording) trip.onEvent()
            if (reason == EventTrigger.Reason.MANUAL) banner(tr("Event saved", "Kejadian disimpan"), AssistState.BANNER_EVENT, now, 2500L)
        }

        // ---- 5. istirahat ----
        val rest = fatigue.update(ego, ldwStarted, fcw != 0, now)
        if (rest != FatigueMonitor.Alert.NONE && prefs.restReminder) {
            val text = if (rest == FatigueMonitor.Alert.TIME) AlertPhrases.restTime(fatigue.drivingMs) else AlertPhrases.REST_LDW
            if (prefs.alertSound) { sounder.chime(); if (prefs.alertVoice) voice?.speak(text) }
            logAlert("istirahat"); banner(text, AssistState.BANNER_REST, now, 8000L)
            trip.onRest()
        }

        // ---- 7. perjalanan ----
        trip.update(ego, overspeed.over, now, epoch)?.let { trips.add(it); Log.i(TAG, "Perjalanan selesai: ${it.toJson()}") }

        if (now >= bannerUntil) { bannerText = ""; bannerKind = AssistState.BANNER_NONE }
        val s = AssistState(
            limitKmh = limit,
            overspeed = overspeed.over,
            banner = bannerText,
            bannerKind = bannerKind,
            recording = events.recording,
            tripKm = if (trip.active) kotlin.math.round(trip.distanceM / 100f) / 10f else -1f,
            tripMin = (fatigue.drivingMs / 60_000L).toInt(),
            zoneBadge = zoneBadge,
            zoneBadgeText = zoneBadgeText,
            restTag = restTag
        )
        if (s != state.get()) state.set(s)
    }

    private fun updateLimit(ego: Float, now: Long) {
        val sp = app.speed
        // diam / tanpa arah GPS: pertahankan batas terakhir (arah GPS tidak andal di bawah 5 km/h)
        if (!sp.hasLocation || !sp.hasBearing || ego < 5f) return
        val seg = app.mapRoads.limits.get()
        val matched = if (seg == null) SpeedLimitMatcher.NO_MATCH else SpeedLimitMatcher.match(
            seg,
            RoadGeometry.eastM(sp.lon, seg.originLon, seg.originLat).toFloat(),
            RoadGeometry.northM(sp.lat, seg.originLat).toFloat(),
            sp.bearingDeg
        )
        limitTracker.update(matched, now)
    }

    private fun playAlert(t: AlertPolicy.Tone, fcwRose: Boolean, ldw: Int, useVoice: Boolean) {
        val v = voice
        when (t) {
            AlertPolicy.Tone.FCW_CRITICAL -> {
                sounder.play(t)                                  // nada instan, diulang 700 ms
                if (fcwRose && useVoice && v != null) v.speakUrgent(AlertPhrases.FCW_CRITICAL)
                else if (!useVoice) v?.stop()                    // perilaku v1.0: diamkan navigasi
            }
            AlertPolicy.Tone.FCW_CAUTION ->
                if (!(useVoice && v != null && v.speakUrgent(AlertPhrases.FCW_CAUTION))) sounder.play(t)
            AlertPolicy.Tone.LDW ->
                if (!(useVoice && v != null && v.speakUrgent(AlertPhrases.ldw(ldw)))) sounder.play(t)
            AlertPolicy.Tone.NONE -> Unit
        }
    }

    /**
     * v1.21.1: catat pengumuman asisten ke log diagnostik (jenis + jarak saja; tanpa nama tempat / koordinat) supaya
     * uji jalan bisa diperiksa — data 13 Des tidak menunjukkan apakah gerbang/exit tol diumumkan.
     */
    private fun logAlert(what: String) = com.customadas.util.FileLog.i("ASSIST", what)

    private fun banner(text: String, kind: Int, now: Long, durMs: Long) {
        bannerText = text; bannerKind = kind; bannerUntil = now + durMs
    }

    private companion object {
        /** Nama jenis titik OSM untuk log (indeks = FeatureKind). */
        val FEATURE_TAG = arrayOf("lampu-lalin", "zebra", "perlintasan-kereta", "polisi-tidur", "exit-tol", "rest-area", "zona-sekolah", "rawan")
        /** Urutan prioritas pengumuman titik OSM (keselamatan dulu). */
        val FEATURE_ORDER = intArrayOf(
            FeatureKind.RAIL, FeatureKind.HAZARD, FeatureKind.SCHOOL, FeatureKind.BUMP,
            FeatureKind.SIGNAL, FeatureKind.EXIT, FeatureKind.REST
        )
        const val TAG = "AssistCenter"
        const val PERIOD_MS = 100L
        const val LIGHT_STALE_NS = 1_000_000_000L
        const val ENGINE_STALE_MS = 30_000L
    }
}
