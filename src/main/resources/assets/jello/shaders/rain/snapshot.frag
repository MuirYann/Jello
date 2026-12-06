#version 120
uniform sampler2D uSceneColor;
uniform sampler2D uSceneDepth;
uniform vec4 uSourceRect;
uniform vec2 uColorFootprint;
uniform int uDepthOnly;
varying vec2 vUv;

void main() {
    vec2 sourceUv = uSourceRect.xy + vUv * uSourceRect.zw;
    if (uDepthOnly != 0) {
        // Native-resolution, nearest-filtered copy: never average nonlinear depth or silhouettes.
        float depth = texture2D(uSceneDepth, sourceUv).r;
        gl_FragColor = vec4(depth, depth, depth, 1.0);
    } else {
        // Only the private reflected-color input is reduced and softened.
        vec2 offset = uColorFootprint * 0.25;
        gl_FragColor = (texture2D(uSceneColor, sourceUv + offset)
                     + texture2D(uSceneColor, sourceUv - offset)
                     + texture2D(uSceneColor, sourceUv + vec2(offset.x, -offset.y))
                     + texture2D(uSceneColor, sourceUv + vec2(-offset.x, offset.y))) * 0.25;
    }
}
