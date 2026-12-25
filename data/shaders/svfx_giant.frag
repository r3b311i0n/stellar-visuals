#version 120
// Lets the clouds of a gas or ice giant drift. The still picture is moved along the wind for one cycle, then it starts again.
// Two copies half a cycle apart take turns, so nobody sees the start. Draws a map of the planet, not the planet itself.
// Works for surfaces and for the banks of cloud above them, whose opacity moves along.
varying vec2 pos;

uniform sampler2D still; // the picture as tools/make_giants.py made it, longitude and latitude
uniform sampler2D wind;  // red = to the east, green = to the north, 128 = calm, the square is the share of the fastest wind
uniform float phase;     // 0 to 1, how much of the cycle is over
uniform float reach;     // how far the fastest wind blows in one cycle, in radians

const float PI = 3.14159265;

// In texture units for one cycle. Toward the poles the same way covers more longitude, the limit keeps the pole itself calm.
vec2 way(vec2 uv) {
    vec2 v = (texture2D(wind, uv).rg * 255.0 - 128.0) / 127.0;
    v *= abs(v) * reach;
    return vec2(v.x / (2.0 * PI * max(sin(uv.y * PI), 0.08)), v.y / PI);
}

// Where this air was. The second look from the middle of the way keeps turning storms from growing.
vec2 origin(vec2 uv, float t) {
    return uv - t * way(uv - 0.5 * t * way(uv));
}

void main() {
    // Every region starts again at another time, or the whole planet would seem to pulse
    float shift = 0.5 + 0.25 * sin(pos.x * 4.0 * PI + 1.7 * sin(pos.y * 23.0)) + 0.25 * sin(pos.x * 10.0 * PI - pos.y * 41.0);
    float a = fract(phase + shift), b = fract(a + 0.5);
    float share = smoothstep(0.18, 0.82, 1.0 - abs(2.0 * a - 1.0)); // most of the time only one of the two shows
    vec2 one = origin(pos, a - 0.5), two = origin(pos, b - 0.5);

    vec4 mixed = mix(texture2D(still, two), texture2D(still, one), share);
    vec4 soft = mix(texture2D(still, two, 4.0), texture2D(still, one, 4.0), share);
    // Two different pictures on top of each other lose contrast in the fine details. These are similar, so only half of it has to come back.
    float lost = sqrt(share * share + (1.0 - share) * (1.0 - share));
    gl_FragColor = soft + (mixed - soft) * 1.12 / mix(1.0, lost, 0.5);
}
