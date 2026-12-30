// The tail of a planet with an ion storm: gas that the wind of the star carries around the planet and away. FlareRing puts it behind
// svfx_common.frag. Lengths are in units of the map.
// It does no harm, so it has to stay far weaker than the storm, most of all beside the planet, where the zone of the storm is close.
// Speeds are multiples of 0.025, or the tail would jump when time begins again (see FlareRing).

uniform float radius;   // of the planet
uniform float end;      // how far from its middle the tail gets
uniform vec3 arc;       // direction away from the star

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
	float r = length(pos), x = dot(pos, arc.xy), y = arc.x * pos.y - arc.y * pos.x, u = x / (end - radius), behind = max(u, 0.0);
	if (r < radius || u > 1.0) discard;

	// A stream that parts in front of a ball and closes behind it: q runs along and across its lines
	float round = radius * radius / (r * r);
	vec2 q = vec2(x * (1.0 + round), y * (1.0 - round)), g = q / min(1.0, radius / 230.0); // smaller planets have smaller whorls
	vec3 key = vec3(seed * 53.0, seed * 29.0, 11.3);

	// Two arms with thin gas between them. Their ends and sides are different everywhere
	float ragged = fbm(vec3(g.x / 260.0 - time * 0.1, g.y / 90.0, time * 0.05) + key);
	float beside = (abs(q.y) - radius * (0.40 + 0.42 * behind)) / (radius * (0.36 + 0.42 * behind)) + 1.1 * (ragged - 0.5);
	float arms = exp(-beside * beside * (beside > 0.0 ? 1.6 : 1.0));
	float shape = max(arms, 0.62 * smoothstep(0.05, 0.45, behind) * (1.0 - smoothstep(-0.4, 0.6, beside)));
	shape *= smoothstep(-1.25 * radius, 0.35 * radius, x) * exp(-pow(behind / (0.34 + 0.50 * ragged), 1.6)) * (1.0 - smoothstep(0.8, 1.0, u));
	shape *= smoothstep(0.0, 0.10 * radius, r - radius) * mix(0.55, 1.0, smoothstep(0.0, 0.35, u));
	if (shape < 0.004) discard;

	// The same gas as in the storm, its eddies grow on the way
	float grow = 0.25 + 1.3 * smoothstep(0.0, 0.6, behind);
	for (int i = 0; i < 3; i++) {
		g += whirl(vec3(g.x / 120.0 - time * 0.25, g.y / 120.0, time * 0.05) + key).xy * 21.0 * grow;
	}
	g += whirl(vec3(g.x / 50.0 - time * 0.6, g.y / 50.0, time * 0.05) + key.yzx).xy * 8.0 * grow;
	float body = fbm(vec3(g.x / 150.0 - time * 0.2, g.y / 38.0, time * 0.05) + key.zxy);
	float fold = noise(vec3(g.x / 110.0 - time * 0.275, g.y / 17.0, time * 0.05) + key.yxz);
	float light = 0.26 + smoothstep(0.28, 0.70, body) * (0.50 + 1.15 * pow(1.0 - min(abs(2.0 * fold - 1.0) * 1.6, 1.0), 1.5));

	vec3 colour = mix(0.92 * tint, 0.95 * pow(tint, vec3(1.5)), smoothstep(0.0, 0.7, behind));
	gl_FragColor = vec4(colour * light * shape * 0.17 + dither(), alpha);
}
