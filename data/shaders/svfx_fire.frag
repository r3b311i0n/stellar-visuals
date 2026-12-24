#version 120

// One puff of fire. The picture only says where the gas is thick and hot. Its colour follows from the heat, which drops
// while the puff gets older, and from the cold end it tears apart into flakes.

uniform sampler2D sheet;      // svfx_fx_fire.png, 4x4 puffs with the heat in alpha

varying vec2 uv;
varying vec4 state;           // see svfx_fire.vert

const float CELLS = 4.0;
const float MARGIN = 0.05;    // of a tile, keeps the distorted puff away from its neighbours

float hash(vec3 p) {
	p = fract(p * 0.1031);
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

void main() {
	vec2 cell = floor(uv * CELLS);
	vec2 at = uv * CELLS - cell;
	float over = state.y;
	vec3 q = vec3(at * 5.0 + state.z, state.w * 0.9 + state.z);

	// The gas keeps churning
	float swirlX = noise(q);
	float swirlY = noise(q + vec3(17.0, 5.0, 3.0));
	vec2 moved = clamp(at + (vec2(swirlX, swirlY) - 0.5) * (0.05 + 0.13 * over), MARGIN, 1.0 - MARGIN);
	float gas = texture2D(sheet, (cell + moved) / CELLS).a;
	if (gas < 0.004) {
		discard; // more than half of a tile is empty, and the noise below is the expensive part
	}

	float grain = 0.6 * noise(q * vec3(2.3, 2.3, 1.2) + 9.0) + 0.4 * noise(q * vec3(5.1, 5.1, 1.5));
	float tear = gas + 0.55 * (grain - 0.5) * smoothstep(0.0, 0.25, over);
	float edge = 0.95 * pow(over, 2.4) + 0.10 * over;
	float cover = smoothstep(edge - 0.10, edge + 0.22 + 0.45 * over, tear) * smoothstep(0.0, 0.16, gas) * gl_Color.a;

	float heat = clamp(state.x * (0.14 + 1.28 * gas) + 0.45 * (grain - 0.5) * state.x, 0.0, 1.2);
	float cold = 1.0 - min(heat, 1.0);
	// Hot gas is nearly white, medium gas has the given colour, cold gas a darker and deeper version of it
	vec3 colour = pow(gl_Color.rgb, vec3(3.2 * cold * cold)) * min(1.0, 0.10 + 1.35 * heat);

	// Only thick gas hides what is behind it. If the thin rims did too, each puff would have a brown outline on white fire
	gl_FragColor = vec4(colour * cover, cover * mix(0.95, 0.20, over) * smoothstep(0.15, 0.50, gas));
}
