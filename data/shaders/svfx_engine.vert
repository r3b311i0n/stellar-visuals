#version 120

// Engine flames. One rectangle per engine, set per corner by FlameBatch.
varying vec4 at;      // along the flame and across it, length and width of the flame, all in units
varying vec4 shape;   // thrust (0 = idle, 1 = full), how far it fans out, how far it bends, radius of the glow
varying vec4 glow;    // colour, and how strong
varying vec4 flow;    // where to look in the noise: fine gas, coarse gas
varying vec2 extra;   // brightness of the flame, seed

void main() {
	gl_Position = ftransform();
	gl_FrontColor = gl_Color; // alpha: 1, or less if a ship system makes the flame wider
	at = gl_MultiTexCoord0;
	shape = gl_MultiTexCoord1;
	glow = gl_MultiTexCoord2;

	// The gas streams away from the ship. Speeds have at most two decimals, so nothing jumps when the time starts over
	float time = gl_MultiTexCoord3.x;
	float seed = gl_MultiTexCoord3.y;
	extra = vec2(gl_MultiTexCoord3.z, seed);
	vec2 place = at.xy / at.w;
	flow.xy = place * vec2(0.085, 0.40) + vec2(-1.10 * time + seed * 7.13, seed * 3.7);
	flow.zw = place * vec2(0.07, 0.15) + vec2(-0.55 * time + seed * 5.31, seed * 9.1);
}
