package com.mbox.stream.visualizer.lab

object LabShaders {

    const val COMMON_VS = """#version 300 es
const vec2 P[3] = vec2[3](vec2(-1, -1), vec2(3, -1), vec2(-1, 3));
out vec2 vUv;
void main() {
    vec2 p = P[gl_VertexID];
    vUv = p * 0.5 + 0.5;
    gl_Position = vec4(p, 0.0, 1.0);
}
"""

    const val COMMON_HEADER = """#version 300 es
precision highp float;
in vec2 vUv;
out vec4 o;
uniform vec2 uRes;
uniform float uTime, uBass, uMid, uTreble, uBeat, uLevel, uGlitch;
uniform vec3 uP, uS;
uniform sampler2D uFFT;

float fft(float x) {
    return texture(uFFT, vec2(clamp(x, 0.0, 1.0), 0.5)).r;
}
float hash(vec2 p) {
    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);
}
"""

    const val HEXAGONAL_GRID_FS = COMMON_HEADER + """
vec4 hexC(vec2 uv) {
    vec2 r = vec2(1.0, 1.7320508);
    vec2 h = r * 0.5;
    vec2 a = mod(uv, r) - h;
    vec2 b = mod(uv - h, r) - h;
    vec2 g = dot(a, a) < dot(b, b) ? a : b;
    return vec4(g, uv - g);
}
float hexD(vec2 p) {
    p = abs(p);
    return max(dot(p, normalize(vec2(1.0, 1.7320508))), p.x);
}
void main() {
    vec2 uv = (gl_FragCoord.xy - 0.5 * uRes) / uRes.y;
    float sc = 8.0;
    vec4 h = hexC(uv * sc + vec2(uTime * 0.05, 0.0));
    vec2 id = h.zw;
    float r = length(id - vec2(uTime * 0.05 * sc / sc, 0.0)) / (sc * 0.95);
    float n = hash(id);
    float v = fft(clamp(r * 0.9 + n * 0.08, 0.0, 1.0)) * (0.75 + 0.5 * n) + uBeat * 0.3 * step(0.75, n);
    v = clamp(v, 0.0, 1.2);
    float s = mix(0.16, 0.47, clamp(v, 0.0, 1.0));
    float d = hexD(h.xy);
    float cell = smoothstep(s + 0.012, s - 0.012, d);
    float edge = exp(-abs(d - s) * 55.0) * v;
    vec3 base = mix(uS * 0.18, mix(uS, vec3(0.6, 1.0, 0.95), 0.3), clamp(v, 0.0, 1.0));
    vec3 c = base * cell * (0.35 + v * 0.9) + uS * edge * 1.3 + uP * 0.15 * cell * step(0.92, n) * v;
    c += vec3(0.015, 0.02, 0.024);
    c *= 1.0 - 0.35 * dot(uv, uv);
    o = vec4(c, 1.0);
}
"""

    const val ANAMORPHIC_FLARE_FS = COMMON_HEADER + """
void main() {
    vec2 uv = (gl_FragCoord.xy - 0.5 * uRes) / uRes.y;
    float t = uTime;
    vec3 c = vec3(0.0);
    float tr = uTreble;
    float b = uBass;
    for (int i = 0; i < 5; i++) {
        float fi = float(i);
        float y = (fi - 2.0) * 0.055 * (1.0 + b) + sin(t * 0.7 + fi) * 0.008;
        float len = 0.35 + 1.7 * tr + 0.5 * fft(0.55 + fi * 0.08);
        float w = 0.0025 + 0.006 * tr;
        float core = exp(-abs(uv.y - y) / (w * (1.0 + fi * 0.5))) * exp(-abs(uv.x) / len);
        vec3 tint = mix(uP, uS, fi / 4.0);
        c += tint * core * (i == 2 ? 1.7 : 0.55) * (0.25 + tr * 1.8);
    }
    float r = length(uv * vec2(0.55, 1.0));
    c += mix(uS, vec3(1.0), 0.6) * exp(-r * 9.0) * (0.25 + uBeat * 0.9 + tr * 0.8);
    c += mix(uP, uS, 0.5) * exp(-abs(uv.y) * 60.0) * 0.15 * (0.3 + tr);
    for (int i = 0; i < 5; i++) {
        float fi = float(i);
        float xx = sin(t * 0.25 + fi * 1.7) * 0.85;
        vec3 gc = mix(uP, vec3(0.7, 0.3, 1.0), fract(fi * 0.37));
        c += gc * exp(-abs(uv.x - xx) * 22.0) * 0.07 * (0.3 + fft(0.15 + fi * 0.15)) * (1.0 - 0.4 * abs(uv.y));
    }
    float ghost = exp(-length(uv + vec2(0.25, 0.0) * sin(t * 0.2)) * 30.0);
    c += uP * ghost * 0.3 * tr;
    c *= 1.0 - 0.5 * dot(uv, uv);
    c = 1.0 - exp(-c * 1.5);
    o = vec4(c, 1.0);
}
"""

    const val AURORA_BOREALIS_FS = COMMON_HEADER + """
vec3 m289(vec3 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
vec2 m289(vec2 x) { return x - floor(x * (1.0 / 289.0)) * 289.0; }
vec3 perm(vec3 x) { return m289(((x * 34.0) + 1.0) * x); }
float sn(vec2 v) {
    const vec4 C = vec4(0.211324865405187, 0.366025403784439, -0.577350269189626, 0.024390243902439);
    vec2 i = floor(v + dot(v, C.yy));
    vec2 x0 = v - i + dot(i, C.xx);
    vec2 i1 = (x0.x > x0.y) ? vec2(1.0, 0.0) : vec2(0.0, 1.0);
    vec4 x12 = x0.xyxy + C.xxzz;
    x12.xy -= i1;
    i = m289(i);
    vec3 p = perm(perm(i.y + vec3(0.0, i1.y, 1.0)) + i.x + vec3(0.0, i1.x, 1.0));
    vec3 m = max(0.5 - vec3(dot(x0, x0), dot(x12.xy, x12.xy), dot(x12.zw, x12.zw)), 0.0);
    m = m * m; m = m * m;
    vec3 x = 2.0 * fract(p * C.www) - 1.0;
    vec3 h = abs(x) - 0.5;
    vec3 ox = floor(x + 0.5);
    vec3 a0 = x - ox;
    m *= 1.79284291400159 - 0.85373472095314 * (a0 * a0 + h * h);
    vec3 g;
    g.x = a0.x * x0.x + h.x * x0.y;
    g.yz = a0.yz * x12.xz + h.yz * x12.yw;
    return 130.0 * dot(m, g);
}
void main() {
    vec2 uv = vUv;
    float asp = uRes.x / uRes.y;
    vec2 p = vec2(uv.x * asp, uv.y);
    float hz = 0.26;
    float yy = uv.y;
    bool refl = yy < hz;
    if (refl) {
        yy = hz + (hz - yy) * 1.25;
        p.x += sin(yy * 90.0 + uTime * 2.0) * 0.004 + sn(vec2(p.x * 6.0, uTime * 0.5)) * 0.004;
    }
    vec3 col = mix(vec3(0.004, 0.012, 0.03), vec3(0.0, 0.035, 0.06), yy);
    vec3 a = vec3(0.0);
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        float n = sn(vec2(p.x * (0.7 + fi * 0.33) + uTime * (0.04 + 0.025 * fi), fi * 3.1 + uTime * 0.07));
        float band = 0.55 + 0.13 * n + 0.06 * fi + 0.04 * sin(p.x * 2.5 + uTime * 0.25 + fi);
        float d = yy - band;
        float cur = smoothstep(-0.03, 0.0, d) * exp(-max(d, 0.0) * (5.5 - fi));
        float rays = 0.5 + 0.5 * sn(vec2(p.x * (16.0 + fi * 4.0) + fi * 7.0, uTime * 0.5 + fi));
        rays = pow(rays, 1.5);
        float amp = 0.35 + (i < 2 ? uBass : uMid) * 1.5 + uBeat * 0.2;
        vec3 c = mix(uS, uP, clamp(fi / 3.5 + max(d, 0.0) * 1.6, 0.0, 1.0));
        a += c * cur * (0.35 + 0.65 * rays) * amp * 0.5;
    }
    col += a;
    if (!refl) {
        vec2 g = floor(p * vec2(140.0, 140.0));
        float st = step(0.9965, hash(g)) * (0.5 + 0.5 * sin(uTime * 3.0 + hash(g + vec2(1.0)) * 20.0));
        col += vec3(st) * (1.0 - smoothstep(0.5, 1.0, a.g * 3.0));
    } else {
        col *= 0.42;
        col += vec3(0.0, 0.01, 0.02);
    }
    col *= 1.0 - 0.25 * pow(abs(uv.x - 0.5) * 2.0, 2.0);
    o = vec4(1.0 - exp(-col * 1.6), 1.0);
}
"""

    const val ANALOG_GLITCH_FS = COMMON_HEADER + """
uniform sampler2D uTex;
float h1(float x) { return fract(sin(x * 91.3458) * 47453.5453); }
void main() {
    vec2 uv = vec2(vUv.x, 1.0 - vUv.y);
    float t = uTime;
    float line = floor(uv.y * uRes.y / 3.0);
    float by = floor(uv.y * 26.0);
    float jit = (h1(by + floor(t * 18.0)) - 0.5) * 0.1 * uGlitch * step(0.55, h1(by * 1.7 + floor(t * 9.0)));
    float wob = sin(uv.y * 7.0 + t * 2.0) * 0.002 + (h1(line + floor(t * 60.0)) - 0.5) * 0.004 * (0.4 + uGlitch);
    float bar = smoothstep(0.0, 0.03, abs(fract(uv.y - t * 0.12) - 0.5) - 0.44);
    uv.x += jit + wob + (1.0 - bar) * 0.025 * (0.5 + uBass);
    float ca = 0.004 + 0.035 * uGlitch + 0.01 * uTreble;
    vec3 c = vec3(texture(uTex, uv + vec2(ca, 0.0)).r, texture(uTex, uv).g, texture(uTex, uv - vec2(ca, 0.0)).b);
    c *= 0.72 + 0.28 * sin(gl_FragCoord.y * 1.5708);
    c += (hash(uv * vec2(913.0, 211.0) + t) - 0.5) * 0.09;
    c += (1.0 - bar) * 0.07;
    c *= 1.0 - 0.45 * pow(length(vUv - 0.5) * 1.3, 2.0);
    o = vec4(c, 1.0);
}
"""

    const val GROOVEBLEED_FEEDBACK_FS = COMMON_HEADER + """
uniform sampler2D uPrev;
uniform vec4 uDrop;
uniform vec3 uDropCol;

void main() {
    vec2 uv = vUv;
    float asp = uRes.x / uRes.y;
    vec2 c = uv - 0.5;
    c.x *= asp;
    float r = length(c);
    float a = atan(c.y, c.x);
    a -= (0.004 + 0.02 * uMid) * (1.2 - r);
    float zoom = 1.0 - 0.0025 - 0.01 * uBass;
    vec2 nc = vec2(cos(a), sin(a)) * r * zoom;
    nc += 0.0022 * vec2(sin(nc.y * 13.0 + uTime), cos(nc.x * 13.0 - uTime * 1.3)) * (1.0 + uTreble * 2.5);
    vec2 s2 = vec2(nc.x / asp, nc.y) + 0.5;
    vec2 px = 1.0 / uRes;
    vec3 s = texture(uPrev, s2).rgb * 0.5 + (texture(uPrev, s2 + vec2(px.x, 0.0)).rgb + texture(uPrev, s2 - vec2(px.x, 0.0)).rgb + texture(uPrev, s2 + vec2(0.0, px.y)).rgb + texture(uPrev, s2 - vec2(0.0, px.y)).rgb) * 0.125;
    s *= 0.986;
    float dd = length(c - uDrop.xy);
    float blob = exp(-dd * dd / (uDrop.z * uDrop.z)) * uDrop.w;
    s = mix(s, uDropCol, clamp(blob, 0.0, 1.0));
    float ring = exp(-pow((r - 0.2 - 0.04 * uBass) / 0.012, 2.0)) * fft(fract(a / 6.2832 + 0.5)) * 0.12;
    s = mix(s, mix(uP, uS, fract(a / 6.2832 + uTime * 0.05)), clamp(ring, 0.0, 1.0));
    o = vec4(s, 1.0);
}
"""

    const val GROOVEBLEED_DISPLAY_FS = COMMON_HEADER + """
uniform sampler2D uTex;

void main() {
    vec3 c = texture(uTex, vUv).rgb;
    vec2 p = (gl_FragCoord.xy - 0.5 * uRes) / uRes.y;
    float r = length(p);
    float a = atan(p.y, p.x) + uTime * 0.2;
    float rings = exp(-abs(fract(r * 13.0) - 0.5) * 90.0);
    float sp = exp(-abs(fract(a * 24.0 / 6.2832) - 0.5) * 60.0 / max(r, 0.05) * 0.02 * 24.0);
    float grid = (rings + sp * 0.7) * 0.07 * smoothstep(0.55, 0.1, r) * smoothstep(0.02, 0.06, r);
    c += vec3(0.55, 0.8, 0.8) * grid * (0.4 + uBass * 1.2);
    c += vec3(0.9) * exp(-r * 90.0) * 0.6;
    c *= 1.15;
    c *= 1.0 - 0.6 * dot(p, p);
    o = vec4(1.0 - exp(-c * 1.6), 1.0);
}
"""
}
