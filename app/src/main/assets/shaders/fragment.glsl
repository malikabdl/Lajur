#version 300 es
// BirdEyeRenderer — fragment shader: warna + fog jarak + v1.19.1 car-paint clearcoat per-piksel khusus mobil ego.
precision mediump float;

in vec4 vColor;
in float vDepth;
in vec3 vNormal;
in vec3 vWorldPos;
in vec3 vBaseColor;

uniform vec3 uFogColor;
uniform vec2 uFogRange;   // (mulai, akhir) dalam meter ke depan; (0,0) = fog mati
// v1.19.1: 0 = jalur cepat standar (jalan/objek); 1 = cat clearcoat ego; 2 = kaca reflektif ego; 3 = velg metalik ego
uniform float uCarMat;
uniform vec3 uCamPos;

out vec4 fragColor;

void main() {
    vec3 col = vColor.rgb;
    if (uCarMat > 0.5) {
        vec3 N = normalize(vNormal);
        vec3 V = normalize(uCamPos - vWorldPos);
        if (dot(N, V) < 0.0) N = -N;
        vec3 L1 = vec3(0.35, -0.45, 0.82);
        vec3 L2 = vec3(-0.55, 0.35, 0.75);
        float hemi = 0.56 + 0.30 * (N.z * 0.5 + 0.5);
        float diff = clamp(hemi * 0.78 + max(dot(N, L1), 0.0) * 0.30 + max(dot(N, L2), 0.0) * 0.14, 0.35, 1.05);
        col = vBaseColor * diff;
        vec3 H1 = normalize(L1 + V);
        vec3 H2 = normalize(L2 + V);
        float ndv = clamp(dot(N, V), 0.0, 1.0);
        float fresnel = (1.0 - ndv) * (1.0 - ndv) * (1.0 - ndv);
        if (uCarMat < 1.5) {
            // Cat mobil clearcoat + Fresnel rim halus
            float sp1 = pow(max(dot(N, H1), 0.0), 36.0) * 0.34;
            float sp2 = pow(max(dot(N, H2), 0.0), 24.0) * 0.14;
            col += vec3(sp1 + sp2) + fresnel * vec3(0.14, 0.17, 0.22);
        } else if (uCarMat < 2.5) {
            // Kaca mobil gelap dengan refleksi langit halus
            float sp1 = pow(max(dot(N, H1), 0.0), 64.0) * 0.58;
            col += vec3(sp1) + (0.12 + 0.32 * fresnel) * vec3(0.55, 0.68, 0.86);
        } else {
            // Velg metalik
            float sp1 = pow(max(dot(N, H1), 0.0), 28.0) * 0.32;
            col += vec3(sp1);
        }
    }
    float fog = 0.0;
    if (uFogRange.y > uFogRange.x) {
        fog = clamp((vDepth - uFogRange.x) / (uFogRange.y - uFogRange.x), 0.0, 1.0);
    }
    fragColor = vec4(mix(col, uFogColor, fog), vColor.a * (1.0 - fog * 0.6));
}
