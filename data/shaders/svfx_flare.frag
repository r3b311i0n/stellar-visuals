// The corona of a star and the eruption in it. FlareRing puts it behind svfx_common.frag. Lengths are in units of the map.
// Averaged around the star, the calm corona is as bright as the game's strip. The flare fills all that the game's light fills and is at least as
// bright. Towards the sides and the end only the densest gas is left, so nothing shows where the zone is cut off.
// A flare is an eruption: a hot fire low at the star, then dense gas climbs behind a torn front, streams, tears off at the star and drifts away. It
// harms fleets in its whole zone from the first moment, so a haze fills the zone from birth to end, and the bright gas moves through it.
// tools/check_flares.py measures all that.

varying vec2 limits;    // how far from the middle the light gets in this direction, because of planets, and the least within some degrees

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
// up on their way from bottom to top. Around the height of tip most are strong and roll away from tip to both sides, as far as roll (0 to 1) says
vec3 curl(vec2 p, float key, float bottom, float top, vec2 tip, float roll) {
	vec2 cell = floor(p);
	vec3 way = vec3(0.0);
	for (int i = -1; i <= 1; i++) {
		for (int k = -1; k <= 1; k++) {
			vec2 id = cell + vec2(i, k);
			vec3 dice = fract(hash(vec3(id, key)) * vec3(1.0, 53.0, 711.0));
			vec2 to = p - id - 0.2 - 0.6 * dice.xy;
			// It ends 1.2 away, where the loop loses sight of it
			float d = dot(to, to), near = max(0.0, 1.0 - d / 1.44), steep = 2.2 + 2.3 * dice.x, wound = 2.0 * dice.z - 1.0;
			wound *= 1.5 * abs(wound) * smoothstep(bottom, top, id.y);
			vec2 off = id + 0.5 - tip;
			wound = mix(wound, clamp(1.5 * off.x, -1.0, 1.0) * (0.1 + 0.9 * dice.z), roll * exp(-off.y * off.y));
			float turn = wound * near * exp(-steep * d);
			way.z += 2.0 * d * abs(turn) * (steep * near + 1.4);
			turn *= near;
			float c = cos(turn), s = sin(turn);
			way.xy += vec2(c * to.x - s * to.y, s * to.x + c * to.y) - to;
		}
	}
	return way;
}

// Gas may fly this much farther than the flare is long, and to its sides. The same numbers as in FlareRing. If all of it ended where the harm
// ends, a circle would show there
const float LONGER = 1.4, WIDER = 1.25;

// Light (x) and heat (y, down to -1 for gas that has cooled) of the flare, angle radians beside its middle. rays are the threads of the corona
vec2 flare(float angle, float h, float r, float rays) {
	float beside = abs(angle) / arc.z, v = h / (reach - radius);
	if (beside > 1.1 && v > 0.55) return vec2(0.0); // always dark, see where light meets fibres near the end
	float wide = smoothstep(0.13, 0.35, arc.z); // 0 for small flares, which are a single jet
	vec3 key = vec3(seed * 97.0 + arc.x * 41.0, arc.y * 37.0 + 5.0, seed * 31.0);
	vec3 dice = fract(hash(key) * vec3(1.0, 47.0, 613.0)); // no two flares live alike
	bool small = arc.z < 0.24;
	float slow = time * 0.05, flow = time * (small ? 0.15 : 0.10); // small ones are over sooner

	// Its life. The front of the gas gets as far as climb (in lengths of the flare), slowly at first, then faster. Late no more gas follows, and the
	// end of the gas climbs to tail. The cloud flies off and grows until the end, its last shreds dissolve far out. Only dimming it where it is
	// looked like a lamp that is turned down. Nothing has a corner at age 1, so nobody sees the flare turn
	float climb = min((mix(3.0, 3.8, wide) + 1.4 * dice.x) * pow(age, 1.55), 3.0), early = 1.0 - smoothstep(0.35, 0.75, age);
	float old = clamp(age - 1.0, 0.0, 1.0), late = smoothstep(1.0, 2.0, age), cooling = smoothstep(1.0, 1.5, age);
	float tail = 1.15 * (age - 1.0) + 0.15 * old * old - 0.33 - 0.08 * dice.y;
	float grow = 1.0 - 0.38 * late; // the noise is asked for closer and closer places, so all structures get larger
	float strength = age * (2.0 - age);
	float supply = early * smoothstep(0.05, 0.3, climb) * (1.0 - smoothstep(0.3, 1.1, v / max(climb, 0.1))); // fills up the way to the front

	// Angle and logarithm of the distance, so the gas grows on its way out. All of it comes from a narrower place at the star. The numbers before
	// y below are multiples of 0.5, or there would be a jump when time begins again
	float cell = min(clamp(0.8 * arc.z, 0.12, 0.30), 270.0 / radius);
	float height = log(reach / radius) / cell;
	float spread = mix(mix(0.40, 0.55, wide), 1.0, smoothstep(0.0, mix(0.8, 0.5, wide), v));
	vec2 p = vec2(angle / spread * grow, log(r / radius)) / cell;
	p.y = p.y * (mix(0.70, 0.55, wide) + mix(0.25, 0.45, wide) * p.y / height) * grow;
	// The gas is thrown out with the front, fast at first, and less far at the sides. That depends on the age, so it fits flares of any duration. Late
	// nothing holds it back any more
	float thrown = height * (0.50 * (1.2 * age * age / (age * age + 0.1) + 0.3 * age) + mix(0.35, 0.20, wide) * old * old);
	float up = p.y;
	p.y -= flow + thrown * (1.0 - 0.15 * wide * beside * beside);
	flow += thrown;
	// Surges run out twice as fast as the gas, push it together in front of them and draw it out behind
	p.y -= mix(0.40, 0.45, wide) * noise(vec3(0.6 * p.x, 0.5 * up - flow, slow) + key.yxz + 51.3);

	// The whole stream sways and bends, curls roll up in it, and small whirls tear it. While the gas climbs, all that
	// begins closer to the star. Small flares start straight and later swing once or twice on their way. These are whole swings while time runs once,
	// 291 or 194 for the two speeds
	float grown = mix(0.35, 1.0, smoothstep(0.0, 1.2, climb)), loose = smoothstep(0.0, 0.6, v / grown), across = mix(0.15, 0.5, wide) * p.x;
	float drift = noise(vec3(across, 0.5 * p.y, slow) + key.zxy), quick = noise(vec3(across, p.y, slow) + key.yzx);
	float swing = sin(6.2832 * (97.0 / 578.0 * p.y + 0.35 * drift + seed * 7.0)) * (0.35 + 0.3 * quick);
	float sway = mix((0.4 + smoothstep(0.1, 0.8, age)) * arc.z / cell * (swing + 0.4 * (drift - 0.5)),
			1.8 * (mix(quick, drift, 0.8) - 0.5), wide) * smoothstep(0.0, 0.5, v / grown) * grow;
	vec3 bend = whirl(vec3(0.8 * p.x, 0.5 * p.y, slow) + key);
	vec2 way = 0.16 * loose * bend.xy + vec2(sway, 0.0);
	vec3 curls = mix(0.30, 1.0, wide) * curl(p + way + key.xy, key.z, key.y - flow, key.y - flow + 0.8 * height,
			vec2(key.x, key.y - flow + height * climb - 0.5), 0.75 * smoothstep(0.1, 0.5, climb));
	way += curls.xy;
	vec2 a = p + way, b = p + 0.5 * way; // the front, and the background, which follows only half the way
	a += 0.04 * loose * whirl(vec3(2.0 * a, slow) + key.yzx).xy;
	a += 0.014 * smoothstep(0.0, 0.3, v) * whirl(vec3(6.0 * a.x, 3.0 * a.y, 2.0 * slow) + key.zxy).xy;

	vec2 moved = (a - p) * cell / grow;
	a.y -= 0.45 * noise(vec3(1.2 * a.x, 0.5 * a.y, 2.0 * slow) + key.zyx + 71.9); // strands side by side differ in speed

	// Where there may be gas: less and less towards the sides and the end. It is asked for the place the gas comes from, and each side has lobes
	// and bays of its own that move with the gas. The end reaches out in strands of different length
	float place = angle / spread + moved.x, apart = abs(place) / cell * grow, trail = a.y + 0.6 * apart; // the sides lag behind the middle
	// Every strand has a length of its own. Nothing shines beyond both its gas and its rays, so all the rest can be left out there
	float tongue = smoothstep(0.2, 0.8, noise(vec3(mix(1.3, 2.2, wide) * place / cell, 1.7, 2.0 * slow) + key.zyx + 5.5));
	float paces = min(0.82 + 0.45 * tongue + mix(0.35, 0.7, late) * (rays - 0.45), LONGER); // early rays that differ more look like a broom
	if (v > max(0.905 + 0.75 * tongue - 0.22 * beside * beside, paces)) return vec2(0.0);
	float other = place < 0.0 ? 31.0 : 0.0;
	float lobe = 0.65 * noise(vec3(0.8 * apart + other, trail, slow) + key.xzy) + 0.35 * noise(vec3(1.9 * apart + other, 2.0 * trail, slow) + key.zxy);
	lobe = mix(0.5, smoothstep(0.22, 0.78, lobe), smoothstep(0.0, 0.25, abs(place) / arc.z)); // no seam in the middle
	float width = arc.z * mix(0.60 + 0.50 * lobe, 0.50 + 0.80 * lobe + 0.15 * v, wide);
	float rim = smoothstep(0.50, 1.0, beside + 0.7 * (bend.z - 0.5));
	float tip = noise(vec3(mix(2.0, 1.5, wide) * a.x, 0.5 * a.y, slow) + key.yxz + 7.7);
	float ragged = 0.5 * moved.y + 0.40 * smoothstep(0.2, 0.8, tip) - 0.24, gone = v + ragged;

	float away = 0.45 * old * old; // the thickest part of the cloud flies off, too
	float front = 1.0 - 0.8 * smoothstep(mix(0.10, 0.35, wide), 1.2, abs(place) / width) - (0.7 - 0.6 * lobe) * (1.0 - 0.4 * v) * rim
			- mix(0.45, 0.55, wide) * smoothstep(mix(0.45, 0.30, wide) + away, 1.1 + 0.5 * away, gone)
			+ mix(0.08, 0.20, wide) * supply + 0.35 * (quick - 0.5);
	float side = abs(angle + 0.5 * moved.x) / arc.z;
	float back = 1.0 - 0.6 * smoothstep(0.30, 1.1, side) - 0.45 * rim - 0.5 * smoothstep(0.30, 1.0, v);

	// Soft clouds in the background
	vec3 q = vec3(3.0 * b.x - 0.5 * b.y, b.y, slow) + key.zyx;
	float cloud = 0.44 * noise(q) + 0.28 * noise(vec3(2.0 * q.x + q.y, 2.0 * q.y, q.z) + 5.1)
			+ 0.18 * noise(vec3(4.0 * q.x - q.y, 5.0 * q.y, q.z) + 9.4) + 0.10 * noise(vec3(9.0 * q.x + 3.0 * q.y, 13.0 * q.y, q.z) + 3.2);
	cloud = smoothstep(0.22, 0.78, cloud);

	// Streams in front, and the fibres in them. They are slanted against each other, so they look twisted. Some places have many sharp ones,
	// in others they melt into a soft sheet. Sheets fall apart into strands as they cool, and those get softer until they are gone
	q = vec3(2.0 * a.x + 0.5 * a.y, a.y, slow) + key.yxz;
	float gas = 0.78 * noise(q) + 0.47 * noise(vec3(2.0 * q.x + q.y, 2.0 * q.yz) + 5.1) - 0.125;
	float sharp = max(smoothstep(0.25, 0.70, noise(vec3(1.5 * b.x, b.y, slow) + key.zxy + 3.3)), 0.8 * cooling) * (1.0 - 0.25 * late);
	float stretch = 0.5 * (curls.z + sqrt(curls.z * curls.z + 4.0));
	// Where curls squeeze the fibres, they melt together, or there would be nested lines
	float free = 1.0 - 0.75 * smoothstep(1.1, 2.0, stretch);
	float pace = 8.0 * pixel / (r * cell * spread) * stretch; // how far q moves on from one pixel to the next
	q = vec3(6.0 * a.x + 1.5 * gas, 1.5 * a.y, slow) + key;   // gas makes them denser in some places than in others
	vec2 c = mix(a, b, 0.4);                                  // these don't follow the bends as far, so they cross the others
	float middle = grain(vec3(30.0 * c.x - 3.0 * c.y, (small ? 2.0 : 4.5) * c.y, 2.0 * slow) + key + 27.4, 5.0 * pace);
	// Long strands where the gas streams, flakes where it is torn, later more of them. Tiny whirls fray the finest ones. Small flares are so fast that
	// short ones would flicker (more than three flashes a second), so theirs are drawn out along the stream
	vec2 f = q.xy + vec2(0.25 * middle, 0.0) + 0.06 * whirl(vec3(3.0 * q.x + q.y, 4.0 * q.y, 2.0 * q.z) + 33.6).xy;
	float strands = 0.28 * middle + 0.38 * grain(vec3(11.0 * f.x + (small ? 1.0 : 3.0) * f.y, (small ? 2.0 : 5.0) * f.y, 2.0 * q.z) + 41.1, 11.0 * pace)
			+ 0.34 * grain(vec3(19.0 * f.x - (small ? 2.0 : 5.0) * f.y, (small ? 3.0 : 8.0) * f.y, 2.0 * q.z) + 19.2, 19.0 * pace);
	float flakes = 0.55 * grain(vec3(4.0 * q.x + (small ? 1.0 : 3.0) * q.y, (small ? 3.0 : 7.0) * q.y, 2.0 * q.z) + 63.8, 5.0 * pace)
			+ 0.45 * grain(vec3(10.0 * f.x - (small ? 3.0 : 7.0) * f.y, (small ? 6.0 : 18.0) * f.y, 2.0 * q.z) + 87.5, 12.0 * pace);
	float fine = mix(strands, flakes, 0.35 + (0.50 - 0.30 * early) * smoothstep(0.30, 0.65, bend.z + 0.35 * (v - 0.4)));
	fine = mix(0.5, fine, free * (0.45 + 0.65 * sharp) * (1.0 - 0.3 * late * late));
	float broad = 0.57 * noise(q) + 0.43 * grain(vec3(2.0 * q.x + q.y, 2.0 * q.yz) + 13.7, 2.0 * pace);
	float fibres = 0.56 * mix(0.5, broad, free) + 0.44 * fine;
	float bright = smoothstep(mix(0.15, 0.32, sharp), mix(0.90, 0.78, sharp), fibres);
	// A few threads are thin and bright
	float thin = 1.0 - abs(2.0 * noise(vec3(3.0 * q.x - q.y, q.yz) + 7.9) - 1.0);
	thin = pow(thin, 6.0) * smoothstep(0.35, 0.75, middle) * free * sharp * (1.0 - smoothstep(0.30, 0.90, 6.0 * pace));

	// Dark lanes of cooler gas in front
	float lane = noise(vec3(4.0 * c.x + 0.5 * c.y + 1.5 * gas, c.y, slow) + key.yxz + 17.3);
	lane = 1.0 - 0.6 * smoothstep(0.50, 0.80, lane) * smoothstep(0.0, 0.25, v);
	// How far ahead of the front this is. The front has round billows with creases between them, fibres fray it, and the sides lag behind
	float billow = noise(vec3(mix(5.0, 2.2, wide) * (p.x + 0.4 * way.x), 0.4 * height * (v - climb), 2.0 * slow + 2.0 * climb) + key.xzy + 21.0);
	billow = 1.0 - abs(2.0 * billow - 1.0);
	float ahead = v + ragged * min(0.25 + climb, 1.0) - climb * (1.0 - 0.21 * smoothstep(0.0, 1.0, abs(place) / width))
			+ (0.55 * (0.6 - billow) + mix(0.5, 0.25, wide) * (0.5 - fine)) * min(0.15 + climb, 1.0);
	float crest = smoothstep(-0.50, -0.15, ahead) * (1.0 - smoothstep(-0.10, 0.25, ahead)) * early; // the gas right behind it
	// Late, the gas tears off at the star, thin strands first, and its end gets softer and softer. All of it gets thinner (0.30), so holes open in it
	float torn_off = smoothstep(-0.10 - 0.10 * late, 0.25 + 0.25 * late, tail - gone - 0.35 * (gas - 0.5) - 0.6 * (fibres - 0.5));
	// Every strand has a length of its own, those at the sides are shorter, and each gets thinner on its last third. If all of them filled the
	// zone to its end, the flare would be cut off along a circle
	float empty = 0.9 * max(torn_off, smoothstep(-0.2, 0.4, ahead)); // where no gas has come yet, or where it is gone
	float ends = min(0.78 + 0.75 * tongue - 0.22 * beside * beside + 0.25 * (fibres - 0.5), LONGER);
	float left = 1.0 - smoothstep(-0.6, 0.0, v - ends);
	front -= smoothstep(mix(-0.45, -0.25, wide), mix(0.45, 0.35, wide), ahead) + 0.8 * torn_off + 0.30 * old * old + 0.4 * (1.0 - left)
			+ 0.4 * (1.0 - free) * max(early, cooling); // or squeezed gas would be a smooth lump

	// The rays fade all along their way, each at its own pace. With an end like that of the gas they look like torn flags
	float faded = 1.0 - smoothstep(0.12, 1.0, v / paces);
	left = mix(left, faded, empty);

	// The haze
	float light = 0.20 * exp(-3.5 * side * side) * (1.0 - smoothstep(0.1, 1.0, v)); // a glow around everything
	light += 0.40 * smoothstep(0.0, 1.0, cloud + back - 0.8) * (0.2 + 0.8 * cloud) * (0.5 + 1.2 * bright);
	// Torn wisps everywhere, also far out, where they get fainter and softer. Each lies in a haze of its own
	float torn = mix(bright, 0.40, max(max(0.6 * v, 0.2 * late), torn_off));
	light += (1.3 - 0.6 * v) * smoothstep(0.25, 0.95, cloud) * (0.1 + 0.9 * torn) * torn + 0.22 * smoothstep(0.15, 0.85, cloud);
	// There (empty) is little more than the rays of the corona, only brighter. They fade towards the
	// sides. Late they give way to a haze that drifts away with the cloud, or a bright brush would be left of the flare
	float inside = smoothstep(0.0, 0.6, WIDER - beside + 0.4 * (rays - 0.4) * (1.0 - 0.7 * late));
	light = mix(light, mix(0.5, 0.85, wide) * (0.08 + 0.12 * cloud + 0.40 * mix(rays, 0.10 + 0.80 * cloud, (0.75 + 0.15 * beside) * late))
			* mix(0.45, 1.0, inside) * (1.0 + (0.5 - 0.5 * late) * smoothstep(0.1, 0.5, v)), empty);
	// White gas that is too bright loses all its detail. So large white flares get more of their light from the haze, and less from the gas
	float pale = smoothstep(0.5, 0.9, min(hot.r, min(hot.g, hot.b)));
	light *= 1.0 + 0.90 * pale * wide * strength;

	// The gas that is thrown out
	float jet = 0.40 * smoothstep(0.10, 0.85, gas + front - 1.0)
			+ smoothstep(0.08, 0.70, 0.6 * gas + 0.4 * fibres + front - 1.0) * (0.10 + 3.0 * bright * bright + 0.8 * thin);
	// Knots overtake the rest
	float knots = smoothstep(0.55, 0.90, noise(vec3(5.0 * a.x, 1.5 * a.y - flow, slow) + key.xzy + 41.0));
	jet *= (0.88 + 0.8 * knots * (1.0 - late)) * (1.0 + mix(0.2, 0.4, wide) * max(crest, 0.5 * supply))
			* (1.0 - smoothstep(mix(-0.30, -0.05, wide), mix(0.50, 0.40, wide), ahead));
	// It begins with a white-hot fire at the edge of the star
	float flash = smoothstep(0.0, 0.10, age) * (1.0 - smoothstep(0.12, 0.50, age)) * exp(-v / (0.02 + 0.10 * gas))
			* (1.0 - smoothstep(0.25, 0.85, beside + 0.5 * (lobe - 0.5)));
	jet += 5.0 * flash * (0.1 + 1.5 * bright * bright);
	jet *= pow(1.0 - old * old, 2.5) * (1.0 - (0.40 + 0.25 * smoothstep(0.40, 0.75, v)) * pale * wide);
	light += jet;

	// The rays have no fibres and no lanes
	float share = jet / max(light, 0.001), even = empty * (1.0 - share);
	fine = mix(fine, 0.5, even);
	fibres = mix(fibres, 0.5, even);
	lane = mix(lane, 0.85, even);
	light *= lane;
	// Small stars have the brightest flares in the game, too
	light *= mix(1.0, mix(1.95, 1.6, wide), smoothstep(0.05, 0.25, v)) * mix(1.0, mix(0.75, 0.65, wide), smoothstep(mix(0.6, 0.35, wide), 0.85, v))
			* clamp(pow(850.0 / radius, 0.7), mix(0.9, 0.8, wide), 1.4);
	light *= 1.0 - mix(0.55, mix(0.15, -0.12, wide), smoothstep(0.05, 0.25, v)) * pale;
	light *= 1.0 + 0.3 * smoothstep(0.35, 0.85, v); // what is left out there makes up for the gaps
	// The sides are ragged, too
	float bay = smoothstep(0.30, 0.75, noise(vec3(4.0 * a.x - 0.5 * a.y, 1.5 * a.y, slow) + key.zyx + 11.9)) + 0.2 * (1.0 - cloud);
	bay *= 1.0 - 0.85 * even; // rays would look bitten off
	// While the cloud grows it gets to the sides, and bright rays end there, too. So the sides are softer for as long as there is much light left
	float mid = 4.0 * late * (1.0 - late);
	light *= smoothstep(0.0, 0.25 + 0.10 * mid, WIDER - beside - (0.45 + 0.08 * mid) * bay * smoothstep(0.0, 0.3, v));
	light *= 1.0 - smoothstep(0.45, 0.95, beside + 0.3 * (fibres - 0.5)) * smoothstep(0.15, 0.55, v); // or loose clumps float beside it
	float heat = smoothstep(0.7, 5.0, light * left) * (0.6 + 0.8 * fine) + 0.4 * crest * share * fibres * fibres + flash;
	// The brightest gas has fibres and lanes, too
	light = (1.0 - exp(-light)) * (0.6 + 0.4 * lane) * (0.56 - 0.16 * pale + (0.34 + 0.05 * pale) * smoothstep(0.20, 0.80, fine)
			+ (0.32 + 0.10 * pale) * smoothstep(0.20, 0.75, fibres));
	// Soft sheets are so dense while they climb that they would be flat patches without strands in them
	float relief = mix(1.0, smoothstep(0.38, 0.62, strands), early * share * (1.0 - 0.8 * sharp));
	light = min(light, 1.0) * mix(0.75, 1.0, relief) * left;
	// The haze comes slowly, the gas is bright as soon as it comes. It gets redder as it cools, thin gas first. From the moment the flare turns, the
	// haze ebbs without a halt until the very end, first at the star, last at the corners, which are dark enough. It must not get darker than the
	// game's flare, because the harm lasts as long
	float ebb = 1.0 - pow(old, 1.75 + 1.5 * pale * (1.0 - smoothstep(0.05, 0.45, v)) + v * (1.0 + 1.3 * v * v + 4.0 * beside * beside));
	float haze = age < 1.0 ? 1.2 * strength / (strength + 0.2) * mix(0.6, 1.0, smoothstep(0.1, 0.8, age)) : ebb * (1.0 - 0.4 * late);
	heat = min(heat, 1.0) * mix(0.15, 1.0, relief) * (1.0 - 0.7 * late) - 1.2 * late * (1.0 - even) * (1.0 - bright);
	// Its radiation is there long before the gas, so rays grow from the star outwards and get brighter during the first tenth of the rise (3 to 10 s, a
	// fifth or 2 to 4 s for small flares). Large flares do harm for up to 40 seconds before their gas has reached the end, and only this light warns of
	// it. Full brightness within a second looked like a lamp that is switched on
	float lit = pow(smoothstep(0.0, 1.0, mix(5.0, 16.0, wide) * age - 0.6 * v), mix(0.8, 0.5, wide));
	haze = mix(haze, max(haze, (1.0 - 0.26 * pale) * ebb), lit * empty);
	return vec2(light * mix(haze, smoothstep(0.0, 0.10, age), share), heat);
}

void main() {
	float r = length(pos), h = max(r - radius, 0.0);
	vec2 dir = pos / r;
	if (r > limits.x) discard;
	float rays = threads(dir, h);
	float light = calm((h - 50.0) / (end - radius - 50.0)) * (0.35 + 1.3 * rays);
	vec3 color = tint;

	// No seam from the angle, that would be on the other side of the star
	float angle = atan(arc.x * dir.y - arc.y * dir.x, dot(dir, arc.xy));
	if (abs(angle) < WIDER * arc.z && r < radius + LONGER * (reach - radius)) {
		vec2 own = flare(angle, h, r, rays) * vec2(1.0 - light, 1.0);
		light += own.x;
		vec3 gas = mix(pow(hot, vec3(1.1 - 0.5 * min(own.y, 0.0))), pow(hot, vec3(0.45)), max(own.y, 0.0));
		color = mix(tint, gas, own.x / max(light, 0.001));
	}
	light *= smoothstep(0.0, max(70.0, limits.x - limits.y), limits.x - r) * alpha;
	if (light < 0.002) discard;
	gl_FragColor = vec4(color, clamp(light + dither(), 0.0, 1.0));
}
