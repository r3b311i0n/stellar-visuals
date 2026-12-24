#version 120

// Asteroids. Set per corner by RockShader.
varying vec2 uv;
varying vec4 light;   // xyz = direction towards the light, turned into the picture's own frame; w = gloss

void main() {
	gl_Position = ftransform();
	gl_FrontColor = gl_Color;
	uv = gl_MultiTexCoord0.xy;
	light = gl_MultiTexCoord1;
}
