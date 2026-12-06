#version 120
uniform sampler2D uReflection;
uniform vec4 uViewport;

void main() {
    vec2 uv = (gl_FragCoord.xy - uViewport.xy) / uViewport.zw;
    // Premultiplied alpha allows filtering across empty reflection texels without dark halos.
    // The original scene is never sampled, downsampled or replaced in this pass.
    gl_FragColor = texture2D(uReflection, uv);
}
