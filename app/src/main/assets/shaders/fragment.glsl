#version 300 es
// BirdEyeRenderer — fragment shader: warna + fog jarak (memudar ke latar).
precision mediump float;

in vec4 vColor;
in float vDepth;

uniform vec3 uFogColor;
uniform vec2 uFogRange;   // (mulai, akhir) dalam meter ke depan; (0,0) = fog mati

out vec4 fragColor;

void main() {
    float fog = 0.0;
    if (uFogRange.y > uFogRange.x) {
        fog = clamp((vDepth - uFogRange.x) / (uFogRange.y - uFogRange.x), 0.0, 1.0);
    }
    fragColor = vec4(mix(vColor.rgb, uFogColor, fog), vColor.a * (1.0 - fog * 0.6));
}
