// Lajur — pembuat peta offline (v1.22.1).
//
// Mengubah extract OSM (.osm.pbf, mis. Geofabrik "java") menjadi file .ljmap: sel 0,01° berisi JSON yang SAMA
// bentuknya dengan respon Overpass yang dipakai app (OverpassClient.download / parseCell), di-gzip per sel.
// App membaca /sdcard/CustomAdas/maps/*.ljmap lebih dulu → tanpa internet & tanpa mengirim lokasi ke server.
//
// Tanpa pustaka luar (JDK 17): pembaca PBF + protobuf ditulis di sini. Hanya mendukung blob zlib/raw.
//
// Pakai (dari root repo, JDK 17 di tools/):
//   java -Xmx10g scripts/offline_map/OfflineMapBuilder.java <in.osm.pbf> <wilayah.poly> <out.ljmap> <tanggal-data yyyy-MM-dd>
//
// Format .ljmap (big-endian) — dibaca app/src/main/java/com/customadas/map/OfflineMapFile.kt (ubah bersamaan):
//   "LJMAP1\n\0" (8 B) · long snapshotMs · int lat0 · int lon0 · int nLat · int nLon · bitmap cakupan ceil(nLat·nLon/8) B
//   (bit (lat−lat0)·nLon + (lon−lon0), LSB dulu = pusat sel di dalam poligon) · int count ·
//   count × (long key, long offset, int length) urut naik menurut key · blob gzip.
//   key = (latIdx + 50000)·100000 + (lonIdx + 50000). Sel tercakup tanpa entri = tidak ada jalan (laut/kosong).
//
// Isi sel meniru kueri Overpass app:
//   way[highway~HIGHWAY_RE] & way[waterway~river|canal] dengan geometry · node speed_camera, toll_booth,
//   traffic_signals|crossing|motorway_junction, railway=level_crossing, traffic_calming bump|hump|table|cushion, hazard ·
//   way/node rest_area|services & amenity=school sebagai "center". Relasi tidak ikut (rest area / sekolah multipolygon).
//   Tag dibatasi ke yang dibaca app (KEEP_*), supaya file kecil.
//
// v1.22.1 geometri dipotong per sel: ruas hanya membawa titik yang segmennya menyentuh sel + CLIP_MARGIN_DEG
// (± 55 m; satu titik di luar ikut sehingga potongan sel tetangga tumpang tindih & menyambung). Overpass `out geom`
// mengembalikan ruas utuh di tiap sel → jalan panjang ditulis berulang (Papua 186 → ± 30 MB). Ruas terpotong mendapat
// field tingkat elemen (bukan tag): "lj_off" = meter dari titik pertama ruas asli ke titik pertama potongan,
// "lj_cut" = 1 awal dipotong | 2 akhir dipotong, "lj_len" = panjang ruas asli (m). App (RoadWay.cutMask / alongOffM /
// totalLenM) memakainya untuk fase marka putus-putus & struktur berkala serta tidak memangkas/menutup ujung buatan.

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.*;

public class OfflineMapBuilder {

    static final Pattern HIGHWAY = Pattern.compile(
        "^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|busway|" +
        "motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$");
    static final double CELL = 0.01;
    /** Margin potong geometri per sel (derajat lintang; bujur dibagi cos lintang). */
    static final double CLIP_MARGIN_DEG = 0.0005;
    static final double EARTH_R = 6378137.0;

    /** Panjang segmen (m), equirectangular dengan lintang tengah segmen (sama dengan proyeksi lokal app). */
    static double segM(int aLat, int aLon, int bLat, int bLon) {
        double midLat = Math.toRadians((aLat + (double) bLat) / 2e7);
        double dy = Math.toRadians((bLat - aLat) / 1e7) * EARTH_R;
        double dx = Math.toRadians((bLon - aLon) / 1e7) * EARTH_R * Math.cos(midLat);
        return Math.sqrt(dx * dx + dy * dy);
    }

    /**
     * Rentang titik [first, last] ruas (gLat/gLon e7, m titik) yang segmennya menyentuh kotak sel (la, lo) + margin.
     * Kembalian first | (last << 32); tanpa segmen yang menyentuh → seluruh ruas.
     */
    static long clipRange(int[] gLat, int[] gLon, int m, int la, int lo) {
        double cosL = Math.max(0.2, Math.cos(Math.toRadians((la + 0.5) * CELL)));
        long s = (long) Math.floor((la * CELL - CLIP_MARGIN_DEG) * 1e7), n = (long) Math.ceil(((la + 1) * CELL + CLIP_MARGIN_DEG) * 1e7);
        long w = (long) Math.floor((lo * CELL - CLIP_MARGIN_DEG / cosL) * 1e7), e = (long) Math.ceil(((lo + 1) * CELL + CLIP_MARGIN_DEG / cosL) * 1e7);
        int first = -1, last = -1;
        for (int k = 1; k < m; k++) {
            int a0 = Math.min(gLat[k - 1], gLat[k]), a1 = Math.max(gLat[k - 1], gLat[k]);
            int o0 = Math.min(gLon[k - 1], gLon[k]), o1 = Math.max(gLon[k - 1], gLon[k]);
            if (a1 < s || a0 > n || o1 < w || o0 > e) continue;
            if (first < 0) first = k - 1;
            last = k;
        }
        if (first < 0) { first = 0; last = m - 1; }
        return (first & 0xffffffffL) | ((long) last << 32);
    }

    static final Set<String> KEEP_WAY = new HashSet<>(Arrays.asList(
        "highway", "maxspeed", "maxspeed:forward", "maxspeed:backward", "oneway", "junction",
        "lanes", "lanes:forward", "lanes:backward", "lane_markings", "width", "bridge", "tunnel", "layer", "surface",
        "bus:lanes", "bus:lanes:forward", "psv:lanes", "psv:lanes:forward", "busway", "busway:left", "busway:right", "lanes:bus",
        "sidewalk", "sidewalk:left", "sidewalk:right", "sidewalk:both",
        "cycleway", "cycleway:left", "cycleway:right", "cycleway:both",
        "turn:lanes", "turn:lanes:forward", "lit", "smoothness", "incline", "toll", "maxheight", "waterway", "name", "ref"));
    static final Set<String> KEEP_NODE = new HashSet<>(Arrays.asList(
        "highway", "crossing", "railway", "traffic_calming", "hazard", "barrier", "name", "maxspeed", "ref",
        "exit_to", "destination", "amenity"));

    // ---------------------------------------------------------------- protobuf
    static final class PB {
        final byte[] b; int p; final int end;
        PB(byte[] b, int off, int len) { this.b = b; this.p = off; this.end = off + len; }
        boolean more() { return p < end; }
        long varint() {
            long r = 0; int s = 0;
            while (true) { int x = b[p++]; r |= (long) (x & 0x7f) << s; if ((x & 0x80) == 0) return r; s += 7; }
        }
        long svarint() { long v = varint(); return (v >>> 1) ^ -(v & 1); }
        int tag() { return (int) varint(); }
        /** Panjang field length-delimited; posisi awal di [p] sesudahnya. */
        int len() { return (int) varint(); }
        void skip(int wt) {
            switch (wt) {
                case 0: varint(); break;
                case 1: p += 8; break;
                case 2: { int l = len(); p += l; break; } // BUKAN "p += len()": Java membaca p sebelum len() memajukannya
                case 5: p += 4; break;
                default: throw new IllegalStateException("wire type " + wt);
            }
        }
    }

    // ---------------------------------------------------------------- PBF
    interface BlockHandler { void block(byte[] data, int len) throws Exception; }

    static void readPbf(Path path, BlockHandler h) throws Exception {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(Files.newInputStream(path), 1 << 20))) {
            byte[] buf = new byte[64 << 20];
            while (true) {
                int hl;
                try { hl = in.readInt(); } catch (EOFException e) { break; }
                byte[] hb = new byte[hl]; in.readFully(hb);
                PB hp = new PB(hb, 0, hl);
                String type = null; int dataSize = 0;
                while (hp.more()) {
                    int t = hp.tag();
                    if (t == (1 << 3 | 2)) { int l = hp.len(); type = new String(hb, hp.p, l, StandardCharsets.UTF_8); hp.p += l; }
                    else if (t == (3 << 3)) dataSize = (int) hp.varint();
                    else hp.skip(t & 7);
                }
                byte[] blob = new byte[dataSize]; in.readFully(blob);
                if (!"OSMData".equals(type)) continue;
                PB bp = new PB(blob, 0, dataSize);
                int rawSize = 0; int zOff = -1, zLen = 0, rOff = -1, rLen = 0;
                while (bp.more()) {
                    int t = bp.tag();
                    if (t == (1 << 3 | 2)) { rLen = bp.len(); rOff = bp.p; bp.p += rLen; }
                    else if (t == (2 << 3)) rawSize = (int) bp.varint();
                    else if (t == (3 << 3 | 2)) { zLen = bp.len(); zOff = bp.p; bp.p += zLen; }
                    else if ((t >>> 3) == 4 || (t >>> 3) == 6 || (t >>> 3) == 7) throw new IllegalStateException("kompresi blob tidak didukung (bukan zlib)");
                    else bp.skip(t & 7);
                }
                if (rOff >= 0) { h.block(Arrays.copyOfRange(blob, rOff, rOff + rLen), rLen); continue; }
                if (rawSize > buf.length) buf = new byte[rawSize];
                Inflater inf = new Inflater();
                inf.setInput(blob, zOff, zLen);
                int n = 0;
                while (n < rawSize) { int k = inf.inflate(buf, n, rawSize - n); if (k == 0 && (inf.finished() || inf.needsInput())) break; n += k; }
                inf.end();
                h.block(buf, n);
            }
        }
    }

    /** Isi PrimitiveBlock yang dipakai. */
    static final class Block {
        String[] strings; long gran = 100, latOff, lonOff;
        final List<int[]> groups = new ArrayList<>(); // {off, len}
        Block(byte[] d, int len) {
            PB p = new PB(d, 0, len);
            List<String> st = new ArrayList<>();
            while (p.more()) {
                int t = p.tag(), f = t >>> 3;
                if (f == 1) {
                    int l = p.len(); PB s = new PB(d, p.p, l); p.p += l;
                    while (s.more()) { int tt = s.tag(); if ((tt >>> 3) == 1) { int sl = s.len(); st.add(new String(d, s.p, sl, StandardCharsets.UTF_8)); s.p += sl; } else s.skip(tt & 7); }
                } else if (f == 2) { int l = p.len(); groups.add(new int[]{p.p, l}); p.p += l; }
                else if (f == 17) gran = p.varint();
                else if (f == 19) latOff = p.varint();
                else if (f == 20) lonOff = p.varint();
                else p.skip(t & 7);
            }
            strings = st.toArray(new String[0]);
        }
        /** Koordinat → 1e-7 derajat. */
        int e7(long off, long v) { return (int) ((off + gran * v) / 100); }
    }

    // ---------------------------------------------------------------- penyimpanan
    static final class LongBuf { long[] a = new long[1 << 20]; int n; void add(long v) { if (n == a.length) a = Arrays.copyOf(a, n * 2); a[n++] = v; } }
    static final class IntBuf { int[] a = new int[16]; int n; void add(int v) { if (n == a.length) a = Arrays.copyOf(a, n * 2); a[n++] = v; } }

    // way terpilih
    static final int W_ROAD = 0, W_WATER = 1, W_CENTER = 2;
    static final LongBuf wayIds = new LongBuf();
    static final IntBuf wayKind = new IntBuf();
    static final IntBuf wayRefStart = new IntBuf();
    static final LongBuf refs = new LongBuf();
    static final List<String> wayTags = new ArrayList<>();

    // node fitur
    static final LongBuf featIds = new LongBuf();
    static final IntBuf featLat = new IntBuf(), featLon = new IntBuf();
    static final List<String> featTags = new ArrayList<>();

    static long[] needed; static int[] nLat, nLon; static int neededFound;
    static long lastNodeId = Long.MIN_VALUE; static long nodeCount; static int needPtr;

    static void jsonStr(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default: if (c < 0x20) sb.append(String.format("\\u%04x", (int) c)); else sb.append(c);
            }
        }
        sb.append('"');
    }

    static String tagsJson(String[] st, int[] ks, int[] vs, int n, Set<String> keep) {
        StringBuilder sb = new StringBuilder(64).append('{');
        boolean first = true;
        for (int i = 0; i < n; i++) {
            String k = st[ks[i]];
            if (!keep.contains(k)) continue;
            if (!first) sb.append(',');
            first = false;
            jsonStr(sb, k); sb.append(':'); jsonStr(sb, st[vs[i]]);
        }
        return sb.append('}').toString();
    }

    static String get(String[] st, int[] ks, int[] vs, int n, String key) {
        for (int i = 0; i < n; i++) if (st[ks[i]].equals(key)) return st[vs[i]];
        return null;
    }

    static boolean isFeatureNode(String[] st, int[] ks, int[] vs, int n) {
        for (int i = 0; i < n; i++) {
            String k = st[ks[i]], v = st[vs[i]];
            switch (k) {
                case "highway":
                    if (v.equals("speed_camera") || v.equals("traffic_signals") || v.equals("crossing") || v.equals("motorway_junction")
                        || v.equals("rest_area") || v.equals("services")) return true;
                    break;
                case "barrier": if (v.equals("toll_booth")) return true; break;
                case "railway": if (v.equals("level_crossing")) return true; break;
                case "traffic_calming": if (v.equals("bump") || v.equals("hump") || v.equals("table") || v.equals("cushion")) return true; break;
                case "hazard": return true;
                case "amenity": if (v.equals("school")) return true; break;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- pass 1: way
    static final int[] KS = new int[4096], VS = new int[4096];

    static void passWays(byte[] d, int len) {
        Block blk = new Block(d, len);
        for (int[] g : blk.groups) {
            PB gp = new PB(d, g[0], g[1]);
            while (gp.more()) {
                int t = gp.tag();
                if ((t >>> 3) != 3) { gp.skip(t & 7); continue; }
                int l = gp.len(); PB w = new PB(d, gp.p, l); gp.p += l;
                long id = 0; int nk = 0, nv = 0; int refOff = -1, refLen = 0;
                while (w.more()) {
                    int wt = w.tag(), f = wt >>> 3;
                    if (f == 1) id = w.varint();
                    else if (f == 2) { int ll = w.len(); PB k = new PB(d, w.p, ll); w.p += ll; while (k.more() && nk < KS.length) KS[nk++] = (int) k.varint(); }
                    else if (f == 3) { int ll = w.len(); PB v = new PB(d, w.p, ll); w.p += ll; while (v.more() && nv < VS.length) VS[nv++] = (int) v.varint(); }
                    else if (f == 8) { refLen = w.len(); refOff = w.p; w.p += refLen; }
                    else w.skip(wt & 7);
                }
                int n = Math.min(nk, nv);
                if (n == 0 || refOff < 0) continue;
                String hw = get(blk.strings, KS, VS, n, "highway");
                String ww = get(blk.strings, KS, VS, n, "waterway");
                String am = get(blk.strings, KS, VS, n, "amenity");
                int kind;
                if (hw != null && (hw.equals("rest_area") || hw.equals("services"))) kind = W_CENTER;
                else if (hw != null && HIGHWAY.matcher(hw).matches()) kind = W_ROAD;
                else if (ww != null && (ww.equals("river") || ww.equals("canal"))) kind = W_WATER;
                else if ("school".equals(am)) kind = W_CENTER;
                else continue;
                wayIds.add(id); wayKind.add(kind); wayRefStart.add(refs.n);
                PB r = new PB(d, refOff, refLen); long ref = 0;
                while (r.more()) { ref += r.svarint(); refs.add(ref); }
                wayTags.add(tagsJson(blk.strings, KS, VS, n, kind == W_CENTER ? KEEP_NODE : KEEP_WAY));
            }
        }
    }

    // ---------------------------------------------------------------- pass 2: node
    static void node(long id, int lat, int lon, String[] st, int[] ks, int[] vs, int n) {
        if (id <= lastNodeId) throw new IllegalStateException("id node tidak urut naik: " + id);
        lastNodeId = id; nodeCount++;
        while (needPtr < needed.length && needed[needPtr] < id) needPtr++;
        if (needPtr < needed.length && needed[needPtr] == id) { nLat[needPtr] = lat; nLon[needPtr] = lon; neededFound++; }
        if (n > 0 && isFeatureNode(st, ks, vs, n)) {
            featIds.add(id); featLat.add(lat); featLon.add(lon);
            featTags.add(tagsJson(st, ks, vs, n, KEEP_NODE));
        }
    }

    static void passNodes(byte[] d, int len) {
        Block blk = new Block(d, len);
        for (int[] g : blk.groups) {
            PB gp = new PB(d, g[0], g[1]);
            while (gp.more()) {
                int t = gp.tag(), f = t >>> 3;
                if (f == 2) { // DenseNodes
                    int l = gp.len(); PB dn = new PB(d, gp.p, l); gp.p += l;
                    int idO = -1, idL = 0, laO = -1, laL = 0, loO = -1, loL = 0, kvO = -1, kvL = 0;
                    while (dn.more()) {
                        int dt = dn.tag(), df = dt >>> 3;
                        if (df == 1) { idL = dn.len(); idO = dn.p; dn.p += idL; }
                        else if (df == 8) { laL = dn.len(); laO = dn.p; dn.p += laL; }
                        else if (df == 9) { loL = dn.len(); loO = dn.p; dn.p += loL; }
                        else if (df == 10) { kvL = dn.len(); kvO = dn.p; dn.p += kvL; }
                        else dn.skip(dt & 7);
                    }
                    PB ids = new PB(d, idO, idL), las = new PB(d, laO, laL), los = new PB(d, loO, loL);
                    PB kv = kvO >= 0 ? new PB(d, kvO, kvL) : null;
                    long id = 0, la = 0, lo = 0;
                    while (ids.more()) {
                        id += ids.svarint(); la += las.svarint(); lo += los.svarint();
                        int n = 0;
                        if (kv != null) {
                            while (kv.more()) {
                                int k = (int) kv.varint();
                                if (k == 0) break;
                                int v = (int) kv.varint();
                                if (n < KS.length) { KS[n] = k; VS[n] = v; n++; }
                            }
                        }
                        node(id, blk.e7(blk.latOff, la), blk.e7(blk.lonOff, lo), blk.strings, KS, VS, n);
                    }
                } else if (f == 1) { // Node biasa
                    int l = gp.len(); PB nd = new PB(d, gp.p, l); gp.p += l;
                    long id = 0, la = 0, lo = 0; int nk = 0, nv = 0;
                    while (nd.more()) {
                        int nt = nd.tag(), nf = nt >>> 3;
                        if (nf == 1) id = nd.svarint();
                        else if (nf == 2) { int ll = nd.len(); PB k = new PB(d, nd.p, ll); nd.p += ll; while (k.more() && nk < KS.length) KS[nk++] = (int) k.varint(); }
                        else if (nf == 3) { int ll = nd.len(); PB v = new PB(d, nd.p, ll); nd.p += ll; while (v.more() && nv < VS.length) VS[nv++] = (int) v.varint(); }
                        else if (nf == 8) la = nd.svarint();
                        else if (nf == 9) lo = nd.svarint();
                        else nd.skip(nt & 7);
                    }
                    node(id, blk.e7(blk.latOff, la), blk.e7(blk.lonOff, lo), blk.strings, KS, VS, Math.min(nk, nv));
                } else gp.skip(t & 7);
            }
        }
    }

    // ---------------------------------------------------------------- poligon cakupan
    static List<double[]> rings = new ArrayList<>(); // [lon0,lat0,lon1,lat1,...]
    static List<Boolean> holes = new ArrayList<>();

    static void readPoly(Path p) throws IOException {
        List<String> lines = Files.readAllLines(p);
        int i = 1;
        while (i < lines.size()) {
            String name = lines.get(i).trim(); i++;
            if (name.equals("END")) break;
            List<Double> pts = new ArrayList<>();
            while (!lines.get(i).trim().equals("END")) {
                String[] s = lines.get(i).trim().split("\\s+");
                pts.add(Double.parseDouble(s[0])); pts.add(Double.parseDouble(s[1]));
                i++;
            }
            i++;
            double[] r = new double[pts.size()];
            for (int k = 0; k < r.length; k++) r[k] = pts.get(k);
            rings.add(r); holes.add(name.startsWith("!"));
        }
    }

    static boolean inRing(double[] r, double lon, double lat) {
        boolean in = false;
        int n = r.length / 2;
        for (int i = 0, j = n - 1; i < n; j = i++) {
            double xi = r[2 * i], yi = r[2 * i + 1], xj = r[2 * j], yj = r[2 * j + 1];
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) in = !in;
        }
        return in;
    }

    static boolean inPoly(double lon, double lat) {
        boolean in = false;
        for (int k = 0; k < rings.size(); k++) if (inRing(rings.get(k), lon, lat)) { if (holes.get(k)) return false; in = true; }
        return in;
    }

    static int lat0, lon0, nLatC, nLonC; static byte[] bitmap;

    static boolean covered(int la, int lo) {
        int a = la - lat0, b = lo - lon0;
        if (a < 0 || b < 0 || a >= nLatC || b >= nLonC) return false;
        int bit = a * nLonC + b;
        return (bitmap[bit >>> 3] & (1 << (bit & 7))) != 0;
    }

    static long key(int la, int lo) { return (la + 50000L) * 100000L + (lo + 50000L); }
    static int cellIdx(int e7) { return (int) Math.floor(e7 / 1e7 / CELL); }

    // ---------------------------------------------------------------- keluaran
    static void e7(StringBuilder sb, int v) {
        if (v < 0) { sb.append('-'); v = -v; }
        sb.append(v / 10_000_000).append('.');
        String f = Integer.toString(v % 10_000_000);
        for (int i = f.length(); i < 7; i++) sb.append('0');
        sb.append(f);
    }

    public static void main(String[] a) throws Exception {
        if (a.length < 4) { System.err.println("pakai: OfflineMapBuilder <in.osm.pbf> <wilayah.poly> <out.ljmap> <yyyy-MM-dd>"); System.exit(2); }
        Path pbf = Paths.get(a[0]), poly = Paths.get(a[1]), out = Paths.get(a[2]);
        long snapshot = LocalDate.parse(a[3]).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli();
        long t0 = System.currentTimeMillis();

        readPoly(poly);
        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        for (double[] r : rings) for (int i = 0; i < r.length; i += 2) {
            minLon = Math.min(minLon, r[i]); maxLon = Math.max(maxLon, r[i]); minLat = Math.min(minLat, r[i + 1]); maxLat = Math.max(maxLat, r[i + 1]);
        }
        lat0 = (int) Math.floor(minLat / CELL); lon0 = (int) Math.floor(minLon / CELL);
        nLatC = (int) Math.floor(maxLat / CELL) - lat0 + 1; nLonC = (int) Math.floor(maxLon / CELL) - lon0 + 1;
        bitmap = new byte[(nLatC * nLonC + 7) / 8];
        int cov = 0;
        for (int x = 0; x < nLatC; x++) for (int y = 0; y < nLonC; y++) {
            double la = (lat0 + x + 0.5) * CELL, lo = (lon0 + y + 0.5) * CELL;
            if (inPoly(lo, la)) { int bit = x * nLonC + y; bitmap[bit >>> 3] |= (byte) (1 << (bit & 7)); cov++; }
        }
        System.out.printf("cakupan: %d sel dari %dx%d%n", cov, nLatC, nLonC);

        readPbf(pbf, OfflineMapBuilder::passWays);
        System.out.printf("pass 1: %d way, %d ref (%.0f s)%n", wayIds.n, refs.n, (System.currentTimeMillis() - t0) / 1000.0);

        needed = Arrays.copyOf(refs.a, refs.n);
        Arrays.sort(needed);
        int u = 0;
        for (int i = 0; i < needed.length; i++) if (i == 0 || needed[i] != needed[i - 1]) needed[u++] = needed[i];
        needed = Arrays.copyOf(needed, u);
        nLat = new int[u]; nLon = new int[u];
        Arrays.fill(nLat, Integer.MIN_VALUE);
        readPbf(pbf, OfflineMapBuilder::passNodes);
        System.out.printf("pass 2: %d node, %d/%d node way, %d fitur (%.0f s)%n", nodeCount, neededFound, u, featIds.n,
            (System.currentTimeMillis() - t0) / 1000.0);

        // sel → elemen (indeks ≥ 0 = way, negatif = fitur node −f−1)
        HashMap<Long, IntBuf> cells = new HashMap<>();
        int[] gLat = new int[1 << 16], gLon = new int[1 << 16];
        HashSet<Long> wc = new HashSet<>();
        for (int w = 0; w < wayIds.n; w++) {
            int s = wayRefStart.a[w], e = w + 1 < wayIds.n ? wayRefStart.a[w + 1] : refs.n;
            int m = 0;
            for (int k = s; k < e; k++) {
                int idx = Arrays.binarySearch(needed, refs.a[k]);
                if (idx < 0 || nLat[idx] == Integer.MIN_VALUE) continue;
                if (m == gLat.length) { gLat = Arrays.copyOf(gLat, m * 2); gLon = Arrays.copyOf(gLon, m * 2); }
                gLat[m] = nLat[idx]; gLon[m] = nLon[idx]; m++;
            }
            if (m == 0) continue;
            wc.clear();
            if (wayKind.a[w] == W_CENTER) {
                int mnA = Integer.MAX_VALUE, mxA = Integer.MIN_VALUE, mnO = Integer.MAX_VALUE, mxO = Integer.MIN_VALUE;
                for (int k = 0; k < m; k++) { mnA = Math.min(mnA, gLat[k]); mxA = Math.max(mxA, gLat[k]); mnO = Math.min(mnO, gLon[k]); mxO = Math.max(mxO, gLon[k]); }
                wc.add(key(cellIdx((int) (((long) mnA + mxA) / 2)), cellIdx((int) (((long) mnO + mxO) / 2))));
            } else {
                if (m < 2) continue;
                for (int k = 0; k < m; k++) {
                    wc.add(key(cellIdx(gLat[k]), cellIdx(gLon[k])));
                    if (k == 0) continue;
                    double dA = (gLat[k] - gLat[k - 1]) / 1e7, dO = (gLon[k] - gLon[k - 1]) / 1e7;
                    int steps = (int) Math.ceil(Math.max(Math.abs(dA), Math.abs(dO)) / (CELL / 4));
                    for (int q = 1; q < steps; q++) {
                        double tq = (double) q / steps;
                        wc.add(key((int) Math.floor((gLat[k - 1] / 1e7 + dA * tq) / CELL), (int) Math.floor((gLon[k - 1] / 1e7 + dO * tq) / CELL)));
                    }
                }
            }
            for (long kk : wc) {
                int la = (int) (kk / 100000L - 50000), lo = (int) (kk % 100000L - 50000);
                if (!covered(la, lo)) continue;
                cells.computeIfAbsent(kk, z -> new IntBuf()).add(w);
            }
        }
        for (int f = 0; f < featIds.n; f++) {
            int la = cellIdx(featLat.a[f]), lo = cellIdx(featLon.a[f]);
            if (!covered(la, lo)) continue;
            cells.computeIfAbsent(key(la, lo), z -> new IntBuf()).add(-f - 1);
        }
        long[] keys = new long[cells.size()];
        int ki = 0;
        for (long k : cells.keySet()) keys[ki++] = k;
        Arrays.sort(keys);
        System.out.printf("sel berisi: %d (%.0f s)%n", keys.length, (System.currentTimeMillis() - t0) / 1000.0);

        // tulis blob ke file sementara, lalu header + indeks + blob
        Path tmp = Paths.get(out + ".blobs.tmp");
        long[] offs = new long[keys.length]; int[] lens = new int[keys.length];
        long pos = 0, rawTotal = 0, clipped = 0;
        try (OutputStream bo = new BufferedOutputStream(Files.newOutputStream(tmp), 1 << 20)) {
            StringBuilder sb = new StringBuilder(1 << 16);
            int[] wLat = new int[1 << 12], wLon = new int[1 << 12];
            for (int c = 0; c < keys.length; c++) {
                sb.setLength(0);
                sb.append("{\"version\":0.6,\"generator\":\"Lajur offline\",\"elements\":[");
                IntBuf els = cells.get(keys[c]);
                boolean first = true;
                for (int i = 0; i < els.n; i++) {
                    int el = els.a[i];
                    if (!first) sb.append(',');
                    first = false;
                    if (el >= 0) {
                        int w = el;
                        int s = wayRefStart.a[w], e = w + 1 < wayIds.n ? wayRefStart.a[w + 1] : refs.n;
                        sb.append("{\"type\":\"way\",\"id\":").append(wayIds.a[w]);
                        if (wayKind.a[w] == W_CENTER) {
                            int mnA = Integer.MAX_VALUE, mxA = Integer.MIN_VALUE, mnO = Integer.MAX_VALUE, mxO = Integer.MIN_VALUE;
                            for (int k = s; k < e; k++) {
                                int idx = Arrays.binarySearch(needed, refs.a[k]);
                                if (idx < 0 || nLat[idx] == Integer.MIN_VALUE) continue;
                                mnA = Math.min(mnA, nLat[idx]); mxA = Math.max(mxA, nLat[idx]); mnO = Math.min(mnO, nLon[idx]); mxO = Math.max(mxO, nLon[idx]);
                            }
                            sb.append(",\"center\":{\"lat\":"); e7(sb, (int) (((long) mnA + mxA) / 2));
                            sb.append(",\"lon\":"); e7(sb, (int) (((long) mnO + mxO) / 2)); sb.append('}');
                        } else {
                            int m = 0;
                            for (int k = s; k < e; k++) {
                                int idx = Arrays.binarySearch(needed, refs.a[k]);
                                if (idx < 0 || nLat[idx] == Integer.MIN_VALUE) continue;
                                if (m == wLat.length) { wLat = Arrays.copyOf(wLat, m * 2); wLon = Arrays.copyOf(wLon, m * 2); }
                                wLat[m] = nLat[idx]; wLon[m] = nLon[idx]; m++;
                            }
                            int cla = (int) (keys[c] / 100000L - 50000), clo = (int) (keys[c] % 100000L - 50000);
                            long rg = clipRange(wLat, wLon, m, cla, clo);
                            int gFirst = (int) rg, gLast = (int) (rg >>> 32);
                            int cut = (gFirst > 0 ? 1 : 0) | (gLast < m - 1 ? 2 : 0);
                            if (cut != 0) {
                                double off = 0, len = 0;
                                for (int k = 1; k < m; k++) {
                                    double d = segM(wLat[k - 1], wLon[k - 1], wLat[k], wLon[k]);
                                    if (k <= gFirst) off += d;
                                    len += d;
                                }
                                sb.append(",\"lj_off\":").append(String.format(Locale.ROOT, "%.1f", off));
                                sb.append(",\"lj_cut\":").append(cut);
                                sb.append(",\"lj_len\":").append(String.format(Locale.ROOT, "%.1f", len));
                                clipped++;
                            }
                            sb.append(",\"geometry\":[");
                            for (int k = gFirst; k <= gLast; k++) {
                                if (k > gFirst) sb.append(',');
                                sb.append("{\"lat\":"); e7(sb, wLat[k]); sb.append(",\"lon\":"); e7(sb, wLon[k]); sb.append('}');
                            }
                            sb.append(']');
                        }
                        sb.append(",\"tags\":").append(wayTags.get(w)).append('}');
                    } else {
                        int f = -el - 1;
                        sb.append("{\"type\":\"node\",\"id\":").append(featIds.a[f]).append(",\"lat\":");
                        e7(sb, featLat.a[f]); sb.append(",\"lon\":"); e7(sb, featLon.a[f]);
                        sb.append(",\"tags\":").append(featTags.get(f)).append('}');
                    }
                }
                sb.append("]}");
                byte[] raw = sb.toString().getBytes(StandardCharsets.UTF_8);
                rawTotal += raw.length;
                ByteArrayOutputStream bz = new ByteArrayOutputStream(raw.length / 4 + 64);
                try (GZIPOutputStream gz = new GZIPOutputStream(bz)) { gz.write(raw); }
                byte[] z = bz.toByteArray();
                bo.write(z);
                offs[c] = pos; lens[c] = z.length; pos += z.length;
            }
        }
        long headerLen = 8 + 8 + 16 + bitmap.length + 4 + (long) keys.length * 20;
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(out), 1 << 20))) {
            o.write("LJMAP1\n\0".getBytes(StandardCharsets.ISO_8859_1));
            o.writeLong(snapshot);
            o.writeInt(lat0); o.writeInt(lon0); o.writeInt(nLatC); o.writeInt(nLonC);
            o.write(bitmap);
            o.writeInt(keys.length);
            for (int c = 0; c < keys.length; c++) { o.writeLong(keys[c]); o.writeLong(headerLen + offs[c]); o.writeInt(lens[c]); }
            Files.copy(tmp, o);
        }
        Files.delete(tmp);
        System.out.printf("selesai: %s, %.1f MB (JSON mentah %.1f MB), %d sel, %d potongan ruas, %.0f s%n", out, Files.size(out) / 1e6,
            rawTotal / 1e6, keys.length, clipped, (System.currentTimeMillis() - t0) / 1000.0);
    }
}
