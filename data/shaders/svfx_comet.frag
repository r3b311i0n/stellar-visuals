// A comet: gas that the wind of the star carries straight away from it, dust that lags behind, and the haze around its head. Comet puts it
// behind svfx_common.frag. Lengths are in units of the map.
// Nobody can fly to it, so it has to look like a part of the background: painted on in dull colours, about as bright as asteroid belts.
// Speeds are multiples of 0.05, or the tails would jump when time begins again (see StarShader).

varying vec2 limits;    // in the dust: how much of it left the comet at that time, and the age of the oldest

uniform float part;     // 0 the gas, 1 the dust, 2 the head
uniform float far;      // length of the gas tail
uniform float wide;     // half the width of its mesh

const vec3 GAS = vec3(0.33, 0.41, 0.52), DUST = vec3(0.54, 0.50, 0.43), HEAD = vec3(0.62, 0.62, 0.58);

// Gets close to the limit, but never reaches it. Cut off at a limit, dense gas would be a flat, solid band
float soft(float light, float limit) {
	return limit * (1.0 - exp(-light / limit));
}

// 1 on a thin line, 0 beside it
float crease(float n, float sharp) {
	return pow(1.0 - min(abs(2.0 * n - 1.0) * 1.7, 1.0), sharp);
}

// Narrow rays that come from the head. Their kinks and knots fly outwards
vec4 gas() {
	float s = pos.x, u = max(s, 0.0) / far;
	vec3 key = vec3(seed * 53.0, seed * 29.0, 11.3);
	float broad = 20.0 + 0.075 * max(s, 0.0);
	float sway = (noise(vec3(s / 420.0 - time * 0.15, 2.0, time * 0.05) + key) - 0.5) * 0.9 * smoothstep(0.0, 0.5, u);
	float y = pos.y / broad + sway;
	float rough = fbm(vec3(s / 260.0 - time * 0.25, y * 0.5, time * 0.05) + key.zxy);
	float ray = crease(noise(vec3(s / 900.0 - time * 0.05, y * 2.6 + 1.2 * (rough - 0.5), time * 0.05) + key.yxz), 1.3);
	float fine = crease(noise(vec3(s / 600.0 - time * 0.10, y * 5.5 + 2.0 * (rough - 0.5), time * 0.05) + key.yzx), 1.1);
	float light = exp(-y * y * 1.5) * (0.26 + 0.42 * ray + 0.22 * fine) * (0.55 + 0.9 * smoothstep(0.35, 0.70, rough));
	light *= smoothstep(-20.0, 60.0, s) * exp(-1.5 * u) * (1.0 - smoothstep(0.55 + 0.4 * (rough - 0.2), 1.0, u));
	return vec4(GAS, 0.45 * soft(1.7 * light, 0.62)); // only a hint, or it draws the eye
}

// Dust is lit by the star. Bands across the tail are dust that left the comet at the same time
vec4 dust() {
	float age = pos.x, size = pos.y, u = age / limits.y;
	vec3 key = vec3(seed * 31.0, seed * 47.0, 5.7);
	float bands = noise(vec3((age - time) * 0.10, size * 0.6, 1.0) + key), thin = noise(vec3((age - time) * 0.30, size * 1.2, 4.0) + key.yzx);
	float streams = fbm(vec3((age - time) * 0.05, size * 5.0, 2.0) + key.zxy);
	float across = smoothstep(0.0, 0.28, size) * pow(1.0 - size, 0.9) * 1.7;
	float light = across * (0.45 + 0.55 * bands) * (0.75 + 0.35 * thin) * (0.55 + 0.75 * streams);
	light *= limits.x * smoothstep(0.0, 0.05, u) * exp(-1.5 * u) * (1.0 - smoothstep(0.7, 1.0, u));
	light = soft(2.09 * light, 0.75);
	return vec4(DUST * mix(vec3(1.0), tint, 0.30), light);
}

// The haze around the head, and a neck that leads into the dust
vec4 head() {
	float r = length(pos), ends = 1.0 - smoothstep(110.0, 165.0, r);
	float shell = length(vec2(min(pos.x, 0.0) * 1.3 + max(pos.x, 0.0) * 0.45, pos.y)); // pressed together towards the star
	float light = 0.55 * exp(-shell / 22.0) + 0.42 * exp(-r * r / 45.0);
	float thick = 3.5 + 0.03 * max(pos.x, 0.0), neck = 0.40 * exp(-pos.y * pos.y / (thick * thick)) * smoothstep(-5.0, 20.0, pos.x) * (1.0 - smoothstep(20.0, 95.0, pos.x));
	light = min(light, 0.95);
	return vec4(mix(HEAD, DUST, neck / (neck + light + 0.001)), (light + neck * (1.0 - light)) * ends);
}

void main() {
	vec4 light = part < 0.5 ? gas() : part < 1.5 ? dust() : head();
	gl_FragColor = vec4(light.rgb, clamp(light.a, 0.0, 0.9) * alpha);
}
