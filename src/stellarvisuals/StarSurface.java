package stellarvisuals;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * Lets the surface of a star boil, with svfx_surface.frag. It is multiplied into what the game drew, so every star keeps its picture and colours.
 * The preview uses this class too, so it must not know the game.
 */
public final class StarSurface {

    private final int program;
    private final int uTime, uSeed, uAlpha, uRadius, uPixel, uTint, uX, uY, uZ;

    public StarSurface(int program) {
        this.program = program;
        uTime = GL20.glGetUniformLocation(program, "time");
        uSeed = GL20.glGetUniformLocation(program, "seed");
        uAlpha = GL20.glGetUniformLocation(program, "alpha");
        uRadius = GL20.glGetUniformLocation(program, "radius");
        uPixel = GL20.glGetUniformLocation(program, "pixel");
        uTint = GL20.glGetUniformLocation(program, "tint");
        uX = GL20.glGetUniformLocation(program, "toX");
        uY = GL20.glGetUniformLocation(program, "toY");
        uZ = GL20.glGetUniformLocation(program, "toZ");
    }

    /**
     * How to get from a place on the screen to one on the turning star. The game's Planet.render3d turns its sphere by these three angles.
     *
     * @return three rows. Each multiplied with x to the right, y up and z towards the viewer gives x, y (north) or z on the star
     */
    static float[][] turned(float tilt, float pitch, float angle) {
        double t = Math.toRadians(tilt), p = Math.toRadians(pitch), a = Math.toRadians(angle);
        double ct = Math.cos(t), st = Math.sin(t), cp = Math.cos(p), sp = Math.sin(p), ca = Math.cos(a), sa = Math.sin(a);
        // The columns of Rz(tilt) * Rx(pitch) * Ry(angle)
        return new float[][] {
                {(float) (ct * ca - st * sp * sa), (float) (st * ca + ct * sp * sa), (float) (-cp * sa)},
                {(float) (-st * cp), (float) (ct * cp), (float) sp},
                {(float) (ct * sa + st * sp * ca), (float) (st * sa - ct * sp * ca), (float) (cp * ca)}};
    }

    /**
     * @param radius of the star, in units
     * @param tilt   and the next two as the game's drawing object has them, in degrees
     * @param tint   the average colour of the star's picture, 3 values from 0 to 1
     * @param pixel  units per pixel
     * @param alpha  0 for no change
     */
    public void draw(float x, float y, float radius, float tilt, float pitch, float angle, float[] tint, float seed, double time, float pixel, float alpha) {
        if (alpha <= 0f) {
            return;
        }
        float[][] to = turned(tilt, pitch, angle);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_DST_COLOR, GL11.GL_SRC_COLOR); // twice the product, so a middle grey changes nothing
            GL20.glUseProgram(program);
            GL20.glUniform1f(uTime, (float) (time % StarShader.TIME_PERIOD));
            GL20.glUniform1f(uSeed, seed);
            GL20.glUniform1f(uAlpha, alpha);
            GL20.glUniform1f(uRadius, radius);
            GL20.glUniform1f(uPixel, pixel);
            GL20.glUniform3f(uTint, tint[0], tint[1], tint[2]);
            GL20.glUniform3f(uX, to[0][0], to[0][1], to[0][2]);
            GL20.glUniform3f(uY, to[1][0], to[1][1], to[1][2]);
            GL20.glUniform3f(uZ, to[2][0], to[2][1], to[2][2]);
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glTexCoord2f(-1f, -1f);
            GL11.glVertex2f(x - radius, y - radius);
            GL11.glTexCoord2f(-1f, 1f);
            GL11.glVertex2f(x - radius, y + radius);
            GL11.glTexCoord2f(1f, 1f);
            GL11.glVertex2f(x + radius, y + radius);
            GL11.glTexCoord2f(1f, -1f);
            GL11.glVertex2f(x + radius, y - radius);
            GL11.glEnd();
        } finally {
            GL20.glUseProgram(0);
            GL11.glPopAttrib();
        }
    }
}
