#version 120

// Prepended to every svfx star fragment shader by StarShader.

varying vec2 pos;         // position in star radii, star centre at the origin

uniform float time;       // seconds, wraps at StarShader.TIME_PERIOD
uniform float seed;       // 0..1, different for every star
uniform vec3 tint;        // the star type's corona colour
uniform float alpha;      // viewport fade * brightness setting
uniform float extent;     // half the quad's size, in star radii
uniform float front;      // 0 = pass behind the star's disc, 1 = pass in front of it

// Noise repeats every NOISE_PERIOD units. Drift speeds that are multiples of 0.05 therefore
// loop without a jump when time wraps (0.05 * 5780 = 289).
const float NOISE_PERIOD = 289.0;

// 0 for deep reds up to 1 for near-white tints. Pale stars clip to white much sooner.
float paleness() {
	return smoothstep(0.35, 0.80, dot(tint, vec3(0.2126, 0.7152, 0.0722)));
}

float hash(vec3 p) {
	p = fract(mod(p, NOISE_PERIOD) * 0.1031);
	p += dot(p, p.yzx + 33.33);
	return fract((p.x + p.y) * p.z);
}

float noise(vec3 p) {
	vec3 i = floor(p);
	vec3 f = p - i;
	f = f * f * (3.0 - 2.0 * f);
	return mix(
		mix(mix(hash(i), hash(i + vec3(1, 0, 0)), f.x),
			mix(hash(i + vec3(0, 1, 0)), hash(i + vec3(1, 1, 0)), f.x), f.y),
		mix(mix(hash(i + vec3(0, 0, 1)), hash(i + vec3(1, 0, 1)), f.x),
			mix(hash(i + vec3(0, 1, 1)), hash(i + vec3(1, 1, 1)), f.x), f.y), f.z);
}

float fbm(vec3 p) {
	float total = 0.0;
	float amp = 0.53;
	for (int i = 0; i < 4; i++) {
		total += amp * noise(p);
		p = p * 2.0 + 13.7; // whole-number scale keeps every octave loopable
		amp *= 0.5;
	}
	return total;
}

// Hides banding in wide, faint gradients.
float dither() {
	return (hash(vec3(gl_FragCoord.xy, 7.0)) - 0.5) / 255.0;
}

// Additive output: colour shifts to a paler version of the star's tint as it gets hotter.
vec4 plasma(float intensity, float heat) {
	vec3 colour = mix(tint, pow(tint, vec3(0.4)), clamp(heat, 0.0, 1.0));
	return vec4(colour, clamp(intensity * alpha + dither(), 0.0, 1.0));
}
