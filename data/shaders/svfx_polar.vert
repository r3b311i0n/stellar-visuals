#version 120

// Auroras on planets. pos is the place on the screen relative to the middle of the planet, in its radii.
varying vec2 pos;

void main() {
	gl_Position = ftransform();
	pos = gl_MultiTexCoord0.xy;
}
