package stellarvisuals;

import java.awt.Color;
import java.nio.FloatBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * Draws shields with svfx_shield. Call begin, then draw for each shield, then end.
 * The preview uses this class too, so it must not know the game.
 */
public final class ShieldBatch {

    /** The game draws this many degrees more than the ship is protected, half of them at each end, and both ends fade over as many. */
    public static final float MARGIN = 10f;
    /** Share of the radius where the body begins. Further in, the game's is invisible too. */
    private static final float INSIDE = 0.26f;
    /** Units beyond the radius that the glow of the edge and the pieces of a broken shield can reach. */
    private static final float OUTSIDE = 26f;
    /** Largest angle between two corners of the mesh. */
    private static final float STEP = 2f * (float) Math.PI / ShieldSkin.PLACES;

    private final FloatBuffer buffer = BufferUtils.createFloatBuffer(4 * ShieldSkin.WAVES);
    private final float[] waves = new float[4 * ShieldSkin.WAVES];
    private int known = 0;
    private int shape, inner, ring, state, tips, hits, count;
    private float unit, strength;

    /**
     * Always follow with {@link #end()}, in a finally block.
     *
     * @param program  from svfx_shield
     * @param noise    texture ID of svfx_fx_shield.png
     * @param unit     size of a pixel of the screen in units
     * @param strength 1 is the intended look
     */
    public void begin(int program, int noise, float unit, float strength) {
        this.unit = unit;
        this.strength = strength;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_CULL_FACE);
        // The body only adds light. The edge covers what is behind it, as the game's does
        GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, noise);
        GL20.glUseProgram(program);
        if (known != program) {
            known = program;
            shape = GL20.glGetUniformLocation(program, "shape");
            inner = GL20.glGetUniformLocation(program, "inner");
            ring = GL20.glGetUniformLocation(program, "ring");
            state = GL20.glGetUniformLocation(program, "state");
            tips = GL20.glGetUniformLocation(program, "tips");
            hits = GL20.glGetUniformLocation(program, "hits");
            count = GL20.glGetUniformLocation(program, "count");
        }
    }

    public void end() {
        GL20.glUseProgram(0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glPopAttrib();
    }

    /**
     * @param facing of the shield, in radians
     * @param arc    of the whole shield when it is open, in degrees
     * @param alpha  of the ship
     */
    public void draw(ShieldSkin skin, float x, float y, float radius, float facing, float arc, Color body, Color edge, float alpha) {
        float half = (float) Math.toRadians((arc + MARGIN) * skin.opened / 2f), visible = alpha * skin.fade * strength;
        if (half <= 0f || visible <= 0f || radius <= 0f) {
            return;
        }
        GL20.glUniform4f(shape, radius, half, skin.edge, unit);
        GL20.glUniform4f(inner, body.getRed() / 255f, body.getGreen() / 255f, body.getBlue() / 255f, visible * body.getAlpha() / 255f);
        GL20.glUniform4f(ring, edge.getRed() / 255f, edge.getGreen() / 255f, edge.getBlue() / 255f, visible); // the game ignores its alpha
        GL20.glUniform4f(state, skin.time, skin.seed, skin.strain, skin.broken);
        GL20.glUniform1f(tips, skin.tips);
        int running = skin.waves(waves);
        GL20.glUniform1i(count, running);
        if (running > 0) {
            buffer.clear();
            buffer.put(waves, 0, 4 * running).flip();
            GL20.glUniform4(hits, buffer);
        }

        half = Math.min(half, (float) Math.PI);
        int steps = Math.max(2, (int) Math.ceil(2f * half / STEP));
        float from = INSIDE * radius, to = (radius + OUTSIDE) * 1.001f;
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int i = 0; i <= steps; i++) {
            float angle = half * (2f * i / steps - 1f);
            float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
            float wayX = (float) Math.cos(facing + angle), wayY = (float) Math.sin(facing + angle);
            float warmth = skin.warmth(angle);
            GL11.glTexCoord4f(from * cos, from * sin, angle, warmth);
            GL11.glVertex2f(x + from * wayX, y + from * wayY);
            GL11.glTexCoord4f(to * cos, to * sin, angle, warmth);
            GL11.glVertex2f(x + to * wayX, y + to * wayY);
        }
        GL11.glEnd();
    }
}
