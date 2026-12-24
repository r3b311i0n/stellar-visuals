#version 120

// Fire. One quad per puff, set per corner by FxBatch.drawFire.
varying vec2 uv;
varying vec4 state;   // heat (1 = white-hot), share of its life that is over, a number unlike that of other puffs, age in seconds

void main() {
	gl_Position = ftransform();
	gl_FrontColor = gl_Color;
	uv = gl_MultiTexCoord0.xy;
	state = gl_MultiTexCoord1;
}
