package stellarvisuals;

import java.awt.Color;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * One star effect: a fragment shader drawn as a glowing (additive) square centred on a star.
 */
final class StarShader {

    /** Seconds after which the animation loops. See NOISE_PERIOD in svfx_common.frag. */
    public static final double TIME_PERIOD = 5780.0;

    private final int program;
    private final int uTime, uSeed, uTint, uAlpha, uExtent, uFront;

    /** @param program svfx_star.vert with the fragment shader of the effect */
    StarShader(int program) {
        this.program = program;
        uTime = GL20.glGetUniformLocation(program, "time");
        uSeed = GL20.glGetUniformLocation(program, "seed");
        uTint = GL20.glGetUniformLocation(program, "tint");
        uAlpha = GL20.glGetUniformLocation(program, "alpha");
        uExtent = GL20.glGetUniformLocation(program, "extent");
        uFront = GL20.glGetUniformLocation(program, "front");
    }

    /**
     * @param x      star centre, world units
     * @param y      star centre, world units
     * @param radius star radius, world units
     * @param extent half the size of the drawn square, in star radii
     * @param front  true for the pass drawn over the star's disc, false for the one behind it
     * @param mirrored whether it turns the other way round
     */
    void draw(float x, float y, float radius, float extent, boolean front, boolean mirrored, Color tint, float seed, double time, float alpha) {
        float size = radius * extent;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);

            GL20.glUseProgram(program);
            GL20.glUniform1f(uTime, (float) (time % TIME_PERIOD));
            GL20.glUniform1f(uSeed, seed);
            GL20.glUniform3f(uTint, tint.getRed() / 255f, tint.getGreen() / 255f, tint.getBlue() / 255f);
            GL20.glUniform1f(uAlpha, alpha);
            GL20.glUniform1f(uExtent, extent);
            GL20.glUniform1f(uFront, front ? 1f : 0f);

            square(x, y, size, extent, mirrored ? -extent : extent);
        } finally {
            GL20.glUseProgram(0);
            GL11.glPopAttrib();
        }
    }

    /**
     * @param size half its width, in units
     * @param edge what the shader gets as the place of its sides
     */
    static void square(float x, float y, float size, float edge) {
        square(x, y, size, edge, edge);
    }

    private static void square(float x, float y, float size, float edge, float top) {
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(-edge, -top);
        GL11.glVertex2f(x - size, y - size);
        GL11.glTexCoord2f(-edge, top);
        GL11.glVertex2f(x - size, y + size);
        GL11.glTexCoord2f(edge, top);
        GL11.glVertex2f(x + size, y + size);
        GL11.glTexCoord2f(edge, -top);
        GL11.glVertex2f(x + size, y - size);
        GL11.glEnd();
    }
}
