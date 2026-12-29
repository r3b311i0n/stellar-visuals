// Neutron stars: only a tight glow with rapid shimmer, as glare. The haze farther out is svfx_haze.frag. No rays: the magnetic field lets gas escape at the poles alone, where the game's
// two beams are. It has no visible poles: they would have to turn with those beams, whose angle is only found by probing PulsarBeamTerrainPlugin.

void main() {
	float r = length(pos);
	if (r > extent) discard;
	float h = r - 1.0;
	float edge = 1.0 - smoothstep(0.4 * (extent - 1.0), extent - 1.0, h);

	if (front > 0.5) {
		// Barely more than the game's own bright edge, which planets.json makes weaker, or it would be a thick white ring.
		gl_FragColor = plasma(0.05 * exp(-abs(h) / 0.10) * edge, 0.8);
		return;
	}

	if (r < 0.9) discard; // hidden by the disc
	h = max(h, 0.0);
	float shimmer = 0.85 + 0.15 * noise(vec3(time * 9.0, 3.0, 5.0));
	float glow = 0.22 * shimmer / (1.0 + 9.0 * h * h + 3.0 * h);
	gl_FragColor = plasma(glow * edge, 0.8 * exp(-h / 0.6));
}
