#version 120

// The shield of a ship. The body is the plain, clear one of the game. Everything that happens stays at the edge.

uniform sampler2D noise;      // svfx_fx_shield.png, repeats: red = fine, green = broad waves, blue = narrower ones
uniform vec4 shape;           // radius, half of the visible arc in radians, width of the edge, size of a pixel in units
uniform vec4 inner;           // colour of the body, and how strong
uniform vec4 ring;            // the same for the edge
uniform vec4 state;           // seconds, a number unlike that of others, strain by flux (0 to 1), how far it has broken (0 to 1)
uniform float tips;           // light at both ends while it opens
uniform int count;            // of waves
uniform vec4 hits[8];         // waves: angle of the hit, units it has run, its light, light of the place where it began

varying vec4 at;              // see svfx_shield.vert

const float TURN = 6.2831853;
const float MARGIN = 0.17453; // the ends fade over 10 degrees. The ship is protected up to the middle of that

vec3 deep(vec3 c, float power) {
	float most = max(0.001, max(c.r, max(c.g, c.b)));
	return pow(c / most, vec3(power)) * most;
}

vec3 shuffled(vec2 c) {
	vec3 p = fract(c.xyx * vec3(0.1031, 0.1030, 0.0973));
	p += dot(p, p.yxz + 33.33);
	return fract((p.xxy + p.yzz) * p.zyx);
}

// All around, the two ends lie over each other
float ends(float a) {
	float here = shape.y - abs(a), there = shape.y - (TURN - abs(a));
	return min(1.0, clamp(here / MARGIN, 0.0, 1.0) + clamp(there / MARGIN, 0.0, 1.0));
}

// Light of the game's body at this distance from the middle, measured from its picture
float soft(float r) {
	float q = r / (1.07 * shape.x);
	return (0.6 * smoothstep(0.36, 0.62, q) + 0.4 * smoothstep(0.55, 0.92, q)) * q * 1.1;
}

// The outline is never still. In the game, one wave with ten crests runs around it. Here three waves run against each other,
// stronger in some places than in others, so it never looks the same twice. Height and speed are those of the game.
// Under strain the field is taut and moves less, like a string that is pulled tight
float alive(float a) {
	float R = shape.x, t = state.x, run = 10.0 * sqrt(62.83 / R) * t, high = min(1.0, 0.25 + 0.75 * R / 256.0);
	vec3 where = texture2D(noise, vec2(a / TURN * 2.0 + 0.021 * t, 0.017 * t + state.y)).rgb;
	float waves = sin(10.0 * a + run) * (0.35 + 0.9 * where.g) + sin(7.0 * a - 0.83 * run + 2.0) * (0.84 - 0.60 * where.g)
			+ sin(17.0 * a + 1.21 * run + 4.0) * 0.75 * where.b;
	return 0.85 * high * (0.45 + 0.55 * high) * (1.0 - 0.85 * state.z) * waves;
}

// Loops of plasma that rise from the edge, bend over and come back to it. x = how far one rises here, y = its slope
vec2 bow(float a, float row, float times, float speed) {
	float k = max(1.0, floor(times * TURN * shape.x / 900.0 + 0.5));
	vec2 p = vec2(a / TURN * k + speed * state.x * 120.0 / shape.x, row + 0.011 * state.x);
	vec2 h = max(vec2(0.0), vec2(texture2D(noise, p).b, texture2D(noise, p + vec2(0.012, 0.0)).b) - 0.42) / 0.58;
	return vec2(h.x, (h.y - h.x) / (0.012 * TURN * shape.x / k));
}

float loops(float d, float a, float high, float strain) {
	float sum = 0.0, k = max(1.0, floor(TURN * shape.x / 300.0 + 0.5));
	for (int i = 0; i < 5; i++) {
		float n = float(i), way = mod(n + 0.1, 2.0) < 1.0 ? -1.0 : 1.0;
		vec2 h = bow(a, 0.19 * n + state.y, 1.0 + 0.45 * n, way * (0.014 + 0.004 * n));
		// Each thread is torn: bright in places, gone in others, and rough
		vec3 torn = texture2D(noise, vec2(a / TURN * k - way * 0.03 * state.x, 0.37 * n + 0.02 * state.x)).rgb;
		float rise = high * (1.0 - 0.13 * n), middle = 0.4 * shape.z + h.x * rise + 1.6 * (torn.r - 0.5) * h.x;
		float wide = max(0.9 + 1.5 * h.x, 0.7 * shape.w) * sqrt(1.0 + h.y * h.y * rise * rise);
		float x = (d - middle) / wide, seen = smoothstep(0.18, 0.75, torn.b + 0.35 * (strain - 0.5));
		sum += smoothstep(0.0, 0.25, h.x) * (0.75 * exp(-x * x) + 0.30 * exp(-abs(d - middle) / 4.5)) * (1.0 - 0.75 * h.x) * seen
				* smoothstep(0.18 * n, 0.18 * n + 0.3, strain);
	}
	return sum;
}

void main() {
	float R = shape.x, r = length(at.xy), strain = state.z, broken = state.w, warmth = at.w * at.w * (3.0 - 2.0 * at.w);
	// Exact, and without a leap at the back, where the smaller copies of the noise would show as a line
	float a = at.z + mod(atan(at.y, at.x) - at.z + 0.5 * TURN, TURN) - 0.5 * TURN;
	float moved = alive(a) * (1.0 - broken);

	// A hit pushes the edge in, and a wave runs away to both sides
	float crest = 0.0, struck = 0.0, stirred = 0.0;
	for (int i = 0; i < 8; i++) {
		if (i >= count) {
			break;
		}
		float away = abs(mod(a - hits[i].x + 0.5 * TURN, TURN) - 0.5 * TURN) * R;
		float x = (away - hits[i].y) / (7.0 + 0.05 * hits[i].y), spot = away / (9.0 + 11.0 * min(1.0, hits[i].w));
		crest += hits[i].z * exp(-x * x);
		struck += hits[i].w * exp(-spot * spot);
		stirred += hits[i].z * exp(-away * away / 1800.0);
	}
	crest = min(crest, 1.5);
	struck = min(struck, 1.5);
	moved += 1.5 * crest - 3.0 * struck;

	// An overload tears the edge into uneven pieces. They drift off, tilt, burn away from their ends and go out one by one
	float piece = 1.0;
	if (broken > 0.0) {
		float size = 34.0 + 0.10 * R, k = max(5.0, floor(TURN * R / size + 0.5));
		float u = a / TURN * k + 1.5 * (texture2D(noise, vec2(a / TURN * 2.0, state.y)).g - 0.5);
		float f = fract(u) - 0.5;
		vec3 own = shuffled(vec2(floor(u), floor(97.0 * state.y)));
		float ragged = texture2D(noise, vec2(a / TURN * floor(TURN * R / 160.0 + 1.0), 0.6 + 0.2 * broken)).r - 0.5;
		float half_ = 0.5 - (0.03 + 0.42 * broken) * (0.5 + 0.9 * own.y) + 0.10 * ragged;
		piece = 1.0 - smoothstep(half_ - 0.10, half_ + 0.02, abs(f));
		piece *= 1.0 - smoothstep(0.15 + 0.35 * own.x, 0.50 + 0.45 * own.x, broken);
		piece *= 1.0 + 0.5 * exp(-9.0 * broken);
		moved += broken * (2.0 - broken) * (2.0 + 9.0 * own.y) + size * f * 0.5 * (own.z - 0.5) * broken;
	}

	float d = R + moved - r, x = d - 0.5 * shape.z;
	float inside = smoothstep(-0.7, 0.7, (broken > 0.0 ? R - r : d) / max(1.0, shape.w));
	float limb = pow(clamp((r - moved) / R, 0.0, 1.0), 16.0);
	float body = inside * soft(r) * (0.92 + 0.40 * limb) * pow(1.0 - broken, 5.0);

	float s = max(0.24 * shape.z, 0.6 * shape.w);          // never thinner than a pixel
	float core = 0.55 * exp(-x * x / (s * s)) * min(1.0, 0.24 * shape.z / s + 0.25);
	core *= (1.0 + 0.12 * moved * (1.0 - broken)) * (1.0 + 0.6 * warmth + 0.6 * crest + 0.8 * struck);
	float near = abs(x) / (x > 0.0 ? 6.0 : 3.2);
	float halo = 0.34 * exp(-near) * (1.0 + 0.9 * strain + 0.8 * warmth) + (0.45 * crest + 0.7 * struck) * exp(-0.75 * near);

	// Loops, where the ship is close to its limit and where something heavy has just struck
	float torn = max(strain, min(1.0, 0.9 * stirred)), high = 0.75 * (8.0 + 0.045 * R) * (0.5 + 0.5 * torn), extra = 0.0;
	if (torn > 0.01 && abs(d) < high + 14.0) {
		extra = 1.9 * loops(d, a, high, torn) * min(1.0, 2.0 * torn) * inside;
	}

	float e = ends(a), cover = min(1.0, core * e * piece) * ring.a;
	vec3 light = inner.a * e * (deep(inner.rgb, 1.10) * (body + halo * piece) + mix(inner.rgb, vec3(1.0), 0.15) * extra * piece);

	// The ends that run along while the shield opens. They stay where the ship is already protected
	if (tips > 0.0) {
		float in_ = (shape.y - 0.5 * MARGIN - abs(a)) * R, tip = in_ > 0.0 ? 0.6 * exp(-in_ / 26.0) + 0.6 * exp(-in_ * in_ / 30.0) : 1.2 * exp(-in_ * in_ / 14.0);
		tip *= tips;
		cover = max(cover, min(1.0, 1.5 * core * tip) * ring.a);
		light += inner.a * mix(inner.rgb, vec3(1.0), 0.2) * tip * (0.9 * exp(-near) + 0.35 * exp(-0.35 * near)) * inside;
	}
	gl_FragColor = vec4(light + ring.rgb * cover, cover);
}
