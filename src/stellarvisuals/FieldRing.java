package stellarvisuals;

import java.awt.Color;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.List;
import java.util.Random;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/** Draws magnetic fields as rings of light, with svfx_field.frag. The preview uses this class too, so it must not know the game. */
public final class FieldRing {

    /** Seconds after which all movements begin again, without a jump. */
    public static final double LOOP = 240;
    /** How much brighter the haze of a calm field is than the game's strip. */
    public static final float CALM = 1.5f;
    /** Up to the first brightness, 0 to 255, a field gets that. From the second on it stays as bright as in the game, as the teal one of Unknown Skies. */
    private static final float DIM = 30f, BRIGHT = 60f;

    /** Sides of the ring. */
    private static final int PARTS = 90;
    /** Colours of a storm and fleets in one field that the shader knows, the same numbers as there. */
    private static final int COLORS = 8;
    static final int FLEETS = 8;

    /**
     * A magnetic storm. The game hides and blinds fleets exactly between the ends of its arc.
     *
     * @param direction of its middle, and
     * @param arc       its width, both in degrees
     * @param strength  0 to 1, of the game's fader
     * @param falling   whether it is on its way out
     * @param colors    from the lower to the higher angle, at least one
     */
    public record Storm(float direction, float arc, float strength, boolean falling, List<Color> colors) {

        /** @return 0 to 1 while it rises, on to 2 while it goes away */
        float age() {
            float now = Math.max(0f, Math.min(1f, strength));
            return falling ? 2f - now : now;
        }
    }

    /** A fleet that moves through a field and pushes its lines aside. x and y are places on the map, shown is 0 to 1. */
    public record Wake(float x, float y, float shown) {}

    /** Width of the picture with random numbers, the same as in the shader. */
    private static final int GRAIN = 256;

    private final int program, grain;
    private final int uBody, uInner, uThick, uPixel, uTurn, uSeed, uAlpha, uPole, uEast, uBase, uLow, uHigh, uArc, uAge, uBlaze, uSun, uTangle, uFleets, uCrowd;
    private final FloatBuffer blaze = BufferUtils.createFloatBuffer(4 * COLORS), places = BufferUtils.createFloatBuffer(3 * FLEETS);

    public FieldRing(int program) {
        this.program = program;
        uBody = GL20.glGetUniformLocation(program, "body");
        uInner = GL20.glGetUniformLocation(program, "inner");
        uThick = GL20.glGetUniformLocation(program, "thick");
        uPixel = GL20.glGetUniformLocation(program, "pixel");
        uTurn = GL20.glGetUniformLocation(program, "turn");
        uSeed = GL20.glGetUniformLocation(program, "seed");
        uAlpha = GL20.glGetUniformLocation(program, "alpha");
        uPole = GL20.glGetUniformLocation(program, "pole");
        uEast = GL20.glGetUniformLocation(program, "east");
        uBase = GL20.glGetUniformLocation(program, "base");
        uLow = GL20.glGetUniformLocation(program, "low");
        uHigh = GL20.glGetUniformLocation(program, "high");
        uArc = GL20.glGetUniformLocation(program, "arc");
        uAge = GL20.glGetUniformLocation(program, "age");
        uBlaze = GL20.glGetUniformLocation(program, "blaze");
        uSun = GL20.glGetUniformLocation(program, "sun");
        uTangle = GL20.glGetUniformLocation(program, "tangle");
        uFleets = GL20.glGetUniformLocation(program, "fleets");
        uCrowd = GL20.glGetUniformLocation(program, "crowd");
        grain = grain();
    }

    /**
     * A picture of random numbers. Looking noise up is several times faster than working it out, and a planet's field needs it at many depths.
     * Each pixel holds its own number and those to the right, above, and above to the right, so one look finds the four corners of a cell.
     */
    private static int grain() {
        byte[] numbers = new byte[GRAIN * GRAIN];
        new Random(7).nextBytes(numbers);
        ByteBuffer pixels = BufferUtils.createByteBuffer(4 * GRAIN * GRAIN);
        for (int y = 0; y < GRAIN; y++) {
            for (int x = 0; x < GRAIN; x++) {
                for (int corner = 0; corner < 4; corner++) {
                    pixels.put(numbers[(y + corner / 2) % GRAIN * GRAIN + (x + corner % 2) % GRAIN]);
                }
            }
        }
        pixels.flip();
        int bound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D), texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, GRAIN, GRAIN, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound);
        return texture;
    }

    /**
     * Two directions, each as x to the right, y up and z towards the viewer: the magnetic north pole, and a place at right angles to it. Both
     * turn with the surface of the planet, so the field sways.
     *
     * @param tilt   of the planet, to the left, in degrees. It is turned by all three angles in the order of the game's Planet.render3d
     * @param pitch  how far its north pole leans towards the viewer
     * @param turned how far it has turned around its axis
     * @param seed   0 to 1, decides where on the planet the magnetic pole is
     * @param ice    ice giants have it far from the axis, like Uranus (59 degrees) and Neptune (47). Earth has 10, Jupiter 10, Saturn 0
     */
    public static float[] axes(float tilt, float pitch, float turned, float seed, boolean ice) {
        double beside = Math.toRadians(ice ? 40 + 20 * seed : 3 + 9 * seed);
        double at = Math.toRadians(turned) + 2 * Math.PI * (seed * 61.8 % 1);
        double p = Math.toRadians(pitch), t = Math.toRadians(tilt);
        float[] axes = new float[6];
        for (int i = 0; i < 2; i++) {
            double out = i == 0 ? Math.sin(beside) : Math.cos(beside), y = i == 0 ? Math.cos(beside) : -Math.sin(beside);
            double x = out * Math.cos(at), z = -out * Math.sin(at), up = y * Math.cos(p) - z * Math.sin(p);
            axes[3 * i] = (float) (x * Math.cos(t) - up * Math.sin(t));
            axes[3 * i + 1] = (float) (x * Math.sin(t) + up * Math.cos(t));
            axes[3 * i + 2] = (float) (y * Math.sin(p) + z * Math.cos(p));
        }
        return axes;
    }

    /**
     * @param body  radius of the planet, from whose surface the light rises. Without axes it isn't used
     * @param inner radii of the game's strip, in units
     * @param base  the field's own colour, with its opacity
     * @param hints the brightest places of the calm field have these colours, see PolarLight.Colors
     * @param storm or null
     * @param wakes moving fleets in the field, only the first FLEETS count
     * @param axes  see above, or null for a field without poles, as around stars
     * @param sun   direction of the star, x to the right and y up, whose wind presses the field together. null if light comes from everywhere
     * @param ice   whether it is an ice giant, whose fields have several poles
     * @param seed  0 to 1, different for every field
     * @param time  in seconds
     * @param pixel units per pixel
     */
    public void draw(float x, float y, float body, float inner, float outer, Color base, PolarLight.Colors hints, Storm storm, List<Wake> wakes, float[] axes, float[] sun, boolean ice,
                     float seed, double time, float pixel, float alpha) {
        outer = Math.max(outer, inner + 10f); // as the game does it
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT);
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, grain);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE);
            GL20.glUseProgram(program);
            GL20.glUniform1f(uBody, axes == null ? 0f : body);
            GL20.glUniform1f(uInner, inner);
            GL20.glUniform1f(uThick, outer - inner);
            GL20.glUniform1f(uPixel, pixel);
            GL20.glUniform1f(uTurn, (float) (time / LOOP % 1));
            GL20.glUniform1f(uSeed, seed);
            GL20.glUniform1f(uAlpha, alpha);
            if (axes != null) {
                GL20.glUniform3f(uPole, axes[0], axes[1], axes[2]);
                GL20.glUniform3f(uEast, axes[3], axes[4], axes[5]);
                float far = sun == null ? 0f : (float) Math.hypot(sun[0], sun[1]);
                GL20.glUniform2f(uSun, far < 0.001f ? 0f : sun[0] / far, far < 0.001f ? 0f : sun[1] / far);
                GL20.glUniform1f(uTangle, ice ? 1f : 0f);
            }
            float[] calm = base.getRGBComponents(null), low = hints.low().getRGBComponents(null), high = hints.high().getRGBComponents(null);
            GL20.glUniform4f(uBase, calm[0], calm[1], calm[2], calm[3] * boost(base));
            GL20.glUniform3f(uLow, low[0], low[1], low[2]);
            GL20.glUniform3f(uHigh, high[0], high[1], high[2]);
            if (storm == null) {
                GL20.glUniform3f(uArc, 1f, 0f, 0f);
            } else {
                double way = Math.toRadians(storm.direction);
                GL20.glUniform3f(uArc, (float) Math.cos(way), (float) Math.sin(way), (float) Math.toRadians(Math.min(storm.arc, 360f) / 2f));
                GL20.glUniform1f(uAge, storm.age());
                GL20.glUniform4(uBlaze, colors(storm.colors));
            }
            int crowd = Math.min(FLEETS, wakes.size());
            GL20.glUniform1i(uCrowd, crowd);
            if (crowd > 0) {
                places.clear();
                for (Wake wake : wakes.subList(0, crowd)) {
                    places.put(wake.x - x).put(wake.y - y).put(wake.shown);
                }
                places.flip();
                GL20.glUniform3(uFleets, places);
            }
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            // Loops pass in front of a planet, so its mesh begins in the middle. The corners lie a little outside, or the ring would be cut there
            float from = axes == null ? inner * 0.999f : 0f, to = outer / (float) Math.cos(Math.PI / PARTS);
            for (int i = 0; i <= PARTS; i++) {
                double angle = 2 * Math.PI * (i % PARTS) / PARTS;
                float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
                GL11.glTexCoord2f(cos * from, sin * from);
                GL11.glVertex2f(x + cos * from, y + sin * from);
                GL11.glTexCoord2f(cos * to, sin * to);
                GL11.glVertex2f(x + cos * to, y + sin * to);
            }
            GL11.glEnd();
        } finally {
            GL20.glUseProgram(0);
            GL11.glPopAttrib();
        }
    }

    /** As many colours as the shader knows, evenly from the lower to the higher end of the arc. */
    private FloatBuffer colors(List<Color> colors) {
        blaze.clear();
        for (int i = 0; i < COLORS; i++) {
            float at = (float) i / (COLORS - 1) * (colors.size() - 1);
            float[] one = colors.get((int) at).getRGBComponents(null), two = colors.get(Math.min((int) at + 1, colors.size() - 1)).getRGBComponents(null);
            for (int k = 0; k < 4; k++) {
                blaze.put(one[k] + (two[k] - one[k]) * (at - (int) at));
            }
        }
        blaze.flip();
        return blaze;
    }

    /** @return how much brighter than in the game a calm field is */
    static float boost(Color base) {
        float light = Math.max(base.getRed(), Math.max(base.getGreen(), base.getBlue())) * base.getAlpha() / 255f;
        return CALM + (1f - CALM) * Math.max(0f, Math.min(1f, (light - DIM) / (BRIGHT - DIM)));
    }
}
