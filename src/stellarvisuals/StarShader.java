package stellarvisuals;

import java.awt.Color;
import java.io.IOException;

import com.fs.starfarer.api.Global;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * One star effect: a fragment shader drawn as a glowing (additive) square centred on a star.
 * Compiled on first use, because GraphicsLib may not be ready any earlier.
 */
public class StarShader {

    /** Seconds after which the animation loops. See NOISE_PERIOD in svfx_common.frag. */
    public static final double TIME_PERIOD = 5780.0;

    private static final Logger LOG = Global.getLogger(StarShader.class);
    private static final String DIR = "data/shaders/";

    private final String fragmentFile;
    private boolean loadAttempted = false;
    private int program = 0;
    private int uTime, uSeed, uTint, uAlpha, uExtent, uFront;

    public StarShader(String fragmentFile) {
        this.fragmentFile = fragmentFile;
    }

    /** False if the shader can't be used, in which case the star just keeps its normal look. */
    boolean load() {
        if (loadAttempted) {
            return program != 0;
        }
        loadAttempted = true;

        try {
            program = ShaderLib.loadShader(
                    Global.getSettings().loadText(DIR + "svfx_star.vert"),
                    Global.getSettings().loadText(DIR + "svfx_common.frag") + "\n"
                            + Global.getSettings().loadText(DIR + fragmentFile));
        } catch (IOException e) {
            LOG.error("Could not read " + DIR + fragmentFile, e);
        }

        if (program == 0) {
            LOG.error(fragmentFile + " failed to load, stars using it keep their normal look");
            return false;
        }

        uTime = GL20.glGetUniformLocation(program, "time");
        uSeed = GL20.glGetUniformLocation(program, "seed");
        uTint = GL20.glGetUniformLocation(program, "tint");
        uAlpha = GL20.glGetUniformLocation(program, "alpha");
        uExtent = GL20.glGetUniformLocation(program, "extent");
        uFront = GL20.glGetUniformLocation(program, "front");
        LOG.info(fragmentFile + " loaded");
        return true;
    }

    /**
     * @param x      star centre, world units
     * @param y      star centre, world units
     * @param radius star radius, world units
     * @param extent half the size of the drawn square, in star radii
     * @param front  true for the pass drawn over the star's disc, false for the one behind it
     */
    public void draw(float x, float y, float radius, float extent, boolean front,
                     Color tint, float seed, double time, float alpha) {
        if (alpha <= 0f || !load()) {
            return;
        }

        float size = radius * extent;

        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);

        GL20.glUseProgram(program);
        GL20.glUniform1f(uTime, (float) (time % TIME_PERIOD));
        GL20.glUniform1f(uSeed, seed);
        GL20.glUniform3f(uTint, tint.getRed() / 255f, tint.getGreen() / 255f, tint.getBlue() / 255f);
        GL20.glUniform1f(uAlpha, alpha);
        GL20.glUniform1f(uExtent, extent);
        GL20.glUniform1f(uFront, front ? 1f : 0f);

        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(-extent, -extent);
        GL11.glVertex2f(x - size, y - size);
        GL11.glTexCoord2f(-extent, extent);
        GL11.glVertex2f(x - size, y + size);
        GL11.glTexCoord2f(extent, extent);
        GL11.glVertex2f(x + size, y + size);
        GL11.glTexCoord2f(extent, -extent);
        GL11.glVertex2f(x + size, y - size);
        GL11.glEnd();

        GL20.glUseProgram(0);
        GL11.glPopAttrib();
    }
}
