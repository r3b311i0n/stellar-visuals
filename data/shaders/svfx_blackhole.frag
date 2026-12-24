// Black holes: an accretion disc seen from straight above, like everything else on the system map.
// It is flat and circular, in the same plane as the rings and orbits around it, and spirals inwards.
// The disc is drawn behind the hole; only the thin ring of trapped light is drawn in front.

const float INNER = 1.32;         // disc edges, in black hole radii
const float OUTER = 4.20;         // well inside the event horizon hazard
const float SWIRL_SECONDS = 20.0; // divides TIME_PERIOD evenly

// Gas carried around the disc, faster near the hole. Two copies fade in and out in turn so the
// speed difference never winds the pattern up into ever thinner spirals.
float swirl(float rd, float angle, vec3 offset) {
	float speed = 2.2 / pow(rd, 1.5);
	float spiral = angle + 2.6 * log(rd); // arms trail behind the rotation
	float total = 0.0;
	for (int i = 0; i < 2; i++) {
		float phase = fract(time / SWIRL_SECONDS + 0.5 * float(i));
		float a = spiral - speed * (phase - 0.5) * SWIRL_SECONDS * 0.30;
		vec2 around = vec2(cos(a), sin(a));
		vec3 shift = offset + float(i) * 19.0;
		float arms = fbm(vec3(around * 1.3, rd * 1.5) + shift);
		float strands = fbm(vec3(around * 2.6, rd * 8.0) + shift.yzx);
		total += (1.0 - abs(2.0 * phase - 1.0)) * (0.58 * arms + 0.42 * strands);
	}
	return total;
}

void main() {
	float r = length(pos);
	if (r > extent) discard;
	vec3 offset = vec3(seed * 43.0, seed * 67.0, seed * 23.0);

	if (front > 0.5) {
		if (r > 1.4 || r < 0.8) discard;
		float ring = exp(-pow((r - 1.06) / 0.028, 2.0)) + 0.25 * exp(-abs(r - 1.06) / 0.07);
		gl_FragColor = plasma(0.50 * ring, 0.6 * ring);
		return;
	}

	if (r < 0.98) discard; // hidden by the hole
	float gas = smoothstep(0.33, 0.74, swirl(r, atan(pos.y, pos.x), offset));

	// Hot and dense at the inner edge, thinning out into separate wisps towards the rim.
	float inner = exp(-(r - INNER) / 0.42);
	float thin = smoothstep(INNER, OUTER, r);
	float density = mix(0.12 + 0.95 * pow(gas, 1.4), 1.05 * gas * gas, sqrt(thin));
	float shape = smoothstep(INNER * 0.90, INNER * 1.10, r) * pow(1.0 - thin, 1.4);
	float disc = density * shape * (0.42 + 0.58 * min(inner, 1.0));

	float haze = 0.08 * exp(-(r - 1.0) / 0.9) * (1.0 - smoothstep(0.7 * extent, extent, r));
	gl_FragColor = plasma(disc + haze, min(inner, 1.0) * (0.45 + 0.75 * gas));
}
