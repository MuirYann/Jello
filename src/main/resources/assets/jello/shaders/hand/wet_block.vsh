#version 120

attribute vec3 aPosition;
attribute vec2 aTexCoord;
attribute vec3 aNormal;
attribute vec2 aSurface;
attribute vec3 aMaterial;
varying vec2 vTexCoord;
varying vec2 vSurface;
varying vec3 vNormal;
varying vec3 vView;
varying vec3 vMaterial;

void main() {
    // Match the original fixed-function item transform so the equal-depth test stays on its surface.
    gl_Position = gl_ModelViewProjectionMatrix * vec4(aPosition, 1.0);
    vView = -(gl_ModelViewMatrix * vec4(aPosition, 1.0)).xyz;
    vNormal = gl_NormalMatrix * aNormal;
    vTexCoord = aTexCoord;
    vSurface = aSurface;
    vMaterial = aMaterial;
}
