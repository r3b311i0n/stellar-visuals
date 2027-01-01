package stellarvisuals;

import org.lwjgl.opengl.GL11;

/**
 * Draws a whole FxPool at once. Call begin, then one of the draw methods for each pool, then end. Needs no shaders.
 * The preview uses this class too, so it must not know the game.
 */
public final class FxBatch {

    /** The middle of the glow picture makes a soft band: where across the sheet that line is, its lower end, and how long it is. */
    private static final float BAND = FxTiles.left(FxTiles.GLOW) + 0.5f * FxTiles.width(FxTiles.GLOW), BAND_LOW = FxTiles.bottom(FxTiles.GLOW),
            BAND_LONG = FxTiles.width(FxTiles.GLOW);

    /** Of a glow at a shield: at most this many steps, and direction and light at each corner. */
    private static final int STEPS = 40;
    private final float[] arcCos = new float[STEPS + 1], arcSin = new float[STEPS + 1], arcLight = new float[STEPS + 1];

    private float left, bottom, right, top;
    private float alphaMult;
    private int drawn;

    /** Only particles within these bounds are drawn. Always follow with {@link #end()}, in a finally block. */
    public void begin(float left, float bottom, float width, float height, float alphaMult) {
        this.left = left;
        this.bottom = bottom;
        this.right = left + width;
        this.top = bottom + height;
        this.alphaMult = alphaMult;
        drawn = 0;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
    }

    public void end() {
        GL11.glPopAttrib();
    }

    /** Particles drawn since begin. */
    public int drawn() {
        return drawn;
    }

    /** Things that shine: they only ever make the picture brighter. */
    public void drawLight(FxPool pool, int texture) {
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        drawColoured(pool, texture);
    }

    public void drawSmoke(FxPool pool, int texture) {
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        drawColoured(pool, texture);
    }

    private void drawColoured(FxPool pool, int texture) {
        if (pool.isEmpty()) {
            return;
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glBegin(GL11.GL_QUADS);
        for (int n = 0; n < pool.alive(); n++) {
            int i = pool.oldest(n);
            float width = visibleWidth(pool, i);
            if (width > 0f) {
                float p = Math.min(1f, 1.6f * pool.progress(i)); // the end colour is there before it fades
                GL11.glColor4f(mix(pool.red[i], pool.endRed[i], p), mix(pool.green[i], pool.endGreen[i], p),
                        mix(pool.blue[i], pool.endBlue[i], p), Math.min(1f, pool.brightness(i) * alphaMult));
                quad(pool, i, width);
            }
        }
        GL11.glEnd();
    }

    /** Glowing shield edges. Each has a wide, soft band that ends at the edge, and a thin line on the edge itself. */
    public void drawArcs(ShieldArcs arcs, int texture) {
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (int i = 0; i < arcs.capacity; i++) {
            float x = arcs.x[i], y = arcs.y[i], radius = arcs.radius[i], width = arcs.width[i], far = radius + width;
            if (arcs.owner(i) != null && radius > 0f && x + far > left && x - far < right && y + far > bottom && y - far < top) {
                int steps = corners(arcs, i);
                arc(arcs, i, steps, radius - width, radius, 0f, 0.5f, 0f);
                arc(arcs, i, steps, radius, radius + 0.4f * width, 0.5f, 1f, 0f);
                float line = 0.16f * width;
                arc(arcs, i, steps, radius - line, radius + line, 0f, 1f, 0.3f);
            }
        }
    }

    /** Works out what the three bands of a glow have in common. @return how many steps it has */
    private int corners(ShieldArcs arcs, int i) {
        float spread = arcs.spread(i) / arcs.radius[i], fade = arcs.fade(i);
        int steps = Math.min(STEPS, 6 + (int) (arcs.spread(i) / 12f));
        for (int n = 0; n <= steps; n++) {
            float along = 2f * n / steps - 1f;
            float turn = arcs.direction[i] + along * spread;
            arcCos[n] = (float) Math.cos(turn);
            arcSin[n] = (float) Math.sin(turn);
            arcLight[n] = Math.min(1f, arcs.brightness(i, along, fade) * alphaMult);
        }
        return steps;
    }

    /** @param from where across the glow picture the inner side is, from 0 to 1 */
    private void arc(ShieldArcs arcs, int i, int steps, float inner, float outer, float from, float to, float white) {
        float v0 = BAND_LOW + from * BAND_LONG, v1 = BAND_LOW + to * BAND_LONG;
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int n = 0; n <= steps; n++) {
            GL11.glColor4f(mix(arcs.red[i], 1f, white), mix(arcs.green[i], 1f, white), mix(arcs.blue[i], 1f, white), arcLight[n]);
            GL11.glTexCoord2f(BAND, v0);
            GL11.glVertex2f(arcs.x[i] + inner * arcCos[n], arcs.y[i] + inner * arcSin[n]);
            GL11.glTexCoord2f(BAND, v1);
            GL11.glVertex2f(arcs.x[i] + outer * arcCos[n], arcs.y[i] + outer * arcSin[n]);
        }
        GL11.glEnd();
        drawn += steps;
    }

    private boolean isOutside(float x, float y, float reach) {
        return x + reach < left || x - reach > right || y + reach < bottom || y - reach > top;
    }

    private float visibleWidth(FxPool pool, int i) {
        if (!pool.isVisible(i)) {
            return 0f;
        }
        float width = pool.width(i);
        return isOutside(pool.x[i], pool.y[i], width * 0.71f) ? 0f : width; // to the corner
    }

    private void quad(FxPool pool, int i, float width) {
        float half = width / 2f;
        float side = half * pool.stretch[i];
        float turn = (float) Math.toRadians(pool.angle[i]);
        float cos = (float) Math.cos(turn), sin = (float) Math.sin(turn);
        float x = pool.x[i], y = pool.y[i];
        float u = FxTiles.left(pool.tile[i]), v = FxTiles.bottom(pool.tile[i]), w = FxTiles.width(pool.tile[i]);
        GL11.glTexCoord2f(u, v);
        GL11.glVertex2f(x - half * cos + side * sin, y - half * sin - side * cos);
        GL11.glTexCoord2f(u + w, v);
        GL11.glVertex2f(x + half * cos + side * sin, y + half * sin - side * cos);
        GL11.glTexCoord2f(u + w, v + w);
        GL11.glVertex2f(x + half * cos - side * sin, y + half * sin + side * cos);
        GL11.glTexCoord2f(u, v + w);
        GL11.glVertex2f(x - half * cos - side * sin, y - half * sin + side * cos);
        drawn++;
    }

    private static float mix(float from, float to, float share) {
        return from + (to - from) * share;
    }
}
