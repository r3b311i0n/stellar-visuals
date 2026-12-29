// The haze around neutron stars, which FlareRenderer draws in place of the game's rays. It shows where the corona harms fleets: from the surface
// to extent, where the corona ends, it gets weaker as evenly as the harm does.

void main() {
	float r = length(pos);
	if (r < 1.0 || r > extent) discard;
	float h = r - 1.0;
	gl_FragColor = plasma(0.10 * (1.0 - h / (extent - 1.0)), 0.8 * exp(-h / 0.6));
}
