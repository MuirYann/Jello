#version 120
uniform vec2 uCameraWorldXz;
varying vec3 vViewPosition;
varying vec3 vViewNormal;
varying vec3 vViewTangentX;
varying vec3 vViewTangentZ;
varying vec2 vWorldXz;
varying float vSurfaceAlpha;

void main() {
    vec4 viewPosition = gl_ModelViewMatrix * gl_Vertex;
    vViewPosition = viewPosition.xyz;
    vViewNormal = normalize(gl_NormalMatrix * gl_Normal);
    vViewTangentX = normalize(gl_NormalMatrix * vec3(1.0, 0.0, 0.0));
    vViewTangentZ = normalize(gl_NormalMatrix * vec3(0.0, 0.0, 1.0));
    vWorldXz = gl_Vertex.xz + uCameraWorldXz;
    vSurfaceAlpha = gl_Color.a;
    gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;
}
