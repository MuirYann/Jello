#version 120
varying vec2 localPosition;
void main() {
    localPosition = gl_MultiTexCoord0.xy;
    gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;
}
