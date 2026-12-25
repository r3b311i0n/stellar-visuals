#version 120

// Magnetic fields. pos is the place relative to the middle, in units of the map.
varying vec2 pos;
varying vec4 shine;  // colour and opacity in this direction
varying float storm; // how far a storm changes the shape there, 0 to 1
varying vec4 blaze;  // its colour and opacity
varying float room;  // degrees to the nearer end of its arc

void main() {
	gl_Position = ftransform();
	pos = gl_MultiTexCoord0.xy;
	storm = gl_MultiTexCoord0.z;
	room = gl_MultiTexCoord0.w;
	blaze = gl_MultiTexCoord1;
	shine = gl_Color;
}
