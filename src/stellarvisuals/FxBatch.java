package stellarvisuals;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * Draws a whole FxPool at once. Call begin, then one of the draw methods for each pool, then end. Works without shaders.
 * The preview uses this class too, so it must not know the game.
 */
public final class FxBatch {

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
        GL20.glUseProgram(0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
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
        for (int n = 0; n < pool.capacity; n++) {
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

    /**
     * @param covers  whether the fire hides what is behind it. Not if there is already a glow, which it would darken
     * @param program from FireShader, or 0 to do without: then every puff has one colour and fades evenly
     */
    public void drawFire(FxPool pool, int texture, boolean covers, int program) {
        if (pool.isEmpty()) {
            return;
        }
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        if (program == 0) {
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        } else {
            GL20.glUseProgram(program);
            GL11.glBlendFunc(GL11.GL_ONE, covers ? GL11.GL_ONE_MINUS_SRC_ALPHA : GL11.GL_ONE_MINUS_SRC_COLOR);
        }
        GL11.glBegin(GL11.GL_QUADS);
        for (int n = 0; n < pool.capacity; n++) {
            int i = pool.oldest(n);
            float width = visibleWidth(pool, i);
            if (width <= 0f) {
                continue;
            }
            float p = pool.progress(i);
            float heat = pool.heat[i] * cooling(p);
            if (program == 0) {
                // The same colours as in svfx_fire.frag
                float cold = 1f - Math.min(1f, heat * 0.7f);
                float shade = 3.2f * cold * cold;
                float glow = Math.min(1f, 0.25f + 1.1f * heat);
                GL11.glColor4f(glow * (float) Math.pow(pool.red[i], shade), glow * (float) Math.pow(pool.green[i], shade),
                        glow * (float) Math.pow(pool.blue[i], shade), Math.min(1f, 0.55f * (1f - p) * pool.brightness(i) * alphaMult));
            } else {
                GL11.glColor4f(pool.red[i], pool.green[i], pool.blue[i], Math.min(1f, pool.brightness(i) * alphaMult));
                GL13.glMultiTexCoord4f(GL13.GL_TEXTURE1, heat, p, i * 7.3f, pool.age[i]);
            }
            quad(pool, i, width);
        }
        GL11.glEnd();
        if (program != 0) {
            GL20.glUseProgram(0);
        }
    }

    /** Cools down quickly at first, then ever more slowly. */
    private static float cooling(float progress) {
        return 0.30f * (1f - progress) + 0.70f * (float) Math.exp(-3.2f * progress);
    }

    private float visibleWidth(FxPool pool, int i) {
        if (!pool.isVisible(i)) {
            return 0f;
        }
        float width = pool.width(i);
        float reach = width * 0.71f; // to the corner
        return pool.x[i] + reach < left || pool.x[i] - reach > right || pool.y[i] + reach < bottom || pool.y[i] - reach > top ? 0f : width;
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
