// Neutron stars: a tight, hard glow with rapid shimmer and hair-fine filaments. It has no visible
// poles: they would have to turn with the game's pulsar beam, whose angle is only found by probing PulsarBeamTerrainPlugin.

void main() {
	float r = length(pos);
	if (r > extent) discard;
	vec2 dir = pos / max(r, 0.0001);
	float h = r - 1.0;
	vec3 offset = vec3(seed * 61.0, seed * 89.0, seed * 37.0);
	float edge = 1.0 - smoothstep(0.4 * (extent - 1.0), extent - 1.0, h);

	if (front > 0.5) {
		// Hot haze over the disc's edge.
		gl_FragColor = plasma(0.16 * exp(-abs(h) / 0.10) * edge, 0.8);
		return;
	}

	if (r < 0.9) discard; // hidden by the disc
	h = max(h, 0.0);
	float shimmer = 0.85 + 0.15 * noise(vec3(time * 9.0, 3.0, 5.0));
	float glow = 0.42 * shimmer / (1.0 + 9.0 * h * h + 3.0 * h);

	// Two scales of filament racing outwards, reaching much further on some sides than others.
	float reach = mix(0.5, 2.0, smoothstep(0.30, 0.75, noise(vec3(dir * 1.8, time * 0.10) + offset.zxy)));
	float broad = smoothstep(0.38, 0.78, fbm(vec3(dir * 7.0, h * 0.5 - time * 0.90) + offset));
	float fine = pow(fbm(vec3(dir * 30.0, h * 0.7 - time * 1.80) + offset.yzx), 2.0);
	float wind = (0.22 * broad + 1.10 * broad * fine) * exp(-h / reach);

	gl_FragColor = plasma((glow + wind) * edge, 0.8 * exp(-h / 0.6) + 0.3 * wind);
}
