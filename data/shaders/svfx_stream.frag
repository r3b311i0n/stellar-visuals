// Gas that flows from a star to a denser one close to it. GasStream puts it behind svfx_common.frag. Lengths are in units of the map.
// It does no harm, so it has to stay fainter than the stars and their flares.
// Speeds are multiples of 0.05, or the gas would jump when time begins again (see StarShader).

varying vec2 limits;    // in the stream: the age of the gas, and half the width of the stream. pos is the way along it and the place beside it

uniform float part;     // 0 the stream, 1 the disc around the receiver, 2 the glow on its surface
uniform float wind;     // 0 to 1, how much gas the giver loses to its wind
uniform float radius;   // of the receiver
uniform float rim;      // where it catches the gas
uniform float neck;     // half the width of the stream where it is narrowest
uniform float arrive;   // the way to the rim
uniform float far;      // the whole way
uniform float kind;     // of the receiver: 0 a black hole, 1 a neutron star, 2 a white dwarf, 3 a normal star
uniform vec3 hot;       // colour of the receiver
uniform vec2 spot;      // direction in which the gas arrives, seen from the receiver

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

// Pale gas soon looks like a white line on its way around the receiver
float calm(float past) {
	return mix(1.0, 0.45, smoothstep(0.0, 0.10, past) * smoothstep(0.55, 0.90, dot(hot, vec3(0.2126, 0.7152, 0.0722))));
}

// 1 on a thin line, 0 beside it
float crease(float n, float sharp) {
	return pow(1.0 - min(abs(2.0 * n - 1.0) * 1.7, 1.0), sharp);
}

// The giver's colour turns into the receiver's on the way, and paler where it is hot
vec4 gas(float light, float heat, float there) {
	vec3 own = mix(tint, hot, there);
	vec3 colour = mix(own, pow(own, vec3(0.35, 0.45, 0.65)), clamp(heat, 0.0, 1.0));
	return vec4(colour, clamp(light * alpha + dither(), 0.0, 1.0));
}

// Gas on its way around the receiver, faster near it. Two copies fade in and out in turn, or the pattern would be wound up
float swirl(float r, float angle, float fine, vec3 key) {
	float speed = 1.5 / pow(r / rim, 1.5), total = 0.0;
	for (int i = 0; i < 2; i++) {
		float phase = fract(time / 20.0 + 0.5 * float(i));
		float a = angle + 2.2 * log(r / rim) - speed * (phase - 0.5) * 5.0;
		vec3 shift = key + float(i) * 19.0;
		total += (1.0 - abs(2.0 * phase - 1.0)) * fbm(vec3(vec2(cos(a), sin(a)) * 1.6 * fine, r / rim * 5.0 * fine) + shift);
	}
	return total;
}

// The disc around neutron stars and white dwarfs, and the light where the stream hits its rim or the edge of a normal star
vec4 disc() {
	float r = length(pos), angle = atan(pos.y, pos.x);
	if (r < 0.97 * radius || r > 1.68 * rim) discard;
	vec3 key = vec3(seed * 43.0, seed * 67.0, seed * 23.0);
	float uneven = fbm(vec3(pos / rim * 1.7, time * 0.05) + key.zxy);
	float u = (r - radius) / ((rim - radius) * (0.72 + 0.75 * uneven)); // its edge is nowhere the same
	float light = 0.0;
	if (kind < 2.5) {
		float broad = swirl(r, angle, 1.0, key), fine = swirl(r, angle, 1.8, key.yzx);
		light = (0.12 + 1.05 * smoothstep(0.36, 0.68, broad) * (0.50 + 0.6 * smoothstep(0.30, 0.68, fine))) * exp(-max(u, 0.0) / 0.60) * (1.0 - smoothstep(0.55, 1.25, u));
		light *= kind > 1.5 ? 0.37 : 0.51;
	}
	vec2 d = pos - spot * rim, along = vec2(-spot.y, spot.x);
	float a = dot(d, along) / neck, b = dot(d, spot) / neck;
	float rough = fbm(vec3(a * 0.30 - time * 0.30, b * 0.9, time * 0.10) + key);
	float hit = exp(-(a * a * (a > 0.0 ? 0.06 : 0.35) + b * b * 0.55)) * (0.32 + 0.48 * smoothstep(0.25, 0.70, rough));
	return gas(light + 0.75 * hit, max(0.55 * exp(-max(u, 0.0) / 0.25), 0.9 * hit), 0.85);
}

// The same light on the surface of a normal star
vec4 surface() {
	float r = length(pos);
	if (kind < 2.5 || r > radius) discard;
	vec2 d = pos - spot * radius, along = vec2(-spot.y, spot.x);
	float a = dot(d, along) / neck, b = dot(d, spot) / neck;
	float rough = fbm(vec3(a * 0.6 - time * 0.4, b * 1.0, time * 0.10) + seed * 31.0);
	float hit = exp(-(a * a * (a > 0.0 ? 0.05 : 0.5) + b * b * 0.7)) * smoothstep(0.10, 0.65, rough);
	return gas(0.55 * hit, 1.0, 0.7);
}

// A narrow, torn stream with a hot spot where it arrives. Eddies tear shreds off its sides. A giver with a strong wind surrounds it with
// wide, clumpy gas
vec4 stream() {
	float s = pos.x, age = limits.x, near = clamp(s / arrive, 0.0, 1.0), past = max(s - arrive, 0.0) / (far - arrive);
	vec3 key = vec3(seed * 53.0, seed * 29.0, 11.3);
	float y = pos.y / limits.y, side = abs(y);
	if (side > 2.95 || past > 0.75) discard;
	float left = kind > 1.5 ? 0.055 : 0.20; // how far it gets around the receiver. Around wide stars the rest would be a thin, clean arc

	// It sways, and long eddies draw it out
	float loose = smoothstep(0.04, 0.45, near);
	y += 1.5 * loose * (noise(vec3(age * 0.13 - time * 0.15, 3.0, time * 0.05) + key) - 0.5);
	vec2 q = vec2(age, y);
	for (int i = 0; i < 3; i++) {
		q += whirl(vec3(q.x * 0.24 - time * 0.25, q.y * 0.75, time * 0.05) + key).xy * vec2(0.55, 0.075) * (0.4 + loose);
	}
	vec2 g = q;
	q += whirl(vec3(q.x * 0.60 - time * 0.60, q.y * 2.0, time * 0.10) + key.yzx).xy * vec2(0.22, 0.045) * loose;

	float ragged = fbm(vec3(q.x * 0.22 - time * 0.25, q.y * 0.9, time * 0.05) + key.zxy);
	float mist = exp(-q.y * q.y / (0.30 + 3.2 * ragged * ragged));
	float core = exp(-pow(abs(q.y + 0.9 * (ragged - 0.47)) / (0.17 + 0.54 * ragged), 1.8));
	float strand = crease(noise(vec3(q.x * 0.16 - time * 0.20, q.y * 2.6, time * 0.05) + key.yxz), 1.5);
	float clump = fbm(vec3(q.x * 0.42 - time * 0.45, q.y * 1.4, time * 0.05) + key.xzy);
	float torn = smoothstep(0.30 + 0.55 * past, 0.64 + 0.35 * past, clump);
	float light = mist * (0.08 + 0.36 * smoothstep(0.30, 0.70, clump) * (0.35 + strand)) + core * (0.14 + 0.64 * torn) * (0.50 + 0.50 * strand);
	light *= mix(0.55, 1.0, loose) * exp(-pow(past / left, 1.4)) * calm(past) * mix(1.0, 0.72, wind);

	// Shreds beside it, wound up by stronger eddies
	float grow = (0.45 + 0.85 * loose) * mix(0.8, 1.0, wind);
	for (int i = 0; i < 2; i++) {
		g += whirl(vec3(g.x * 0.38 - time * 0.30, g.y * 0.80, time * 0.05) + key.zyx).xy * vec2(0.50, 0.26) * grow;
	}
	float bank = fbm(vec3(g.x * 0.26 - time * 0.25, g.y * 0.62, time * 0.05) + key.yzx);
	float flakes = fbm(vec3(g.x * 0.52 - time * 0.45, g.y * 1.6, time * 0.05) + key.xyz + 7.0);
	float broad = mix(1.25, 2.15, wind) * mix(1.0, 0.65, smoothstep(0.75, 1.0, near)) + mix(2.1, 2.8, wind) * (bank - 0.47);
	broad = max(broad * mix(0.45, 1.0, smoothstep(0.0, 0.30, near)), 0.25); // the mesh is very wide at the foot
	float shape = (1.0 - smoothstep(0.30 * broad, broad + 0.35, abs(y))) * (1.0 - smoothstep(2.2, 2.9, side));
	float shreds = shape * smoothstep(0.30 + 0.3 * past, 0.68 + 0.2 * past, bank) * (0.12 + 0.70 * smoothstep(0.36, 0.70, flakes));
	shreds = shreds * mix(0.62, 0.72, wind) + 0.07 * wind * shape;
	shreds *= mix(0.65, 1.0, loose) * exp(-pow(past / (1.2 * left), 1.5)) * calm(past);

	light += shreds * (1.0 - 0.95 * min(light, 1.0));
	return gas(light, (0.12 + 0.45 * near * near) * mist + 0.25 * core * torn, 0.80 * smoothstep(0.72, 1.0, near));
}

void main() {
	gl_FragColor = part < 0.5 ? stream() : part < 1.5 ? disc() : surface();
}
