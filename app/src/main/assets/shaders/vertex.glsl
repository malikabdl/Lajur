#version 300 es
// BirdEyeRenderer — vertex shader (instanced).
// Lokasi atribut:
//   0 aPos    (per-vertex)   posisi mesh lokal
//   1 aColor  (per-instance) warna RGBA
//   2 aOffset (per-instance) posisi dunia (x kanan, y maju, z atas), meter
//   3 aScale  (per-instance) skala (lebar, panjang, tinggi)
//   4 aShade  (per-vertex)   kecerahan muka (lighting dipanggang); negatif = alpha per-verteks (v1.3)
//   5 aNormal (per-vertex)   v1.6 arah sudut tumpul (RoundedBoxMesh); 0 untuk geometri lain
//   6 aRound  (per-instance) v1.6 radius sudut per sumbu (meter); 0 = tajam
//   7 aTaper  (per-instance) v1.6 (susutX, susutY, geserY) puncak kotak; 0 = tegak
// Untuk geometri non-instanced (jalan/lajur) atribut 1–4 diberi nilai
// konstan via glVertexAttrib*.
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec4 aColor;
layout(location = 2) in vec3 aOffset;
layout(location = 3) in vec3 aScale;
layout(location = 4) in float aShade;
layout(location = 5) in vec3 aNormal;
layout(location = 6) in vec3 aRound;
layout(location = 7) in vec3 aTaper;

uniform mat4 uMVP;
// v1.6: 1 = sudut tumpul, 0 = kubus lowPoly (termal HOT/CRITICAL)
uniform float uRound;
// Kedalaman kabut = jarak maju dari ego: dot(xy, uFogAxis.xy) + uFogAxis.z. Geometri ego-frame: (0,1,0);
// jalan peta & rute (koordinat mesh ENU): baris y matriks model (v1.2.2 — dulu sumbu utara mesh).
uniform vec3 uFogAxis;

out vec4 vColor;
out float vDepth;
out vec3 vNormal;
out vec3 vWorldPos;
out vec3 vBaseColor;

void main() {
    // v1.6: kotak dalam (dikecilkan radius) disapu elipsoid radius R; atribut 5–7 bernilai 0 untuk geometri
    // non-instanced → world = aPos * aScale + aOffset seperti sebelumnya. Cermin CPU: RoundedBoxMesh.place.
    vec3 R = min(aRound, aScale * 0.5) * uRound;
    vec3 inner = aPos * (aScale - 2.0 * R) + vec3(0.0, 0.0, R.z);
    inner.xy *= vec2(1.0) - aTaper.xy * aPos.z;
    inner.y += aTaper.z * aPos.z;
    vec3 world = inner + aNormal * R + aOffset;
    // v1.3: aShade < 0 = faktor alpha per-verteks (-aShade), warna tanpa shading — untuk pudar/bayangan/glow
    vColor = aShade >= 0.0 ? vec4(aColor.rgb * aShade, aColor.a) : vec4(aColor.rgb, aColor.a * -aShade);
    vBaseColor = aColor.rgb;
    vNormal = aNormal;
    vWorldPos = world;
    vDepth = dot(world.xy, uFogAxis.xy) + uFogAxis.z;
    gl_Position = uMVP * vec4(world, 1.0);
}
