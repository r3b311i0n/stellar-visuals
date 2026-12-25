#version 120
// Fills the whole texture that is drawn into. pos runs from 0 to 1.
varying vec2 pos;

void main() {
    pos = gl_Vertex.xy * 0.5 + 0.5;
    gl_Position = vec4(gl_Vertex.xy, 0.0, 1.0);
}
