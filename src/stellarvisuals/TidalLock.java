package stellarvisuals;

import java.awt.Color;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL33;

/**
 * How a world stands that always turns the same side to its star. TidalRenderer turns the planets. Shared with the preview tool, so no game
 * classes in here.
 * <p>
 * The game shows planets from the side, but its map from above. So the whole globe has to turn on the screen like a wheel, once per orbit.
 * The height of the light swings as well (see PlanetAxis.sun). The globe follows that by turning around its own axis, or its day side
 * would wander by up to 33 degrees. This way it stays in place to within 3.
 */
public final class TidalLock {

    /** Degrees a second that the clouds of a locked giant move over its surface. */
    public static final float WIND = 5f;
    /** Degrees a second that the clouds of Eventide move. The game's 9 don't fit a world on which a day takes a year. */
    public static final float SLOW_CLOUDS = 4f;

    /** Aka Mainyu's own glow: it burns below the star, is blue around that and cold at night. Made by make_heat.py for exactly the place that faces the star. */
    public static final String HEAT = "graphics/svfx/planets/svfx_giant_heat.jpg";
    /** How strongly it glows. The game also draws the rim of the night side in this colour, so it has to be a cold one. */
    public static final Color HEAT_COLOR = new Color(205, 165, 255, 150);
    /** The ground below, which only the star lights. In the blue it has in the game, the heat would turn pink. */
    public static final Color HOT_GROUND = new Color(30, 22, 70);

    /** The axis is almost at a right angle to the star, so the bands of cloud run from the day side to the night side. */
    private static final float LEAN = 8f, PITCH = -5f;
    /** Which part of the surface is the day side. */
    private static final float DAY_SIDE = 90f;

    private TidalLock() {
    }

    /**
     * Makes the picture of the heat glow or not, without touching what it holds. Lists, the colony screen and battles draw the planet with the same
     * values, but spinning, so there the hot side would turn away from the light. Needs OpenGL 3.3 or ARB_texture_swizzle.
     */
    public static void glow(int picture, boolean visible) {
        // No glPushAttrib: if the picture is bound already, glPopAttrib would undo this
        int bound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, picture);
        // Not the alpha: without shaders, it doesn't count for a picture that has none
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL33.GL_TEXTURE_SWIZZLE_R, visible ? GL11.GL_RED : GL11.GL_ZERO);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL33.GL_TEXTURE_SWIZZLE_G, visible ? GL11.GL_GREEN : GL11.GL_ZERO);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL33.GL_TEXTURE_SWIZZLE_B, visible ? GL11.GL_BLUE : GL11.GL_ZERO);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound);
    }

    /** All in degrees, in the order in which the game applies them: on the screen, towards the viewer, around its own axis. */
    public record Stand(float tilt, float pitch, float angle) {}

    /** @param sun direction to the star, length 1. The third value points at the viewer */
    public static Stand facing(float[] sun) {
        double around = Math.toDegrees(Math.atan2(sun[1], sun[0])), height = Math.toDegrees(Math.asin(Math.max(-1f, Math.min(1f, sun[2]))));
        return new Stand((float) around + LEAN, PITCH, DAY_SIDE - (float) height);
    }
}
