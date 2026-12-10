#version 300 es
// v1.3: mode 0 = langit gradien (atas -> cakrawala) + tanah (cakrawala -> dekat); mode 1 = vinyet (hitam, alpha).
// v1.7: mode 2 = cuaca: selubung kabut + garis hujan miring 2 lapis + butiran salju + kilat (fase dari CPU,
// nilai kecil → aman untuk mediump).
precision mediump float;

in vec2 vNdc;

uniform int uMode;
uniform vec3 uTop;
uniform vec3 uHorizon;     // = warna kabut, agar objek jauh menyatu dengan cakrawala
uniform vec3 uGround;
uniform float uHorizonY;   // NDC y cakrawala (bisa di luar [-1,1])
uniform vec2 uVigCenter;   // NDC pusat vinyet (ikut lens shift)
uniform float uVigStrength;
uniform float uRain;       // 0..1
uniform vec2 uRainPhase;   // fase jatuh lapis dekat / jauh (0..1)
uniform float uAspect;     // lebar / tinggi surface
uniform vec3 uRainColor;
uniform vec2 uSnow;        // (intensitas, fase 0..1)
uniform float uFlash;      // kilat 0..1 (putih)
uniform vec4 uHaze;        // rgb kabut + alpha

out vec4 fragColor;

// v1.12 (audit Mali-G52 FP16): hash tanpa sin() / konstanta > 65504 → tidak kolaps di mediump FP16 Mali-G52.
highp float hash(highp vec2 p) {
    highp vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

// Satu lapis garis hujan: sel [cols] kolom × [rows] baris di layar; tiap sel paling banyak satu garis.
float rainLayer(vec2 uv, float cols, float rows, float phase, float width, float len) {
    // pola berulang tiap 4 baris sel → fase 0..1 (= 4 sel) membungkus mulus; nilai kecil → presisi mediump cukup
    vec2 p = vec2((uv.x + uv.y * 0.18) * cols, uv.y * rows + phase * 4.0);
    vec2 cell = floor(p);
    vec2 f = fract(p);
    float h = hash(vec2(cell.x, mod(cell.y, 4.0)));
    float on = step(1.0 - (0.25 + 0.6 * uRain), h);          // makin deras makin rapat
    float cx = 0.15 + 0.7 * fract(h * 17.31);
    float cy = fract(h * 7.77);
    float dx = abs(f.x - cx);
    float dy = f.y - cy;
    float body = smoothstep(width, 0.0, dx) * step(0.0, dy) * (1.0 - smoothstep(len * 0.6, len, dy));
    return on * body;
}

// Butiran salju: sel persegi, satu butir lembut per sel (sebagian), bergoyang ke samping; berulang tiap 4 baris.
float snowLayer(vec2 uv, float cells, float phase, float radius) {
    vec2 p = vec2(uv.x * cells, uv.y * cells + phase * 4.0);
    vec2 cell = floor(p);
    vec2 f = fract(p);
    float h = hash(vec2(cell.x, mod(cell.y, 4.0)) + 3.1);
    float on = step(1.0 - (0.2 + 0.6 * uSnow.x), h);
    vec2 c = vec2(0.2 + 0.6 * fract(h * 13.7) + 0.15 * sin(6.2832 * (phase + h)), 0.2 + 0.6 * fract(h * 5.3));
    float d = length(f - c);
    return on * (1.0 - smoothstep(radius * 0.4, radius, d));
}

void main() {
    if (uMode == 0) {
        if (vNdc.y > uHorizonY) {
            float t = pow(clamp((vNdc.y - uHorizonY) / max(1.0 - uHorizonY, 0.05), 0.0, 1.0), 0.8);
            fragColor = vec4(mix(uHorizon, uTop, t), 1.0);
        } else {
            float t = sqrt(clamp((uHorizonY - vNdc.y) / max(uHorizonY + 1.0, 0.05), 0.0, 1.0));
            fragColor = vec4(mix(uHorizon, uGround, t), 1.0);
        }
    } else if (uMode == 1) {
        vec2 d = (vNdc - uVigCenter) * 0.5;
        float r = clamp((d.x * d.x * 1.4 + d.y * d.y) * 2.2, 0.0, 1.0);
        fragColor = vec4(0.0, 0.0, 0.0, uVigStrength * pow(r, 1.6));
    } else {
        vec2 uv = vec2((vNdc.x * 0.5 + 0.5) * uAspect, vNdc.y * 0.5 + 0.5);
        float a = 0.0;
        if (uRain > 0.0) {
            float near = rainLayer(uv, 26.0, 3.0, uRainPhase.x, 0.07, 0.55);
            float far = rainLayer(uv + vec2(0.37, 0.0), 55.0, 5.0, uRainPhase.y, 0.09, 0.45);
            a = max(near * 0.55, far * 0.3) * (0.45 + 0.55 * uRain);
        }
        float sn = 0.0;
        if (uSnow.x > 0.0) {
            sn = max(snowLayer(uv, 14.0, uSnow.y, 0.12), snowLayer(uv + vec2(0.5, 0.21), 24.0, fract(uSnow.y * 0.7 + 0.3), 0.1) * 0.6);
            sn *= 0.5 + 0.5 * uSnow.x;
        }
        // susun: selubung kabut di bawah, garis hujan & salju di atasnya, kilat langit-saja paling atas
        float hz = uHaze.a;
        vec3 col = uHaze.rgb;
        float alpha = hz;
        col = mix(col, uRainColor, a / max(alpha + a, 0.001)); alpha = alpha + a * (1.0 - alpha);
        col = mix(col, vec3(0.97, 0.98, 1.0), sn / max(alpha + sn, 0.001)); alpha = alpha + sn * (1.0 - alpha);
        // v1.12 (P1-10): kilat hanya menerangi langit di atas cakrawala (cegah silau layar penuh malam hari)
        float skyFlash = uFlash * smoothstep(uHorizonY - 0.05, uHorizonY + 0.25, vNdc.y);
        col = mix(col, vec3(0.92, 0.95, 1.0), skyFlash / max(alpha + skyFlash, 0.001)); alpha = alpha + skyFlash * (1.0 - alpha);
        alpha = clamp(alpha, 0.0, 0.85);
        // v1.12 (P2-7): gabungkan vinyet ke pass cuaca (hemat 1 full-screen overdraw pass di Mali-G52)
        if (uVigStrength > 0.0) {
            vec2 dv = (vNdc - uVigCenter) * 0.5;
            float rv = clamp((dv.x * dv.x * 1.4 + dv.y * dv.y) * 2.2, 0.0, 1.0);
            float av = uVigStrength * pow(rv, 1.6);
            float outA = av + alpha * (1.0 - av);
            col = col * (alpha * (1.0 - av) / max(outA, 0.001));
            alpha = outA;
        }
        fragColor = vec4(col, alpha);
    }
}
