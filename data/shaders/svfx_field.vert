#version 120

// Magnetic fields. pos is the place relative to the middle, in units of the map.
varying vec2 pos;

void main() {
	gl_Position = ftransform();
	pos = gl_MultiTexCoord0.xy;
}
