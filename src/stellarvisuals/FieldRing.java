package stellarvisuals;

import java.awt.Color;
import java.util.List;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/** Draws magnetic fields as rings of light, with svfx_field.frag. The preview uses this class too, so it must not know the game. */
public final class FieldRing {

    /** Seconds after which all movements begin again, without a jump. */
    public static final double LOOP = 240;
    /** How much brighter a calm field is than the game's. Storms are as bright as the game's. Chosen by the user from pictures. */
    public static final float CALM = 1.5f;
    /** Up to the first brightness, 0 to 255, a field gets that. From the second on it stays as bright as in the game, as the teal one of Unknown Skies. */
    private static final float DIM = 30f, BRIGHT = 60f;

    /** Degrees between two spokes of the ring. */
    private static final float STEP = 2f;
    /** Length of the soft ends of a storm in units, inside its arc. The game blends over 50 units, too. */
    private static final float SOFT = 50f;
    /** How much earlier than others some lines of a storm end, in units. */
    private static final float RAGGED = 150f;

    /**
     * A magnetic storm. The game hides and blinds fleets exactly between the ends of its arc.
     *
     * @param direction of its middle, and
     * @param arc       its width, both in degrees
     * @param strength  0 to 1, of the game's fader
     * @param colors    from the lower to the higher angle, at least one
     */
    public record Storm(float direction, float arc, float strength, List<Color> colors) {}

    private final int program;
    private final int uInner, uThick, uPixel, uTurn, uSeed, uAlpha, uAxis, uSoft;

    public FieldRing(int program) {
        this.program = program;
        uInner = GL20.glGetUniformLocation(program, "inner");
        uThick = GL20.glGetUniformLocation(program, "thick");
        uPixel = GL20.glGetUniformLocation(program, "pixel");
        uTurn = GL20.glGetUniformLocation(program, "turn");
        uSeed = GL20.glGetUniformLocation(program, "seed");
        uAlpha = GL20.glGetUniformLocation(program, "alpha");
        uAxis = GL20.glGetUniformLocation(program, "axis");
        uSoft = GL20.glGetUniformLocation(program, "soft");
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
     * @param inner radii of the game's strip, in units
     * @param base  the field's own colour, with its opacity
     * @param storm or null
     * @param axes  see above, or null for a field without poles, as around stars
     * @param seed  0 to 1, different for every field
     * @param time  in seconds
     * @param pixel units per pixel
     */
    public void draw(float x, float y, float inner, float outer, Color base, Storm storm, float[] axes, float seed, double time, float pixel,
                     float alpha) {
        outer = Math.max(outer, inner + 10f); // as the game does it
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        try {
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL20.glUseProgram(program);
            GL20.glUniform1f(uInner, inner);
            GL20.glUniform1f(uThick, outer - inner);
            GL20.glUniform1f(uPixel, pixel);
            GL20.glUniform1f(uTurn, (float) (time / LOOP % 1));
            GL20.glUniform1f(uSeed, seed);
            GL20.glUniform1f(uAlpha, alpha);
            float seen = axes == null ? 0f : (float) Math.hypot(axes[0], axes[1]);
            GL20.glUniform3f(uAxis, seen < 1e-4f ? 0f : axes[0] / seen, seen < 1e-4f ? axes == null ? 0f : 1f : axes[1] / seen, seen);

            if (storm != null) {
                float unit = (float) Math.toDegrees(1f / (inner + 0.27f * (outer - inner)));
                GL20.glUniform3f(uSoft, Math.min(0.24f * storm.arc, 2f * SOFT * unit), Math.min(0.20f * storm.arc, RAGGED * unit),
                        Math.max(0f, Math.min(1f, (35f - storm.arc) / 20f)));
            }
            float[] calm = base.getRGBComponents(null);
            calm[3] *= boost(base);
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            if (storm == null) {
                GL11.glColor4f(calm[0], calm[1], calm[2], calm[3]);
                strip(x, y, inner, outer, 0f, 360f, STEP);
            } else {
                storm(x, y, inner, outer, calm, storm);
            }
            GL11.glEnd();
        } finally {
            GL20.glUseProgram(0);
            GL11.glPopAttrib();
        }
    }

    /** @return how much brighter than in the game a calm field is */
    static float boost(Color base) {
        float light = Math.max(base.getRed(), Math.max(base.getGreen(), base.getBlue())) * base.getAlpha() / 255f;
        return CALM + (1f - CALM) * Math.max(0f, Math.min(1f, (light - DIM) / (BRIGHT - DIM)));
    }

    /** Spokes that all have the same colour. */
    private static void strip(float x, float y, float inner, float outer, float from, float to, float step) {
        int parts = Math.max(1, (int) Math.ceil((to - from) / step));
        for (int i = 0; i <= parts; i++) {
            spoke(x, y, inner, outer, from + (to - from) * i / parts, 0f, 0f);
        }
    }

    private static void spoke(float x, float y, float inner, float outer, float angle, float shape, float end) {
        double radians = Math.toRadians((angle % 360f + 360f) % 360f); // so that the last one falls exactly on the first
        float cos = (float) Math.cos(radians), sin = (float) Math.sin(radians);
        GL11.glTexCoord4f(cos * inner, sin * inner, shape, end);
        GL11.glVertex2f(x + cos * inner, y + sin * inner);
        GL11.glTexCoord4f(cos * outer, sin * outer, shape, end);
        GL11.glVertex2f(x + cos * outer, y + sin * outer);
    }

    /** The ring, beginning where the storm begins. The shader mixes the colours, because each line of the storm ends somewhere else. */
    private static void storm(float x, float y, float inner, float outer, float[] calm, Storm storm) {
        float arc = Math.min(storm.arc, 360f), from = storm.direction - arc / 2f, strength = Math.max(0f, Math.min(1f, storm.strength));
        float[][] colors = new float[storm.colors.size()][];
        for (int i = 0; i < colors.length; i++) {
            colors[i] = storm.colors.get(i).getRGBComponents(null);
        }
        int parts = 2 * Math.max(12, (int) Math.ceil(arc / STEP / 2f)); // even, so that one spoke is in the middle, farthest from both ends
        GL11.glColor4f(calm[0], calm[1], calm[2], calm[3]);
        for (int i = 0; i <= parts; i++) {
            float place = arc * i / parts, at = (float) i / parts * (colors.length - 1);
            float[] one = colors[(int) at], two = colors[Math.min((int) at + 1, colors.length - 1)];
            float[] c = new float[4];
            for (int k = 0; k < 4; k++) {
                float color = one[k] + (two[k] - one[k]) * (at - (int) at);
                c[k] = calm[k] + (color - calm[k]) * strength;
            }
            GL13.glMultiTexCoord4f(GL13.GL_TEXTURE1, c[0], c[1], c[2], c[3]);
            spoke(x, y, inner, outer, from + place, (float) Math.sqrt(strength), Math.min(place, arc - place)); // the root is the game's, too
        }
        if (arc < 360f) {
            strip(x, y, inner, outer, from + arc, from + 360f, STEP);
        }
    }
}
