// A magnetic field, seen from above: light in a ring around a planet or star. FieldRing puts it behind svfx_common.frag.
// Averaged around the ring, the light at every distance is that of the game's own strip, see calm() and stormy().
// tools/check_fields.py measures that. Everything here repeats after one turn of the ring and after turn has run from 0 to 1.

varying vec4 shine;
varying float storm;
varying vec4 blaze;
varying float room;

uniform float inner; // radius where the ring begins, in units
uniform float thick; // its width
uniform float pixel; // units per pixel
uniform float turn;  // 0 to 1, one loop of all movements
uniform vec3 axis;   // direction of a magnetic pole on the screen, and how much of its length is seen: 1 from the side, 0 from above the pole.
                     // All 0 around stars, whose fields are belts

uniform vec3 soft;   // Of a storm. Degrees: how long its ends are, and how much earlier than others some lines end. Then how narrow it is, 0 to 1

float streak = 0.0;  // -1 to 1, the same along one line, set by lines() and belts()

const float TAU = 6.2831853;

vec2 slope(vec2 cell, float cells, float spin) {
	// Rounded, because mod(n, n) is n instead of 0 on many graphics cards for some n, which would cut the ring open on the left
	vec3 key = vec3(floor(mod(cell.x + 0.5, cells)), cell.y, seed * 97.0);
	float way = TAU * (hash(key) + spin * turn * (1.0 + floor(3.0 * hash(key + 5.3)))); // whole turns, so that the loop closes
	return vec2(cos(way), sin(way));
}

// Smooth noise around 0, about -1 to 1. It repeats after so many cells in x, and changes on the spot.
float swirl(vec2 p, float cells, float spin) {
	vec2 i = floor(p), f = p - i;
	vec2 u = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
	float low = mix(dot(slope(i, cells, spin), f), dot(slope(i + vec2(1, 0), cells, spin), f - vec2(1, 0)), u.x);
	float high = mix(dot(slope(i + vec2(0, 1), cells, spin), f - vec2(0, 1)), dot(slope(i + vec2(1, 1), cells, spin), f - vec2(1, 1)), u.x);
	return 1.6 * mix(low, high, u.y);
}

// The light of the game's strip across the ring, from 0 at its inner to 1 at its outer edge
float calm(float u) {
	return 1.03 * smoothstep(0.038, 0.268, u) * exp(-pow(max(u - 0.153, 0.0) / 0.37, 2.381));
}

// The same in a storm, where the game's strip flaps to and fro. It lights up to the inner edge and farther out
float stormy(float u) {
	return 0.56 * smoothstep(-0.04, 0.20, u) * smoothstep(0.0, 0.03, u) * exp(-pow(max(u - 0.15, 0.0) / 0.60, 2.0));
}

// How much is left of a pattern that repeats after so many units, at this zoom
float seen(float units) {
	return smoothstep(1.5, 4.0, units / pixel);
}

// Arcs between the magnetic poles. Along one line the shell stays the same: how far out it crosses the equator.
float lines(float r, vec2 dir, float a) {
	float side = dot(dir, vec2(axis.y, -axis.x)), half_ = side > 0.0 ? 0.0 : 37.0;
	float pole = dot(dir, axis.xy) / max(axis.z, 0.5); // arcs that lean towards or away from us look shorter
	float far = side * side + pole * pole, s2 = side * side / far;
	float shell = log(r * sqrt(far) / inner / (s2 + 0.012));
	float along = atan(pole, abs(side));
	// Each side has its own gas, but both have to meet at the poles
	float gas = swirl(vec2(along * 1.3 + half_, shell * 1.7 + seed * 7.0), 1000.0, 1.0);
	if (half_ > 0.0 && s2 < 0.15) gas = mix(swirl(vec2(along * 1.3, shell * 1.7 + seed * 7.0), 1000.0, 1.0), gas, smoothstep(0.0, 0.15, s2));
	float gap = r * max(axis.z, 0.5) / (1.0 + 2.0 * abs(pole * side) / far / (s2 + 0.012)); // units for one step of shell
	streak = swirl(vec2(along * 0.7 + half_, shell * 7.0 + seed * 29.0), 1000.0, 1.0) * smoothstep(0.25, 0.55, axis.z);
	float sum = 0.0;
	for (int k = 0; k < 3; k++) {
		float dense = k == 0 ? 4.0 : k == 1 ? 10.0 : 23.0;
		float n = swirl(vec2(along * 0.7 + half_, shell * dense + seed * 13.0 + float(k) * 5.0), 1000.0, 1.0);
		sum += (k == 0 ? 1.0 : k == 1 ? 0.8 : 0.45) * exp(-n * n / 0.030) * seen(0.7 * gap / dense);
	}
	float open = smoothstep(0.03, 0.30, s2); // at the poles the lines get too close to tell them apart
	float arcs = 0.55 + mix(0.55, 1.35 * sum, open) * smoothstep(-0.9, 0.7, gas) * 0.95;
	if (axis.z > 0.55) return arcs;

	// From above a pole the same lines are spokes. They must not depend on the shell, which races around when the pole passes the line of sight
	float spokes = 0.8 + 0.5 * swirl(vec2(a * 24.0, 0.6 * log(r / inner)), 24.0, 1.0) + 0.5 * swirl(vec2(a * 90.0, 3.0), 90.0, 1.0) * seen(TAU * r / 90.0);
	return mix(max(spokes, 0.0), arcs, smoothstep(0.25, 0.55, axis.z));
}

// Around stars: long, thin belts that the turning of the ring has drawn out
float belts(float a, float u) {
	float around = TAU * (inner + 0.3 * thick);
	float n = max(4.0, floor(around / (2.6 * thick) + 0.5));
	float body = swirl(vec2(a * n, u * 3.0 + seed * 9.0), n, 1.0);
	float b = a + 0.12 * thick / around * body;
	float threads = swirl(vec2(b * n * 2.0, u * 13.0 + 1.6 * body + seed * 5.0), n * 2.0, 1.0);
	streak = 0.55 * threads + 0.75 * swirl(vec2(a * n, u * 7.0 + seed * 21.0), n, 1.0);
	float fine = swirl(vec2(b * n * 5.0, u * 34.0 + 3.0 * body), n * 5.0, 1.0) * seen(thick / 34.0);
	return max(0.95 + 0.75 * body + 1.0 * threads * (0.6 + 0.5 * body) + 0.45 * fine, 0.0);
}

void main() {
	float r = length(pos), u = (r - inner) / thick;
	if (u < 0.0 || u > 1.0) discard;
	vec2 dir = pos / r;
	float a = atan(dir.y, dir.x) / TAU + 0.5;
	float light = axis.z + abs(axis.x) + abs(axis.y) > 0.0 ? lines(r, dir, a) : belts(a, u);
	float across = calm(u);
	vec4 color = shine;
	if (storm > 0.0) {
		// Every line ends somewhere else, or the storm would look cut out. The brightest ones reach up to the end of the arc, where hiding ends too
		// Narrow storms also taper off outwards and at the inner edge, as the game's do, or they would be small blocks
		float taper = 1.0 * smoothstep(0.35, 1.0, u) + 0.6 - 0.6 * smoothstep(0.0, 0.15, u);
		float late = soft.y * (clamp(0.4 - 0.8 * streak, 0.0, 1.0) + taper * soft.z);
		float full = smoothstep(late, late + soft.x, room), shape = storm * full;
		color = mix(shine, blaze, full);
		// How far it reaches is not everywhere the same, or its outer edge would be a perfect circle
		float reach = 1.0 + 0.32 * swirl(vec2(a * 12.0, seed * 3.0), 12.0, 1.0) + 0.16 * swirl(vec2(a * 48.0, seed * 5.0), 48.0, 2.0);
		across = mix(across, stormy(u / reach), shape);
		// The lines stand out more, but don't get much brighter, or they would melt into flat patches
		light = mix(light, 0.95, 0.6 * soft.z * shape); // narrow ones would only show short pieces of the lines, like stripes
		float lit = light * sqrt(light);
		light = mix(light, 1.07 * lit / (0.55 + 0.45 * lit), shape);
	}
	light *= across * (1.0 - smoothstep(0.76, 1.0, u));
	if (light < 0.002) discard;
	gl_FragColor = vec4(color.rgb, clamp(light * color.a * alpha + dither(), 0.0, 1.0));
}
