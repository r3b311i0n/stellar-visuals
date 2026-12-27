#version 120

// The shield of a ship, a ring without its empty middle. See ShieldBatch.
varying vec4 at;      // from the middle of the shield in units, x points where it faces. Then the angle, and the light left by hits

void main() {
	gl_Position = ftransform();
	at = gl_MultiTexCoord0;
}
