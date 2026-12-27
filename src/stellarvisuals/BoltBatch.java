package stellarvisuals;

import org.lwjgl.opengl.GL11;

/**
 * Draws the bolts of a storm, without pictures or shaders. The game's upper layer of clouds hides nine tenths of what lies below it, so
 * a bolt is drawn twice: under it, where it shows through real gaps, and above it, where it surfaces in some places and sinks in others.
 * The preview uses this class too, so it must not know the game.
 */
public final class BoltBatch {

    private static final float[] CORE = {1f, 0.97f, 1f}, HALO = {175 / 255f, 120 / 255f, 1f};
    /** Half of the width in units, and the least in pixels. */
    private static final float CORE_HALF = 1.5f, HALO_HALF = 6.5f, CORE_LEAST = 1.5f, HALO_LEAST = 4f;
    /** Cross-section of a line from its middle to its edge: place and brightness. */
    private static final float[] CORE_AT = {0f, 1f}, CORE_LIGHT = {1f, 0f}, HALO_AT = {0f, 0.3f, 0.65f, 1f}, HALO_LIGHT = {1f, 0.5f, 0.12f, 0f};
    /** Radius of the light on a struck ship. On the map ships are 15 to 30 units long. */
    private static final float SHIP = 32f;
    private static final int CORNERS = 14;
    /** Directions to the corners of a spot, the first one twice. */
    private static final float[] COS = new float[CORNERS + 1], SIN = new float[CORNERS + 1];

    static {
        for (int k = 0; k <= CORNERS; k++) {
            double angle = 2 * Math.PI * k / CORNERS;
            COS[k] = (float) Math.cos(angle);
            SIN[k] = (float) Math.sin(angle);
        }
    }

    private static final float[] SPOT_AT = {0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f}, SPOT_LIGHT = {1f, 0.86f, 0.53f, 0.22f, 0.05f, 0f};

    /** How much of a line sinks into the upper clouds, from 0 to 1. */
    public float buried = 0.25f;
    /** How strongly the cloud around it lights up. */
    public float glow = 0.8f;
    /** Strength of the core and the halo above the clouds. */
    public float core = 0.65f, halo = 0.35f;

    private float unitsPerPixel, alphaMult;
    private final float[] px = new float[200], py = new float[200], nx = new float[200], ny = new float[200], shine = new float[200];
    private int size;

    /**
     * Always follow with {@link #end()}, in a finally block.
     *
     * @param unitsPerPixel how far away the view is
     * @param alphaMult     how much of the clouds is visible, times the strength from the settings
     */
    public void begin(float unitsPerPixel, float alphaMult) {
        this.unitsPerPixel = unitsPerPixel;
        this.alphaMult = alphaMult;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
    }

    public void end() {
        GL11.glPopAttrib();
    }

    /** Between the game's flash and the upper clouds. */
    public void drawBelow(StormBolts bolts) {
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int i = 0; i < StormBolts.CAPACITY; i++) {
            if (bolts.lit(i)) {
                lines(bolts, i, 1f, 0.3f, false);
            }
        }
    }

    /** Above the upper clouds, below slipstreams and fleets. */
    public void drawAbove(StormBolts bolts) {
        // Multiplies what is already there, so the cloud keeps its folds and empty space stays dark
        GL11.glBlendFunc(GL11.GL_DST_COLOR, GL11.GL_ONE);
        for (int i = 0; i < StormBolts.CAPACITY; i++) {
            if (bolts.lit(i)) {
                cloudLight(bolts, i);
            }
        }
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int i = 0; i < StormBolts.CAPACITY; i++) {
            if (bolts.lit(i)) {
                lines(bolts, i, core, halo, true);
            }
        }
    }

    /** Above the fleets: light on the ships that are struck. */
    public void drawStruck(StormBolts bolts) {
        for (int i = 0; i < StormBolts.CAPACITY; i++) {
            if (bolts.lit(i) && bolts.strike[i] && bolts.held(i)) {
                float light = bolts.light[i] * bolts.strength[i] * bolts.visible[i] * alphaMult;
                GL11.glBlendFunc(GL11.GL_DST_COLOR, GL11.GL_ONE);
                spot(bolts.toX[i], bolts.toY[i], SHIP, 0.9f * light, 0.85f * light, light);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                spot(bolts.toX[i], bolts.toY[i], Math.max(5f, 4f * unitsPerPixel), 0.7f * light, 0.65f * light, 0.7f * light);
            }
        }
    }

    private void cloudLight(StormBolts bolts, int i) {
        BoltShape shape = bolts.shape[i];
        // Weaker close up. There it fills so much of the screen that its flicker could harm people who are sensitive to that
        float light = glow * Math.min(1f, 0.4f + 0.6f * unitsPerPixel) * bolts.light[i] * bolts.strength[i] * bolts.visible[i] * alphaMult;
        float dx = bolts.toX[i] - bolts.fromX[i], dy = bolts.toY[i] - bolts.fromY[i];
        int last = shape.first[1] - 1, spots = Math.max(3, Math.round(bolts.length[i] / 28f)); // not the length now, or the light would jump
        for (int n = 0; n <= spots; n++) {
            // the average of a few points: the light follows the line only roughly
            int at = Math.round(last * n / (float) spots), from = Math.max(0, at - 4), to = Math.min(last, at + 4);
            float x = 0f, y = 0f;
            for (int k = from; k <= to; k++) {
                x += shape.x[k] / (to - from + 1);
                y += shape.y[k] / (to - from + 1);
            }
            float wx = bolts.fromX[i] + dx * x - dy * y, wy = bolts.fromY[i] + dy * x + dx * y;
            float part = 0.42f * light * (n == 0 || n == spots ? 0.5f : 1f) * (0.55f + 0.9f * noise(wx / 60f + 7.3f, wy / 60f));
            spot(wx, wy, 78f, 0.95f * part, 0.88f * part, part);
        }
    }

    private void lines(StormBolts bolts, int i, float coreStrength, float haloStrength, boolean sinks) {
        BoltShape shape = bolts.shape[i];
        float alpha = bolts.strength[i] * bolts.visible[i] * alphaMult, scale = (float) Math.hypot(bolts.toX[i] - bolts.fromX[i], bolts.toY[i] - bolts.fromY[i]);
        // Steps of at least three pixels, or the edges of the line would fold over at its bends
        int every = Math.max(1, (int) Math.ceil(3f * unitsPerPixel / BoltShape.STEP));
        // The halo is wide and needs larger steps, but not so large that it cuts corners
        int haloEvery = Math.max(every, Math.round(2.4f * Math.max(HALO_HALF, HALO_LEAST * unitsPerPixel) / BoltShape.STEP));
        for (int line = 0; line < shape.lines; line++) {
            float light = line == 0 ? bolts.light[i] : bolts.branches[i];
            int points = shape.first[line + 1] - shape.first[line];
            if (light < 0.01f || line > 0 && points * BoltShape.STEP < 5f * unitsPerPixel) {
                continue;
            }
            float bright = alpha * shape.strength[line] * light;
            collect(bolts, i, line, haloEvery, sinks);
            strip(Math.max(HALO_HALF * shape.width[line], HALO_LEAST * unitsPerPixel), HALO_AT, HALO_LIGHT, HALO[0], HALO[1], HALO[2], haloStrength * bright);
            collect(bolts, i, line, every, sinks);
            float half = CORE_HALF * shape.width[line], least = CORE_LEAST * unitsPerPixel;
            float thin = Math.min(1f, 0.45f + 0.55f * half / least); // too thin for the screen: darker instead
            float white = Math.min(1f, 1.3f * light); // turns violet as it fades
            strip(Math.max(half, least), CORE_AT, CORE_LIGHT, mix(HALO[0], CORE[0], white), mix(HALO[1], CORE[1], white), 1f, coreStrength * bright * thin);
        }
    }

    /** Puts every n-th point of a line in its place, with the direction across the line. */
    private void collect(StormBolts bolts, int i, int line, int every, boolean sinks) {
        BoltShape shape = bolts.shape[i];
        float dx = bolts.toX[i] - bolts.fromX[i], dy = bolts.toY[i] - bolts.fromY[i];
        int first = shape.first[line], last = shape.first[line + 1] - 1;
        size = 0;
        for (int k = first; ; k = Math.min(last, k + every)) {
            float x = bolts.fromX[i] + dx * shape.x[k] - dy * shape.y[k], y = bolts.fromY[i] + dy * shape.x[k] + dx * shape.y[k];
            px[size] = x;
            py[size] = y;
            float seen = sinks ? surface(x, y) : 1f;
            if (bolts.strike[i] && sinks) {
                seen = mix(seen, 1f, Math.max(0f, Math.min(1f, (shape.x[k] - 0.45f) / 0.35f))); // it comes out of the cloud towards the ship
            }
            if (line == 0 && bolts.strike[i] && !bolts.held(i)) {
                seen *= Math.min(1f, 0.15f + 6f * (last - k) / (last - first)); // the ship no longer covers its end
            }
            shine[size++] = shape.fade[k] * seen;
            if (k == last) {
                break;
            }
        }
        for (int k = 0; k < size; k++) {
            int a = Math.max(0, k - 1), b = Math.min(size - 1, k + 1);
            float inX = px[k] - px[a], inY = py[k] - py[a], outX = px[b] - px[k], outY = py[b] - py[k];
            float in = Math.max(1e-6f, (float) Math.hypot(inX, inY)), out = Math.max(1e-6f, (float) Math.hypot(outX, outY));
            float tx = inX / in + outX / out, ty = inY / in + outY / out, both = Math.max(1e-6f, (float) Math.hypot(tx, ty));
            float wider = Math.min(1.4f, k == 0 || k == size - 1 ? 1f : 2f / both); // keeps its width at bends
            nx[k] = -ty / both * wider;
            ny[k] = tx / both * wider;
        }
    }

    private void strip(float half, float[] at, float[] light, float red, float green, float blue, float alpha) {
        for (int side = -1; side <= 1; side += 2) {
            for (int band = 0; band < at.length - 1; band++) {
                GL11.glBegin(GL11.GL_QUAD_STRIP);
                for (int k = 0; k < size; k++) {
                    for (int edge = band; edge <= band + 1; edge++) {
                        float far = side * half * at[edge];
                        GL11.glColor4f(red, green, blue, Math.min(1f, alpha * light[edge] * shine[k]));
                        GL11.glVertex2f(px[k] + far * nx[k], py[k] + far * ny[k]);
                    }
                }
                GL11.glEnd();
            }
        }
    }

    /** A round, soft light. The colour already holds its strength. */
    private static void spot(float x, float y, float radius, float red, float green, float blue) {
        for (int ring = 0; ring < SPOT_AT.length - 1; ring++) {
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            for (int k = 0; k <= CORNERS; k++) {
                float cos = radius * COS[k], sin = radius * SIN[k];
                for (int edge = ring; edge <= ring + 1; edge++) {
                    float light = SPOT_LIGHT[edge];
                    GL11.glColor4f(Math.min(1f, red * light), Math.min(1f, green * light), Math.min(1f, blue * light), 1f);
                    GL11.glVertex2f(x + cos * SPOT_AT[edge], y + sin * SPOT_AT[edge]);
                }
            }
            GL11.glEnd();
        }
    }

    /** How far a line shows at this place above the clouds, from 0 to 1. Belongs to the place, so branches sink together with their line. */
    private float surface(float x, float y) {
        float height = 0.7f * noise(x / 42f, y / 42f) + 0.3f * noise(x / 17f + 31.7f, y / 17f), t = (height - buried * 1.1f - 0.12f) / 0.22f;
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3f - 2f * t);
    }

    /** Smooth random hills from 0 to 1, about one unit apart. */
    private static float noise(float x, float y) {
        int left = (int) Math.floor(x), low = (int) Math.floor(y);
        float u = x - left, v = y - low;
        u = u * u * (3f - 2f * u);
        v = v * v * (3f - 2f * v);
        return mix(mix(dice(left, low), dice(left + 1, low), u), mix(dice(left, low + 1), dice(left + 1, low + 1), u), v);
    }

    private static float dice(int x, int y) {
        int h = x * 374761393 + y * 668265263;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xFFFF) / 65535f;
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
