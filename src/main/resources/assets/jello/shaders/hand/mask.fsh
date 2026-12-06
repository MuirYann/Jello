#version 150

// Coverage comes exclusively from the independently replayed first-person geometry. Private depth
// preserves opaque/depth-only coverage; colour alpha also includes translucent types with depth
// writes disabled. Four source taps keep thin silhouettes when the effect runs at half resolution.
uniform sampler2D Sampler0;
uniform sampler2D DepthSampler;
uniform vec2 uCaptureSize;
in vec2 texCoord;
out vec4 fragColor;

float coverage(vec2 uv) {
    float depth = texture(DepthSampler, uv).r;
    float alpha = texture(Sampler0, uv).a;
    return max(depth < 1.0 ? 1.0 : 0.0, alpha > 0.0 ? 1.0 : 0.0);
}

void main() {
    vec2 offset = 0.5 / max(uCaptureSize, vec2(1.0));
    float mask = max(max(coverage(texCoord + offset), coverage(texCoord - offset)),
                     max(coverage(texCoord + vec2(offset.x, -offset.y)),
                         coverage(texCoord + vec2(-offset.x, offset.y))));
    fragColor = vec4(mask);
}
