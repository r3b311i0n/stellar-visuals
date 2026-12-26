#version 120

// The fire of exploding ships: puffs, the trails of burning pieces, and the wall of fire that races outward.
// Drawn over what is behind it, so that dark creases stay dark. Added up, hundreds of puffs would be plain white.

uniform sampler2D sheet;      // svfx_fx_blaze.png: heat in white, thickness of the gas in alpha
uniform sampler2D boil;       // svfx_fx_boil.png, repeats: red = round lumps with creases, green and blue = coarse noise

varying vec2 uv;              // puffs: place in the sheet. Others: along, and across from -1 to 1
// gl_Color, puffs: how much has appeared already, direction in which it rolls (0.5 = none), how visible it is
//          wall: how strong it is in this direction
varying vec4 state;           // heat, share of its life that is over, a number unlike that of others, and:
                              // 0 = trail, 1 = wall, 2 = small puff, 4 = large puff, both plus their width (1 = radius of the whole fire)
varying vec4 where;           // puffs: place in the whole fire (its rim is at 1), how far it has rolled, seconds since the explosion

// White-hot, pale gold, gold, orange, and brown soot at last. Never red. FxBatch.GLOWING has the same colours
float part(float from, float to, float heat) {
	return clamp((heat - from) / (to - from), 0.0, 1.0);
}

vec3 glowing(float heat) {
	vec3 c = mix(vec3(0.045, 0.038, 0.034), vec3(0.24, 0.115, 0.042), part(0.02, 0.15, heat));
	c = mix(c, vec3(0.74, 0.345, 0.080), part(0.15, 0.30, heat));
	c = mix(c, vec3(1.0, 0.54, 0.135), part(0.30, 0.45, heat));
	c = mix(c, vec3(1.0, 0.73, 0.31), part(0.45, 0.63, heat));
	c = mix(c, vec3(1.0, 0.89, 0.62), part(0.63, 0.84, heat));
	return mix(c, vec3(1.0, 0.985, 0.94), part(0.84, 1.05, heat));
}

void main() {
	float over = state.y;
	float number = mod(state.z, 10000.0), ship = floor(state.z / 10000.0);
	vec2 seed = fract(vec2(number * 0.137, number * 0.291));
	float heat, cover, dense;

	if (state.w > 1.5) {
		bool large = state.w >= 4.0;
		float tile = large ? 0.5 : 0.25, width = state.w - (large ? 4.0 : 2.0);
		vec2 cell = floor(uv / tile) * tile;
		vec2 at = (uv - cell) / tile;
		vec2 c = (at - 0.5) * 2.3;
		float r2 = dot(c, c);
		if (r2 > 1.25) {
			discard;
		}
		// A ball that rolls: what is on its surface comes up at one side and goes down at the other
		vec2 way = gl_Color.gb * 2.0 - 1.0;
		float up = sqrt(max(0.05, 1.0 - r2));
		vec2 ball = vec2(atan(dot(c, way), up) - where.z, 1.15 * (c.x * way.y - c.y * way.x)) * (0.07 + 0.42 * width) + seed;
		vec3 lumps = texture2D(boil, ball).rgb;
		vec2 swirl = lumps.gb - 0.5;
		vec4 gas = texture2D(sheet, cell + clamp(at + swirl * (0.06 + 0.14 * over), 0.04, 0.96) * tile);
		if (gas.a < 0.01) {
			discard;
		}
		float fine = texture2D(boil, ball * 3.1 + swirl * 0.15).r;
		float pattern = smoothstep(0.12, 0.88, 0.38 * gas.r + 0.40 * lumps.r + 0.22 * fine);

		// The heat of the whole fire at this place, with a few large masses that go out sooner than others
		float mass = texture2D(boil, where.xy * 0.30 + ship * vec2(0.137, 0.371)).g - 0.5;
		float away = min(1.25, length(where.xy) + 0.70 * mass);
		float clock = max(0.0, where.w) * (0.56 + 1.16 * away * away) / 2.1;
		float whole = (0.96 - 0.20 * away * away) / (1.0 + pow(clock, 1.7)) + 1.2 * exp(-5.5 * where.w); // white at first
		float cooled = smoothstep(0.15, 1.0, clock);
		// Deeper clefts flicker too much while the fire rolls (tools/check_flash.py)
		heat = whole * mix(0.72 + 0.36 * pattern, 0.44 + 0.84 * pattern, cooled) * (1.05 - 0.22 * r2);
		heat *= 1.08 * pow(min(state.x / 1.08, 1.06), 1.0 + 1.6 * cooled); // the clefts between the domes go out first

		// It tears apart from its thin places on, with ever softer edges. Sharp ones would look like a heap of leaves
		float tear = 0.60 * gas.a + 0.40 * pattern;
		float edge = 1.10 * over * over - 0.12;
		cover = smoothstep(edge, edge + 0.30 + 0.60 * over, tear) * smoothstep(0.30 * over, 0.55 + 0.40 * over, gas.a);
		// New fire wells up as a ball that gets larger
		float emerging = 1.0 - gl_Color.r;
		cover *= min(1.0, 8.0 * gl_Color.r) * smoothstep(1.4 * emerging - 0.45, 1.4 * emerging + 0.05, 1.0 - r2 + 0.35 * (pattern - 0.5));
		// Soot is not as dense as fire
		cover *= 1.0 - 0.45 * (1.0 - smoothstep(0.06, 0.24, heat)) * smoothstep(0.3, 0.7, over);
		// Thin gas is about as hot as what is around it, at the rim always orange. Thin soot in front of bright fire would look grey,
		// thin yellow gas in front of smoke olive. Not around thick soot, or that would have a glowing outline
		float least = min(0.38, whole * (0.18 + 0.80 * whole)) * smoothstep(0.10, 0.30, heat), most = max(0.36, 1.1 * whole);
		heat = mix(clamp(heat, least, most), heat, smoothstep(0.65, 1.0, cover));
		dense = 0.96;
	} else if (state.w > 0.5) {
		// The wall: ragged flames in front, glowing gas behind. It tears into large sheets that drift on
		float at = 0.5 + 0.5 * uv.y;
		vec3 coarse = texture2D(boil, vec2(uv.x / 3.0, 0.10 * at - 0.05 * over) + seed).rgb;
		vec2 p = vec2(uv.x + 0.30 * (coarse.b - 0.5) * (1.3 - at), 0.85 * at - 0.22 * over) + seed.yx;
		float lumps = texture2D(boil, p).r;
		float fine = texture2D(boil, p * vec2(3.0, 2.2) + 0.1 * coarse.gb).r;
		float pattern = 0.62 * lumps + 0.38 * fine;
		float front = 0.72 + 0.40 * (coarse.g - 0.5) + 0.26 * (pattern - 0.5);
		float body = clamp(at / front, 0.0, 1.0);
		body = body * body * (1.0 - smoothstep(front - 0.10, front, at));
		float strong = gl_Color.r;
		cover = smoothstep(0.10 - 0.25 * over, 0.75 + 0.55 * over, body * (0.45 + 0.75 * strong) + 0.9 * (pattern - 0.5) * (0.4 + over) - 1.15 * over * (1.4 - 0.6 * strong) + 0.10);
		heat = state.x * (0.20 + 0.55 * body + 0.55 * (pattern - 0.35)) * (0.75 + 0.35 * strong);
		cover *= pow(1.0 - over, 1.3);
		heat *= 1.0 - 0.45 * over;
		dense = 0.85;
	} else {
		// A trail: hot and dense right behind the piece, thin, torn and faint at its old end
		vec2 p = vec2(uv.x, uv.y * 0.09) + seed;
		vec3 lumps = texture2D(boil, p).rgb;
		float fine = texture2D(boil, p * 2.7 + 0.1 * lumps.gb).r;
		float pattern = 0.55 * lumps.r + 0.45 * fine;
		float across = uv.y + (lumps.g - 0.5) * (0.3 + 1.2 * over);
		float body = 1.0 - across * across;
		cover = smoothstep(0.0, 0.7, body + (0.7 + 1.0 * over) * (pattern - 0.5) - 0.85 * over);
		cover *= (1.0 - smoothstep(0.6, 1.0, abs(uv.y))) * (1.0 - over);
		heat = state.x * (0.35 + 0.60 * body + 0.7 * (pattern - 0.5));
		dense = 0.80;
	}
	cover *= gl_Color.a;
	gl_FragColor = vec4(glowing(heat) * cover, cover * dense);
}
