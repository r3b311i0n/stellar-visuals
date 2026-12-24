package stellarvisuals;

import java.awt.Color;

import com.fs.starfarer.api.graphics.SpriteAPI;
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

    /** Shared, so it is only compiled once. */
    static final RockShader INSTANCE = new RockShader();

    private boolean loadAttempted = false;
    private int program = 0;
    private int uDarkSide, uGain;

    private RockShader() {
    }

    /** Loads the shader on first use. Must run while the game is drawing. */
    boolean isUsable() {
        if (!loadAttempted) {
            loadAttempted = true;
            program = ShaderFiles.load("svfx_rock.vert", null, "svfx_rock.frag");
            if (program != 0) {
                GL20.glUseProgram(program);
                GL20.glUniform1i(GL20.glGetUniformLocation(program, "colourMap"), 0);
                GL20.glUniform1i(GL20.glGetUniformLocation(program, "normalMap"), 1);
                GL20.glUseProgram(0);
                uDarkSide = GL20.glGetUniformLocation(program, "darkSide");
                uGain = GL20.glGetUniformLocation(program, "gain");
            }
        }
        return program != 0;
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
     * @param half   half the width of the picture, which is RockArt.EXTENT times the rock's mean radius
     * @param angle  in degrees
     * @param lightX direction towards the light, length 1. Both 0 means light from straight above
     * @param tint   colour of the light times that of the rock
     */
    void draw(SpriteAPI colour, SpriteAPI normal, float x, float y, float half, float angle,
              float lightX, float lightY, float gloss, Color tint, float alpha) {
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        normal.bindTexture();
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        colour.bindTexture();

        float cos = (float) Math.cos(Math.toRadians(angle));
        float sin = (float) Math.sin(Math.toRadians(angle));
        GL11.glColor4f(tint.getRed() / 255f, tint.getGreen() / 255f, tint.getBlue() / 255f, alpha);
        // The light in the picture's own frame, so turned back by the rock's angle
        GL13.glMultiTexCoord4f(GL13.GL_TEXTURE1, lightX * cos + lightY * sin, lightY * cos - lightX * sin, LIGHT_HEIGHT, gloss);

        GL11.glBegin(GL11.GL_QUADS);
        corner(x, y, -half, -half, cos, sin, 0f, 0f);
        corner(x, y, half, -half, cos, sin, 1f, 0f);
        corner(x, y, half, half, cos, sin, 1f, 1f);
        corner(x, y, -half, half, cos, sin, 0f, 1f);
        GL11.glEnd();
    }

    private static void corner(float x, float y, float dx, float dy, float cos, float sin, float u, float v) {
        GL11.glTexCoord2f(u, v);
        GL11.glVertex2f(x + dx * cos - dy * sin, y + dx * sin + dy * cos);
    }

    void end() {
        GL20.glUseProgram(0);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glPopAttrib();
    }
}
