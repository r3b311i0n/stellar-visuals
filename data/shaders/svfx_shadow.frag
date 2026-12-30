#version 120

// Shadows of planets and moons on their rings and on each other. Shadow.java works out the same for rocks: change both together.

const int SUNS = 3;   // the same numbers as in Shadow.java
const int BODIES = 8;

uniform float part;          // 0 a planet or moon, 1 puts the sky back, 2 the rings in black, 3 puts the lit rings back, 4 other rings in their light
uniform vec4 toMap;          // turns a place on the screen into one on the map: size of a pixel to the right and up
uniform vec4 corner;         // place on the map of the screen's lower left corner, and where that is in the window
uniform vec4 suns[SUNS];     // place, radius, share of the light. Everything is relative to the middle of the family
uniform vec3 bodies[BODIES]; // place, radius
uniform vec2 count;          // of suns and bodies
uniform float strength;      // how much light a full shadow takes away
uniform vec4 world;          // the planet that the shadow falls on: place, radius, how far its air reaches
uniform vec3 light;          // direction from which the game lights it
uniform sampler2D picture;   // of the ring, or a copy of the screen. For part 0 the one from before the planets
uniform vec2 screen;         // 1 / width, 1 / height

varying vec2 at;

/** How much of the light is hidden from a place, from 0 to 1. The stars and all bodies are in the plane of the map. */
float hidden(vec3 p) {
	float all = 0.0;
	for (int i = 0; i < SUNS; i++) {
		if (float(i) > count.x - 0.5) break;
		vec3 sun = vec3(suns[i].xy - p.xy, -p.z);
		float far = length(sun), a = suns[i].z / far, open = 1.0; // a and b: how large star and body look from here
		for (int j = 0; j < BODIES; j++) {
			if (float(j) > count.y - 0.5) break;
			vec3 body = vec3(bodies[j].xy - p.xy, -p.z);
			float near = length(body);
			if (dot(body, sun) <= 0.0 || near > far) continue;
			float b = bodies[j].z / near, apart = length(cross(body, sun)) / (near * far);
			open *= 1.0 - (1.0 - smoothstep(abs(a - b), a + b, apart)) * min(1.0, b * b / (a * a));
		}
		all += suns[i].w * (1.0 - open);
	}
	return all;
}

void main() {
	vec2 pixel = gl_FragCoord.xy - corner.zw;
	vec2 map = corner.xy + pixel.x * toMap.xy + pixel.y * toMap.zw;
	if (part < 0.5) {
		vec2 d = (map - world.xy) / world.z;
		float r = length(d), edge = world.w / world.z;
		if (r > edge) discard;
		vec3 n = vec3(d, sqrt(max(0.0, 1.0 - r * r)));
		// Only sunlight goes away. What the game shows of the night side stays, and so do the lights of cities
		float day = max(0.0, dot(n / max(1.0, r), light));
		float fine = length(toMap.xy), above = smoothstep(world.z - fine, world.z + fine, r * world.z), clear = 1.0; // a pixel, beside the globe
		float air = 0.5 + 0.5 * dot(d, light.xy) / max(0.001, r * length(light.xy)); // brightest towards the star
		air *= mix(air * (1.0 - max(0.0, 1.0 - r) / max(0.001, edge - 1.0)), 1.0, above); // before the globe it is only a thin veil
		day = max(day, air);
		float lost = strength * hidden(vec3(map, n.z * world.z)) * day / (0.24 + day);
		// Air is see-through: it fades into what is behind it, or a dark circle would show before a nebula. Other worlds in front of that stay
		for (int j = 0; j < BODIES; j++) {
			if (float(j) > count.y - 0.5) break;
			clear *= smoothstep(bodies[j].z - fine, bodies[j].z + fine, length(map - bodies[j].xy));
		}
		gl_FragColor = vec4(texture2D(picture, pixel * screen).rgb * above, lost * mix(1.0, clear, above));
		return;
	}
	float dark = hidden(vec3(map, 0.0));
	if (dark < (part > 2.5 && part < 3.5 ? 0.002 : 0.004)) discard; // part 3 comes last and covers all that the others have touched
	if (part < 1.5) {
		gl_FragColor = vec4(texture2D(picture, pixel * screen).rgb, 1.0);
	} else if (part < 2.5) {
		gl_FragColor = vec4(0.0, 0.0, 0.0, texture2D(picture, at).a * gl_Color.a);
	} else if (part < 3.5) {
		gl_FragColor = vec4(texture2D(picture, pixel * screen).rgb, 1.0 - strength * dark);
	} else {
		gl_FragColor = texture2D(picture, at) * gl_Color;
	}
}
