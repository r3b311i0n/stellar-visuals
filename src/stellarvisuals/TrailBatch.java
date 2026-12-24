package stellarvisuals;

import java.awt.Color;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * Draws the trails of fleets. Call begin, trail for each ship, then end.
 * The preview uses this class too, so it must not know the game.
 */
public final class TrailBatch {

    /** The noise repeats after this much of {@link TrailShape#along}, which itself grows without limit. See svfx_trail.vert. */
    private static final float REPEAT = 16f;

    private float time;

    /**
     * Always follow with {@link #end()}, in a finally block.
     *
     * @param program from svfx_trail
     * @param noise   texture ID of svfx_fx_noise.png
     * @param time    in seconds, up to 100 and then again from 0
     */
    public void begin(int program, int noise, float time) {
        this.time = time;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, noise);
        GL20.glUseProgram(program);
    }

    public void end() {
        GL20.glUseProgram(0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glPopAttrib();
    }

    /**
     * @param colour of the trail, its alpha is part of the brightness
     * @param alpha  how visible the fleet is, times the strength from the settings
     * @param seed   0 to 1, so that no two trails look the same
     */
    public void trail(TrailShape shape, Color colour, float alpha, float seed) {
        float red = colour.getRed() / 255f, green = colour.getGreen() / 255f, blue = colour.getBlue() / 255f;
        alpha *= colour.getAlpha() / 255f;
        float from = REPEAT * (float) Math.floor(shape.along[0] / REPEAT);
        GL11.glBegin(GL11.GL_QUAD_STRIP);
        for (int i = 0; i < shape.size; i++) {
            float half = shape.half[i];
            GL11.glColor4f(red, green, blue, Math.min(1f, alpha * shape.light[i]));
            GL13.glMultiTexCoord4f(GL13.GL_TEXTURE1, shape.age[i], shape.along[i] - from, seed, time);
            for (int side = -1; side <= 1; side += 2) {
                GL13.glMultiTexCoord4f(GL13.GL_TEXTURE0, side * half, half, shape.coreHalf[i], shape.core[i]);
                GL11.glVertex2f(shape.x[i] + side * half * shape.acrossX[i], shape.y[i] + side * half * shape.acrossY[i]);
            }
        }
        GL11.glEnd();
    }
}
