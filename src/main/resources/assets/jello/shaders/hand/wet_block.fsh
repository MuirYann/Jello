#version 120

uniform sampler2D uAtlas;
uniform float uWetness;
uniform float uTime;
varying vec2 vTexCoord;
varying vec2 vSurface;
varying vec3 vNormal;
varying vec3 vView;
varying vec3 vMaterial;

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

void main() {
    float atlasAlpha = texture2D(uAtlas, vTexCoord).a * vMaterial.x;
    // Cutout holes remain empty; genuinely translucent texels retain proportional coverage.
    float coverage = mix(step(0.1, atlasAlpha), atlasAlpha, vMaterial.y);
    if (coverage <= 0.001) discard;

    vec3 normal = normalize(vNormal);
    vec3 view = normalize(vView);
    // Back surfaces never acquire a second sheen through glass or mirrored winding.
    if (dot(normal, view) <= 0.0) discard;
    vec2 surface = vSurface * vec2(10.0, 7.0);
    vec2 cell = floor(surface);
    vec2 jitter = vec2(hash(cell), hash(cell + 31.9));
    vec2 drop = (fract(surface) - 0.2 - jitter * 0.6) * vec2(1.5, 0.8);
    float radius = length(drop);
    float edge = max(fwidth(radius), 0.012);
    float bead = (1.0 - smoothstep(0.13 - edge, 0.13 + edge, radius))
            * step(0.54, hash(cell + 19.3));
    float patch = smoothstep(0.15, 0.8,
            sin(vSurface.x * 13.0 + sin(vSurface.y * 9.0))
            * sin(vSurface.y * 17.0 + vSurface.x * 3.0));
    vec2 slope = drop * bead * 0.22;
    vec3 tangent = normalize(cross(abs(normal.y) < 0.95 ? vec3(0.0, 1.0, 0.0)
            : vec3(1.0, 0.0, 0.0), normal));
    vec3 bumped = normalize(normal + tangent * slope.x + cross(normal, tangent) * slope.y);
    vec3 halfVector = normalize(view + normalize(vec3(-0.35, 0.65, 0.8)));
    float specular = pow(max(dot(bumped, halfVector), 0.0), 32.0);
    float fresnel = pow(1.0 - max(dot(normal, view), 0.0), 3.0);
    // Static object-space stains, with only a very slow, low-amplitude shimmer in the reflection.
    float shimmer = 0.96 + 0.04 * sin(uTime * 0.7 + vSurface.x * 4.0);
    float dark = (0.024 + patch * 0.025 + bead * 0.017) * uWetness;
    float shine = (specular * (0.065 + bead * 0.13) + fresnel * 0.012)
            * uWetness * vMaterial.z * shimmer;
    float alpha = dark + shine;
    vec3 color = mix(vec3(0.055, 0.075, 0.085), vec3(0.80, 0.91, 1.0),
            shine / max(alpha, 0.0001));
    gl_FragColor = vec4(color, alpha * coverage);
}
