#version 120
// A moving aurora around both magnetic poles of a world, together with its city lights. Draws a map of the planet, not the planet itself.
// The same formula as CityLights.aurora in Java, which paints a still one where shaders can't be used.
varying vec2 pos; // longitude and latitude, 0 to 1

uniform sampler2D lights; // the city lights
uniform sampler2D table;  // see Aurora.java. Across: direction from the pole. Down: 65 moments of the first curtain, then the next one
uniform float time;       // 0 to 1, share of the loop
uniform float strong;
uniform vec3 low;         // colour at the lower edge of a curtain
uniform vec3 high;        // and far above it
uniform vec3 tint;        // the game multiplies the picture with it

const float PI = 3.14159265;
const float LEAN = 0.16, NEAREST = 8.0, SPAN = 40.0; // as in Aurora.java
const float MOMENTS = 64.0, LINES = 390.0;
const float TONE = 1.9, PEAK = 0.56;                 // as in CityLights.java

vec4 look(float around, float band) {
    return texture2D(table, vec2(around, (band * (MOMENTS + 1.0) + time * MOMENTS + 0.5) / LINES));
}

void main() {
    vec4 still = texture2D(lights, pos);
    float latitude = (pos.y - 0.5) * PI, around = pos.x * 2.0 * PI, side = latitude > 0.0 ? 1.0 : -1.0;
    vec3 p = vec3(cos(latitude) * cos(around), cos(latitude) * sin(around), sin(latitude) * side);
    vec2 q = vec2(p.x * cos(LEAN) - p.z * sin(LEAN), p.y);
    float off = degrees(acos(clamp(p.x * sin(LEAN) + p.z * cos(LEAN), -1.0, 1.0)));
    float way = atan(q.y, q.x) / (2.0 * PI);

    vec3 sky = vec3(0.0);
    for (int k = 0; k < 3; k++) {
        float band = float(k) * 2.0 + (side > 0.0 ? 1.0 : 0.0), turns = (k == 1 ? -1.0 : 1.0) * side;
        vec2 shape = look(way, band).rg;
        float up = shape.r * SPAN + NEAREST - off;
        if (up < -9.0 || up > 18.0) {
            continue;
        }
        // The rays run along the curtain, the fine ones faster. Whole turns, so that the loop closes
        float ray = 0.55 * look(way + turns * time, band).b + 0.45 * look(way + 2.0 * turns * time, band).a;
        float hem = exp(-(up - 0.3) * (up - 0.3) / 0.35);
        float veil = up < 0.0 ? exp(-up * up * 4.0) : exp(-up / (1.2 + 6.0 * ray * ray));
        float light = shape.g * (0.55 * hem * ray + 0.62 * veil * (0.2 + ray) + 0.07 * exp(-abs(up) / 4.0));
        sky += strong * light * mix(low, high, clamp(up / 7.0, 0.0, 1.0));
    }
    if (max(sky.r, max(sky.g, sky.b)) < 0.001) {
        gl_FragColor = still;
        return;
    }
    // The lights went through the tone curve already. It is undone, so that both can be added
    vec3 seen = still.rgb * tint;
    float most = max(seen.r, max(seen.g, seen.b));
    vec3 sum = sky + (most > 0.0 ? seen / most * -log(1.0 - min(0.97, most / PEAK)) / TONE : vec3(0.0));
    most = max(sum.r, max(sum.g, sum.b));
    float white = 0.14 * clamp((most - 0.9) / 2.2, 0.0, 1.0);
    gl_FragColor = vec4(PEAK * (1.0 - exp(-most * TONE)) * mix(sum / most, vec3(1.0), white) / tint, 1.0);
}
