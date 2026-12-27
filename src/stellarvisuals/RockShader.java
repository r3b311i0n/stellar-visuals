package stellarvisuals;

import java.awt.Color;

import org.dark.shaders.util.ShaderLib;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * Draws asteroids whose bright side stays towards the light while they turn. Call begin, draw for each rock, then end.
 * tools/ShaderPreview.java reads the numbers below from this file.
 */
final class RockShader {

    /** Brightness of the unlit side, and how much full light adds to it, relative to the picture. */
    static final float CAMPAIGN_DARK_SIDE = 0.32f;
    static final float CAMPAIGN_GAIN = 0.80f;
    static final float COMBAT_DARK_SIDE = 0.50f;
    static final float COMBAT_GAIN = 0.95f;

    /** Strength of the highlights on shiny rock. */
    static final float ICE_GLOSS = 0.22f;
    static final float METAL_GLOSS = 0.22f;

    /** How far the light stands above the map, compared to its distance along it. */
    static final float LIGHT_HEIGHT = 0.45f;

    private static final LazyShader<RockShader> SHADER =
            new LazyShader<>(() -> ShaderFiles.load("svfx_rock.vert", null, "svfx_rock.frag"), RockShader::new);

    private final int program, uDarkSide, uGain;
    /** The rock whose pictures are bound, between glBegin and glEnd. Null if there is none. */
    private RockArt.Rock current;

    private RockShader(int program) {
        this.program = program;
        GL20.glUseProgram(program);
        GL20.glUniform1i(GL20.glGetUniformLocation(program, "colourMap"), 0);
        GL20.glUniform1i(GL20.glGetUniformLocation(program, "normalMap"), 1);
        GL20.glUseProgram(0);
        uDarkSide = GL20.glGetUniformLocation(program, "darkSide");
        uGain = GL20.glGetUniformLocation(program, "gain");
    }

    /** Must run while the game is drawing. */
    static boolean isUsable() {
        return ShaderLib.areShadersAllowed() && SHADER.get() != null;
    }

    /** Only after {@link #isUsable()}. */
    static RockShader get() {
        return SHADER.get();
    }

    /** Always follow with {@link #end()}, in a finally block. */
    void begin(boolean combat) {
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL20.glUseProgram(program);
        GL20.glUniform1f(uDarkSide, combat ? COMBAT_DARK_SIDE : CAMPAIGN_DARK_SIDE);
        GL20.glUniform1f(uGain, combat ? COMBAT_GAIN : CAMPAIGN_GAIN);
    }

    /**
     * Between begin and end nothing else may use OpenGL. Rocks with the same picture in a row cost much less.
     *
     * @param radius mean radius of the rock
     * @param angle  in degrees
     * @param lightX direction towards the light, length 1. Both 0 means light from straight above
     * @param tint   colour of the light times that of the rock
     */
    void draw(RockArt.Rock rock, float x, float y, float radius, float angle, float lightX, float lightY, Color tint, float alpha) {
        if (rock != current) {
            finish();
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            rock.normal.bindTexture();
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            rock.colour.bindTexture();
            GL11.glBegin(GL11.GL_QUADS);
            current = rock;
        }

        float half = radius * RockArt.EXTENT;
        float cos = (float) Math.cos(Math.toRadians(angle));
        float sin = (float) Math.sin(Math.toRadians(angle));
        GL11.glColor4f(tint.getRed() / 255f, tint.getGreen() / 255f, tint.getBlue() / 255f, alpha);
        // The light in the picture's own frame, so turned back by the rock's angle
        GL13.glMultiTexCoord4f(GL13.GL_TEXTURE1, lightX * cos + lightY * sin, lightY * cos - lightX * sin, LIGHT_HEIGHT,
                rock.material.gloss);

        corner(x, y, -half, -half, cos, sin, 0f, 0f);
        corner(x, y, half, -half, cos, sin, 1f, 0f);
        corner(x, y, half, half, cos, sin, 1f, 1f);
        corner(x, y, -half, half, cos, sin, 0f, 1f);
    }

    private void finish() {
        if (current != null) {
            GL11.glEnd();
            current = null;
        }
    }

    private static void corner(float x, float y, float dx, float dy, float cos, float sin, float u, float v) {
        GL11.glTexCoord2f(u, v);
        GL11.glVertex2f(x + dx * cos - dy * sin, y + dx * sin + dy * cos);
    }

    void end() {
        finish();
        GL20.glUseProgram(0);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glPopAttrib();
    }
}
