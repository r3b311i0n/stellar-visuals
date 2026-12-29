package stellarvisuals;

import java.awt.Color;
import java.util.List;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/** Draws auroras around the magnetic poles of planets, with svfx_polar.frag. The preview uses this class too, so it must not know the game. */
public final class PolarLight {

    /** Height of the curtains in planet radii, as in the shader. */
    private static final float RISE = 0.07f;
    /** Planets smaller than the first number on screen, in pixels across, have none. From the second on it is at full strength. */
    private static final float SMALLEST = 35f, FULL = 60f;

    private final int program, table;
    private final int uTime, uStrong, uPixel, uPole, uEast, uSun, uLow, uHigh, uStorm;

    /** @param program svfx_polar.vert and svfx_polar.frag. Aurora.table() should be ready, or this takes a tenth of a second */
    public PolarLight(int program) {
        this.program = program;
        uTime = GL20.glGetUniformLocation(program, "time");
        uStrong = GL20.glGetUniformLocation(program, "strong");
        uPixel = GL20.glGetUniformLocation(program, "pixel");
        uPole = GL20.glGetUniformLocation(program, "pole");
        uEast = GL20.glGetUniformLocation(program, "east");
        uSun = GL20.glGetUniformLocation(program, "sun");
        uLow = GL20.glGetUniformLocation(program, "low");
        uHigh = GL20.glGetUniformLocation(program, "high");
        uStorm = GL20.glGetUniformLocation(program, "storm");
        table = GL11.glGenTextures();
        Aurora.upload(table);
    }

    /** @return whether a planet is large enough on screen to have one. @param pixel units per pixel */
    static boolean shows(float radius, float pixel) {
        return 2f * radius / pixel > SMALLEST;
    }

    /** Colours at the lower edge of the curtains and far above it. */
    public record Colors(Color low, Color high) {

        /**
         * @param storms colours of the field's magnetic storms, from one end of the storm to the other. The one that catches the eye most is the
         *               lower edge, the darker end is far above it. For most fields that makes green below violet, as on Earth
         */
        public static Colors of(List<Color> storms) {
            Color low = storms.get(0), first = low, last = storms.get(storms.size() - 1);
            for (Color color : storms) {
                if (catching(color) > catching(low)) {
                    low = color;
                }
            }
            return first.equals(last) ? of(low) : new Colors(full(low), full(light(first) < light(last) ? first : last));
        }

        /** @param color of an aurora that a world already had */
        public static Colors of(Color color) {
            return new Colors(full(color), full(Aurora.high(color)));
        }

        private static float light(Color c) {
            return 0.3f * c.getRed() + 0.59f * c.getGreen() + 0.11f * c.getBlue();
        }

        private static float catching(Color c) {
            float most = Math.max(1, Math.max(c.getRed(), Math.max(c.getGreen(), c.getBlue())));
            return light(c) * (1f - Math.min(c.getRed(), Math.min(c.getGreen(), c.getBlue())) / most);
        }

        /** The same hue as bright as it gets. */
        private static Color full(Color c) {
            float most = Math.max(1, Math.max(c.getRed(), Math.max(c.getGreen(), c.getBlue())));
            return new Color(c.getRed() / most, c.getGreen() / most, c.getBlue() / most);
        }
    }

    /**
     * @param axes  of FieldRing.axes: directions of the magnetic north pole and of a place at right angles to it
     * @param sun   direction to the star, length 1, or null if light comes from everywhere
     * @param storm in the planet's field, which makes its aurora brighter, or null
     * @param time  in seconds
     * @param pixel units per pixel
     */
    public void draw(float x, float y, float radius, float[] axes, float[] sun, Colors colors, FieldRing.Storm storm, double time, float pixel, float strong) {
        float across = 2f * radius / pixel, size = radius * (1f + RISE);
        strong *= Math.max(0f, Math.min(1f, (across - SMALLEST) / (FULL - SMALLEST)));
        if (strong <= 0f) {
            return;
        }
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, table);
            GL20.glUseProgram(program);
            GL20.glUniform1f(uTime, (float) (time / Aurora.LOOP % 1));
            GL20.glUniform1f(uStrong, strong);
            GL20.glUniform1f(uPixel, pixel / radius);
            GL20.glUniform3f(uPole, axes[0], axes[1], axes[2]);
            GL20.glUniform3f(uEast, axes[3], axes[4], axes[5]);
            GL20.glUniform3f(uSun, sun == null ? 0f : sun[0], sun == null ? 0f : sun[1], sun == null ? 0f : sun[2]);
            GL20.glUniform3f(uLow, colors.low.getRed() / 255f, colors.low.getGreen() / 255f, colors.low.getBlue() / 255f);
            GL20.glUniform3f(uHigh, colors.high.getRed() / 255f, colors.high.getGreen() / 255f, colors.high.getBlue() / 255f);
            // The surge needs a while from the outer end of the field to the poles, see burst() in svfx_field.frag
            float age = storm == null ? 0f : storm.age(), way = storm == null ? 0f : (float) Math.toRadians(storm.direction());
            float come = Math.max(0f, Math.min(1f, (age - 0.35f) / 0.5f)), joins = age < 1f ? come * come * (3f - 2f * come) : 2f - age;
            GL20.glUniform3f(uStorm, (float) Math.cos(way), (float) Math.sin(way), joins);
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = 0; i < 4; i++) {
                float cx = i == 0 || i == 3 ? -1f : 1f, cy = i < 2 ? -1f : 1f;
                GL11.glTexCoord2f(cx * (1f + RISE), cy * (1f + RISE));
                GL11.glVertex2f(x + cx * size, y + cy * size);
            }
            GL11.glEnd();
        } finally {
            GL20.glUseProgram(0);
            GL11.glPopAttrib();
        }
    }
}
