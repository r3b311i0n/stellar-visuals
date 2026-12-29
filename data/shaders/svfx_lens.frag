#version 120

// A black hole bends the light of the sky behind it. Only the sky: everything on the map is drawn later, at its own place.

varying vec2 pos;  // place in radii of the hole
varying vec2 unit; // one of pos on the screen, from 0 to 1

uniform sampler2D screen; // copy of the screen, mirrored beyond its edges
uniform vec4 window;      // left and low edge in pixels, 1 / width, 1 / height
uniform float extent;     // where the bending ends, in radii of the hole
uniform float light;      // how much of the map shows, from 0 to 1

const float RING = 2.8;   // what lies right behind the hole appears as a ring of this radius
const float INSIDE = 0.45; // how bright the sky inside the ring is, where all of it is pressed together. Brighter flickers in flight

void main() {
	float r = length(pos);
	if (r < 0.9 || r > extent) discard; // the hole itself covers the middle
	vec2 dir = pos / r;
	// The formula for a heavy point far in front of the sky, faded out so that no border shows. Inside of the ring the shift is
	// larger than r: there the other side of the sky appears, pressed together.
	float shift = RING * RING / r * (1.0 - smoothstep(0.3 * extent, extent, r));
	vec3 sky = texture2D(screen, (gl_FragCoord.xy - window.xy) * window.zw - dir * shift * unit).rgb;
	gl_FragColor = vec4(sky * mix(INSIDE, 1.0, smoothstep(0.6 * RING, 1.3 * RING, r)), 1.0) * light;
}
