#version 120
uniform sampler2D uColorSnapshot;
uniform sampler2D uDepthSnapshot;
uniform mat4 uProjection;
uniform mat4 uInverseProjection;
uniform vec2 uCaptureSize;
uniform vec2 uDepthSize;
uniform float uMaxRayLength;
uniform vec4 uViewport;
uniform float uCoverage;
uniform float uStrength;
uniform float uTime;
varying vec3 vViewPosition;
varying vec3 vViewNormal;
varying vec3 vViewTangentX;
varying vec3 vViewTangentZ;
varying vec2 vWorldXz;
varying float vSurfaceAlpha;

// A bounded, softened reflection adds wetness without turning the entire ground into a mirror.
const int RAY_STEPS = 40;
const int REFINE_STEPS = 5;

vec2 depthTexelUv(vec2 uv) {
    return (floor(uv * uDepthSize) + 0.5) / uDepthSize;
}

vec3 unprojectViewPosition(vec2 uv, float depth) {
    vec4 view = uInverseProjection * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    // Keep the homogeneous sign: abs(w) changes the coordinate system behind the near plane.
    return view.xyz / (abs(view.w) < 0.000001 ? (view.w < 0.0 ? -0.000001 : 0.000001) : view.w);
}

float viewDepth(vec2 uv, float depth) {
    // Only z/w is needed while marching. Preserve x/y terms for bobbing/rotated projections.
    vec4 clip = vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    float z = dot(vec4(uInverseProjection[0].z, uInverseProjection[1].z,
                       uInverseProjection[2].z, uInverseProjection[3].z), clip);
    float w = dot(vec4(uInverseProjection[0].w, uInverseProjection[1].w,
                       uInverseProjection[2].w, uInverseProjection[3].w), clip);
    return z / (abs(w) < 0.000001 ? (w < 0.0 ? -0.000001 : 0.000001) : w);
}

float hashCell(vec2 cell) {
    // All noise octaves repeat on an exact 4096-world-block boundary. Camera wrapping
    // therefore keeps precision far from spawn without a seam or a moving puddle pattern.
    cell = mod(cell, 512.0);
    vec3 p = fract(vec3(cell.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p += dot(p, p.yzx + 33.33);
    return fract((p.x + p.y) * p.z);
}

float worldNoise(vec2 p) {
    vec2 cell = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hashCell(cell), hashCell(cell + vec2(1.0, 0.0)), f.x),
               mix(hashCell(cell + vec2(0.0, 1.0)), hashCell(cell + vec2(1.0)), f.x), f.y);
}

float puddleMask() {
    float broad = worldNoise(vWorldXz * 0.25);
    float detail = worldNoise(vWorldXz + vec2(71.0, 19.0));
    float height = broad * 0.76 + detail * 0.24;
    // Keep distinct pools and dry gaps even during heavy rain; no full-ground wet-film baseline.
    float threshold = mix(0.82, 0.38, clamp(uCoverage, 0.0, 1.0));
    return smoothstep(threshold - 0.06, threshold + 0.06, height);
}

vec3 waterNormal() {
    // Integer wave vectors share the noise's 4096-block period; no quad-local UVs.
    vec2 a = vec2(1086.0, 592.0) * (6.28318530718 / 4096.0);
    vec2 b = vec2(-778.0, 1483.0) * (6.28318530718 / 4096.0);
    vec2 c = vec2(3111.0, -2452.0) * (6.28318530718 / 4096.0);
    vec2 slope = a * (0.0060 * cos(dot(vWorldXz, a) + uTime * 0.92))
               + b * (0.0040 * cos(dot(vWorldXz, b) - uTime * 0.71))
               + c * (0.0020 * cos(dot(vWorldXz, c) + uTime * 1.37));
    // Footprints cover many waves at distance; fade the slope rather than aliasing glints.
    float footprint = max(length(dFdx(vWorldXz)), length(dFdy(vWorldXz)));
    slope *= 1.0 - smoothstep(0.25, 1.35, footprint);
    return normalize(vViewNormal - slope.x * vViewTangentX - slope.y * vViewTangentZ);
}

vec3 rayPoint(vec3 q0, vec3 q1, float k0, float k1, float fraction) {
    return mix(q0, q1, fraction) / mix(k0, k1, fraction);
}

float traceReflection(vec3 direction, out vec2 hitUv) {
    vec3 normal = normalize(vViewNormal);
    float bias = clamp(-vViewPosition.z * 0.0018, 0.02, 0.12);
    vec3 origin = vViewPosition + normal * bias + direction * 0.05;
    float rayLength = uMaxRayLength;
    vec4 clip0 = uProjection * vec4(origin, 1.0);
    vec4 clipDirection = uProjection * vec4(direction, 0.0);
    // Clip against homogeneous near/far planes. Eye-z clipping is wrong when projection
    // includes Minecraft's hurt-camera, bobbing or portal transforms.
    float nearStart = clip0.z + clip0.w;
    float farStart = clip0.w - clip0.z;
    float nearSlope = clipDirection.z + clipDirection.w;
    float farSlope = clipDirection.w - clipDirection.z;
    if (nearStart <= 0.0 || farStart <= 0.0) return 0.0;
    if (nearSlope < -0.000001) rayLength = min(rayLength, nearStart / -nearSlope * 0.995);
    if (farSlope < -0.000001) rayLength = min(rayLength, farStart / -farSlope * 0.995);
    if (rayLength <= 0.1) return 0.0;
    vec4 clip1 = clip0 + clipDirection * rayLength;
    if (clip0.w <= 0.0 || clip1.w <= 0.0) return 0.0;
    float k0 = 1.0 / clip0.w;
    float k1 = 1.0 / clip1.w;
    vec3 q0 = origin * k0;
    vec3 q1 = (origin + direction * rayLength) * k1;
    vec2 uv0 = clip0.xy * k0 * 0.5 + 0.5;
    vec2 uv1 = clip1.xy * k1 * 0.5 + 0.5;
    vec2 border = 1.0 / uCaptureSize;
    if (any(lessThan(uv0, border)) || any(greaterThan(uv0, vec2(1.0) - border))) return 0.0;

    // Clip the projected segment before distributing samples: no wasted off-screen steps.
    vec2 deltaUv = uv1 - uv0;
    float endFraction = 1.0;
    if (abs(deltaUv.x) > 0.000001)
        endFraction = min(endFraction, ((deltaUv.x > 0.0 ? 1.0 - border.x : border.x) - uv0.x) / deltaUv.x);
    if (abs(deltaUv.y) > 0.000001)
        endFraction = min(endFraction, ((deltaUv.y > 0.0 ? 1.0 - border.y : border.y) - uv0.y) / deltaUv.y);
    endFraction = clamp(endFraction, 0.0, 1.0);
    uv1 = mix(uv0, uv1, endFraction);
    q1 = mix(q0, q1, endFraction);
    k1 = mix(k0, k1, endFraction);
    float pixels = length((uv1 - uv0) * uCaptureSize);
    if (pixels < 0.35) return 0.0;
    float steps = clamp(ceil(pixels * 0.9), 2.0, float(RAY_STEPS));

    // Interleaved-gradient dither of the first sample removes banding on long grazing rays.
    float dither = fract(52.9829189 * fract(0.06711056 * gl_FragCoord.x + 0.00583715 * gl_FragCoord.y));
    float startFraction = dither / steps;
    vec2 initialUv = depthTexelUv(mix(uv0, uv1, startFraction));
    float initialDepth = texture2D(uDepthSnapshot, initialUv).r;
    float previousDelta = initialDepth >= 0.99999 ? -1.0
            : viewDepth(initialUv, initialDepth) - rayPoint(q0, q1, k0, k1, startFraction).z;
    float previousFraction = startFraction;
    for (int step = 0; step < RAY_STEPS; ++step) {
        if (float(step) >= steps) break;
        float fraction = startFraction + (1.0 - startFraction) * ((float(step) + 1.0) / steps);
        vec2 uv = mix(uv0, uv1, fraction);
        vec3 position = rayPoint(q0, q1, k0, k1, fraction);
        vec2 sampleUv = depthTexelUv(uv);
        float depth = texture2D(uDepthSnapshot, sampleUv).r;
        float delta = depth >= 0.99999 ? -1.0 : viewDepth(sampleUv, depth) - position.z;
        if (previousDelta < 0.0 && delta >= 0.0 && depth < 0.99999) {
            float low = previousFraction;
            float high = fraction;
            for (int refine = 0; refine < REFINE_STEPS; ++refine) {
                float middle = (low + high) * 0.5;
                vec2 middleUv = mix(uv0, uv1, middle);
                float middleDepth = texture2D(uDepthSnapshot, middleUv).r;
                vec3 middlePoint = rayPoint(q0, q1, k0, k1, middle);
                float middleDelta = middleDepth >= 0.99999 ? -1.0
                        : unprojectViewPosition(middleUv, middleDepth).z - middlePoint.z;
                if (middleDelta >= 0.0) high = middle; else low = middle;
            }
            vec2 refinedUv = mix(uv0, uv1, high);
            float refinedDepth = texture2D(uDepthSnapshot, refinedUv).r;
            vec3 scenePoint = unprojectViewPosition(refinedUv, refinedDepth);
            vec3 refinedPoint = rayPoint(q0, q1, k0, k1, high);
            float gap = scenePoint.z - refinedPoint.z;
            float thickness = clamp(0.11 - scenePoint.z * 0.0015, 0.075, 0.75);
            // A silhouette jump is not an intersection, but a shallow overshoot is: only a deep
            // foreground penetration aborts the ray, everything else keeps marching.
            if (abs(gap) > thickness * 4.0) return 0.0;
            // Reject the floor itself and all points below the puddle plane.
            if (refinedDepth < 0.99999 && gap >= 0.0 && gap <= thickness
                    && dot(scenePoint - vViewPosition, normal) > 0.02
                    && length(refinedPoint - origin) > 0.08) {
                hitUv = refinedUv;
                vec2 edge = min(refinedUv, vec2(1.0) - refinedUv);
                float edgeFade = smoothstep(0.0, 0.045, min(edge.x, edge.y));
                float distanceFade = 1.0 - smoothstep(uMaxRayLength * 0.55, uMaxRayLength, length(refinedPoint - origin));
                return edgeFade * distanceFade * (1.0 - smoothstep(thickness * 0.75, thickness, gap));
            }
        }
        previousDelta = delta;
        previousFraction = fraction;
    }
    return 0.0;
}

vec3 glossySample(vec2 uv) {
    // A small five-tap filter turns stair-stepped SSR pixels into a wet, slightly glossy mirror.
    vec2 o = 1.35 / uCaptureSize;
    vec3 color = texture2D(uColorSnapshot, uv).rgb * 0.40;
    color += texture2D(uColorSnapshot, uv + vec2(o.x, 0.0)).rgb * 0.15;
    color += texture2D(uColorSnapshot, uv - vec2(o.x, 0.0)).rgb * 0.15;
    color += texture2D(uColorSnapshot, uv + vec2(0.0, o.y)).rgb * 0.15;
    color += texture2D(uColorSnapshot, uv - vec2(0.0, o.y)).rgb * 0.15;
    return color;
}

vec3 environmentColor(vec3 direction, vec3 base) {
    // Sky is sampled from this frame's own top band, so nighttime, indoor rooms and weather all
    // keep the correct tint instead of the old flat grey-blue fallback.
    vec4 clip = uProjection * vec4(direction, 0.0);
    float x = abs(clip.w) > 0.0001 ? clamp(clip.x / clip.w * 0.5 + 0.5, 0.01, 0.99) : 0.5;
    vec2 offset = 1.0 / uCaptureSize;
    vec3 sky = vec3(0.0);
    float weight = 0.0;
    for (int i = 0; i < 5; ++i) {
        float sampleX = clamp(x + (float(i) - 2.0) * 0.09, 0.01, 0.99);
        vec2 uv = vec2(sampleX, 1.0 - offset.y * 2.0);
        float skyMask = step(0.99999, texture2D(uDepthSnapshot, uv).r);
        sky += texture2D(uColorSnapshot, uv).rgb * skyMask;
        weight += skyMask;
    }
    sky = weight > 0.5 ? sky / weight : base * 0.55 + vec3(0.012, 0.016, 0.020);
    float elevation = clamp(dot(direction, normalize(vViewNormal)), 0.0, 1.0);
    sky *= mix(vec3(0.82, 0.86, 0.92), vec3(1.08, 1.06, 1.02), sqrt(elevation));
    // A gentle shoulder preserves colored lights and prevents a uniform white fallback tile.
    return sky / (1.0 + 0.18 * dot(sky, vec3(0.2126, 0.7152, 0.0722)));
}

void main() {
    float mask = puddleMask();
    float coverageGate = clamp(uCoverage * 8.0, 0.0, 1.0);
    float opacity = clamp(uStrength * vSurfaceAlpha * coverageGate * mask * 0.8, 0.0, 0.8);
    // Compute derivatives before any divergent discard, including at puddle edges.
    vec3 normal = waterNormal();
    vec3 planeNormal = normalize(vViewNormal);
    vec2 screenUv = (gl_FragCoord.xy - uViewport.xy) / uViewport.zw;
    // Camera bobbing can translate the projection, so its eye is not necessarily view-space zero.
    vec3 incident = normalize(vViewPosition - unprojectViewPosition(screenUv, 0.0));
    if (opacity < 0.004 || dot(planeNormal, -incident) <= 0.0) discard;

    vec2 sceneUv = depthTexelUv(screenUv);
    float sceneDepth = texture2D(uDepthSnapshot, sceneUv).r;
    if (sceneDepth >= 0.99999) discard;
    vec3 scenePosition = unprojectViewPosition(sceneUv, sceneDepth);
    // This target has no depth attachment. Reject hidden/lower layers before they can overwrite
    // a visible puddle. Plane distance tolerates nearest-depth sampling on a grazing flat floor.
    if (abs(dot(scenePosition - vViewPosition, planeNormal)) > 0.02) discard;

    vec3 base = texture2D(uColorSnapshot, screenUv).rgb;
    vec3 direction = normalize(reflect(incident, normal));
    float viewCosine = clamp(dot(normal, -incident), 0.0, 1.0);
    vec2 hitUv = vec2(0.0);
    float confidence = traceReflection(direction, hitUv);
    vec3 reflected = environmentColor(direction, base);
    if (confidence > 0.0) {
        reflected = mix(reflected, glossySample(hitUv), confidence);
    }
    float fresnel = pow(1.0 - viewCosine, 5.0);
    float reflectance = 0.04 + 0.56 * fresnel;
    // Blend reflection and a slight wet darkening over the untouched, full-resolution scene.
    // Keeping base color out of this output avoids blurring terrain with the reduced capture.
    float alpha = opacity * (1.0 - 0.94 * (1.0 - reflectance));
    gl_FragColor = vec4(reflected * reflectance * opacity, alpha);
}
