#version 120

// Jumps as bent space: a wormhole as in Interstellar, ships that are drawn into it, and the player's way through it.

varying vec2 pos;
varying vec2 from;
varying vec2 unit;

uniform sampler2D screen; // copy of the screen
uniform sampler2D other;  // the sky on the other side
uniform sampler2D below;  // copy of the screen without the fleets
uniform vec4 window;      // left and low edge in pixels, 1 / width, 1 / height
uniform vec2 fill;        // the part of the sky's texture that the picture takes up
uniform float part;       // 0 an opening, 1 a ship that is moved, 2 the ripple of a ship, 3 the whole screen
uniform float around_;    // 1 the space around an opening, 0 its inside and its rim
uniform float swaps;      // 1 if the picture of the sky is only right from a third of the way on
uniform float time, open, closing, came, age, seed, light, bright, place, extent;
uniform vec3 tint;

vec2 here() { return (gl_FragCoord.xy - window.xy) * window.zw; }

vec3 sky(vec2 at) { return texture2D(other, clamp(at, 0.002, 0.998) * fill).rgb; }

float shuffled(vec2 p) {
	p = mod(floor(p + 0.5), 289.0);
	float n = mod((34.0 * p.x + 1.0) * p.x, 289.0);
	n = mod(floor(n + p.y + 0.5), 289.0);
	return mod((34.0 * n + 1.0) * n, 289.0) / 289.0;
}

float noise(vec2 p) {
	vec2 i = floor(p), f = p - i;
	f = f * f * (3.0 - 2.0 * f);
	return mix(mix(shuffled(i), shuffled(i + vec2(1, 0)), f.x), mix(shuffled(i + vec2(0, 1)), shuffled(i + vec2(1, 1)), f.x), f.y);
}

float fbm(vec2 p) {
	return 0.5 * noise(p) + 0.27 * noise(p * 2.03 + 17.1) + 0.15 * noise(p * 4.1 + 5.3) + 0.08 * noise(p * 8.3 + 31.7);
}

float bell(float x) { return exp(-x * x); }

// Direction as a place on a ring, so that noise closes without a cut
vec2 around(vec2 d, float many) { return d * many + 40.0; }
const vec3 RIM = vec3(0.62, 0.70, 1.0), GLOW = vec3(0.22, 0.20, 1.0);

vec3 beyond(vec2 dir, float s) {
	// A whole sky on a ball: flat in the middle, pressed together at the edge
	float far = 0.11 * s + 0.15 * pow(s, 4.0);
	vec2 at = vec2(0.30, 0.42) + seed * 0.2 + dir * far + time * vec2(0.004, 0.002);
	vec3 seen = 0.4 * sky(at) + 0.3 * sky(at + dir * 0.004 * s) + 0.3 * sky(at - dir * 0.004 * s);
	float grey = dot(seen, vec3(0.3, 0.4, 0.3));
	float veil = fbm(at * 26.0 + time * 0.05);
	return mix(seen, vec3(grey) * vec3(1.1, 1.2, 1.7), 0.3) * (1.5 + 0.9 * s * s) + vec3(0.10, 0.10, 0.34) * smoothstep(0.35, 0.85, veil) * (0.35 + 0.65 * s);
}

void opening() {
	float r = length(pos), px = fwidth(r);
	vec2 dir = pos / max(r, 1e-4);
	float grown = open * open * (3.0 - 2.0 * open) * sqrt(max(0.0, 1.0 - closing * closing));
	float a = max(1e-3, 0.80 * grown);
	a *= 1.0 + 0.012 * sin(time * 2.1 + seed * 9.0) + 0.035 * (noise(around(dir, 1.2) + time * 0.5) - 0.5);
	if (place > 0.5) {
		// The game's own opening stays as it is. Space only trembles towards it while ships go through.
		float wave = sin(14.0 * r + 7.0 * time) * smoothstep(0.95, 1.25, r) * smoothstep(2.2, 1.4, r) * grown;
		vec3 moved_ = texture2D(screen, here() + dir * 0.022 * wave * unit).rgb;
		float some = smoothstep(0.93, 1.0, r) * smoothstep(2.35, 2.1, r) * smoothstep(0.0, 0.25, grown) * light;
		gl_FragColor = vec4(moved_, 1.0) * some;
		return;
	}
	float ring = 1.32 * a;
	float fades = 1.0 - smoothstep(1.4 * a, min(extent, 3.0 * a + 0.2), r);
	float source = r - ring * ring / max(r, a) * fades;
	vec3 bent = texture2D(screen, here() + dir * (source - r) * unit).rgb;
	float near = exp(-max(0.0, r - a) / (0.35 * a));
	bent *= 1.0 + 1.2 * near; // light of the stars gathers around it
	float inside = 1.0 - smoothstep(a - px, a + 1.5 * px, r);
	// Bright arcs of gathered light instead of an even ring
	float flow = noise(around(dir, 1.1) + time * 0.22 + seed * 13.0), fine = noise(around(dir, 6.0) - time * 0.5);
	float arc = 0.18 + 1.35 * smoothstep(0.35, 0.85, flow) * (0.6 + 0.8 * fine);
	float thin = max(0.016 * a, 0.7 * px);
	float line = bell((r - a) / thin) * arc;
	float halo = (0.30 * exp(-max(0.0, r - a) / (0.10 * a)) * step(a, r) + 0.38 * exp(-max(0.0, a - r) / (0.07 * a)) * step(r, a)) * (0.35 + arc)
			+ 0.05 * exp(-max(0.0, r - a) / (0.45 * a)) * step(a, r) * fades;
	float strong = smoothstep(0.0, 0.25, grown);
	if (around_ > 0.5) {
		gl_FragColor = vec4(bent, 1.0) * fades * strong * light;
		return;
	}
	vec3 colour = inside > 0.0 ? beyond(dir, min(1.0, r / a)) : vec3(0.0);
	float cover = inside * strong * light;
	vec3 shine = (RIM * line + mix(GLOW, RIM, 0.35) * halo) * strong * light * bright * (1.0 + closing);
	gl_FragColor = vec4(colour * cover + shine, cover);
}

// The picture of a ship at another place and size. Whatever is the same without the fleets is not part of it.
void moved() {
	vec2 edge = smoothstep(1.0, 0.86, abs(pos));
	float box = edge.x * edge.y;
	vec3 ship = texture2D(screen, from).rgb;
	if (place < 0.5) {
		gl_FragColor = vec4(ship, 1.0) * box * light;
		return;
	}
	vec3 plain = texture2D(below, from).rgb, d = abs(ship - plain);
	float most = max(d.r, max(d.g, d.b)), mask = smoothstep(0.015, 0.07, most) * box;
	// Stars that shine through between the shaking copies stay where they are
	mask *= mix(1.0, smoothstep(0.0, 0.35, most / (max(plain.r, max(plain.g, plain.b)) + 0.05)), smoothstep(0.0, 0.1, open));
	gl_FragColor = vec4(ship + max(ship - plain, 0.0) * 1.6 * open + tint * 0.35 * open, 1.0) * mask * light;
}

// Space ripples where a ship went through
void ship() {
	float t = came >= 0.0 ? came : age;
	if (t < 0.0) discard;
	float r = length(pos);
	vec2 dir = pos / max(r, 1e-4);
	float p = t / 0.75;
	if (p >= 1.0) discard;
	float front = 0.1 + 3.2 * (1.0 - pow(1.0 - p, 2.0)), wide = 0.40 + 0.35 * p;
	float x = (r - front) / wide, fall = (1.0 - p) * (1.0 - p);
	vec3 bent = texture2D(screen, here() - dir * 0.28 * x * bell(x) * fall * unit).rgb;
	float cover = smoothstep(2.2, 1.4, abs(x)) * light;
	vec3 shine = mix(tint, vec3(0.75, 0.8, 1.0), 0.6) * (0.07 * bell(x * 1.3) * fall + 0.9 * bell(r / (0.30 - 0.12 * p)) * exp(-9.0 * t));
	gl_FragColor = vec4(bent * cover + shine * light * bright, cover);
}

void whole() {
	// The ring runs over the whole screen, then the sky of the other side becomes the real one
	float r = length(pos), px = fwidth(r), t = open;
	vec2 dir = pos / max(r, 1e-4);
	float grown = clamp(t / 0.36, 0.0, 1.0), a = mix(extent * 0.85, 1.9, pow(grown, 1.8));
	float s = min(1.0, r / a);
	float inside = 1.0 - smoothstep(a - px, a + px, r);
	float far = 0.10 * s + 0.34 * pow(s, 5.0);
	vec2 at = vec2(0.5) + dir * mix(far, r * 0.55, smoothstep(0.2, 0.75, t));
	vec3 seen = sky(at) * mix(1.0, smoothstep(0.38, 0.55, t), swaps); // haze and lines until then
	seen = mix(seen, vec3(dot(seen, vec3(0.3, 0.4, 0.3))) * vec3(1.1, 1.2, 1.7), 0.35) * 1.3
			+ vec3(0.13, 0.13, 0.42) * smoothstep(0.3, 0.85, fbm(at * 9.0 + dir * 0.6 * t)) * (0.3 + 0.7 * smoothstep(0.0, 0.8, r));
	float other_ = 20.0 * floor(seed * 50.0); // other lines in every jump
	float angle = atan(dir.y, dir.x) / 6.2832 + 0.5, streaks = 0.0;
	for (int i = 0; i < 2; i++) {
		float many = 34.0 + 23.0 * float(i), cell = floor(angle * many), off = (fract(angle * many) - 0.25 - 0.5 * shuffled(vec2(cell, 4.0 + other_))) / many * 6.2832 * r;
		float start = 1.3 * fract(shuffled(vec2(cell, 9.0 + float(i) + other_)) + 1.5 * t);
		streaks += step(0.45, shuffled(vec2(cell, 15.0 + other_))) * bell(off / (0.0012 + 0.0022 * r)) * smoothstep(start - 0.35, start, r) * smoothstep(start + 0.02, start, r);
	}
	seen += RIM * 0.55 * streaks * bell((t - 0.40) / 0.24);
	float cover = inside * (1.0 - smoothstep(0.42, 0.95, t));
	float arc = 0.15 + 1.2 * smoothstep(0.35, 0.85, noise(around(dir, 1.1) + 13.0 * (1.0 + seed))) * (0.6 + 0.8 * noise(around(dir, 6.0)));
	float thin = 0.0025 + 0.006 * a;
	vec3 shine = (RIM * arc * bell((r - a) / thin) + mix(GLOW, RIM, 0.35) * (0.10 + 0.25 * arc) * exp(-abs(r - a) / (0.06 * a + 0.01))) * (1.0 - smoothstep(0.5, 0.9, t)) * smoothstep(0.0, 0.08, t);
	gl_FragColor = vec4(seen * cover + shine, cover);
}

void main() {
	if (part < 0.5) opening();
	else if (part < 1.5) moved();
	else if (part < 2.5) ship();
	else whole();
}
