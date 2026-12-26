// The corona of a star and the flare in it. FlareRing puts it behind svfx_common.frag. Lengths are in units of the map.
// Averaged around the star, the calm corona is as bright as the game's strip. The flare is at least as bright everywhere in the zone where it
// damages fleets, and fills all of it. tools/check_flares.py measures that.

varying float limit;    // how far from the middle the light gets in this direction, because of planets

uniform float radius;   // of the star
uniform float end;      // how far from its middle the corona damages
uniform float reach;    // the same for the flare
uniform float pixel;    // units per pixel
uniform vec3 arc;       // direction of the flare, and half its width in radians. 0 if there is none
uniform float strength; // of the flare, 0 to 1
uniform vec3 hot;       // its colour

// How much is left of a pattern that repeats after so many units, at this zoom
float seen(float units) {
	return smoothstep(1.5, 4.0, units / pixel);
}

// Fine lines that run outwards. Around 0.5 on average
float threads(vec2 dir, float h) {
	vec3 offset = vec3(seed * 97.0, seed * 53.0, seed * 31.0);
	float bend = noise(vec3(dir * radius / 260.0, h / 420.0 - time * 0.05) + offset) - 0.5;
	vec2 to = normalize(dir + vec2(-dir.y, dir.x) * bend * 0.10 * h / (h + 300.0));
	float broad = fbm(vec3(to * radius / 130.0, h / 900.0 - time * 0.05) + offset.yzx);
	float fine = fbm(vec3(to * radius / 34.0, h / 520.0 - time * 0.10) + offset.zxy);
	return clamp(smoothstep(0.25, 0.75, broad) * (0.35 + 1.3 * smoothstep(0.30, 0.75, fine)), 0.0, 1.5);
}

// The light of the game's strip across the calm corona, averaged over time. u is 0 where the strip begins, 1 at the end of the zone
float calm(float u) {
	return 0.049 * smoothstep(-0.15, 0.38, u) * exp(-pow(max(u - 0.35, 0.0) / 0.44, 1.5)) * (1.0 - smoothstep(0.85, 1.12, u));
}

void main() {
	float r = length(pos), h = max(r - radius, 0.0);
	vec2 dir = pos / r;
	if (r > limit) discard;
	float shadow = smoothstep(0.0, 70.0, limit - r);
	float lines = threads(dir, h);
	float light = calm((h - 50.0) / (end - radius - 50.0)) * (0.35 + 1.3 * lines);
	vec3 color = tint;

	float beside = abs(atan(dir.y * arc.x - dir.x * arc.y, dot(dir, arc.xy)));
	float v = h / (reach - radius);
	if (beside < arc.z && v < 1.0) {
		float room = (arc.z - beside) * r;
		float side = smoothstep(0.0, 40.0 + 120.0 * (1.0 - min(lines, 1.0)), room);
		float along = 0.62 * (1.0 - 0.60 * smoothstep(0.45, 1.0, v)) * (1.0 - smoothstep(0.90, 1.0, v));
		float flare = side * along * (0.40 + 1.2 * lines);
		float full = strength + 0.10 * smoothstep(0.0, 0.03, strength);
		light = max(light, flare * full);
		color = mix(tint, hot, strength);
	}
	light *= shadow * alpha;
	if (light < 0.002) discard;
	gl_FragColor = vec4(color, clamp(light + dither(), 0.0, 1.0));
}
