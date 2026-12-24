#version 120

// The flame of one engine and the glow around its nozzle. The colour comes from the ship. Where the gas is dense it
// becomes white, like an overexposed picture, and a deeper version of the colour is left at the edges.

uniform sampler2D noise;      // svfx_fx_noise.png: red = fine, green and blue = coarse

varying vec4 at;              // see svfx_engine.vert
varying vec4 shape;
varying vec4 glow;
varying vec4 flow;
varying vec2 extra;

float brightest(vec3 colour) {
	return max(0.001, max(colour.r, max(colour.g, colour.b)));
}

vec3 deep(vec3 colour, float power) {
	// Only the colour. A dark one, as in the abyss, is dark enough already
	float most = brightest(colour);
	return pow(colour / most, vec3(power)) * most;
}

void main() {
	float s = at.x / at.z;                // 0 at the nozzle, 1 at the end
	float x = at.x / at.w;                // the same in widths of the flame
	float along = clamp(s, 0.0, 1.0);
	float thrust = shape.x;
	float fan = shape.y;
	// Burn drive makes flames three times as wide. They overlap so much that their cores would merge into one white area, and
	// nothing of the ship's own colour would be left
	float narrow = gl_Color.a;
	vec3 colour = deep(gl_Color.rgb, 1.9 - 0.5 * narrow);
	float white = 0.65 * narrow * narrow * brightest(gl_Color.rgb);
	vec3 light = vec3(0.0);

	if (x > -0.25 && s < 1.0) {
		vec4 coarse = texture2D(noise, flow.zw);
		float fine = texture2D(noise, flow.xy + (coarse.gb - 0.5) * 0.08).r;
		float start = smoothstep(-0.20, 0.12, x);

		// The end sways and frays
		float y = at.y - shape.z * at.z * along * along;
		y += (coarse.b - 0.5) * at.w * 0.22 * along;
		float edge = 0.5 * at.w * mix((0.60 + 0.42 * smoothstep(-0.1, 0.6, x)) * pow(1.0 - along, 0.7), 0.9 + 1.5 * along, fan);
		float r = abs(y) / max(edge, 0.001);

		float gas = exp(-3.0 * r * r) * pow(1.0 - along, 1.2) * start;
		gas *= 1.0 + 1.2 * (fine - 0.5) * (0.30 + along);
		gas = max(0.0, gas - 0.10 * along * coarse.g);

		float hot = max(0.0, 1.0 - along / mix(0.60, 0.80, max(thrust, fan)));
		float rc = r / 0.42;
		float core = exp(-1.6 * rc * rc) * hot * start * (0.75 + 0.5 * fine);

		// Shock diamonds: they stand still while the gas rushes through. Only the first few show, and not in line with those of
		// other engines, or a row of long flames would look like a curtain of beads
		float beat = abs(fract(x / (0.95 + 0.20 * extra.y) + 0.30 + 0.35 * extra.y) - 0.5) * 2.0;
		float diamond = clamp(1.0 - 1.25 * beat - 0.7 * rc, 0.0, 1.0) * exp(-0.25 * max(0.0, x - 1.0));
		core += 1.3 * diamond * hot * smoothstep(0.65, 1.0, thrust) * smoothstep(0.08, 0.25, along);

		light = colour * (6.0 * gas + 3.0 * core) + vec3(white * core);
	}
	// The hot mouth of the nozzle
	vec2 mouth = at.xy / at.w;
	light += (colour + white) * 1.8 * exp(-13.0 * dot(mouth, mouth));
	light *= extra.x;

	float d = length(at.xy) / max(shape.w, 0.001);
	float halo = glow.a * max(0.0, exp(-4.2 * d) - 0.015);
	light += deep(glow.rgb, 1.2) * 2.9 * halo + vec3(1.2 * halo * halo);

	gl_FragColor = vec4(1.0 - exp(-light), 1.0);
}
