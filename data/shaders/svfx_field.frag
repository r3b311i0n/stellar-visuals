// Magnetic fields of planets and stars. A planet's field consists of fine lines, which the wind of the star presses together on its side and
// draws out behind the planet. Around stars lie ropes of gas. Storms show by movement: they throw the lines about, in colours of their own.
// All movements close after one loop. FieldRing puts this behind svfx_common.frag. pos is the place, in units from the middle.
// tools/check_fields.py measures the light.

uniform float body;  // radius of the planet, 0 around stars
uniform float inner; // radius where the game's ring begins, in units
uniform float thick; // its width
uniform float pixel; // units per pixel
uniform float turn;  // 0 to 1, one loop of all movements
uniform vec3 pole;   // direction of the magnetic north pole. x to the right, y up, z towards the viewer
uniform vec3 east;   // a direction at right angles to it, fixed on the ground
uniform vec2 sun;    // direction of the star, or 0
uniform float tangle; // 1 on ice giants, whose fields have several poles
uniform vec4 base;   // the field's own colour, and how strong its haze is
uniform vec3 low;    // colours of its brightest places
uniform vec3 high;
uniform vec3 arc;    // direction of the storm, and half its width in radians. 0 if there is none
uniform float age;   // of the storm. It rises from 0 to 1, when it is at its strongest, and goes away again until 2
uniform vec4 blaze[8]; // its colours, from one end to the other
uniform vec3 fleets[8]; // where fleets move through the field, in units from the middle, and how much of that shows, 0 to 1
uniform int crowd;      // how many there are

uniform sampler2D grain; // random numbers, see FieldRing.grain

const float TAU = 6.2831853;

// Smooth noise from 0 to 1. One look finds the random numbers at all four corners of a cell. They are blended here, because the graphics card
// only does that in 256 steps, which shows as dots on the strands
float cell(vec2 i, vec2 f, float layer) {
	vec4 four = texture2D(grain, (i + 0.5 + layer * vec2(37.0, 17.0)) / 256.0);
	vec2 two = mix(four.rb, four.ga, f.x);
	return mix(two.x, two.y, f.y);
}

// key chooses one of many
float look(vec2 p, float key) {
	vec2 i = floor(p), f = p - i;
	return cell(i, f * f * (3.0 - 2.0 * f), key);
}

// The same with three directions
float look3(vec3 p) {
	vec3 i = floor(p), f = p - i;
	f = f * f * (3.0 - 2.0 * f);
	return mix(cell(i.xy, f.xy, i.z), cell(i.xy, f.xy, i.z + 1.0), f.z);
}

// This one repeats after so many cells of z
float look3(vec3 p, float rounds) {
	vec3 i = floor(p), f = p - i;
	f = f * f * (3.0 - 2.0 * f);
	return mix(cell(i.xy, f.xy, floor(mod(i.z + 0.5, rounds))), cell(i.xy, f.xy, floor(mod(i.z + 1.5, rounds))), f.z);
}

// The light of the game's strip across the ring, from 0 at its inner to 1 at its outer edge
float calm(float u) {
	return 1.03 * smoothstep(0.038, 0.268, u) * exp(-pow(max(u - 0.153, 0.0) / 0.37, 2.381));
}

// The same in a storm, where the game's strip flaps to and fro. It lights up to the inner edge and farther out
float stormy(float u) {
	return 0.56 * smoothstep(-0.04, 0.20, u) * smoothstep(0.0, 0.03, u) * exp(-pow(max(u - 0.15, 0.0) / 0.60, 2.0));
}

// The storm's colour at this place between its ends, -1 to 1
vec4 hue(float beside) {
	float at = clamp(3.5 * beside + 3.5, 0.0, 7.0);
	vec4 color = blaze[0];
	for (int i = 1; i < 8; i++) color = mix(color, blaze[i], clamp(at - float(i) + 1.0, 0.0, 1.0));
	return color;
}

// 1 for storms up to 15 degrees wide, 0 from 35 on. Small ones have to be brighter to stand out
float narrow() {
	return clamp((0.61 - 2.0 * arc.z) / 0.35, 0.0, 1.0);
}

// A place in the storm: x how much of its light is there, 0 to 1, y the crest of the surge, z between its ends, -1 to 1.
// n is a noise that is the same along each line, so every line ends somewhere else. On planets the surge runs from outside down to the poles,
// around stars from the middle to both ends. A weak light is there from the first moment, because fleets are hidden from then on
vec3 burst(vec2 dir, float u, float n) {
	if (arc.z <= 0.0) return vec3(0.0);
	float angle = atan(arc.x * dir.y - arc.y * dir.x, dot(dir, arc.xy)), beside = angle / arc.z;
	if (abs(beside) >= 1.0) return vec3(0.0);
	float unit = 1.0 / (inner + 0.27 * thick);
	float ends = min(0.48 * arc.z, 100.0 * unit), ragged = min(mix(0.40, 0.22, narrow()) * arc.z, 150.0 * unit);
	float taper = smoothstep(0.35, 1.0, u) + 0.6 - 0.6 * smoothstep(0.0, 0.15, u);
	float late = ragged * (clamp(1.3 - 1.8 * n, 0.0, 1.0) + 0.6 * taper * narrow());
	float full = smoothstep(late, late + ends, (1.0 - abs(beside)) * arc.z);
	float strength = age < 1.0 ? age : 2.0 - age;
	float way = body > 0.0 ? 1.0 - u + 0.45 * (n - 0.5) : 0.8 * abs(beside) + 1.0 * (n - 0.35), front = 1.5 * smoothstep(0.02, 0.70, age) - 0.15;
	float soft = body > 0.0 ? 0.12 : 0.35, ahead = (front - way - 0.04) / (body > 0.0 ? 0.11 : 0.22);
	float passed = smoothstep(-0.10, soft, front - way), crest = exp(-ahead * ahead) * (1.0 - smoothstep(0.5, 0.9, age)) * (body > 0.0 ? 1.0 : 0.5 * smoothstep(0.1, 0.5, front));
	float glow = 0.38 * sqrt(strength), rise = age < 1.0 ? mix(0.75, 1.0, age) : strength;
	return vec3(full * mix(glow, rise, passed), full * crest * smoothstep(0.0, 0.1, age), beside);
}

// How strong the calm field of this body is, compared with most others
float usual() {
	return base.a / 0.41;
}

// Fields that are bright already, as the teal one of Unknown Skies, get more of an even haze, so that they stay as bright as in the game
float even() {
	return mix(0.55, 0.84, smoothstep(0.18, 0.28, max(base.r, max(base.g, base.b)) * base.a));
}

// The light on the screen: soft towards white, so that colours don't clip
vec4 shown(vec3 light) {
	float most = max(light.r, max(light.g, light.b));
	if (most * alpha < 0.002) discard;
	light *= (1.0 - exp(-most)) / most * alpha;
	return vec4(max(light + dither(), 0.0), 1.0);
}

// A moving fleet pushes the lines around it aside. x and y how far, z how much more light they give there
vec3 wake() {
	vec3 sum = vec3(0.0);
	for (int i = 0; i < 8; i++) {
		if (i >= crowd) break;
		vec2 away = pos - fleets[i].xy;
		float near = fleets[i].z * exp(-dot(away, away) / 8100.0);
		sum += vec3(30.0 * away / (length(away) + 25.0), 0.9) * near;
	}
	return sum;
}

// The field of a planet: a tilted main part beside the middle, and several smaller poles near the surface.
// x is the same all along one line, y how close the busy poles are. spots and tall say how strong the small ones are and how far they reach
vec2 lines(vec2 p, vec3 north, float spots, float tall) {
	float h = fract(seed * 7.31) * TAU;
	vec3 off = 0.22 * (cos(h) * east + sin(h) * north) + 0.10 * pole;
	vec2 d = p - off.xy, m = pole.xy;
	vec2 sum = vec2((m.x * d.y - m.y * d.x) / max(dot(d, d), 0.06), 0.0);
	for (int i = 0; i < 7; i++) {
		float id = float(i);
		vec3 dice = fract(hash(vec3(id, 5.0, seed * 97.0)) * vec3(1.0, 53.0, 711.0)), more = fract(hash(vec3(id, 9.0, seed * 97.0)) * vec3(1.0, 53.0, 711.0));
		float z = 1.7 * dice.x - 0.85, a = TAU * dice.y, s = sqrt(1.0 - z * z), b = TAU * more.x;
		vec3 up = s * cos(a) * east + s * sin(a) * north + z * pole;
		vec3 along = cross(up, normalize(cos(b) * east + sin(b) * north + 0.6 * pole)); // lies on the ground
		d = p - 0.86 * up.xy;
		float q = dot(d, d), wide = (0.10 + 0.35 * more.y) * tall;
		m = along.xy * (0.35 + 0.65 * more.z) * (1.0 - 0.8 * up.z * up.z) * spots;
		sum.x += (m.x * d.y - m.y * d.x) / (q + 0.03) * wide / (wide + q);
		sum.y += exp(-q / ((0.12 + 1.1 * more.y * more.y) * tall)) * more.z * (1.0 - 0.8 * up.z * up.z);
	}
	return sum;
}

// Bends space so that no line is a clean curve. Closes after one loop
vec2 bent(vec2 p, float r1, float key, float how, float rough) {
	float grow = smoothstep(0.95, 1.7, r1);
	float beat = 12.0 * turn + dot(p, vec2(0.45, 0.30)); // own to every place, because noise stands still for a moment at each whole number
	vec2 big = vec2(look3(vec3(p * 1.6 + key, beat), 12.0), look3(vec3(p * 1.6 + key + 31.0, beat + 3.5), 12.0)) - 0.5;
	vec2 small = vec2(look3(vec3(p * 5.5 + key + 60.0, 2.0 * beat), 24.0), look3(vec3(p * 5.5 + key + 91.0, 2.0 * beat + 0.5), 24.0)) - 0.5;
	return p + how * 0.55 * big * (0.3 + grow) + rough * 0.13 * small * (0.9 + 0.5 * grow);
}

// How much a storm stirs the field here, 0 to 1. Nothing at the ends of its arc, so that lines stay whole there
float stir(vec2 dir) {
	if (arc.z <= 0.0) return 0.0;
	float beside = abs(atan(arc.x * dir.y - arc.y * dir.x, dot(dir, arc.xy))) / arc.z, strength = age < 1.0 ? age : 2.0 - age;
	return smoothstep(0.0, 0.55, 1.0 - beside) * sqrt(max(strength, 0.0));
}

// Noise that changes with time and closes after a loop, because time goes around in a circle. x repeats after so many rounds, speed is cells per loop
float drift(float x, float rounds, vec2 key, float speed) {
	return look3(vec3(key + 40.0 + speed / TAU * vec2(cos(TAU * turn), sin(TAU * turn)), x), rounds);
}

// Single strands where x is near a whole number, each with a strength and thickness of its own. slope is how much x changes from pixel to pixel
float strands(float x, float slope, float key, float gaps, float most) {
	float sum = 0.0, i = floor(x), room = smoothstep(5.0, 13.0, 1.0 / slope); // fades out before it gets finer than the pixels
	if (room <= 0.0) return 0.0;
	for (int k = -1; k <= 1; k++) {
		float id = i + float(k);
		vec3 dice = fract(hash(vec3(id + 300.0, key, seed * 97.0)) * vec3(1.0, 53.0, 711.0));
		float d = abs(x - id - 0.15 - 0.7 * dice.x) / slope * pixel, w = max(most * (0.35 + 0.65 * dice.y), 0.75 * pixel); // in units
		float strong = 0.12 + 1.1 * dice.z * dice.z * dice.z;
		sum += strong * (exp(-d * d / (w * w)) * min(1.0, most * 0.8 / w) + 0.10 * exp(-d * d / (45.0 * w * w))) * smoothstep(0.14 + 0.34 * dice.x, 0.52 + 0.30 * dice.x, gaps);
	}
	return sum * room;
}

// Fine, broken strands along the lines. x their light, y a little gas between them, z a noise that is the same along each line
vec3 threads(float line, vec2 q, float key, float s) {
	float at = sign(line) * pow(abs(line) + 1e-4, 0.62), slope = max(length(vec2(dFdx(at), dFdy(at))), 1e-5);
	float gaps = 0.55 * look3(vec3(q * 1.7 + 20.0 + key, 24.0 * turn + 0.6 * q.x), 24.0) + 0.45 * look3(vec3(q * 4.3 + 70.0 + key, 36.0 * turn + 0.9 * q.y), 36.0);
	gaps = clamp(1.7 * gaps - 0.25 + 0.25 * s, 0.0, 1.0);
	float a = look(vec2(at * 6.0 + 60.0, 0.5), key), light = strands(at * 11.0, 11.0 * slope, 3.0, gaps, 2.4 + 1.6 * s) + 0.65 * strands(at * 27.0 + 0.4, 27.0 * slope, 8.0, gaps, 1.5 + 0.8 * s);
	return vec3(light, a * gaps, mix(0.5, look(vec2(at * 20.0 + 90.0, 0.5), key), smoothstep(3.5, 9.0, 1.0 / (20.0 * slope))));
}

// A storm throws the lines about: q moves with fast, wide sweeps. Stronger or finer ones would fold space, and lines would close into small rings
vec2 lashed(vec2 q, float r1, float s, float key) {
	if (s <= 0.0) return q;
	float beat = 84.0 * turn - 1.1 * r1, fast = 132.0 * turn - 2.0 * r1; // the sweeps run outwards, and never stand still everywhere at once
	vec2 way = vec2(look3(vec3(q * 1.35 + key, beat), 84.0), look3(vec3(q * 1.35 + key + 31.0, beat + 0.5), 84.0)) - 0.5;
	vec2 quick = vec2(look3(vec3(q * 5.0 + key + 60.0, fast), 132.0), look3(vec3(q * 5.0 + key + 91.0, fast + 0.5), 132.0)) - 0.5;
	return q + s * smoothstep(1.0, 1.5, r1) * (0.70 * way + 0.06 * quick);
}

// The game's own width: full light close to the planet, then as its strip gets fainter
float width(float u) {
	return min(1.0, 1.06 * exp(-pow(max(u - 0.153, 0.0) / 0.37, 2.381)));
}

// The calm field or the storm. gasy is the light of the strands without its colour
vec3 blend(vec3 light, float gasy, float n, float u, vec2 dir) {
	vec3 violet = base.rgb / max(base.b, max(base.r, base.g)), storm = burst(dir, u, n);
	vec3 calmly = mix(light, violet * dot(light, vec3(0.45)), 0.40) * usual() + base.rgb * base.a * even() * calm(u);
	vec4 color = hue(storm.z);
	vec3 wild = color.rgb * color.a * ((0.06 + 0.42 * smoothstep(0.35, 0.75, n)) * stormy(u) + 4.0 * gasy) * (1.0 + 0.7 * storm.y) * (1.10 + 0.35 * narrow());
	return mix(calmly, wild, storm.x);
}

// Fine lines in the wind of the star: pressed together towards it, drawn out behind the planet, with two faint belts close to the planet
vec3 planet(vec2 p, float r, float u, vec2 dir) {
	float r1 = length(p), span = (inner + thick) / body - 1.0, key = floor(seed * 200.0), s = stir(dir), over = 1.0 - smoothstep(0.93, 1.01, r1);
	float day = dot(p, sun) / max(r1, 0.001);
	vec3 north = cross(pole, east);
	vec3 moved = wake();
	vec2 q = lashed(bent(p, r1, key, 0.34, 0.34), r1, s, key) - moved.xy / body;
	// The wind only changes heights above the ground, or the small poles would get out into the tail
	float r2 = max(length(q), 0.001), to = dot(q, sun) / r2;
	float lift = r2 > 1.0 ? 1.0 + 0.65 * smoothstep(0.0, 0.9, to) - 0.52 * smoothstep(0.1, -0.9, to) : 0.4;
	vec2 f = lines(q / r2 * (1.0 + lift * (r2 - 1.0)), north, mix(0.45, 1.2, tangle), mix(1.0, 1.8, tangle));
	vec3 t = threads(f.x, q, key, s);
	// Belts around the magnetic equator, torn
	float mu = dot(q, pole.xy) / r2, out_ = (r2 / max(1.0 - mu * mu, 0.02) - 1.0) / span;
	float gas_ = 0.55 * look3(vec3(out_ * 11.0 + 20.0 + key, mu * 3.0 + dot(q, vec2(0.9, 0.7)) + 50.0, 48.0 * turn), 48.0) + 0.45 * look3(vec3(out_ * 34.0 + 80.0 + key, mu * 4.0 + 20.0, 72.0 * turn), 72.0);
	float belts = (exp(-pow((out_ - 0.13) / 0.055, 2.0) - pow(mu / 0.50, 2.0)) + 0.7 * exp(-pow((out_ - 0.32) / 0.08, 2.0) - pow(mu / 0.62, 2.0))) * pow(smoothstep(0.32, 0.78, gas_), 1.5);
	// Where the wind meets the field, a thin torn layer
	float shred = 0.6 * look3(vec3(q * 3.2 + 110.0 + key, 48.0 * turn + q.x), 48.0) + 0.4 * look(q * 11.0 + 140.0, key);
	float edge = r1 - 1.0 - span * (0.30 + 0.20 * (1.0 - day) + 0.10 * (shred - 0.5)), bow = exp(-edge * edge / (0.0045 * span * span)) * smoothstep(-0.1, 0.7, day);
	float raw = (t.x * mix(0.80, 1.05, smoothstep(0.2, -0.6, day)) * (1.0 + 0.5 * tangle * f.y) + 0.12 * t.y + 0.42 * belts * (1.0 - 0.6 * tangle) + bow * (0.05 + 0.55 * t.x + 0.30 * smoothstep(0.4, 0.8, shred))) * (1.0 - over) * (1.0 + moved.z), here = raw * width(u);
	here /= 1.0 + 0.35 * here;
	// A storm hides fleets out to the end of the ring, so its strands reach farther out
	float gasy = raw * mix(width(u), stormy(u) / 0.56, s);
	gasy /= 1.0 + 0.35 * gasy;
	float mixing = clamp(0.35 - 0.35 * day + 0.8 * u + 0.7 * (look(q * 2.0 + 15.0, key) - 0.5), 0.0, 1.0);
	return blend(here * mix(low, high, mixing) * 0.50, gasy, t.z, u, dir);
}

// The strands of rope j at one place. v is the way from its middle, in units of wide. a and a0 are where along the orbit, with and without its turning.
// torn has two tears, each as half its length and the way from its middle. gone is below 0 for the rope itself. From 0 to 1 it is the piece that has
// been torn out: it has just what the rope lacks, and falls apart
float frayed(int j, float v, float wide, float a, float a0, float n, float around, float key, float s, float slope, float wander, vec4 torn, float gone) {
	float f = float(j), sum = 0.0, pitch = floor(around / (430.0 + 90.0 * f) + 0.5), twist = TAU * (a * pitch + (j == 1 ? -9.0 : 7.0) * turn + 1.1 * wander);
	for (int k = 0; k < 5; k++) {
		float id = float(k) + f * 7.0, own = hash(vec3(id, 15.0, seed * 97.0)), size = hash(vec3(id, 9.0, seed * 97.0));
		// Each strand tears at another place, and its ends get thin
		float end = mix(1.0, smoothstep(0.0, 0.40, torn.y - torn.x * (0.35 + 0.75 * own)), smoothstep(0.0, 0.25, torn.x)) * mix(1.0, smoothstep(0.0, 0.40, torn.w - torn.z * (0.35 + 0.75 * own)), smoothstep(0.0, 0.25, torn.z));
		if (gone >= 0.0) end = 1.0 - end;
		if (end < 0.004) continue;
		float stray = drift(a * n * 3.0, n * 3.0, vec2(key + id * 5.3, 61.0), 24.0), wild_ = s > 0.0 ? drift(a0 * n * 4.0, n * 4.0, vec2(key + id * 4.1, 33.0), 70.0) : 0.5;
		float phase = (k < 4 ? twist : TAU * a * floor(0.4 * pitch)) + TAU * (float(k) + 0.9 * own) / 5.0 + 3.4 * (stray - 0.5) + 3.6 * s * (wild_ - 0.5);
		float tall = 0.35 + stray, wave = sin(phase), steep = cos(phase) * TAU * pitch / around * wide * tall + slope;
		float off = (v - tall * (wave < 0.0 ? wave * (1.0 - 0.45 * s) : wave) - 0.5 * (own - 0.5)) * wide / sqrt(1.0 + steep * steep);
		if (abs(off) > 32.0) continue;
		if (gone >= 0.0) {
			// Shreds go out one after another, first at the ends
			float shred = drift(a * n * 41.0, n * 41.0, vec2(key + id * 2.3, 120.0), 50.0), front = 1.45 * pow(gone, 2.3) - 0.20 + 0.25 * gone * torn.y;
			end *= smoothstep(front - 0.10, front + 0.14, 0.20 + 0.75 * shred);
		}
		float gasy = 0.62 * drift(a * n * 6.0, n * 6.0, vec2(key + id * 3.7, 75.0), 24.0) + 0.38 * drift(a * n * 23.0, n * 23.0, vec2(key + id * 7.9, 90.0), 40.0);
		float w = max(mix(1.4, 4.6, size) * (0.55 + 1.3 * stray * gasy), 0.8 * pixel), shine = 0.40 + 0.60 * (0.5 + 0.5 * cos(phase));
		float broken = 0.02 + 2.3 * pow(smoothstep(0.38 - 0.08 * s, 0.78 - 0.10 * s, gasy), 1.4);
		broken *= end;
		w = max(w * (0.35 + 0.65 * end) * mix(1.0, 0.48, smoothstep(0.0, 0.35, gone)), 0.8 * pixel);
		sum += (exp(-off * off / (w * w)) * min(1.0, 4.0 / w) + 0.10 * exp(-off * off / (30.0 * w))) * shine * broken;
	}
	return sum;
}

// How steep the side of an arch is. z is the way from its top, in half widths
float flank(float z) {
	return 2.3 * pow(z, 1.3) * exp(-pow(z, 2.3));
}

// Ropes: frayed strands of gas, loosely twisted. They hold on to their orbit on the inner side, so a storm can only throw them outwards:
// waves run along them and arches rise. At the height of a storm arches tear open and their ends whip outwards.
// The piece in between is flung out, rolls up and falls apart, as the plasmoids of real eruptions do
vec3 belt(float r, float u, vec2 dir) {
	float a0 = atan(dir.y, dir.x) / TAU + 0.5, a = fract(a0 + turn), radius = inner + 0.3 * thick, around = TAU * radius;
	float n = floor(around / 900.0 + 0.5), key = floor(seed * 200.0), reach = arc.z * radius;
	float strength = age < 1.0 ? age : 2.0 - age, s = stir(dir) * min(1.0, reach / 170.0);
	float x0 = arc.z > 0.0 ? atan(arc.x * dir.y - arc.y * dir.x, dot(dir, arc.xy)) * radius : 1e6; // way from the middle of the storm, in units
	float up = u * thick + thick * (0.050 * (drift(a * n * 11.0, n * 11.0, vec2(key, u * 3.0), 24.0) - 0.5) + 0.018 * (drift(a * n * 34.0, n * 34.0, vec2(key + 9.0, u * 9.0), 40.0) - 0.5));
	float m1 = floor(around / 640.0 + 0.5), m2 = floor(around / 290.0 + 0.5), light = 0.0;
	vec3 middle, wander, wideness, gaps[2], away[2];
	vec4 lift = vec4(0.0), life = vec4(0.0), half_ = vec4(1.0), tall = vec4(0.0), breaks = vec4(0.0), x = vec4(1e6), roll = vec4(0.0), tip = vec4(0.0);
	gaps[0] = gaps[1] = vec3(0.0);
	away[0] = away[1] = vec3(9.0);

	for (int j = 0; j < 3; j++) {
		float f = float(j), k0 = key + f * 11.0, free = 0.12 + 0.44 * f; // the outermost rope has the most freedom
		float bend = drift(a * n, n, vec2(k0, 3.0), 24.0), bend2 = drift(a * n * 3.0, n * 3.0, vec2(k0, 17.0), 24.0), loose = drift(a * n * 2.0, n * 2.0, vec2(k0, 31.0), 24.0);
		float at = 0.31 + 0.11 * (f - 1.0) + 0.28 * (bend - 0.5) + 0.08 * (bend2 - 0.5);
		float lash = drift(a0 * n * 3.0, n * 3.0, vec2(k0, 47.0), 80.0);
		// Only ever outwards
		at += s * free * (0.045 * (1.0 + sin(TAU * (a0 * m1 - (52.0 + 9.0 * f) * turn + 0.31 * f))) + 0.014 * (1.0 + sin(TAU * (a0 * m2 + (84.0 + 13.0 * f) * turn + 0.17 * f))) + 0.42 * max(lash - 0.40, 0.0));
		middle[j] = at * thick;
		wander[j] = bend2;
		wideness[j] = thick * mix(0.030, 0.125, smoothstep(0.25, 0.75, loose)) * (1.0 + 0.35 * s);
	}

	// Arches, two at any time for each of the outer ropes. Each lives for 5 to 7 seconds, then another one rises elsewhere
	if (s > 0.0 || abs(x0) < reach) {
		for (int i = 0; i < 4; i++) {
			float id = float(i), rounds = 34.0 + 4.0 * id, t = turn * rounds + 0.37 * id + seed, one = floor(mod(floor(t) + 0.5, rounds));
			vec3 dice = fract(hash(vec3(one, id + 20.0, seed * 97.0)) * vec3(1.0, 53.0, 711.0));
			int j = i < 2 ? i + 1 : i - 1;
			life[i] = fract(t);
			x[i] = x0 - (1.3 * dice.x - 0.65) * reach;
			half_[i] = min(mix(60.0, 135.0, dice.y), 0.42 * reach);
			tall[i] = thick * mix(0.10, 0.36, dice.z) * (0.50 + 0.25 * float(j)) * strength * min(1.0, reach / 150.0);
			breaks[i] = smoothstep(0.65, 0.90, strength) * smoothstep(0.30, 0.50, dice.z);
			roll[i] = mix(3.4, 5.6, fract(dice.x * 17.0));
			tip[i] = 1.3 * (fract(dice.y * 23.0) - 0.5);
			float z = abs(x[i]) / half_[i], heal = smoothstep(0.80, 1.0, life[i]), snap = smoothstep(0.42, 0.50, life[i]) * breaks[i];
			float back = mix(smoothstep(0.50, 1.0, life[i]), smoothstep(0.62, 0.95, life[i]), breaks[i]);
			// It snaps at once, then the loose ends draw back
			float gap = snap * (0.80 + 0.20 * smoothstep(0.48, 0.66, life[i])) * (1.0 - heal);
			lift[i] = tall[i] * smoothstep(0.0, 0.42, life[i]) * (1.0 - back) * (exp(-pow(z, 2.3)) + 0.55 * smoothstep(0.46, 0.62, life[i]) * breaks[i] * exp(-pow((z - gap) / 0.30, 2.0)));
			middle[j] += lift[i];
			gaps[i / 2][j] = gap;
			away[i / 2][j] = z;
		}
	}

	// Fleets push them aside, inwards only a little
	vec3 moved = vec3(0.0);
	for (int i = 0; i < 8; i++) {
		if (i >= crowd) break;
		vec2 away = pos - fleets[i].xy;
		float beside = dot(away, vec2(-dir.y, dir.x)), near = fleets[i].z * exp(-beside * beside / 8100.0);
		vec3 gap = (middle - (length(fleets[i].xy) - inner)) / 55.0;
		moved += near * 62.0 * gap * exp(-gap * gap);
	}
	middle += mix(0.35 * moved, moved, step(0.0, moved));

	// How steep each rope is here, for an even thickness
	vec2 side = vec2(-dir.y, dir.x);
	vec3 slopes = clamp((dFdx(middle) * side.x + dFdy(middle) * side.y) / pixel, -4.0, 4.0);
	for (int j = 0; j < 3; j++) {
		float f = float(j), wide = wideness[j], v = (up - middle[j]) / wide;
		if (abs(v) > 2.2) continue;
		light += frayed(j, v, wide, a, a0, n, around, key, s, slopes[j], wander[j], vec4(gaps[0][j], away[0][j], gaps[1][j], away[1][j]), -1.0);
		light += 0.10 * exp(-0.9 * v * v) * (1.0 - smoothstep(-0.2, 0.2, max(gaps[0][j] - away[0][j], gaps[1][j] - away[1][j])));
	}

	// Pieces that have been torn out. Each is a curve of two halves, which first lies on its arch and then rolls up
	vec2 flung = vec2(0.0);
	for (int i = 0; i < 4; i++) {
		int j = i < 2 ? i + 1 : i - 1;
		float gone = (life[i] - 0.44) / 0.56, torn = 0.80 * smoothstep(0.42, 0.50, life[i]) * breaks[i], h = half_[i];
		if (torn <= 0.0 || abs(x[i]) > 1.5 * h + 60.0) continue;
		gone = clamp(gone, 0.0, 1.0);
		// Off at full speed, then slower. It stays inside the field
		float start = thick * (0.36 + 0.11 * (float(j) - 1.0)), fled = max(min(0.30 * thick, 0.80 * thick - start - tall[i]), 0.06 * thick) * (1.0 - pow(1.0 - gone, 3.2));
		float curl = smoothstep(0.0, 0.42, gone), ground = mix(middle[j] - lift[i], start, smoothstep(0.0, 0.5, gone));
		vec2 p = vec2(x[i], up - ground - fled - tall[i]);
		if (p.y > 90.0 || p.y < -tall[i] - fled - 60.0) continue;
		// Thin wisps trail behind it
		for (int k = 0; k < 3; k++) {
			float own = hash(vec3(float(i) * 3.0 + float(k), 3.0, floor(roll[i] * 90.0))), along = clamp((p.y + tall[i] + fled) / (tall[i] + fled), 0.0, 1.0);
			float sway = look(vec2(p.y / 30.0 + own * 90.0 - 2.0 * gone, own * 40.0), key) - 0.5, off = x[i] - (own - 0.5) * 1.7 * h * mix(1.0, 0.35, along) - 46.0 * sway * along - 0.9 * tip[i] * 40.0 * along;
			float w = max(1.6, 0.8 * pixel);
			flung += vec2(1.0, gone) * 0.75 * own * own * exp(-off * off / (w * w)) * smoothstep(0.55 * own + 0.4 * gone, 0.75 + 0.25 * gone, along) * (1.0 - smoothstep(0.80, 1.0, along)) * torn / 0.80 * smoothstep(0.0, 0.15, gone) * (1.0 - gone) * (1.0 - gone);
		}
		vec2 pivot = vec2(0.0, -0.40 * h);
		if (gone > 0.97 || length(p - pivot) > mix(1.25 * h + 50.0, 0.80 * h + 25.0, curl)) continue;
		float spin = tip[i] * curl * (0.6 + 0.8 * gone), c = cos(spin), si = sin(spin);
		p = pivot + mat2(c, -si, si, c) * (p - pivot);
		// Dented and stretched, so that it is no clean circle
		vec2 dent = vec2(look3(vec3(p / 46.0 + roll[i] * 31.0, 1.6 * gone + 4.0)), look3(vec3(p / 46.0 + roll[i] * 31.0 + 40.0, 1.6 * gone + 4.0))) - 0.5, dent2 = vec2(look(p / 17.0 + roll[i] * 57.0, key), look(p / 17.0 + roll[i] * 57.0 + 30.0, key)) - 0.5;
		p += curl * h / 120.0 * (34.0 * dent + 9.0 * dent2) + curl * 0.35 * tip[i] * vec2(p.y, p.x);
		float wide = mix(wideness[j], 0.105 * h, smoothstep(0.0, 0.40, gone));
		for (int mirror = 0; mirror < 2; mirror++) {
			float way = mirror == 0 ? 1.0 : -1.0, reach_ = 0.28 * h, near = 1e9, outside = 0.0, from = 0.0, src = 0.0;
			vec2 q = vec2(way * p.x, p.y), at = vec2(0.0);
			float total = roll[i] * (mirror == 0 ? 1.0 : 0.62 + 0.3 * fract(roll[i] * 7.0)) * (0.75 + 0.45 * gone);
			float turned = 0.0, tight = mix(1.0, 0.60, curl);
			for (int m = 0; m < 6; m++) {
				// Arcs of circles, so that it has no corners. First the shape of the arch, then the roll
				float z = src / h, on = reach_ / sqrt(1.0 + pow(tall[i] / h * flank(z), 2.0));
				z = (src + on) / h;
				float next = mix(-atan(tall[i] / h * flank(z)), -total * pow((float(m) + 1.0) / 6.0, 1.3), curl);
				float len = reach_ * tight, bow = (next - turned) / len;
				bow = abs(bow) < 1e-4 ? 1e-4 : bow;
				vec2 first = -vec2(-sin(turned), cos(turned)) / bow, d = q - (at - first);
				float t = clamp(atan(first.x * d.y - first.y * d.x, dot(first, d)) / bow, m == 0 ? -40.0 : 0.0, len), c1 = cos(t * bow), s1 = sin(t * bow);
				float far = length(d - vec2(c1 * first.x - s1 * first.y, s1 * first.x + c1 * first.y));
				if (far < near) {
					near = far;
					outside = (1.0 / abs(bow) - length(d)) * bow < 0.0 ? -1.0 : 1.0;
					from = src + on * t / len;
				}
				c1 = cos(len * bow);
				s1 = sin(len * bow);
				at += vec2(c1 * first.x - s1 * first.y, s1 * first.x + c1 * first.y) - first;
				turned = next;
				src += on;
			}
			// The other half takes over beyond the middle
			if (from < 0.0 || from > (1.1 * torn + 0.4) * h || near > 1.6 * wide + 10.0) continue;
			float along = way * from - x[i], a1 = a + along / around;
			flung += vec2(1.0, gone) * (1.0 + 0.5 * curl) * frayed(j, outside * near / wide, wide, a1, a0 + along / around, n, around, key, s * (1.0 - curl), 0.0, wander[j], vec4(torn, from / h, 0.0, 9.0), gone);
		}
	}
	light += flung.x;
	float before = light;
	light *= smoothstep(0.0, 0.07, u) * (1.0 + wake().z);
	light /= 1.0 + 0.16 * light;
	vec3 violet = base.rgb / max(base.b, max(base.r, base.g)), color = mix(mix(low, high, clamp(0.2 + 1.3 * u, 0.0, 1.0)), violet * 0.9, 0.40);
	vec3 calmly = color * light * 0.125 * usual() + base.rgb * base.a * (even() - 0.05) * calm(u);
	float haze = 0.6 * drift(a * n * 3.0, n * 3.0, vec2(key, u * 2.5 + 5.0), 24.0) + 0.4 * drift(a * n * 9.0, n * 9.0, vec2(key, u * 6.0 + 25.0), 40.0);
	vec3 storm = burst(dir, u, clamp(2.2 * haze - 0.6, 0.0, 1.0));
	vec4 own = hue(storm.z);
	// Pieces cool down on their way: darker, and back to the colour of the calm field
	float cold = flung.y * flung.y / max(flung.x * before, 0.001);
	own.rgb = mix(own.rgb, violet * max(own.r, max(own.g, own.b)) * 0.75, clamp(cold, 0.0, 1.0) * 0.75);
	// The ropes take on the storm's colour. Only a breath of light lies between them
	vec3 wild = own.rgb * own.a * (1.0 + 0.15 * narrow()) * (1.05 * light + (0.14 + 0.38 * smoothstep(0.25, 0.75, haze)) * stormy(u / (0.85 + 0.75 * haze)));
	return mix(calmly, wild, storm.x);
}

void main() {
	float r = length(pos), u = (r - inner) / thick;
	if (u > 1.0 || (body == 0.0 && u < 0.0)) discard;
	vec2 dir = pos / max(r, 0.001);
	vec3 light = body > 0.0 ? planet(pos / body, r, u, dir) : belt(r, u, dir);
	gl_FragColor = shown(light * (1.0 - smoothstep(0.76, 1.0, u)));
}
