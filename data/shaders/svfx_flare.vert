#version 120

// Coronas and flares of stars. pos is the place relative to the middle of the star, in units of the map.
varying vec2 pos;
varying float limit; // how far from the middle the light gets in this direction, because of planets

void main() {
	gl_Position = ftransform();
	pos = gl_MultiTexCoord0.xy;
	limit = gl_MultiTexCoord0.z;
}
