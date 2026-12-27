package stellarvisuals;

import java.nio.FloatBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * Draws a whole FxPool at once. Call begin, then one of the draw methods for each pool, then end. Works without shaders.
 * The preview uses this class too, so it must not know the game.
 */
public final class FxBatch {

    /** Heat and the red, green and blue it has, as in svfx_blaze.frag, for the way without shaders. */
    private static final float[][] GLOWING = {{0.02f, 0.045f, 0.038f, 0.034f}, {0.15f, 0.24f, 0.115f, 0.042f}, {0.30f, 0.74f, 0.345f, 0.080f},
            {0.45f, 1f, 0.54f, 0.135f}, {0.63f, 1f, 0.73f, 0.31f}, {0.84f, 1f, 0.89f, 0.62f}, {1.05f, 1f, 0.985f, 0.94f}};

    private final FloatBuffer colour = BufferUtils.createFloatBuffer(4);
    /** Of a glow at a shield: at most this many steps, and direction and light at each corner. */
    private static final int STEPS = 40;
    private final float[] arcCos = new float[STEPS + 1], arcSin = new float[STEPS + 1], arcLight = new float[STEPS + 1];

    private float left, bottom, right, top;
    private float alphaMult;
    private int drawn;
    /** Knows already where its noise is. */
    private int knownProgram = 0;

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

    /**
     * @param covers  whether the fire hides what is behind it. Not if there is already a glow, which it would darken
     * @param program from FlameShader, or 0 to do without: then every puff has one colour and fades evenly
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
        for (int n = 0; n < pool.alive(); n++) {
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

    /**
     * The fire of exploding ships, from below to above: its light, walls of fire, small pieces with their trails, puffs, and
     * the large pieces.
     *
     * @param sheet   svfx_fx_blaze.png
     * @param boil    svfx_fx_boil.png
     * @param light   svfx_fx_light.png
     * @param debris  svfx_fx_pieces.png
     * @param program from FlameShader, or 0 to do without
     */
    public void drawBlaze(Blaze blaze, int sheet, int boil, int light, int debris, int program) {
        if (blaze.isEmpty()) {
            return;
        }
        drawSmoke(blaze.glow, light); // covers instead of adding up, see drawFlash
        drawLight(blaze.shine, light);
        boolean plain = program == 0;
        if (!plain) {
            prepare(program, boil);
        }
        // Without the shader, a soft band has to do for walls and trails
        GL11.glBlendFunc(plain ? GL11.GL_SRC_ALPHA : GL11.GL_ONE, plain ? GL11.GL_ONE : GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, plain ? light : sheet);
        GL20.glUseProgram(program);
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < blaze.rings.capacity; i++) {
            if (blaze.rings.isVisible(i) && blaze.rings.fire[i]) {
                wall(blaze.rings, i, plain);
            }
        }
        for (int i = 0; i < blaze.trails.capacity; i++) {
            if (blaze.trails.isVisible(i)) {
                trail(blaze.trails, i, plain);
            }
        }
        GL11.glEnd();
        GL20.glUseProgram(0);
        drawSmoke(blaze.pieces, debris);

        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sheet);
        GL11.glBlendFunc(plain ? GL11.GL_SRC_ALPHA : GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL20.glUseProgram(program);
        if (!plain) {
            GL11.glBegin(GL11.GL_QUADS);
        }
        FxPool pool = blaze.puffs;
        for (int n = 0; n < pool.alive(); n++) {
            int i = pool.oldest(n);
            float width = visibleWidth(pool, i);
            if (width <= 0f) {
                continue;
            }
            // Fire that has just welled up is hotter than what is around it
            float risen = pool.age[i] < pool.rise[i] ? pool.age[i] / pool.rise[i] : 1f;
            float heat = pool.heat[i] * (blaze.burst[i] ? 1f : 1f + 0.18f * risen * (float) Math.exp(-1.3f * pool.age[i]));
            if (plain) {
                plainPuff(blaze, i, width, heat * (0.7f + 0.3f * risen));
            } else {
                billow(blaze, i, width, heat, risen);
            }
        }
        if (plain) {
            GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_MODULATE);
        } else {
            GL11.glEnd();
        }
        GL20.glUseProgram(0);
        drawSmoke(blaze.chunks, debris);
    }

    /** A puff for the shader, which has to know where in the whole fire each corner is. */
    private void billow(Blaze blaze, int i, float width, float heat, float risen) {
        FxPool pool = blaze.puffs;
        int ship = blaze.ship[i];
        float half = width / 2f, mirror = pool.stretch[i], turn = (float) Math.toRadians(pool.angle[i]);
        float cos = (float) Math.cos(turn), sin = (float) Math.sin(turn);
        float rollX = blaze.rollX[i] * cos + blaze.rollY[i] * sin, rollY = (blaze.rollY[i] * cos - blaze.rollX[i] * sin) * mirror;
        float u = FxTiles.left(pool.tile[i]), v = FxTiles.bottom(pool.tile[i]), w = FxTiles.width(pool.tile[i]);
        boolean alone = blaze.alone[i];
        float rolled = blaze.rolled(i), seconds = alone ? aloneSeconds(pool.progress(i)) : blaze.ships.cooling(ship);
        float scale = 1f / (alone ? 2f * width : blaze.ships.radius(ship));
        float middleX = alone ? pool.x[i] : blaze.ships.x[ship], middleY = alone ? pool.y[i] : blaze.ships.y[ship];
        GL11.glColor4f(risen, 0.5f + 0.5f * rollX, 0.5f + 0.5f * rollY, Math.min(1f, pool.alpha[i] * alphaMult));
        GL13.glMultiTexCoord4f(GL13.GL_TEXTURE1, heat, alone ? 0.35f + 0.65f * pool.progress(i) : pool.progress(i), i * 7.3f + 10000f * blaze.ships.seed[ship],
                (w > 0.3f ? 4f : 2f) + Math.min(1.9f, blaze.wide[i] / blaze.ships.reach[ship]));
        for (int corner = 0; corner < 4; corner++) {
            float right = corner == 1 || corner == 2 ? 1f : 0f, up = corner >= 2 ? 1f : 0f;
            float dx = (2f * right - 1f) * half, dy = (2f * up - 1f) * half * mirror;
            float x = pool.x[i] + dx * cos - dy * sin, y = pool.y[i] + dx * sin + dy * cos;
            GL13.glMultiTexCoord4f(GL13.GL_TEXTURE2, (x - middleX) * scale, (y - middleY) * scale, rolled, seconds);
            GL11.glTexCoord2f(u + right * w, v + up * w);
            GL11.glVertex2f(x, y);
        }
        drawn++;
    }

    /** Small fires are never as hot as the great one was at first. */
    private static float aloneSeconds(float progress) {
        return 2.3f + 3.0f * progress;
    }

    /** The picture mixes two colours, one for the creases and one for the billows. Simply made darker, creases would be grey. */
    private void plainPuff(Blaze blaze, int i, float width, float heat) {
        FxPool pool = blaze.puffs;
        int ship = blaze.ship[i];
        if (blaze.alone[i]) {
            heat = Blaze.heat(heat, 0f, aloneSeconds(pool.progress(i)));
        } else {
            float away = (float) Math.hypot(pool.x[i] - blaze.ships.x[ship], pool.y[i] - blaze.ships.y[ship]) / blaze.ships.radius(ship);
            heat = Blaze.heat(heat, Math.min(1.25f, away), blaze.ships.cooling(ship));
        }
        colour.clear();
        for (int channel = 1; channel <= 3; channel++) {
            colour.put(glowing(1.15f * heat, channel));
        }
        colour.put(1f).flip();
        GL11.glTexEnvi(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_MODE, GL11.GL_BLEND);
        GL11.glTexEnv(GL11.GL_TEXTURE_ENV, GL11.GL_TEXTURE_ENV_COLOR, colour);
        float p = pool.progress(i);
        GL11.glBegin(GL11.GL_QUADS);
        // Redder than such heat is, because a mix of yellow and brown would be olive instead of orange
        float dark = (0.32f + 0.30f * Math.min(1f, heat)) * heat, alpha = (1f - p * p) * pool.brightness(i) * alphaMult;
        float cold = 1f - Math.min(1f, heat);
        GL11.glColor4f(glowing(dark, 1), (1f - 0.35f * cold) * glowing(dark, 2), (1f - 0.7f * cold) * glowing(dark, 3), Math.max(0f, Math.min(1f, alpha)));
        quad(pool, i, width);
        GL11.glEnd();
    }

    /**
     * The flash of ships larger than those of the game, above everything else, and thin shock fronts made of light.
     * The flash covers what is behind it. Added to orange fire, white light would turn lemon yellow, a colour that no fire has.
     */
    public void drawFlash(Blaze blaze, int light) {
        if (blaze.isEmpty()) {
            return;
        }
        drawSmoke(blaze.flash, light);
        // Rings have corners of their own, because a picture this large would be blurred
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, light);
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = 0; i < blaze.rings.capacity; i++) {
            if (blaze.rings.isVisible(i) && !blaze.rings.fire[i]) {
                front(blaze.rings, i);
            }
        }
        GL11.glEnd();
    }

    private void prepare(int program, int boil) {
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, boil);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        if (program != knownProgram) {
            knownProgram = program;
            GL20.glUseProgram(program);
            GL20.glUniform1i(GL20.glGetUniformLocation(program, "boil"), 1); // the program keeps it
        }
    }

    private void hot(float heat, float alpha) {
        GL11.glColor4f(glowing(heat, 1), glowing(heat, 2), glowing(heat, 3), Math.max(0f, Math.min(1f, alpha * alphaMult)));
    }

    /** @param channel 1 for red, 2 for green, 3 for blue */
    private static float glowing(float heat, int channel) {
        for (int i = 1; i < GLOWING.length; i++) {
            if (heat < GLOWING[i][0]) {
                float share = Math.max(0f, (heat - GLOWING[i - 1][0]) / (GLOWING[i][0] - GLOWING[i - 1][0]));
                return mix(GLOWING[i - 1][channel], GLOWING[i][channel], share);
            }
        }
        return GLOWING[GLOWING.length - 1][channel];
    }

    /** That of trails is thin and cools at once. */
    private static float trailHeat(float progress) {
        return 0.20f + 0.80f * (float) Math.exp(-3.5f * progress);
    }

    private boolean isOutside(float x, float y, float reach) {
        return x + reach < left || x - reach > right || y + reach < bottom || y - reach > top;
    }

    private void trail(Blaze.Trails t, int i, boolean plain) {
        float age = t.age[i], burns = t.burns[i], lasts = t.lasts[i], newest = Math.min(age, burns);
        float head = t.distance(i, newest);
        if (age - burns >= lasts || isOutside(t.x[i], t.y[i], head + t.thick[i])) {
            return;
        }
        float oldest = Math.max(0f, age - lasts), alpha = t.alpha[i];
        float cos = (float) Math.cos(t.direction[i]), sin = (float) Math.sin(t.direction[i]);
        float centre = FxTiles.left(FxTiles.GLOW) + 0.5f * FxTiles.width(FxTiles.GLOW), low = FxTiles.bottom(FxTiles.GLOW);
        float lastX = 0f, lastY = 0f, lastSideX = 0f, lastSideY = 0f, lastAlong = 0f, lastOver = 0f, lastHeat = 0f;
        for (int n = 0; n <= Blaze.STEPS; n++) {
            float back = 1f - n / (float) Blaze.STEPS;
            float then = newest - (newest - oldest) * back * back; // when the piece was there. Closer together at the piece
            float at = t.distance(i, then), over = Math.min(1f, (age - then) / lasts), burnt = then / burns;
            // Thinner towards its old end, and the piece itself burns out slowly
            float wide = t.thick[i] * (0.20f + 0.80f * (float) Math.sqrt(1f - over)) * Math.min(1f, 0.35f + 9f * over) * (float) Math.sqrt(Math.max(0f, 1f - burnt * burnt));
            // Hot gas is never still: the older, the further it has swayed from the straight line
            float sway = t.thick[i] * over * (1.5f * (float) Math.sin(5.1f * at / t.thrown[i] + t.seed[i])
                    + 0.7f * (float) Math.sin(13.7f * at / t.thrown[i] + 3f * t.seed[i]));
            float x = t.x[i] + at * cos - sway * sin, y = t.y[i] + at * sin + sway * cos, sideX = -sin * wide, sideY = cos * wide;
            float along = at / (11f * t.thick[i]), heat = t.heat[i] * trailHeat(over) * (1f - 0.30f * burnt);
            if (n > 0) {
                corner(plain, lastX + lastSideX, lastY + lastSideY, lastAlong, 1f, centre, low, lastHeat, lastOver, t.seed[i], 0f, 1f, alpha);
                corner(plain, lastX - lastSideX, lastY - lastSideY, lastAlong, -1f, centre, low, lastHeat, lastOver, t.seed[i], 0f, 1f, alpha);
                corner(plain, x - sideX, y - sideY, along, -1f, centre, low, heat, over, t.seed[i], 0f, 1f, alpha);
                corner(plain, x + sideX, y + sideY, along, 1f, centre, low, heat, over, t.seed[i], 0f, 1f, alpha);
            }
            lastX = x;
            lastY = y;
            lastSideX = sideX;
            lastSideY = sideY;
            lastAlong = along;
            lastOver = over;
            lastHeat = heat;
        }
        drawn++;
    }

    private void wall(Blaze.Rings r, int i, boolean plain) {
        float outer = r.radius(i);
        if (isOutside(r.x[i], r.y[i], outer)) {
            return;
        }
        float over = r.age[i] / r.life[i], inner = Math.max(0f, outer - r.deep[i] * (0.35f + 0.65f * outer / r.to[i]));
        float heat = r.heat[i] * (1f - 0.55f * (float) Math.sqrt(over));
        float centre = FxTiles.left(FxTiles.GLOW) + 0.5f * FxTiles.width(FxTiles.GLOW), low = FxTiles.bottom(FxTiles.GLOW);
        float cos = 1f, sin = 0f, along = 0f, strong = strength(r.seed[i], 0f);
        for (int n = 1; n <= Blaze.CORNERS; n++) {
            float turn = (float) (2 * Math.PI * n / Blaze.CORNERS), nextStrong = strength(r.seed[i], turn);
            float nextCos = (float) Math.cos(turn), nextSin = (float) Math.sin(turn), next = Blaze.AROUND * n / (float) Blaze.CORNERS;
            corner(plain, r.x[i] + inner * cos, r.y[i] + inner * sin, along, -1f, centre, low, heat, over, r.seed[i], 1f, strong, r.alpha[i]);
            corner(plain, r.x[i] + outer * cos, r.y[i] + outer * sin, along, 1f, centre, low, heat, over, r.seed[i], 1f, strong, r.alpha[i]);
            corner(plain, r.x[i] + outer * nextCos, r.y[i] + outer * nextSin, next, 1f, centre, low, heat, over, r.seed[i], 1f, nextStrong, r.alpha[i]);
            corner(plain, r.x[i] + inner * nextCos, r.y[i] + inner * nextSin, next, -1f, centre, low, heat, over, r.seed[i], 1f, nextStrong, r.alpha[i]);
            cos = nextCos;
            sin = nextSin;
            along = next;
            strong = nextStrong;
        }
        drawn++;
    }

    /** A wall of fire is thick in a few wide arcs and nearly missing between them. From 0 to 1. */
    private static float strength(float seed, float direction) {
        double sum = 0.50 + 0.30 * Math.sin(2 * direction + seed) + 0.28 * Math.sin(3 * direction + 2.3f * seed) + 0.18 * Math.sin(5 * direction + 5.1f * seed);
        return (float) Math.max(0, Math.min(1, sum));
    }

    private void corner(boolean plain, float x, float y, float along, float across, float centre, float low, float heat, float over,
                        float seed, float kind, float strong, float alpha) {
        if (plain) {
            hot(heat, 0.6f * alpha * strong * (1f - over));
            GL11.glTexCoord2f(centre, low + (0.5f + 0.5f * across) * FxTiles.width(FxTiles.GLOW));
        } else {
            GL11.glColor4f(strong, 1f, 1f, Math.min(1f, alpha * alphaMult));
            GL13.glMultiTexCoord4f(GL13.GL_TEXTURE1, heat, over, seed, kind);
            GL11.glTexCoord2f(along, across);
        }
        GL11.glVertex2f(x, y);
    }

    /** Bright outside, trailing off towards the centre. */
    private void front(Blaze.Rings r, int i) {
        float radius = r.radius(i);
        if (isOutside(r.x[i], r.y[i], radius * 1.05f)) {
            return;
        }
        float over = r.age[i] / r.life[i], risen = Math.min(1f, r.age[i] / Blaze.Rings.HIDDEN);
        float alpha = r.alpha[i] * (1f - over) * (1f - over) * risen * risen;
        band(r.x[i], r.y[i], radius - r.deep[i], radius, 0f, 0.5f, 0.30f * alpha, over);
        band(r.x[i], r.y[i], radius - 0.10f * r.deep[i], radius, 0f, 0.5f, 0.9f * alpha, over);
        band(r.x[i], r.y[i], radius, radius + 0.05f * r.deep[i], 0.5f, 1f, alpha, over);
        drawn++;
    }

    private void band(float x, float y, float inner, float outer, float from, float to, float alpha, float over) {
        float u = FxTiles.left(FxTiles.GLOW) + 0.5f * FxTiles.width(FxTiles.GLOW);
        float v0 = FxTiles.bottom(FxTiles.GLOW) + from * FxTiles.width(FxTiles.GLOW), v1 = FxTiles.bottom(FxTiles.GLOW) + to * FxTiles.width(FxTiles.GLOW);
        GL11.glColor4f(1f, mix(0.96f, 0.66f, over), mix(0.86f, 0.34f, over), Math.min(1f, alpha * alphaMult));
        float cos = 1f, sin = 0f, start = Math.max(0f, inner);
        for (int n = 1; n <= Blaze.CORNERS; n++) {
            float turn = (float) (2 * Math.PI * n / Blaze.CORNERS), nextCos = (float) Math.cos(turn), nextSin = (float) Math.sin(turn);
            GL11.glTexCoord2f(u, v0);
            GL11.glVertex2f(x + start * cos, y + start * sin);
            GL11.glTexCoord2f(u, v1);
            GL11.glVertex2f(x + outer * cos, y + outer * sin);
            GL11.glVertex2f(x + outer * nextCos, y + outer * nextSin);
            GL11.glTexCoord2f(u, v0);
            GL11.glVertex2f(x + start * nextCos, y + start * nextSin);
            cos = nextCos;
            sin = nextSin;
        }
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
        float u = FxTiles.left(FxTiles.GLOW) + 0.5f * FxTiles.width(FxTiles.GLOW);
        float v0 = FxTiles.bottom(FxTiles.GLOW) + from * FxTiles.width(FxTiles.GLOW);
        float v1 = FxTiles.bottom(FxTiles.GLOW) + to * FxTiles.width(FxTiles.GLOW);
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int n = 0; n <= steps; n++) {
            GL11.glColor4f(mix(arcs.red[i], 1f, white), mix(arcs.green[i], 1f, white), mix(arcs.blue[i], 1f, white), arcLight[n]);
            GL11.glTexCoord2f(u, v0);
            GL11.glVertex2f(arcs.x[i] + inner * arcCos[n], arcs.y[i] + inner * arcSin[n]);
            GL11.glTexCoord2f(u, v1);
            GL11.glVertex2f(arcs.x[i] + outer * arcCos[n], arcs.y[i] + outer * arcSin[n]);
        }
        GL11.glEnd();
        drawn += steps;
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
