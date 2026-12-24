// Black holes, second look: Gargantua from Interstellar, seen from straight above like everything else on the
// system map. A silky, glowing disc in the plane of the rings and orbits around it, a dark gap,
// and a razor-thin ring of trapped light around the shadow. The film's band and arch only appear
// when the disc is seen from the side.

const float INNER = 1.42;         // disc edges, in black hole radii
const float OUTER = 4.30;         // well inside the event horizon hazard
const float SWIRL_SECONDS = 20.0; // divides TIME_PERIOD evenly

// Fixed instead of using tint: both black hole looks share one star type, and so one corona colour.
const vec3 GOLD = vec3(1.0, 0.69, 0.34);

// Fine, almost circular streaks carried around the disc, faster near the hole. Two copies fade in
// and out in turn so the speed difference never winds them up into ever thinner spirals.
vec2 streaks(float rd, float angle, vec3 offset) {
	float speed = 2.2 / pow(rd, 1.5);
	float spiral = angle + 0.9 * log(rd); // trails slightly behind the rotation
	vec2 total = vec2(0.0);
	for (int i = 0; i < 2; i++) {
		float phase = fract(time / SWIRL_SECONDS + 0.5 * float(i));
		float a = spiral - speed * (phase - 0.5) * SWIRL_SECONDS * 0.30;
		vec2 around = vec2(cos(a), sin(a));
		vec3 shift = offset + float(i) * 19.0;
		float weight = 1.0 - abs(2.0 * phase - 1.0);
		total.x += weight * fbm(vec3(around * 1.1, rd * 2.2) + shift);         // broad bands
		total.y += weight * fbm(vec3(around * 1.7, rd * 17.0) + shift.yzx);    // silk
	}
	return total;
}

// White-hot through gold to deep amber, all derived from GOLD.
vec4 glow(float intensity, float heat) {
	vec3 colour = heat > 0.5
		? mix(GOLD, pow(GOLD, vec3(0.22)), clamp(heat * 2.0 - 1.0, 0.0, 1.0))
		: mix(pow(GOLD, vec3(2.2)), GOLD, clamp(heat * 2.0, 0.0, 1.0));
	return vec4(colour, clamp(intensity * alpha + dither(), 0.0, 1.0));
}

void main() {
	float r = length(pos);
	if (r > extent) discard;
	vec3 offset = vec3(seed * 43.0, seed * 67.0, seed * 23.0);

	if (front > 0.5) {
		if (r > 1.5 || r < 0.7) discard;
		float ring = exp(-pow((r - 1.035) / 0.016, 2.0));
		float bloom = 0.16 * exp(-abs(r - 1.035) / 0.09);
		gl_FragColor = glow(0.85 * ring + bloom, 0.65 + 0.35 * ring);
		return;
	}

	if (r < 0.98) discard; // hidden by the hole
	vec2 s = streaks(r, atan(pos.y, pos.x), offset);
	float broad = smoothstep(0.25, 0.75, s.x);
	float silk = smoothstep(0.22, 0.78, s.y);

	float t = clamp((r - INNER) / (OUTER - INNER), 0.0, 1.0);
	float shape = smoothstep(INNER * 0.965, INNER * 1.05, r) * pow(1.0 - t, 1.7);
	float inner = exp(-max(r - INNER, 0.0) / 0.38);
	// Nearly solid close in, breaking up into separate threads further out.
	float gas = mix(0.62 + 0.38 * silk, broad * silk * 1.9, smoothstep(0.0, 0.75, t)) * (0.70 + 0.45 * broad);

	float disc = shape * gas * (0.62 + 0.55 * inner);
	float haze = 0.10 * exp(-(r - 1.0) / 0.8) * (1.0 - smoothstep(0.7 * extent, extent, r));
	float heat = 0.98 * exp(-max(r - INNER, 0.0) / 1.25) * (0.80 + 0.25 * silk);
	gl_FragColor = glow(disc + haze, heat);
}
