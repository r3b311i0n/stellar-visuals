#version 120

// One asteroid. Its picture has no light direction of its own, so the bright side stays towards the star
// while the rock turns. Used on the campaign map and in combat, with different strengths.

uniform sampler2D colourMap;
uniform sampler2D normalMap;  // red = right, green = DOWN, as GraphicsLib expects
uniform float darkSide;       // brightness of the unlit side, 1 = as bright as the picture
uniform float gain;           // how much full light adds to that

varying vec2 uv;
varying vec4 light;

const float WRAP = 0.15;      // light reaches slightly around the edge, which softens the shadow line

void main() {
	vec4 base = texture2D(colourMap, uv);
	if (base.a < 0.02) {
		discard; // the margin has an alpha of 1/255, see save() in tools/make_asteroids.py
	}
	vec3 normal = normalize((texture2D(normalMap, uv).rgb * 2.0 - 1.0) * vec3(1.0, -1.0, 1.0));
	vec3 toLight = normalize(light.xyz);

	float lit = clamp((dot(normal, toLight) + WRAP) / (1.0 + WRAP), 0.0, 1.0);
	float gloss = light.w * lit * pow(max(dot(normal, normalize(toLight + vec3(0.0, 0.0, 1.0))), 0.0), 18.0);

	vec3 colour = base.rgb * (darkSide + gain * lit) + gloss * (0.3 + 0.7 * base.rgb);
	vec3 over = max(colour - 0.65, 0.0);
	colour = min(colour, 0.65) + over * 0.3 / (over + 0.3); // icy rocks would turn plain white otherwise
	gl_FragColor = vec4(colour * gl_Color.rgb, base.a * gl_Color.a);
}
