package stellarvisuals;

import java.awt.Color;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * Draws engine flames, one rectangle per engine for flame and glow together. Call begin, flame for each engine, then end.
 * The preview uses this class too, so it must not know the game.
 */
public final class FlameBatch {

    /** Ships that turn faster than this don't bend their flames any further. In degrees per second. */
    private static final float FASTEST_TURN = 90f;
    /** Degrees at the end of the flame for each degree per second, as in the game. */
    private static final float BEND = 0.15f;

    /** How much more the flame fades than the ship. Its gas is far denser than it takes to be white, so it would stay white too long. */
    private static final float DENSE = 3.5f;
    /** The same for transparent colours, which many mods have. Measured, so that they are as bright as in the game. */
    private static final float DENSE_COLOUR = 1f;
    /** The same for dark colours. */
    private static final float DENSE_DARK = 0.8f;

    private float strength;

    /**
     * Always follow with {@link #end()}, in a finally block.
     *
     * @param program  from svfx_engine
     * @param noise    texture ID of svfx_fx_noise.png
     * @param strength 1 is the intended look
     * @param kind     of all the flames that follow
     */
    public void begin(int program, int noise, float strength, FlameShape.Kind kind) {
        this.strength = strength;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        // Where flames overlap they come closer to white, but never get there. Simply added up, a row of nozzles would be one flat
        // bar. Missiles are too far apart for that, and their glow has to show in front of a bright nebula
        GL11.glBlendFunc(GL11.GL_ONE, kind == FlameShape.Kind.MISSILE ? GL11.GL_ONE : GL11.GL_ONE_MINUS_SRC_COLOR);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, noise);
        GL20.glUseProgram(program);
        GL11.glBegin(GL11.GL_QUADS);
    }

    public void end() {
        GL11.glEnd();
        GL20.glUseProgram(0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glPopAttrib();
    }

    /**
     * @param angle    where it points, in degrees
     * @param turning  how fast the ship turns, in degrees per second
     * @param alpha    of the ship
     * @param time     see FlameState
     * @param seed     0 to 1, so that no two flames look the same
     */
    public void flame(FlameShape shape, float x, float y, float angle, float turning, Color flame, Color glow, float alpha,
                      float time, float seed) {
        if (alpha <= 0f || shape.length <= 0f) {
            return;
        }
        float bright = Math.max(flame.getRed(), Math.max(flame.getGreen(), flame.getBlue())) / 255f;
        float visible = faded(alpha * shape.strength, DENSE) * faded(flame.getAlpha() / 255f, DENSE_COLOUR)
                / (1f + DENSE_DARK * (1f - bright));
        float bend = (float) Math.tan(Math.toRadians(-BEND * Math.max(-FASTEST_TURN, Math.min(FASTEST_TURN, turning))));
        float radius = shape.glowRadius * (0.16f + 0.84f * alpha); // when a ship fades, the game also makes it smaller
        float left = -Math.max(radius, 0.8f * shape.width);
        float right = Math.max(radius, 1.1f * shape.length);
        float side = Math.max(radius, shape.width * (0.8f + 1.2f * shape.fan) + Math.abs(bend) * shape.length);

        // OpenGL limits these four to 1, so the brightness isn't among them
        GL11.glColor4f(flame.getRed() / 255f, flame.getGreen() / 255f, flame.getBlue() / 255f, shape.narrow);
        GL13.glMultiTexCoord4f(GL13.GL_TEXTURE1, shape.thrust, shape.fan, bend, radius);
        GL13.glMultiTexCoord4f(GL13.GL_TEXTURE2, glow.getRed() / 255f, glow.getGreen() / 255f, glow.getBlue() / 255f,
                strength * alpha * shape.glowStrength * glow.getAlpha() / 255f);
        GL13.glMultiTexCoord3f(GL13.GL_TEXTURE3, time, seed, strength * visible);
        float cos = (float) Math.cos(Math.toRadians(angle)), sin = (float) Math.sin(Math.toRadians(angle));
        corner(shape, x, y, cos, sin, left, -side);
        corner(shape, x, y, cos, sin, right, -side);
        corner(shape, x, y, cos, sin, right, side);
        corner(shape, x, y, cos, sin, left, side);
    }

    private static float faded(float visible, float dense) {
        return visible / (1f + dense * (1f - visible));
    }

    private static void corner(FlameShape shape, float x, float y, float cos, float sin, float along, float across) {
        GL13.glMultiTexCoord4f(GL13.GL_TEXTURE0, along, across, shape.length, shape.width);
        GL11.glVertex2f(x + along * cos - across * sin, y + along * sin + across * cos);
    }
}
