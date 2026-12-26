#version 120

// Fire of exploding ships, set per corner by FxBatch.drawBlaze.
varying vec2 uv;
varying vec4 state;
varying vec4 where;

void main() {
	gl_Position = ftransform();
	gl_FrontColor = gl_Color;
	uv = gl_MultiTexCoord0.xy;
	state = gl_MultiTexCoord1;
	where = gl_MultiTexCoord2;
}
