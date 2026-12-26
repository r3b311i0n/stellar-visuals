// The boiling surface of a star. StarSurface puts it behind svfx_common.frag and multiplies it into the disc that the game drew:
// 0.5 changes nothing, 0 makes black, 1 twice as bright. pos is the place on the disc in star radii.

uniform float radius; // of the star, in units of the map
uniform float pixel;  // units per pixel
uniform vec3 toX, toY, toZ; // turn a place on the visible side into one on the turning star, whose north is y

// How much is left of a pattern that repeats after so many units, at this zoom
float seen(float units) {
	return smoothstep(2.0, 6.0, units / pixel);
}

void main() {
	float r2 = dot(pos, pos);
	if (r2 >= 1.0) discard;
	vec3 n = vec3(pos, sqrt(1.0 - r2));
	vec3 p = vec3(dot(toX, n), dot(toY, n), dot(toZ, n));
	vec3 offset = vec3(seed * 97.0, seed * 53.0, seed * 31.0);
	float cells = 9.0;
	float a = fbm(p * cells + offset + vec3(0.0, 0.0, time * 0.05)), b = fbm(p.zxy * cells * 2.3 + offset.yzx - vec3(time * 0.05, 0.0, 0.0));
	float boil = (a + 0.6 * b - 0.8) * 1.2 * seen(radius / cells);
	float edge = smoothstep(1.0, 0.86, sqrt(r2)); // leaves the game's bright edge alone
	gl_FragColor = vec4(vec3(clamp(0.5 + 0.5 * boil * edge * alpha, 0.0, 1.0)), 1.0);
}
