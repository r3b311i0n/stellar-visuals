#version 120

// Auroras around both magnetic poles of a planet, seen from above, where their curtains also rise over the edge of the planet.
// How they are shaped and how they move comes from the table of Aurora.java, as for svfx_aurora.frag.

varying vec2 pos;

uniform sampler2D table; // across: direction from the pole. Down: 65 moments of the first curtain, then the next one
uniform float time;      // 0 to 1, share of the loop
uniform float strong;
uniform float pixel;     // planet radii per pixel
uniform vec3 pole;       // direction of the magnetic north pole. x to the right, y up, z towards the viewer
uniform vec3 east;       // a direction at right angles to it, fixed on the ground
uniform vec3 sun;        // direction to the star, or 0 if light comes from everywhere
uniform vec3 low;        // colour at the lower edge of a curtain
uniform vec3 high;       // and far above it
uniform vec3 storm;      // direction of a magnetic storm, and how much of it has come down to the poles, 0 to 1

const float TAU = 6.2831853;
const float NEAREST = 8.0, SPAN = 40.0;       // as in Aurora.java
const float MOMENTS = 64.0, LINES = 390.0;
const float RISE = 0.07;                      // height of the curtains in planet radii, as in PolarLight.java. On Earth up to 0.05
const float DAY = 0.25;                       // what is left of them by day
const int STEPS = 14;

vec4 look(float around, float band) {
	return texture2D(table, vec2(around, (band * (MOMENTS + 1.0) + time * MOMENTS + 0.5) / LINES));
}

// The light of all curtains over one place. As in svfx_aurora.frag, their rays lean towards the pole, so that they show from above too.
// @param p on the ground, length 1. @param lift how many degrees a curtain has moved up its rays there. @param upright share that stands
vec3 glow(vec3 p, float lift, float upright) {
	float north = dot(p, pole), side = north > 0.0 ? 1.0 : -1.0;
	float off = degrees(acos(min(abs(north), 1.0)));
	if (off > 60.0) return vec3(0.0);
	float way = atan(dot(p, cross(pole, east)), dot(p, east)) / TAU;
	// Never thinner than a pixel, also where the ground is seen at a flat angle. The light stays the same
	float blur = degrees(pixel) / max(0.25, abs(p.z)), hemWide = sqrt(0.35 + 0.5 * blur * blur);
	vec3 sum = vec3(0.0);
	for (int k = 0; k < 3; k++) {
		float band = float(k) * 2.0 + (side > 0.0 ? 1.0 : 0.0), turns = (k == 1 ? -1.0 : 1.0) * side;
		vec2 shape = look(way, band).rg;
		float up = shape.r * SPAN + NEAREST - off;
		if (up < -9.0 || up > 18.0) continue;
		// The rays run along the curtain, the fine ones faster. Whole turns, so that the loop closes
		float ray = 0.55 * look(way + turns * time, band).b + 0.45 * look(way + 2.0 * turns * time, band).a;
		float hem = 0.592 / hemWide * exp(-(up - 0.3) * (up - 0.3) / (hemWide * hemWide));
		float veil = up < 0.0 ? exp(-up * up * 4.0 / (1.0 + 2.0 * blur * blur)) : exp(-up / (1.2 + 6.0 * ray * ray));
		float lying = shape.g * (0.55 * hem * ray + 0.62 * veil * (0.2 + ray) + 0.07 * exp(-abs(up) / 4.0));
		// Standing upright, seen from the side: only its foot counts, and how far up we are
		float foot = shape.g * (0.25 + ray) * exp(-up * up / 14.0) * exp(-lift / (2.0 + 14.0 * ray * ray));
		sum += mix(lying * mix(low, high, clamp(up / 5.5, 0.0, 1.0)), foot * mix(low, high, clamp(lift / 9.0, 0.0, 1.0)), upright);
	}
	float light = 0.5 * (1.0 + DAY);
	if (dot(sun, sun) > 0.5) light = mix(1.0, DAY, smoothstep(-0.15, 0.25, dot(p, sun)));
	// A storm feeds the aurora, most of all on its side
	return sum * light * (1.0 + storm.z * (0.55 + 0.45 * dot(p.xy, storm.xy)));
}

void main() {
	float r2 = dot(pos, pos), r = sqrt(r2);
	if (r > 1.0 + RISE) discard;
	vec3 sky = vec3(0.0);
	// The game's ball has 32 sides, so its edge lies up to 0.005 further in. Across that band the ground gives way to the curtains behind it
	float beyond = smoothstep(1.0 - max(0.008, 3.0 * pixel), 1.0 - max(0.003, pixel), r);
	if (r < 1.0) sky = glow(vec3(pos, sqrt(1.0 - r2)), 0.0, 0.0) * (1.0 - smoothstep(1.0 - pixel, 1.0, r));
	// At the edge of the planet they stand upright before the sky. From here the look goes through several of them, also on the far side
	float edge = smoothstep(1.0 - 1.4 * RISE, 1.0, r);
	if (edge > 0.0) {
		vec3 stand = vec3(0.0);
		float far = sqrt((1.0 + RISE) * (1.0 + RISE) - r2), near = beyond > 0.0 ? -far : sqrt(1.0 - r2), part = (far - near) / float(STEPS);
		for (int i = 0; i < STEPS; i++) {
			vec3 p = vec3(pos, near + (float(i) + 0.5) * part);
			float radius = length(p), h = (radius - 1.0) / RISE;
			if (h > 0.0) stand += glow(p / radius, 18.0 * h, 1.0) * (1.0 - h * h) * (p.z > 0.0 ? 1.0 : beyond);
		}
		sky += stand * edge * part * 6.0;
	}
	sky *= strong;
	float most = max(sky.r, max(sky.g, sky.b));
	if (most < 0.002) discard;
	gl_FragColor = vec4(sky / most * (1.0 - exp(-most)), 1.0);
}
