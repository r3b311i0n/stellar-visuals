package stellarvisuals;

import java.awt.Color;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * Draws the corona of a star and the flare in it, with svfx_flare.frag, and the ion storms of planets with their tails, with svfx_ion.frag and
 * svfx_tail.frag. Flares and storms damage fleets, but the gas of a flare must not follow the zone in which it does, every strand has a length of
 * its own. The preview uses this class too, so it must not know the game.
 */
public final class FlareRing {

    /** Degrees between two spokes of the ring. The shadows of planets are that fine in the game, too. */
    private static final int STEP = 1;
    /** The sides of a planet's shadow fade within so many degrees. */
    private static final int SOFT = 3;
    /** Where the light begins, in radii of the star. Its edge hides the beginning. */
    private static final float ROOT = 0.985f;
    /** The calm corona fades out until this many times the width of the zone in which it damages. */
    private static final float FADE = 1.12f;
    private static final float NO_LIMIT = 1e6f;
    /** Coronas are never narrower, as in the game. */
    private static final float LEAST = 60f;
    /** Gas flies up to this much farther than the flare is long, and to its sides. The same numbers as in svfx_flare.frag. */
    private static final float LONGER = 1.4f, WIDER = 1.25f;
    /** The tail of an ion storm is so many times as long as the storm, and gets so many radii of the planet to each side. */
    private static final float TAIL = 3f, TAIL_WIDTH = 2.6f;

    /**
     * The game damages fleets twice as much in here, from the first moment on, however weak the flare still looks.
     *
     * @param direction of its middle, and
     * @param arc       its width, both in degrees
     * @param strength  0 to 1, of the game's fader
     * @param falling   whether it is getting weaker again. No flare stays at its full strength, each rises and then falls
     * @param reach     how far from the middle of the star it is shown, in units, see shown()
     */
    public record Flare(float direction, float arc, float strength, boolean falling, float reach, Color color) {}

    /** How far the corona and flares get in a direction before a planet stops them. */
    public interface Shadows {
        float limit(float degrees);
    }

    /**
     * Large flares damage farther out than the game shows them. The user wants them as long as they always looked.
     *
     * @param end   how far from the middle of the star the corona damages
     * @param reach the same for the flare
     * @return how far out the game shows the flare on average, AuroraRenderer cuts it off there
     */
    public static float shown(float end, float reach) {
        return Math.max(end, Math.min(reach, 0.75f * (end + 1000f)));
    }

    /** @return how far from the middle of the star anything is drawn */
    static float radius(float radius, float end, float reach) {
        end = Math.max(end, radius + LEAST);
        return Math.max(radius + FADE * (end - radius), radius + LONGER * (reach - radius));
    }

    private final int program;
    private final int uRadius, uEnd, uReach, uPixel, uTime, uSeed, uTint, uAlpha, uArc, uAge, uHot;

    public FlareRing(int program) {
        this.program = program;
        uRadius = GL20.glGetUniformLocation(program, "radius");
        uEnd = GL20.glGetUniformLocation(program, "end");
        uReach = GL20.glGetUniformLocation(program, "reach");
        uPixel = GL20.glGetUniformLocation(program, "pixel");
        uTime = GL20.glGetUniformLocation(program, "time");
        uSeed = GL20.glGetUniformLocation(program, "seed");
        uTint = GL20.glGetUniformLocation(program, "tint");
        uAlpha = GL20.glGetUniformLocation(program, "alpha");
        uArc = GL20.glGetUniformLocation(program, "arc");
        uAge = GL20.glGetUniformLocation(program, "age");
        uHot = GL20.glGetUniformLocation(program, "hot");
    }

    /**
     * For svfx_ion.frag, which needs the same mesh as a flare: far out only in the direction of the star, and with the shadows of moons.
     *
     * @param direction of the star, and
     * @param arc       how wide the storm is, both in degrees
     */
    public void drawStorm(float x, float y, float radius, float end, Color tint, float direction, float arc, Shadows shadows, float seed, double time,
                          float pixel, float alpha) {
        draw(x, y, radius, end, tint, new Flare(direction, arc, 1f, false, end, tint), shadows, seed, time, pixel, alpha);
    }

    /** @return how far from the middle of a planet its ion storm and the tail behind it are drawn */
    static float stormRadius(float radius, float end) {
        return Math.max(radius(radius, end, end), (float) Math.hypot(radius + TAIL * (end - radius), TAIL_WIDTH * radius));
    }

    /**
     * For svfx_tail.frag: the harmless tail behind a planet with an ion storm. The parameters are those of drawStorm. Moons throw no shadow on it, it
     * is lit from the side.
     */
    public void drawTail(float x, float y, float radius, float end, Color tint, float direction, float seed, double time, float alpha) {
        float far = radius + TAIL * (end - radius), wide = TAIL_WIDTH * radius;
        float cos = (float) -Math.cos(Math.toRadians(direction)), sin = (float) -Math.sin(Math.toRadians(direction));
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL20.glUseProgram(program);
            GL20.glUniform1f(uRadius, radius);
            GL20.glUniform1f(uEnd, far);
            GL20.glUniform1f(uTime, (float) (time % (2 * StarShader.TIME_PERIOD)));
            GL20.glUniform1f(uSeed, seed);
            GL20.glUniform3f(uTint, tint.getRed() / 255f, tint.getGreen() / 255f, tint.getBlue() / 255f);
            GL20.glUniform1f(uAlpha, alpha);
            GL20.glUniform3f(uArc, cos, sin, 0f);
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = 0; i < 4; i++) {
                float along = i == 0 || i == 3 ? -1.25f * radius : far, across = i < 2 ? -wide : wide;
                float dx = cos * along - sin * across, dy = sin * along + cos * across;
                GL11.glTexCoord2f(dx, dy);
                GL11.glVertex2f(x + dx, y + dy);
            }
            GL11.glEnd();
        } finally {
            GL20.glUseProgram(0);
            GL11.glPopAttrib();
        }
    }

    /**
     * @param radius  of the star, in units
     * @param end     how far from its middle the corona damages
     * @param tint    colour of the corona. Its opacity is always the same
     * @param flare   or null
     * @param shadows or null if there are none
     * @param seed    0 to 1, different for every star
     * @param time    in seconds
     * @param pixel   units per pixel
     */
    public void draw(float x, float y, float radius, float end, Color tint, Flare flare, Shadows shadows, float seed, double time, float pixel,
                     float alpha) {
        end = Math.max(end, radius + LEAST);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL20.glUseProgram(program);
            GL20.glUniform1f(uRadius, radius);
            GL20.glUniform1f(uEnd, end);
            GL20.glUniform1f(uPixel, pixel);
            GL20.glUniform1f(uTime, (float) (time % (2 * StarShader.TIME_PERIOD))); // twice, or small flares would jump: half of 0.15 * 5780 is no multiple of 289
            GL20.glUniform1f(uSeed, seed);
            GL20.glUniform3f(uTint, tint.getRed() / 255f, tint.getGreen() / 255f, tint.getBlue() / 255f);
            GL20.glUniform1f(uAlpha, alpha);
            float direction = 0f, half = 0f, reach = end;
            if (flare != null) {
                direction = flare.direction;
                half = Math.min(flare.arc, 360f) / 2f;
                reach = Math.max(end, flare.reach);
                GL20.glUniform3f(uHot, flare.color.getRed() / 255f, flare.color.getGreen() / 255f, flare.color.getBlue() / 255f);
            }
            GL20.glUniform1f(uReach, reach);
            GL20.glUniform3f(uArc, (float) Math.cos(Math.toRadians(direction)), (float) Math.sin(Math.toRadians(direction)), (float) Math.toRadians(half));
            float strength = flare == null ? 0f : Math.max(0f, Math.min(1f, flare.strength));
            GL20.glUniform1f(uAge, flare != null && flare.falling ? 2f - strength : strength);

            float calm = radius + FADE * (end - radius), widest = radius(radius, end, reach);
            float[] limits = new float[360];
            for (int i = 0; i < 360; i++) {
                limits[i] = shadows == null ? NO_LIMIT : Math.max(radius, Math.min(shadows.limit(i), widest + 70f));
            }
            // Spokes at whole degrees, because the game knows the shadows there. Where the flare begins and ends it gets longer within one step
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            for (int i = 0; i <= 360; i += STEP) {
                float beside = Math.abs(((i - direction) % 360f + 540f) % 360f - 180f);
                float far = beside <= WIDER * half + STEP ? widest : calm;
                float limit = limits[i % 360], near = limit; // the side of a shadow runs almost along the spokes, so it has to fade across them
                for (int k = -SOFT; k <= SOFT; k++) {
                    near = Math.min(near, limits[(i + k + 360) % 360]);
                }
                double angle = Math.toRadians(i % 360);
                float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
                far = 1.0002f * Math.min(far, limit); // the edge between two spokes is straight
                GL11.glTexCoord4f(cos * ROOT * radius, sin * ROOT * radius, limit, near);
                GL11.glVertex2f(x + cos * ROOT * radius, y + sin * ROOT * radius);
                GL11.glTexCoord4f(cos * far, sin * far, limit, near);
                GL11.glVertex2f(x + cos * far, y + sin * far);
            }
            GL11.glEnd();
        } finally {
            GL20.glUseProgram(0);
            GL11.glPopAttrib();
        }
    }
}
