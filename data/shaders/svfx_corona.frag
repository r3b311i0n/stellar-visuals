// Normal stars: a churning corona behind the disc, a glowing rim and prominences in front of it.

vec4 corona(float r, vec2 dir) {
	float h = r - 1.0;
	vec3 offset = vec3(seed * 97.0, seed * 53.0, seed * 31.0);

	// Bend the streamers so they don't run in perfectly straight spokes.
	float bend = noise(vec3(dir * 2.0, h * 1.3 - time * 0.05) + offset) - 0.5;
	vec2 swirled = normalize(dir + vec2(-dir.y, dir.x) * bend * (0.22 + 0.16 * h));

	// Uneven reach: some sides of the corona extend further than others, and that changes slowly.
	float reach = mix(0.22, 0.80, smoothstep(0.25, 0.75, noise(vec3(swirled * 1.6, time * 0.05) + offset.zxy)));

	// Low radial frequency stretches the noise into streamers that drift outwards.
	float broad = fbm(vec3(swirled * 3.5, h * 0.8 - time * 0.10) + offset);
	float fine = fbm(vec3(swirled * 11.0, h * 1.4 - time * 0.20) + offset.yzx);
	float streamers = smoothstep(0.28, 0.78, broad) * (0.35 + 1.1 * smoothstep(0.30, 0.80, fine));

	float glow = mix(0.42, 0.26, paleness()) * exp(-max(h, 0.0) / 0.16);
	float plume = 0.62 * streamers * exp(-max(h, 0.0) / reach);
	float edge = 1.0 - smoothstep(0.55 * (extent - 1.0), extent - 1.0, h);

	float heat = 0.55 * exp(-max(h, 0.0) / 0.10) + 0.12 * streamers * exp(-max(h, 0.0) / 0.4);
	return plasma((glow + plume) * edge, heat);
}

// Arcs of plasma that rise from the edge, hang there and fade. Each slot runs its own cycle and
// picks a new place, size and lean every time. Kept low so they aren't mistaken for solar flares.
const int PROMINENCES = 5;
const float LOOP_SECONDS = 5780.0; // StarShader.TIME_PERIOD

float prominences(float r, vec2 dir) {
	float angle = atan(dir.y, dir.x);
	float total = 0.0;

	for (int i = 0; i < PROMINENCES; i++) {
		float slot = float(i);
		float cycles = 140.0 + 17.0 * slot; // whole number of lives per loop, 28 to 41 seconds each
		float life = time * cycles / LOOP_SECONDS + slot * 0.37;
		float age = fract(life);
		vec3 key = vec3(slot * 7.0 + 1.0, mod(floor(life), cycles), seed * 211.0);
		if (hash(key) < 0.35) continue; // some cycles stay quiet

		float centre = 6.28319 * hash(key + 11.0) - 3.14159;
		float x = mod(angle - centre + 3.14159, 6.28319) - 3.14159;
		if (abs(x) > 0.5) continue;

		float grow = smoothstep(0.0, 0.45, age);
		float fade = smoothstep(0.0, 0.15, age) * (1.0 - smoothstep(0.65, 1.0, age));
		float width = mix(0.08, 0.17, hash(key + 23.0));
		float height = width * mix(1.0, 2.0, hash(key + 37.0)) * (0.35 + 0.65 * grow);
		float lean = (hash(key + 41.0) - 0.5) * 0.7;

		float y = r - 1.0;
		vec2 p = vec2((x * r - lean * y) / width, y / height);
		p += (vec2(fbm(vec3(p * 2.2, time * 0.10) + key), fbm(vec3(p * 2.2, time * 0.10) + key.zxy)) - 0.5) * 0.55;

		// A thick, ragged arch: gas streams along it in uneven clumps and thins out near the top.
		float rho = length(p);
		float along = atan(p.y, p.x);
		float body = exp(-pow((rho - 0.92) / (rho < 0.92 ? 0.34 : 0.17), 2.0));
		float clumps = smoothstep(0.25, 0.75, fbm(vec3(along * 2.6 - time * 0.30, rho * 5.0, slot * 3.0) + key));
		float top = mix(1.0, 0.55, smoothstep(0.3, 1.0, p.y));

		total += body * (0.20 + 1.0 * clumps) * top * fade * smoothstep(-0.02, 0.02, y);
	}
	return total;
}

vec4 rim(float r, vec2 dir) {
	float h = r - 1.0;
	vec3 offset = vec3(seed * 71.0, seed * 29.0, seed * 83.0);

	// Small flames licking along the edge.
	float flame = fbm(vec3(dir * 16.0, h * 5.0 - time * 0.30) + offset);
	float height = 0.018 + 0.060 * smoothstep(0.35, 0.80, flame);
	float outside = exp(-max(h, 0.0) / height);
	float inside = exp(min(h, 0.0) / 0.075);
	float edge = 1.0 - smoothstep(0.7 * (extent - 1.0), extent - 1.0, h);

	float intensity = mix(0.55, 0.14, paleness()) * outside * inside * (0.65 + 0.6 * flame);
	float arcs = 0.65 * prominences(r, dir);
	return plasma((intensity + arcs) * edge, 0.45 * outside * inside + 0.55 * arcs);
}

void main() {
	float r = length(pos);
	if (r > extent) discard;
	vec2 dir = pos / max(r, 0.0001);

	if (front > 0.5) {
		if (r < 0.6) discard;
		gl_FragColor = rim(r, dir);
	} else {
		if (r < 0.95) discard; // hidden by the disc
		gl_FragColor = corona(r, dir);
	}
}
