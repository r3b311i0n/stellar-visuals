// The ion storm of a hot gas giant like Aka Mainyu: gas that is torn off its day side and rolls up in whorls. FlareRing puts it behind
// svfx_common.frag. Lengths are in units of the map.
// It harms fleets most right at the planet and evenly less until end, so that is where the light is. A thin haze fills the whole zone.
// Speeds are multiples of 0.025, or the storm would jump when time begins again (see FlareRing).

varying vec2 limits;    // how far from the middle the light gets in this direction, because of moons, and the least within some degrees

uniform float radius;   // of the planet
uniform float end;      // how far from its middle the storm harms fleets
uniform vec3 arc;       // direction of the star, and half the width of the storm in radians

// A noise (z) with the way along its slope (xy). Gas that is moved that way turns, but is never squeezed
vec3 whirl(vec3 p) {
	vec3 i = floor(p), f = p - i;
	vec3 s = f * f * f * (f * (f * 6.0 - 15.0) + 10.0);
	vec4 low = vec4(hash(i), hash(i + vec3(1, 0, 0)), hash(i + vec3(0, 1, 0)), hash(i + vec3(1, 1, 0)));
	vec4 high = vec4(hash(i + vec3(0, 0, 1)), hash(i + vec3(1, 0, 1)), hash(i + vec3(0, 1, 1)), hash(i + vec3(1, 1, 1)));
	vec4 n = mix(low, high, s.z);
	float both = n.x - n.y - n.z + n.w;
	vec2 d = f.xy * (1.0 - f.xy);
	vec2 slope = 30.0 * d * d * (n.yz - n.x + both * s.yx);
	return vec3(slope.y, -slope.x, n.x + dot(n.yz - n.x, s.xy) + both * s.x * s.y);
}

void main() {
	float size = min(1.0, (end - radius) / 300.0); // smaller storms have smaller whorls, all lengths below are for one of 300 units
	float r = length(pos), up = max(r - radius, 0.0) / size, v = up * size / (end - radius);
	if (r > limits.x) discard;
	vec2 dir = pos / r;
	float angle = atan(arc.x * dir.y - arc.y * dir.x, dot(arc.xy, dir)), beside = abs(angle) / arc.z;
	if (beside > 1.28 || v > 1.4) discard;

	// The gas climbs against the wind of the star, which sweeps it to both sides the higher it gets
	float side = angle / (1.0 + 0.55 * v * v);
	vec2 q = vec2(side * (radius / size + 0.45 * up), up);
	vec3 key = vec3(seed * 41.0, seed * 17.0, 3.7);

	// It ends at another height and angle everywhere, or the outline of the zone would show
	float ragged = fbm(vec3(q.x / 70.0, q.y / 260.0 - time * 0.025, time * 0.05) + key);
	float high = exp(-pow(v / (0.45 + 0.70 * ragged), 2.2)) * (1.0 - smoothstep(1.0, 1.4, v));
	float wide = 1.0 - smoothstep(0.35, 1.0, beside + 0.55 * (0.5 - ragged));
	if (high * wide < 0.004) discard;

	float mist = fbm(vec3(q.x / 62.0, q.y / 120.0 - time * 0.15, time * 0.05) + key.yxz);
	float light = (0.10 + 0.30 * smoothstep(0.25, 0.70, mist)) * (1.0 - 0.6 * v) + 0.26 * exp(-up / 32.0);

	// Three small steps along the same eddies wind the gas up, one large step would only fold it
	float grow = 0.12 + 1.25 * smoothstep(0.02, 0.75, v);
	for (int i = 0; i < 3; i++) {
		q += whirl(vec3(q.x / 80.0, q.y / 80.0 - time * 0.30, time * 0.05) + key).xy * 15.0 * grow;
	}
	q += whirl(vec3(q.x / 34.0, q.y / 40.0 - time * 0.70, time * 0.075) + key.yzx).xy * 6.0 * grow;
	float body = fbm(vec3(q.x / 30.0, q.y / 80.0 - time * 0.30, time * 0.05) + key.zxy);
	float fold = noise(vec3(q.x / 13.0, q.y / 60.0 - time * 0.475, time * 0.075) + key.yxz);
	light += smoothstep(0.30, 0.72, body) * (0.42 + 0.85 * pow(1.0 - min(abs(2.0 * fold - 1.0) * 1.6, 1.0), 1.5));

	light *= high * wide * smoothstep(-6.0, 10.0, (r - radius) / size);
	light *= smoothstep(0.0, max(70.0, limits.x - limits.y), limits.x - r); // the shadow of a moon

	// Pale where it leaves the planet and in the densest gas, deeper in colour far out
	float heat = clamp(exp(-up / 60.0) + 0.30 * smoothstep(0.55, 0.80, body), 0.0, 1.0);
	vec3 pale = pow(tint, vec3(0.35)) + vec3(0.12, -0.04, 0.0);
	vec3 colour = mix(mix(0.92 * tint, 0.95 * pow(tint, vec3(1.5)), smoothstep(0.3, 1.1, v)), pale, 0.8 * heat);
	gl_FragColor = vec4(colour * light * 0.62, alpha);
}
