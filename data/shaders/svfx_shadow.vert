#version 120

// Rings are drawn by the game's own code, which moves and turns them. So only the shader for the pixels knows the place on the map.
varying vec2 at;

void main() {
	gl_Position = ftransform();
	at = gl_MultiTexCoord0.xy;
	gl_FrontColor = gl_Color;
	gl_BackColor = gl_Color;
}
