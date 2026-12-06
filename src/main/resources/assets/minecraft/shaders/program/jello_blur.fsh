#version 110

uniform sampler2D DiffuseSampler;
varying vec2 texCoord;
varying vec2 oneTexel;
uniform vec2 BlurDir;
uniform float Radius;

void main() {
    vec3 blurred = vec3(0.0);
    for (float r = -Radius; r <= Radius; r += 1.0) {
        blurred += texture2D(DiffuseSampler, texCoord + oneTexel * r * BlurDir).rgb;
    }
    // A HUD backdrop represents the opaque scene, even when the main target's
    // alpha is zero. Panel opacity is applied by the GUI, not the scene alpha.
    gl_FragColor = vec4(blurred / (Radius * 2.0 + 1.0), 1.0);
}
