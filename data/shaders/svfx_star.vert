#version 120

// Shared by all star effects. The quad's texture coordinates carry the position
// relative to the star's centre, measured in star radii.
varying vec2 pos;

void main() {
	gl_Position = ftransform();
	pos = gl_MultiTexCoord0.xy;
}
