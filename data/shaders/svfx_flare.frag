// The corona of a star and the eruption in it. FlareRing puts it behind svfx_common.frag. Lengths are in units of the map.
// Averaged around the star, the calm corona is as bright as the game's strip. The flare fills all that the game's light fills and is at least as
// bright. Towards the sides and the end only the densest gas is left, so nothing shows where the zone is cut off.
// tools/check_flares.py measures all that.

varying float limit;    // how far from the middle the light gets in this direction, because of planets

uniform float radius;   // of the star
uniform float end;      // how far from its middle the corona damages
uniform float reach;    // how far the flare shows, see FlareRing.shown
uniform float pixel;    // units per pixel
uniform vec3 arc;       // direction of the flare, and half its width in radians. 0 if there is none
uniform float age;      // of the flare. It rises from 0 to 1, when it is at its strongest, and goes away again until 2
uniform vec3 hot;       // its colour

// A noise, or only its average if it is too fine for the pixels. pace is how far it moves on from one pixel to the next
float grain(vec3 p, float pace) {
	return mix(noise(p), 0.5, smoothstep(0.30, 0.90, pace));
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
	return 0.057 * smoothstep(-0.15, 0.38, u) * exp(-pow(max(u - 0.35, 0.0) / 0.44, 1.5)) * (1.0 - smoothstep(0.85, 1.12, u));
}

// A noise (z) with the way along its slope (xy). Gas that is moved that way turns, but is never squeezed. As much work as one noise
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

// How far the curls around p turn it away (xy), and how much they shear it (z). Every cell of size 1 holds one, only few are strong. They wind
// up on their way from bottom to top
vec3 curl(vec2 p, float key, float bottom, float top) {
	vec2 cell = floor(p);
	vec3 way = vec3(0.0);
	for (int i = -1; i <= 1; i++) {
		for (int k = -1; k <= 1; k++) {
			vec2 id = cell + vec2(i, k);
			vec3 dice = fract(hash(vec3(id, key)) * vec3(1.0, 53.0, 711.0));
			vec2 to = p - id - 0.2 - 0.6 * dice.xy;
			// It ends 1.2 away, where the loop loses sight of it
			float d = dot(to, to), near = max(0.0, 1.0 - d / 1.44), steep = 2.2 + 2.3 * dice.x, wound = 2.0 * dice.z - 1.0;
			float turn = 1.5 * wound * abs(wound) * smoothstep(bottom, top, id.y) * near * exp(-steep * d);
			way.z += 2.0 * d * abs(turn) * (steep * near + 1.4);
			turn *= near;
			float c = cos(turn), s = sin(turn);
			way.xy += vec2(c * to.x - s * to.y, s * to.x + c * to.y) - to;
		}
	}
	return way;
}

// Light (x) and heat (y) of the flare, angle radians beside its middle
vec2 flare(float angle, float h, float r) {
	float beside = abs(angle) / arc.z, v = h / (reach - radius), strength = 1.0 - abs(age - 1.0);
	float wide = smoothstep(0.13, 0.35, arc.z); // 0 for small flares, which are a single jet
	vec3 key = vec3(seed * 97.0 + arc.x * 41.0, arc.y * 37.0 + 5.0, seed * 31.0);
	float slow = time * 0.05, flow = time * (arc.z < 0.24 ? 0.30 : 0.10); // small ones are over sooner, and their gas is thinner

	// Angle and logarithm of the distance, so the gas grows on its way out. All of it comes from a narrower place at the star. The numbers before
	// y below are multiples of 0.5, or there would be a jump when time begins again
	float cell = min(clamp(0.8 * arc.z, 0.12, 0.30), 270.0 / radius);
	float height = log(reach / radius) / cell;
	float spread = mix(mix(0.40, 0.55, wide), 1.0, smoothstep(0.0, mix(0.8, 0.5, wide), v));
	vec2 p = vec2(angle / spread, log(r / radius)) / cell;
	p.y = p.y * (mix(0.70, 0.55, wide) + mix(0.25, 0.45, wide) * p.y / height) - flow;

	// The whole stream sways and bends, curls roll up in it, and small whirls tear it. Small flares swing once or twice on their way. These are
	// whole swings while time runs once, 291 or 97 for the two speeds
	float loose = smoothstep(0.0, 0.6, v), across = mix(0.15, 0.5, wide) * p.x;
	float drift = noise(vec3(across, 0.5 * p.y, slow) + key.zxy), quick = noise(vec3(across, p.y, slow) + key.yzx);
	float swing = sin(6.2832 * (97.0 / 578.0 * p.y + 0.35 * drift + seed * 7.0)) * (0.35 + 0.3 * quick);
	float sway = mix(1.4 * arc.z / cell * (swing + 0.4 * (drift - 0.5)), 1.8 * (mix(quick, drift, 0.8) - 0.5), wide) * smoothstep(0.0, 0.5, v);
	vec3 bend = whirl(vec3(0.8 * p.x, 0.5 * p.y, slow) + key);
	vec2 way = 0.16 * loose * bend.xy + vec2(sway, 0.0);
	vec3 curls = mix(0.30, 1.0, wide) * curl(p + way + key.xy, key.z, key.y - flow, key.y - flow + 0.8 * height);
	way += curls.xy;
	vec2 a = p + way, b = p + 0.5 * way; // the front, and the background, which follows only half the way
	a += 0.035 * loose * whirl(vec3(2.0 * a, slow) + key.yzx).xy;
	a += 0.014 * smoothstep(0.0, 0.3, v) * whirl(vec3(6.0 * a.x, 3.0 * a.y, 2.0 * slow) + key.zxy).xy;

	// Where there may be gas: less and less towards the sides and the end. It is asked for the place the gas comes from, and each side has lobes
	// and bays of its own that move with the gas. The end reaches out in strands of different length
	vec2 moved = (a - p) * cell;
	float place = angle / spread + moved.x, apart = abs(place) / cell, trail = a.y + 0.6 * apart; // the sides lag behind the middle
	float other = place < 0.0 ? 31.0 : 0.0;
	float lobe = 0.65 * noise(vec3(0.8 * apart + other, trail, slow) + key.xzy) + 0.35 * noise(vec3(1.9 * apart + other, 2.0 * trail, slow) + key.zxy);
	lobe = mix(0.5, smoothstep(0.22, 0.78, lobe), smoothstep(0.0, 0.25, abs(place) / arc.z)); // no seam in the middle
	float width = arc.z * mix(0.60 + 0.50 * lobe, 0.50 + 0.80 * lobe + 0.15 * v, wide);
	float rim = smoothstep(0.50, 1.0, beside + 0.7 * (bend.z - 0.5));
	float tip = noise(vec3(mix(2.0, 1.5, wide) * a.x, 0.5 * a.y, slow) + key.yxz + 7.7);
	float gone = v + 0.5 * moved.y + 0.40 * smoothstep(0.2, 0.8, tip) - 0.24;
	float front = 1.0 - 0.8 * smoothstep(mix(0.10, 0.35, wide), 1.2, abs(place) / width) - (0.7 - 0.6 * lobe) * (1.0 - 0.4 * v) * rim
			- mix(0.45, 0.55, wide) * smoothstep(mix(0.45, 0.30, wide), 1.1, gone);
	float side = abs(angle + 0.5 * moved.x) / arc.z;
	float back = 1.0 - 0.6 * smoothstep(0.30, 1.1, side) - 0.45 * rim - 0.5 * smoothstep(0.30, 1.0, v);

	// Soft clouds in the background
	vec3 q = vec3(3.0 * b.x - 0.5 * b.y, b.y, slow) + key.zyx;
	float cloud = 0.44 * noise(q) + 0.28 * noise(vec3(2.0 * q.x + q.y, 2.0 * q.y, q.z) + 5.1)
			+ 0.18 * noise(vec3(4.0 * q.x - q.y, 5.0 * q.y, q.z) + 9.4) + 0.10 * noise(vec3(9.0 * q.x + 3.0 * q.y, 13.0 * q.y, q.z) + 3.2);
	cloud = smoothstep(0.22, 0.78, cloud);

	// Streams in front, and the fibres in them. They are slanted against each other, so they look twisted. Some places have many sharp ones,
	// in others they melt into a soft sheet
	q = vec3(2.0 * a.x + 0.5 * a.y, a.y, slow) + key.yxz;
	float gas = 0.78 * noise(q) + 0.47 * noise(vec3(2.0 * q.x + q.y, 2.0 * q.yz) + 5.1) - 0.125;
	float sharp = smoothstep(0.25, 0.70, noise(vec3(1.5 * b.x, b.y, slow) + key.zxy + 3.3));
	float stretch = 0.5 * (curls.z + sqrt(curls.z * curls.z + 4.0));
	float free = 1.0 - 0.75 * smoothstep(1.1, 2.0, stretch);  // where curls squeeze the fibres, they melt together, or there would be nested lines
	float pace = 8.0 * pixel / (r * cell * spread) * stretch; // how far q moves on from one pixel to the next
	q = vec3(6.0 * a.x + 1.5 * gas, 1.5 * a.y, slow) + key;   // gas makes them denser in some places than in others
	vec2 c = mix(a, b, 0.4);                                  // these don't follow the bends as far, so they cross the others
	float middle = grain(vec3(30.0 * c.x - 3.0 * c.y, 4.5 * c.y, 2.0 * slow) + key + 27.4, 5.0 * pace);
	// Long strands where the gas streams, flakes where it is torn. Tiny whirls fray the finest ones
	vec2 f = q.xy + vec2(0.25 * middle, 0.0) + 0.06 * whirl(vec3(3.0 * q.x + q.y, 4.0 * q.y, 2.0 * q.z) + 33.6).xy;
	float strands = 0.28 * middle + 0.38 * grain(vec3(11.0 * f.x + 3.0 * f.y, 5.0 * f.y, 2.0 * q.z) + 41.1, 11.0 * pace)
			+ 0.34 * grain(vec3(19.0 * f.x - 5.0 * f.y, 8.0 * f.y, 2.0 * q.z) + 19.2, 19.0 * pace);
	float flakes = 0.55 * grain(vec3(4.0 * q.x + 3.0 * q.y, 7.0 * q.y, 2.0 * q.z) + 63.8, 5.0 * pace)
			+ 0.45 * grain(vec3(10.0 * f.x - 7.0 * f.y, 18.0 * f.y, 2.0 * q.z) + 87.5, 12.0 * pace);
	float fine = mix(strands, flakes, 0.35 + 0.50 * smoothstep(0.30, 0.65, bend.z + 0.35 * (v - 0.4)));
	fine = mix(0.5, fine, free * (0.45 + 0.65 * sharp));
	float broad = 0.57 * noise(q) + 0.43 * grain(vec3(2.0 * q.x + q.y, 2.0 * q.yz) + 13.7, 2.0 * pace);
	float fibres = 0.56 * mix(0.5, broad, free) + 0.44 * fine;
	float bright = smoothstep(mix(0.15, 0.32, sharp), mix(0.90, 0.78, sharp), fibres);
	// A few threads are thin and bright
	float thin = 1.0 - abs(2.0 * noise(vec3(3.0 * q.x - q.y, q.yz) + 7.9) - 1.0);
	thin = pow(thin, 6.0) * smoothstep(0.35, 0.75, middle) * free * sharp * (1.0 - smoothstep(0.30, 0.90, 6.0 * pace));

	// Dark lanes of cooler gas in front
	float lane = noise(vec3(4.0 * c.x + 0.5 * c.y + 1.5 * gas, c.y, slow) + key.yxz + 17.3);
	lane = 1.0 - 0.6 * smoothstep(0.50, 0.80, lane) * smoothstep(0.0, 0.25, v);
	float light = 0.20 * exp(-3.5 * side * side) * (1.0 - smoothstep(0.1, 1.0, v)); // a glow around everything
	light += 0.40 * smoothstep(0.0, 1.0, cloud + back - 0.8) * (0.2 + 0.8 * cloud) * (0.5 + 1.2 * bright);
	light += 0.40 * smoothstep(0.10, 0.85, gas + front - 1.0);
	light += smoothstep(0.08, 0.70, 0.6 * gas + 0.4 * fibres + front - 1.0) * (0.10 + 3.0 * bright * bright + 0.8 * thin);
	// Torn wisps everywhere, also far out, where they get fainter and softer. Each lies in a haze of its own
	float torn = mix(bright, 0.45, 0.6 * v);
	light += (1.3 - 0.6 * v) * smoothstep(0.25, 0.95, cloud) * (0.1 + 0.9 * torn) * torn + 0.22 * smoothstep(0.15, 0.85, cloud);
	// The outer corners would be dark for too long otherwise
	light += mix(1.0, 2.8, wide) * v * v * v * beside * beside * smoothstep(0.15, 1.0, cloud) * (0.1 + 1.7 * bright);
	light *= lane;
	// Small stars have the brightest flares in the game, too. White gas would lose all its detail
	light *= mix(1.0, mix(1.95, 1.6, wide), smoothstep(0.05, 0.25, v)) * mix(1.0, mix(0.75, 0.65, wide), smoothstep(mix(0.6, 0.35, wide), 0.85, v))
			* clamp(pow(850.0 / radius, 0.7), mix(0.9, 0.8, wide), 1.4);
	float pale = smoothstep(0.5, 0.9, min(hot.r, min(hot.g, hot.b)));
	light *= 1.0 - mix(0.55, mix(0.15, 0.0, wide), smoothstep(0.05, 0.25, v)) * pale;
	// Nothing may shine outside the zone. This is ragged, too
	float bay = smoothstep(0.30, 0.75, noise(vec3(4.0 * a.x - 0.5 * a.y, 1.5 * a.y, slow) + key.zyx + 11.9)) + 0.2 * (1.0 - cloud);
	light *= smoothstep(0.0, 0.25, 1.0 - beside - 0.19 * bay * smoothstep(0.0, 0.3, v))
			* smoothstep(0.0, mix(0.08, 0.12, wide), 1.0 - v - mix(0.03, 0.08, wide) * bay);

	float heat = smoothstep(0.7, 5.0, light) * (0.6 + 0.8 * fine);
	// The brightest gas has fibres and lanes, too
	light = (1.0 - exp(-light)) * (0.6 + 0.4 * lane) * (0.56 - 0.14 * pale + (0.34 + 0.05 * pale) * smoothstep(0.20, 0.80, fine)
			+ (0.32 + 0.10 * pale) * smoothstep(0.20, 0.75, fibres));
	light = min(light, 1.0);
	return vec2(light * pow(strength, mix(0.45, 0.65, light)), heat * strength); // the faint parts show first, then the brightest
}

void main() {
	float r = length(pos), h = max(r - radius, 0.0);
	vec2 dir = pos / r;
	if (r > limit) discard;
	float light = calm((h - 50.0) / (end - radius - 50.0)) * (0.35 + 1.3 * threads(dir, h));
	vec3 color = tint;

	// No seam from the angle, that would be on the other side of the star
	float angle = atan(arc.x * dir.y - arc.y * dir.x, dot(dir, arc.xy));
	if (abs(angle) < arc.z && r < reach) {
		vec2 own = flare(angle, h, r) * vec2(1.0 - light, 1.0);
		light += own.x;
		color = mix(tint, mix(pow(hot, vec3(1.1)), pow(hot, vec3(0.45)), own.y), own.x / max(light, 0.001));
	}
	light *= smoothstep(0.0, 70.0, limit - r) * alpha;
	if (light < 0.002) discard;
	gl_FragColor = vec4(color, clamp(light + dither(), 0.0, 1.0));
}
