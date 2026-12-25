#version 120

// Magnetic fields. pos is the place relative to the middle, in units of the map.
varying vec2 pos;
varying vec4 shine;  // colour and opacity in this direction
varying float storm; // how far a storm changes the shape there, 0 to 1

void main() {
	gl_Position = ftransform();
	pos = gl_MultiTexCoord0.xy;
	storm = gl_MultiTexCoord0.z;
	shine = gl_Color;
}
