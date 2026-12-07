#version 300 es
// v1.3: segitiga layar penuh tanpa VBO (gl_VertexID) untuk langit (sebelum scene) & vinyet (sesudah scene).
out vec2 vNdc;
void main() {
    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2)) * 2.0 - 1.0;
    vNdc = p;
    gl_Position = vec4(p, 0.0, 1.0);
}
