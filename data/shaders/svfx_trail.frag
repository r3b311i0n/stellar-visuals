#version 120

// The trail of one ship on the campaign map: a bright line that fades early, in a wide glow of fine strands.

uniform sampler2D noise;      // svfx_fx_noise.png: red = fine, green and blue = coarse

varying vec4 across;          // see svfx_trail.vert
varying float age;
varying vec4 flow;

void main() {
	float v = across.x / across.y;        // -1 to 1
	float rim = max(0.0, 1.0 - v * v);
	float left = max(0.0, 1.0 - age);

	float fine = texture2D(noise, flow.xy + vec2(0.0, v * 0.22)).r;
	float coarse = texture2D(noise, flow.zw + vec2(0.0, v * 0.30)).g;
	float strands = 1.0 + 0.7 * (fine - 0.5) + 0.7 * (coarse - 0.5);
	float glow = 1.0 * rim * rim * strands * pow(left, 1.25);

	float c = across.x / across.z;
	float young = max(0.0, 1.0 - age / 0.55);
	float core = 0.70 * across.w * exp(-2.5 * c * c) * young * young;

	vec3 colour = mix(gl_Color.rgb, vec3(1.0), 0.35 * core / (core + glow + 0.001));
	gl_FragColor = vec4(colour, min(1.0, gl_Color.a * (glow + core)));
}
