#version 120

// Trails of fleets. A ribbon with two corners per point, set by TrailBatch.
varying vec4 across;  // place across the ribbon, half its width, half the width of the core, brightness of the core
varying float age;    // 0 at the ship, 1 at the end
varying vec4 flow;    // where to look in the noise: fine strands, coarse ones

void main() {
	gl_Position = ftransform();
	gl_FrontColor = gl_Color;
	across = gl_MultiTexCoord0;
	age = gl_MultiTexCoord1.x;

	// Whole sixteenths along the trail and hundredths of the time, so nothing jumps when these numbers start over
	float along = gl_MultiTexCoord1.y;
	float seed = gl_MultiTexCoord1.z;
	float time = gl_MultiTexCoord1.w;
	flow = vec4(along * 0.8125 + 0.04 * time + seed * 7.13, seed * 3.7, along * 1.3125 - 0.03 * time + seed * 5.31, seed * 9.1);
}
