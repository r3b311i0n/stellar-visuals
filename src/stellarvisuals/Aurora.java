package stellarvisuals;

import java.awt.Color;
import java.nio.ShortBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;

/**
 * How the curtains of an aurora move. Each of the three around a pole has a lower edge with folds, gaps, and rays that rise from it. All of
 * that only depends on the direction from the magnetic pole and on the time, so it is worked out once as a table. CityLights paints a still
 * aurora from it, AuroraFlow a moving one, and PolarLight those of magnetic fields. Shared with the preview tool.
 */
final class Aurora {

    /** Directions around the pole, moments in the table, and curtains of both poles. */
    static final int AROUND = 1024, MOMENTS = 64, BANDS = 6;
    /** Lines of the table. The first moment of each curtain comes again at its end, so that everything runs on without a jump. */
    static final int LINES = BANDS * (MOMENTS + 1);
    /** Seconds until it all starts again. */
    static final float LOOP = 128f;
    /** The edges are kept as degrees from the pole: this many, plus up to SPAN. */
    static final float NEAREST = 8f, SPAN = 40f;
    /** The magnetic poles lie beside the others, in radians. */
    static final float LEAN = 0.16f;

    private static volatile short[] table;
    private static boolean begun = false;

    private Aurora() {}

    /** @return whether table() has it ready. If not, a thread of its own begins to work it out */
    static boolean isReady() {
        if (table == null && !begun) {
            begun = true;
            Thread thread = new Thread(Aurora::table, "svfx aurora");
            thread.setDaemon(true);
            thread.start();
        }
        return table != null;
    }

    /**
     * Takes about a tenth of a second for the first time.
     * @return for each direction of each line the edge, how strong the curtain is, its wide and its fine rays, from 0 to 65535
     */
    static synchronized short[] table() {
        if (table == null) {
            short[] all = new short[LINES * AROUND * 4];
            for (int band = 0; band < BANDS; band++) {
                for (int moment = 0; moment <= MOMENTS; moment++) {
                    for (int i = 0; i < AROUND; i++) {
                        fill(all, band, moment, i);
                    }
                }
            }
            table = all;
        }
        return table;
    }

    /** Puts the table into a texture, for the shaders. */
    static void upload(int texture) {
        short[] values = table();
        ShortBuffer data = BufferUtils.createShortBuffer(values.length);
        data.put(values).flip();
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_PIXEL_STORE_BIT);
        try {
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 2);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            // 16 bits, or the edges would show steps
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA16, AROUND, LINES, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_SHORT, data);
        } finally {
            GL11.glPopClientAttrib();
            GL11.glPopAttrib();
        }
    }

    private static void fill(short[] all, int band, int moment, int i) {
        double angle = (i + 0.5) / AROUND * 2 * Math.PI;
        float x = (float) Math.cos(angle), y = (float) Math.sin(angle), t = (float) (moment % MOMENTS) / MOMENTS;
        int layer = 1000 + band * 1000, at = ((band * (MOMENTS + 1) + moment) * AROUND + i) * 4;
        float edge = 21f + 6.5f * (band / 2) + 9f * (noise(x, y, 1.6f, layer, t, 16) - 0.5f) + 3.5f * (noise(x, y, 6f, layer + 100, t, 21) - 0.5f)
                + 1.2f * (noise(x, y, 17f, layer + 200, t, 32) - 0.5f);
        all[at] = whole((edge - NEAREST) / SPAN);
        all[at + 1] = whole(noise(x, y, 2.3f, layer + 300, t, 13) * 1.7f - 0.45f);
        all[at + 2] = whole(noise(x, y, 13f, layer + 400, t, 16));
        all[at + 3] = whole((noise(x, y, 41f, layer + 500, t, 21) * 2f + noise(x, y, 95f, layer + 600, t, 32)) / 3f);
    }

    private static short whole(float share) {
        return (short) Math.round(65535f * Math.max(0f, Math.min(1f, share)));
    }

    /**
     * @param t     0 to 1, share of the loop
     * @param steps how often it becomes something new in one loop
     */
    private static float noise(float x, float y, float fine, int layer, float t, int steps) {
        // Every direction changes at another time, or the whole sky would move and rest together
        float time = t * steps + 0.5f * x + 0.35f * y + steps, u = x * fine + 200f, v = y * fine + 200f;
        int from = (int) time;
        float share = time - from;
        share = share * share * (3f - 2f * share);
        float one = CityPlan.noise(u, v, layer + from % steps), two = CityPlan.noise(u, v, layer + (from + 1) % steps);
        // Two patterns on top of each other are flatter than one
        return 0.5f + (one + (two - one) * share - 0.5f) / (float) Math.sqrt(share * share + (1f - share) * (1f - share));
    }

    /** At the lower edge. @param color the game draws the haze of this world with */
    static Color low(Color color) {
        return CityLights.blend(color, Color.WHITE, 0.25f);
    }

    /** Far above it. */
    static Color high(Color color) {
        return CityLights.blend(color, new Color(120, 60, 255), 0.35f);
    }
}
