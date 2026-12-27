#version 120

uniform float part, size; // size: units on the map for one of pos

varying vec2 pos;  // place in radii of the opening or half lengths of the ship
varying vec2 from; // place on the screen, from 0 to 1, where a moved ship is taken from
varying vec2 unit; // one of pos on the screen, from 0 to 1

void main() {
	pos = gl_MultiTexCoord0.xy;
	from = 0.5 + 0.5 * (gl_ModelViewProjectionMatrix * vec4(gl_MultiTexCoord1.xy, 0.0, 1.0)).xy;
	unit = 0.5 * size * vec2(gl_ModelViewProjectionMatrix[0][0], gl_ModelViewProjectionMatrix[1][1]);
	gl_Position = part > 2.5 ? vec4(gl_Vertex.xy, 0.0, 1.0) : ftransform(); // the last part covers the screen, whatever the game has set
}
