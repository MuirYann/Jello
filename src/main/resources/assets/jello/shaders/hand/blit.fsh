#version 150

// Straight copy, used to lay a finished pass over the scene and to carry the trail's feedback
// buffer from one frame's target into the other.

uniform sampler2D Sampler0;

in vec2 texCoord;
out vec4 fragColor;

void main() {
    fragColor = texture(Sampler0, texCoord);
}
