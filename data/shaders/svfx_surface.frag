// The boiling surface of a star. StarSurface puts it behind svfx_common.frag and multiplies it into the disc that the game drew:
// 0.5 changes nothing, 0 makes black, 1 twice as bright. pos is the place on the disc in star radii, tint the average colour of
// the star's own picture and not that of its corona, because pictures of other mods can look very different.
// Yellow, orange and red stars boil in cells: many quick ones on dwarfs, a few huge and slow ones on giants, with small ones inside.
// White and blue stars have no such cells and only shimmer. Over brown dwarfs drift banks of cloud.

uniform float radius; // of the star, in units of the map
uniform float pixel;  // units per pixel
uniform vec3 toX, toY, toZ; // turn a place on the visible side into one on the turning star, whose north is y

const float LOOP_SECONDS = 5780.0; // StarShader.TIME_PERIOD

vec3 hash3(vec3 p) {
	p = fract(mod(p, NOISE_PERIOD) * vec3(0.1031, 0.1030, 0.0973));
	p += dot(p, p.yxz + 33.33);
	return fract((p.xxy + p.yxx) * p.zyx);
}

// Three values of noise at once
vec3 noise3(vec3 p) {
	vec3 i = floor(p);
	vec3 f = p - i;
	f = f * f * (3.0 - 2.0 * f);
	return mix(
		mix(mix(hash3(i), hash3(i + vec3(1, 0, 0)), f.x),
			mix(hash3(i + vec3(0, 1, 0)), hash3(i + vec3(1, 1, 0)), f.x), f.y),
		mix(mix(hash3(i + vec3(0, 0, 1)), hash3(i + vec3(1, 0, 1)), f.x),
			mix(hash3(i + vec3(0, 1, 1)), hash3(i + vec3(1, 1, 1)), f.x), f.y), f.z);
}

struct Cell {
	float lane; // how much of a dark lane between cells this place is, 0 on average
	float heat; // of the gas, 0 on average
	float old;  // how far the cell is through its life, 0 to 1
	vec3 away;  // from the middle of the cell
};

// Mixes up the whole numbers from 0 to 288, and takes any up to 700. Cells don't use hash3, because pixels on both sides of a grid line have
// to agree about a cell to the last digit, or a cut shows there. Only whole numbers are that exact on every graphics card
float shuffled(float n) {
	return mod((34.0 * n + 10.0) * n, NOISE_PERIOD);
}

// Width of the grid that cells sit on, measured like the distances in cells(). Narrower ones cut straight sides into the cells
const float GRID = 1.3;

// Convection cells. Each wells up as a small hot spot, swells, pushes the others aside, cools down from the middle and sinks.
// p: a place on a sphere, one unit is about as wide as a cell. up: away from the middle of the sphere. sharp: how thin the lanes are.
// lives: about how many lives a cell has until time wraps. flow: how far cells are carried in one life
// Most of the shader's time goes into this. So every corner of the grid has one cell, and only the 8 corners around p are looked at
Cell cells(vec3 p, vec3 up, float sharp, float lives, vec3 flow) {
	// The grid wanders along a loop, or lanes would come back to the same places again and again. The flow carries every cell the other way,
	// so that it stays where it is on the star
	float way = 6.28318531 * time / LOOP_SECONDS;
	p = p * 1.12 / GRID + lives / 40.0 * vec3(cos(way), sin(way), cos(way + 0.8)); // 1.12, or the wide grid would make cells larger
	flow += 6.28318531 / 40.0 * GRID * vec3(-sin(way), cos(way), -sin(way + 0.8));
	vec3 i = floor(p);
	vec3 f = p - i;
	i = mod(i, NOISE_PERIOD);
	// Cells fade out before they are one grid width from their corner, because places farther away don't look at them
	vec3 nearLow = smoothstep(0.0, 0.25, 1.0 - f);
	vec3 nearHigh = smoothstep(0.0, 0.25, f);
	float passed = time / LOOP_SECONDS;
	// Something between a cell and a lane fills the gaps
	float sum = 0.7 * exp(-0.85 * sharp);
	float squares = sum * sum;
	Cell cell = Cell(0.0, 0.0, 0.0, vec3(0.0));
	for (int x = 0; x <= 1; x++) {
		float row = shuffled(i.x + float(x));
		for (int y = 0; y <= 1; y++) {
			float column = shuffled(row + i.y + float(y));
			for (int z = 0; z <= 1; z++) {
				vec3 at = vec3(float(x), float(y), float(z));
				float lot = shuffled(column + i.z + at.z); // all random numbers of a cell come from this one
				// 17 lengths of life, and each of them begins at 17 moments evenly. With other factors nearly all cells were in step for a while,
				// and the star pulsed. The count is a whole number, so that nothing jumps when time wraps
				float count = floor(lives * (0.8 + 0.5 * fract(lot * 0.0588 + 0.03)));
				float life = passed * count + fract(lot * 0.6194);
				float turn = floor(life);
				float age = life - turn;
				turn *= step(turn, count - 0.5);
				lot = shuffled(lot + mod(turn, NOISE_PERIOD)); // another place in every life
				vec3 now = fract(lot * vec3(0.8192, 0.6710, 0.5497)) - 0.5;
				vec2 kind = fract(lot * vec2(0.4186, 0.4678)); // how large and how hot it gets

				vec3 from = (f - at) * GRID - 0.9 * now - flow * (age - 0.5);
				// The middle belongs on the surface. Cells too far above or below it don't grow
				float height = dot(from, up);
				from -= up * height;
				float square = dot(from, from);
				float d = sqrt(square);
				float young = smoothstep(0.0, 0.45, age);
				float cooled = smoothstep(0.4, 0.9, age);
				float grown = young * (1.0 - smoothstep(0.6, 1.0, age)) * (1.0 - smoothstep(0.9, 1.2, abs(height)));
				float far = max(d - 0.55, 0.0); // the larger a cell gets, the harder it grows
				vec3 near = mix(nearLow, nearHigh, at);
				float w = near.x * near.y * near.z * min(10.0 * grown, 1.0)
						* exp(-sharp * (d + 2.5 * far * far + 0.9 - grown * (0.9 + 0.5 * kind.x * kind.x)));

				vec3 tear = from - 0.35 * now; // the cold spot sits beside the middle, so that the cell breaks open from one side
				float hot = exp((6.8 * young - 9.0) * square) * (1.0 - 0.6 * cooled) - 0.4 * cooled * exp(-6.0 * dot(tear, tear));
				sum += w;
				squares += w * w;
				cell.heat += w * hot * (0.5 + 0.5 * kind.y);
				cell.old += w * age;
				cell.away += w * from;
			}
		}
	}
	// Both minus their averages, which were measured all over the star, so that it keeps its colour. Heat keeps about 0.015 of it,
	// because main() takes that away again when it tames glaring spots
	cell.lane = 1.0 - squares / (sum * sum) - 0.857 + (0.1530 - 0.0109 * sharp) * sharp;
	cell.heat = cell.heat / sum - 0.122 - (0.0394 - 0.0042 * sharp) * sharp;
	cell.old /= sum;
	cell.away /= sum;
	return cell;
}

// Turns a place around the star's axis. laps: how often until time wraps, a whole number
vec3 drifted(vec3 p, float laps) {
	float angle = 6.28318531 * laps * time / LOOP_SECONDS;
	return vec3(p.x * cos(angle) + p.z * sin(angle), p.y, p.z * cos(angle) - p.x * sin(angle));
}

// How much is left of a pattern that repeats after so many pixels
float seen(float pixels) {
	return smoothstep(4.0, 10.0, pixels);
}

void main() {
	float r2 = dot(pos, pos);
	if (r2 >= 0.85) discard;
	float r = sqrt(r2);
	float edge = 1.0 - smoothstep(0.76, 0.92, r); // leaves the game's bright edge alone
	vec3 n = vec3(pos, sqrt(1.0 - r2));
	vec3 p = vec3(dot(toX, n), dot(toY, n), dot(toZ, n));
	vec3 globe = p;
	p = mat3(2.0, -1.0, 2.0, 2.0, 2.0, -1.0, -1.0, 2.0, 2.0) / 3.0 * p; // askew, or the grid of the noise shows as level and upright edges
	vec3 offset = vec3(seed * 97.0, seed * 53.0, seed * 31.0) + 40.0;

	// What kind of star it is. Pale stars have much blue, brown dwarfs little red
	float warm = 1.0 - smoothstep(0.25, 0.60, tint.b);
	float cloudy = warm * (1.0 - smoothstep(0.52, 0.72, tint.r));
	float boils = warm - cloudy;
	float shimmers = 1.0 - warm;
	// Red is full in some pictures of Unknown Skies, or the only colour. They are smooth too, so our lanes are the only ones there
	float full = warm * max(smoothstep(0.93, 0.97, tint.r), 1.0 - smoothstep(0.0, 0.15, tint.g));
	float giant = smoothstep(800.0, 1300.0, radius);

	float many = mix(8.5, 3.9, giant); // large cells side by side on one radius
	float lives = LOOP_SECONDS / mix(16.0, 47.0, giant); // the seconds one lives
	float size = radius / many / pixel * n.z; // of a large cell, in pixels
	float fine = seen(size * 0.38);
	float folds = seen(size * 0.10);
	float grains = seen(size * 0.04);

	// Three sizes of turbulence. It drifts along a circle, so that it can be slow on red giants and still ends where it began
	float turned = 6.28318531 * time / LOOP_SECONDS;
	vec3 drift = mix(46.0, 16.0, giant * boils) * vec3(cos(turned), sin(turned), 0.0);
	vec3 wide = noise3(p * many * 1.3 + offset + drift) - 0.5;
	vec3 close = noise3(p * many * 3.7 + offset.yzx + 2.0 * drift.yzx) - 0.5;
	vec3 fold = vec3(0.0);
	if (folds > 0.0) {
		fold = folds * (noise3(p * many * 11.0 + close * 2.0 + offset.zxy + vec3(time * 0.15, 0.0, 0.0)) - 0.5);
	}

	// How hot the gas is: 0 on average, mostly between -2 and 2
	float heat = 0.0;
	if (boils > 0.0) {
		// The turbulence bends the lanes, which would be straight otherwise. Here and there they are wide and faint
		vec3 warp = wide * 0.8 + close * 0.40 + fold * 0.07;
		vec3 q = p * many + offset + warp - p * dot(warp, p);
		float faint = smoothstep(-0.10, 0.22, wide.y + 0.6 * fine * close.z);
		float dark = 1.0 - 0.4 * full; // how dark lanes are. On a smooth picture dark ones look drawn
		Cell large = cells(q, p, min(mix(2.9, 2.2, faint), size * 0.30), lives, vec3(0.0));
		heat = mix(5.0, 2.8, giant) * large.heat - dark * mix(mix(2.9, 4.5, giant), 0.6, faint) * large.lane + 0.6 * fine * close.x;
		if (fine > 0.0) {
			// Large cells carry small ones from their middle to their lanes, and break up into them when they are old
			Cell small = cells(q * 2.6 + 17.0 + 0.25 * close.yzx, p, min(4.5, size * 0.12), lives * 1.9, large.away * 0.4);
			heat += fine * (1.8 * small.heat - dark * mix(0.5, 1.5, smoothstep(0.4, 0.8, large.old)) * small.lane);
		}
		heat *= boils;
	}
	if (shimmers > 0.0) {
		// Patterns that drift through each other brighten and fade without going anywhere
		vec3 other = noise3(p * many * mix(4.0, 2.3, giant) + wide * 1.2 + offset.zxy - vec3(time * 0.05, time * 0.05, 0.0)) - 0.5;
		float mottle = 4.0 * (other.x + 0.6 * fine * close.y + 0.6 * wide.z);
		heat += shimmers * (mottle + 0.35 * (mottle * mottle - 0.85)); // rather bright glints than dark spots, which would look like bruises
	}
	if (cloudy > 0.0) {
		// Long banks and a thin veil above them, which drifts faster
		vec3 bank = noise3(drifted(globe, 14.0) * vec3(4.0, 9.0, 4.0) + close * 0.35 + offset + vec3(0.0, 0.0, time * 0.05)) - 0.5;
		float veil = noise(drifted(globe, 33.0) * vec3(7.0, 18.0, 7.0) + bank * 2.5 + close * 0.5 + offset.yzx) - 0.5;
		heat += cloudy * (4.0 * bank.x + 3.5 * veil);
	}
	// Close up, finer folds and grains appear
	float detail = 1.8 * fold.x + 2.2 * (sqrt(fold.y * fold.y + 0.01 * folds * folds) - 0.17 * folds);
	if (grains > 0.0) {
		detail += grains * (noise(p * many * 27.0 + fold * 3.0 + offset - vec3(0.0, time * 0.25, 0.0)) - 0.5);
	}
	heat += mix(0.3, 1.0, boils) * detail;
	heat = heat / (1.0 + mix(0.8, 1.1, giant) * max(heat, 0.0)) + mix(0.24, 0.28, giant); // no glaring spots, and the average stays
	if (boils > 0.0) {
		// Some regions are calmer than others, on giants less so
		float strong = 2.0 * smoothstep(0.25, 0.75, noise(p * 3.2 + offset.yxz + vec3(0.0, 0.0, time * 0.05))) - 1.0;
		heat *= 1.0 + boils * mix(0.4, 0.2, giant) * strong;
	}

	// How much the brightness differs
	float contrast = boils * mix(mix(0.165, 0.135, smoothstep(0.2, 0.6, tint.g)) + 0.03 * full, mix(0.38, 0.25, full), giant)
			// Nearly white giants can only get darker, and a strong shimmer would look like stains on them
			+ shimmers * mix(0.052, mix(0.085, 0.030, smoothstep(0.92, 0.98, tint.g)), giant) + cloudy * 0.12;
	// A little darker towards the edge, so that it looks round, and brighter everywhere to make up for that
	heat = contrast * (heat + 0.14 - 0.4 * smoothstep(0.45, 0.85, r));

	// How much each colour changes: what a star has least of changes most, as in its picture. Red stars keep more red in their lanes and
	// lose more blue, or pale threads in the picture would turn grey there. Their bright cells gain more red, or dark threads would turn olive
	vec3 share = tint * vec3(0.2126, 0.7152, 0.0722); // of each colour in the brightness
	float light = share.r + share.g + share.b;
	float red = boils * (1.0 - smoothstep(0.42, 0.60, tint.g)); // orange stars too
	vec3 down = (1.05 - tint) * vec3(1.0 - 0.2 * red, 1.0, 1.0 + 0.5 * red);
	vec3 up = (1.05 - tint) * vec3(1.0 + 0.7 * red, 1.0, 1.0 + 0.5 * red);
	down *= light / dot(down, share);
	up *= light / dot(up, share) * (1.0 - 0.45 * full); // where red is full, brighter only means lemon yellow or flat patches
	vec3 change = up * max(heat, 0.0) + down * min(heat, 0.0);
	// Keeps the average, because brightening adds more than darkening takes away
	change -= 0.28 * contrast * (up - down) + 0.13 * contrast * contrast * (up * up + down * down);
	change *= 1.0 - 0.6 * shimmers * smoothstep(0.86, 0.95, tint.r); // nearly white pictures can only get darker
	gl_FragColor = vec4(clamp(0.5 * exp(change * edge * alpha) + dither(), 0.0, 1.0), 1.0);
}
