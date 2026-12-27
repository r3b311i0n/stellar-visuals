package stellarvisuals;

import java.util.Arrays;

/**
 * Turns the points a fleet's ship has left behind into a smooth ribbon. Call begin, add for each point from the oldest to
 * the newest, then finish. The preview uses this class too, so it must not know the game.
 */
public final class TrailShape {

    /** Width at the start and what is added until the end, in start widths. The game's trail goes from 1 to 8.5, but its rim is faint. */
    private static final float START = 1.8f, GROWTH = 5f;
    /** The same for the bright line in the middle. */
    private static final float CORE_START = 0.55f, CORE_GROWTH = 0.9f;

    /** On the way, a point only counts after so many units or pixels, or if the trail turns by so many degrees. */
    private static final float STEP = 8f, STEP_PIXELS = 3f;
    private static final float TURN = (float) Math.cos(Math.toRadians(5));

    /** The core is never thinner than so many pixels, or it would flicker. It becomes darker instead. */
    private static final float CORE_PIXELS = 1.5f;

    /** Half the width compared to the radius of a turn. At 1 the inside of the ribbon would fold. */
    private static final float INSIDE = 0.9f;
    /** Half the width may change by this much per unit of length, so that sharp turns don't pinch the ribbon. */
    private static final float SLOPE = 0.35f;
    /** Stands for a length of 0. */
    private static final float NOWHERE = 1e-6f;

    int size;
    /** Middle of the ribbon, and the direction across it with length 1. */
    float[] x = new float[128], y = new float[128], acrossX = new float[128], acrossY = new float[128];
    /** Half the width of ribbon and core in units. */
    float[] half = new float[128], coreHalf = new float[128];
    /** Brightness of the core compared to a normal one. */
    float[] core = new float[128];
    /** 0 = new, 1 = gone. */
    float[] age = new float[128];
    /** Brightness. */
    float[] light = new float[128];
    /** Where the point is on the trail. Stays the same as long as the point exists. */
    float[] along = new float[128];
    private float[] width = new float[128];

    private float unitsPerPixel;
    /** The last point was left out. It waits behind those that count, and is still needed if it turns out to be the last one of its kind. */
    private boolean skipped;

    /** @param unitsPerPixel how far the map is zoomed out */
    public void begin(float unitsPerPixel) {
        this.unitsPerPixel = unitsPerPixel;
        size = 0;
        skipped = false;
    }

    /** @param width at the start of the trail. @param age 0 to 1. @param light brightness */
    public void add(float x, float y, float width, float age, float light, float along) {
        if (!(age >= 0f && age <= 1f) || Float.isNaN(x + y + width + light + along)) {
            return; // the game computes 0/0 for ships that go dark
        }
        if (size > 0) {
            int last = size - 1;
            float dx = x - this.x[last], dy = y - this.y[last];
            float distance = (float) Math.sqrt(dx * dx + dy * dy);
            if (distance < 0.01f) {
                return; // the game adds some points twice
            }
            boolean switches = light > 0f != this.light[last] > 0f;
            if (!switches && size > 1 && distance < Math.max(STEP, STEP_PIXELS * unitsPerPixel)) {
                float bx = this.x[last] - this.x[last - 1], by = this.y[last] - this.y[last - 1];
                float straight = (dx * bx + dy * by) / (distance * (float) Math.sqrt(bx * bx + by * by));
                if (straight > TURN) {
                    set(x, y, width, age, light, along);
                    skipped = true;
                    return;
                }
            }
            if (switches && skipped) {
                size++;
            }
        }
        set(x, y, width, age, light, along);
        size++;
        skipped = false;
    }

    /** Writes a point behind the last one. It counts once size grows. */
    private void set(float x, float y, float width, float age, float light, float along) {
        if (size == this.x.length) {
            grow();
        }
        this.x[size] = x;
        this.y[size] = y;
        this.width[size] = width;
        this.age[size] = age;
        this.light[size] = light;
        this.along[size] = along;
    }

    private void grow() {
        int n = 2 * x.length;
        x = Arrays.copyOf(x, n);
        y = Arrays.copyOf(y, n);
        acrossX = Arrays.copyOf(acrossX, n);
        acrossY = Arrays.copyOf(acrossY, n);
        half = Arrays.copyOf(half, n);
        coreHalf = Arrays.copyOf(coreHalf, n);
        core = Arrays.copyOf(core, n);
        age = Arrays.copyOf(age, n);
        light = Arrays.copyOf(light, n);
        along = Arrays.copyOf(along, n);
        width = Arrays.copyOf(width, n);
    }

    /** @return false if there is nothing to draw */
    public boolean finish() {
        if (skipped) {
            size++;
        }
        if (size < 2) {
            return false;
        }
        boolean visible = false;
        for (int i = 0; i < size; i++) {
            visible |= light[i] > 0f;
            int before = Math.max(0, i - 1), after = Math.min(size - 1, i + 1);
            float inX = x[i] - x[before], inY = y[i] - y[before], outX = x[after] - x[i], outY = y[after] - y[i];
            float in = length(inX, inY), out = length(outX, outY);
            // The middle between both directions. At the ends there is only one
            float dx = inX / in + outX / out, dy = inY / in + outY / out;
            float length = length(dx, dy);
            if (length < 0.05f) { // straight back
                dx = outX / out;
                dy = outY / out;
                length = 1f;
            }
            acrossX[i] = -dy / length;
            acrossY[i] = dx / length;

            half[i] = 0.5f * width[i] * (START + GROWTH * age[i]);
            float normal = 0.5f * width[i] * (CORE_START + CORE_GROWTH * age[i]);
            coreHalf[i] = Math.max(normal, 0.5f * CORE_PIXELS * unitsPerPixel);
            core[i] = normal / coreHalf[i];
            if (before != i && after != i && in > NOWHERE && out > NOWHERE) { // where two points coincide there is no turn to measure
                float cross = Math.abs(inX * outY - inY * outX) / (in * out);
                float dot = (inX * outX + inY * outY) / (in * out);
                float room = INSIDE * 0.5f * (in + out);
                // Most bends are gentle and leave room enough. An angle is never larger than its tangent, so that shows without atan2, which is slow
                if (dot <= 0f || half[i] * cross * 1.001f > room * dot) {
                    float turn = (float) Math.atan2(cross, dot);
                    if (turn > 1e-3f) {
                        half[i] = Math.min(half[i], room / turn);
                    }
                }
            }
        }
        for (int i = 1; i < size; i++) {
            half[i] = Math.min(half[i], half[i - 1] + SLOPE * length(x[i] - x[i - 1], y[i] - y[i - 1]));
        }
        for (int i = size - 2; i >= 0; i--) {
            half[i] = Math.min(half[i], half[i + 1] + SLOPE * length(x[i] - x[i + 1], y[i] - y[i + 1]));
        }
        return visible;
    }

    /** Never 0, so that the direction at the ends comes from the other side alone. */
    private static float length(float x, float y) {
        return Math.max(NOWHERE, (float) Math.sqrt(x * x + y * y));
    }
}
