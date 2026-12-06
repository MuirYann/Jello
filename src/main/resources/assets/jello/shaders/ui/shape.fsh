#version 120
uniform vec2 halfSize;
uniform float radius;
uniform float strokeWidth;
uniform vec4 fillColor;
uniform vec4 strokeColor;
uniform float shadowSigma;
uniform float shadowSpread;
uniform int shadowMode;
varying vec2 localPosition;

float roundedDistance(vec2 p, vec2 size, float r) {
    vec2 q = abs(p) - size + vec2(r);
    return length(max(q, vec2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}
void main() {
    float distance = roundedDistance(localPosition, halfSize, radius);
    float aa = max(fwidth(distance), 0.0001);
    if (shadowMode == 2) {
        if (distance > 0.0) discard;
        gl_FragColor = vec4(1.0);
    } else if (shadowMode == 1) {
        float outside = max(distance - shadowSpread, 0.0);
        float sigma = max(shadowSigma, 0.001);
        float coverage = exp(-0.5 * outside * outside / (sigma * sigma));
        // An outer shadow has no tinted rectangle underneath translucent panels.
        coverage *= smoothstep(-aa, aa, distance);
        gl_FragColor = vec4(fillColor.rgb, fillColor.a * coverage);
    } else {
        float outer = 1.0 - smoothstep(-aa * 0.5, aa * 0.5, distance);
        float inner = strokeWidth > 0.0
            ? 1.0 - smoothstep(-aa * 0.5, aa * 0.5, distance + strokeWidth)
            : outer;
        float border = max(0.0, outer - inner);
        float alpha = fillColor.a * inner + strokeColor.a * border;
        vec3 premultiplied = fillColor.rgb * fillColor.a * inner
                          + strokeColor.rgb * strokeColor.a * border;
        gl_FragColor = vec4(alpha > 0.00001 ? premultiplied / alpha : vec3(0.0), alpha);
    }
}
