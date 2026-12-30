package stellarvisuals;

import java.awt.Color;
import java.util.Random;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/**
 * A comet on a long orbit around a star: where it is on a given day, how its two tails lie, and the drawing. Its place only depends on the
 * date, so nothing has to be saved. It is no object and does no harm, so it is painted in dull colours like asteroid belts, as a part of the
 * background. The preview uses this class too, so it must not know the game.
 */
public final class Comet {

    /** Planets that the game's generator makes go around their star with about this speed at every distance, in units per second. */
    private static final float PLANET_SPEED = 14.1f;
    private static final float SECONDS_PER_DAY = 10f;

    /** The closest point is at least so many times as far from the star as the place where that begins to harm fleets. */
    static final float ROOM = 1.3f;
    /** The closest point is never farther out than this, unless the star needs more room. The tails are nearly as long. */
    static final float LARGEST = 5000f;
    /** It has tails up to so many times the distance of its closest point. */
    private static final float REACH = 2.2f;
    /** It counts as seen from this strength on. */
    static final double SEEN = 0.15;
    /** The shortest orbit, compared to the closest point. It has tails all the time. */
    private static final float SHORTEST = 1.3f;

    /**
     * @param closest   distance from the star at the closest point, and
     * @param farthest  at the other end of the orbit
     * @param direction of the closest point seen from the star, in radians
     * @param begin     0 to 1, where on its way it is on day 0. At 0 it is at the closest point
     * @param reach     it has tails while it is closer to the star than this
     * @param light     colour of the star's light
     * @param seed      0 to 1, different for every comet
     */
    public record Orbit(float closest, float farthest, float direction, double begin, float reach, Color light, float seed) {

        private double half() {
            return (closest + (double) farthest) / 2;
        }

        /** Strength of the star's pull. At the closest point a planet would have the usual speed. */
        double pull() {
            return PLANET_SPEED * PLANET_SPEED * (double) closest;
        }

        /** How long it takes to go around once, in days. */
        public double days() {
            return 2 * Math.PI * Math.sqrt(half() * half() * half() / pull()) / SECONDS_PER_DAY;
        }

        /** Place and speed relative to the star. */
        double[] at(double day) {
            double a = half(), e = 1 - closest / a, turns = begin + day / days(), mean = 2 * Math.PI * (turns - Math.rint(turns));
            double angle = mean + 0.85 * e * Math.signum(mean);
            for (int i = 0; i < 12; i++) { // Kepler's equation
                angle -= (angle - e * Math.sin(angle) - mean) / (1 - e * Math.cos(angle));
            }
            double flat = Math.sqrt(1 - e * e), fast = Math.sqrt(pull() / a) / (1 - e * Math.cos(angle));
            // Clockwise, as planets go around their star
            double along = a * (Math.cos(angle) - e), across = -a * flat * Math.sin(angle), va = -fast * Math.sin(angle), vb = -fast * flat * Math.cos(angle);
            double cos = Math.cos(direction), sin = Math.sin(direction);
            return new double[] {along * cos - across * sin, along * sin + across * cos, va * cos - vb * sin, va * sin + vb * cos};
        }

        /** 0 to 1, how much gas and dust it loses at this distance from the star. */
        double active(double distance) {
            double most = Math.pow(reach / closest, 1.5) - 1;
            double share = Math.max(0, Math.min(1, (Math.pow(reach / Math.max(distance, 1), 1.5) - 1) / most));
            share = Math.sqrt(share);
            return share * share * (3 - 2 * share);
        }

        /** 0 to 1, for how much of the time it is seen. */
        double seen() {
            double near = closest, out = reach;
            for (int i = 0; i < 40; i++) {
                double middle = (near + out) / 2;
                if (active(middle) >= SEEN) {
                    near = middle;
                } else {
                    out = middle;
                }
            }
            double a = half(), e = 1 - closest / a, angle = Math.acos(Math.max(-1, Math.min(1, (1 - near / a) / e)));
            return (angle - e * Math.sin(angle)) / Math.PI;
        }

        private Orbit upTo(float farthest) {
            return new Orbit(closest, farthest, direction, begin, reach, light, seed);
        }

        /** Nothing of it is drawn farther away from its head than this. */
        public float size() {
            return 1.3f * closest + 200f;
        }
    }

    /**
     * Decides whether a star has a comet, and on which orbit. The same star always gets the same answer.
     * @param id    of the star
     * @param zone  how far from the star it harms fleets. The comet stays outside, or players would take it for a danger
     * @param edge  how far the outermost planet goes
     * @param share 0 to 1, how likely it is that a comet is seen there at any moment
     * @return null if it has none
     */
    public static Orbit find(String id, float zone, float edge, Color light, double share) {
        Random random = new Random(id.hashCode() * 0x9E3779B97F4A7C15L); // IDs are nearly sequential, the factor spreads them
        float closest = Math.max(ROOM * zone, Math.min(LARGEST, edge * (0.30f + 0.15f * random.nextFloat())));
        Orbit orbit = new Orbit(closest, closest * (4f + 2f * random.nextFloat()), (float) (2 * Math.PI * random.nextFloat()), random.nextDouble(), REACH * closest, light,
                random.nextFloat());
        double seen = orbit.seen();
        if (share <= seen) {
            return random.nextDouble() * seen < share ? orbit : null;
        }
        // Not even a comet around every star would be enough: they have to come back sooner
        float near = SHORTEST * closest, far = orbit.farthest;
        for (int i = 0; i < 30; i++) {
            float middle = (near + far) / 2;
            if (orbit.upTo(middle).seen() >= share) {
                near = middle;
            } else {
                far = middle;
            }
        }
        return orbit.upTo(near);
    }

    /** One that is at its closest point on this day. @param direction of that point seen from the star, in radians */
    static Orbit passing(float closest, float direction, double day, Color light, float seed) {
        Orbit orbit = new Orbit(closest, 5f * closest, direction, 0, REACH * closest, light, seed);
        double turns = day / orbit.days();
        return new Orbit(closest, orbit.farthest, direction, Math.rint(turns) - turns, orbit.reach, light, seed);
    }

    /** What the shader has to draw. */
    private static final int GAS = 0, DUST = 1, HEAD = 2;
    /** Rows of dust that left the comet at the same time, and columns of grains of the same size. */
    private static final int ROWS = 40, COLUMNS = 8, STEPS = 14;
    /** The star's light pushes grains away so many times as strongly as it pulls them. The finest dust flies almost straight away from it. */
    private static final float COARSE = 0.35f, FINE = 3.4f;
    /** Up to this distance from the head the dust is a line as thin as a hair. It fades in there, and the shader draws a soft neck instead. */
    private static final float THIN = 100f;
    /** How fast the gas flies compared to a planet. The comet moves meanwhile, so its tail is not exactly straight behind it. */
    private static final float GAS_SPEED = 12f;

    private final int program;
    private final int uTime, uSeed, uTint, uAlpha, uPart, uLength, uWide;

    /** @param program svfx_flare.vert with svfx_common.frag and the shader for comets */
    public Comet(int program) {
        this.program = program;
        uTime = GL20.glGetUniformLocation(program, "time");
        uSeed = GL20.glGetUniformLocation(program, "seed");
        uTint = GL20.glGetUniformLocation(program, "tint");
        uAlpha = GL20.glGetUniformLocation(program, "alpha");
        uPart = GL20.glGetUniformLocation(program, "part");
        uLength = GL20.glGetUniformLocation(program, "far");
        uWide = GL20.glGetUniformLocation(program, "wide");
    }

    /** @return where it is, seen from the star, and how strong its tails are from 0 to 1 */
    public static float[] place(Orbit orbit, double day) {
        double[] at = orbit.at(day);
        return new float[] {(float) at[0], (float) at[1], (float) orbit.active(Math.hypot(at[0], at[1]))};
    }

    /**
     * @param x, y the middle of the star
     * @param day  the date, with fractions
     * @param time in seconds, for the movement inside the tails
     */
    public void draw(Orbit orbit, float x, float y, double day, double time, float alpha) {
        double[] at = orbit.at(day);
        double distance = Math.hypot(at[0], at[1]);
        float active = (float) orbit.active(distance);
        if (active <= 0f) {
            return;
        }
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_CURRENT_BIT);
        GL11.glPushMatrix();
        try {
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA); // painted on like belts, so it never gets brighter than its own colours
            GL11.glTranslatef(x + (float) at[0], y + (float) at[1], 0f);
            GL20.glUseProgram(program);
            GL20.glUniform1f(uTime, (float) (time % StarShader.TIME_PERIOD));
            GL20.glUniform1f(uSeed, orbit.seed);
            GL20.glUniform3f(uTint, orbit.light.getRed() / 255f, orbit.light.getGreen() / 255f, orbit.light.getBlue() / 255f);
            GL20.glUniform1f(uAlpha, alpha);

            GL20.glUniform1f(uPart, DUST);
            Dust dust = dust(orbit, day, at);
            draw(dust);

            double gx = GAS_SPEED * PLANET_SPEED * at[0] / distance - at[2], gy = GAS_SPEED * PLANET_SPEED * at[1] / distance - at[3], fast = Math.hypot(gx, gy);
            float length = 0.95f * orbit.closest * (float) Math.sqrt(active), wide = 0.16f * length + 45f, dx = (float) (gx / fast), dy = (float) (gy / fast);
            GL20.glUniform1f(uAlpha, alpha * active);
            GL20.glUniform1f(uPart, GAS);
            GL20.glUniform1f(uLength, length);
            GL20.glUniform1f(uWide, wide);
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = 0; i < 4; i++) {
                float along = i == 0 || i == 3 ? -30f : length, across = i < 2 ? -wide : wide;
                GL11.glTexCoord4f(along, across, 0f, 0f);
                GL11.glVertex2f(dx * along - dy * across, dy * along + dx * across);
            }
            GL11.glEnd();

            float size = 170f;
            float[] neck = dust.neck();
            dx = neck[0];
            dy = neck[1];
            GL20.glUniform1f(uPart, HEAD);
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = 0; i < 4; i++) {
                float along = i == 0 || i == 3 ? -size : size, across = i < 2 ? -size : size;
                GL11.glTexCoord4f(along, across, 0f, 0f);
                GL11.glVertex2f(dx * along - dy * across, dy * along + dx * across);
            }
            GL11.glEnd();
        } finally {
            GL20.glUseProgram(0);
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    /**
     * The dust as a fan: one side is the finest, the other the coarsest.
     * @param at   places seen from the head, by age and size
     * @param ages how long ago the dust left the comet, in seconds
     * @param lost how much dust left at that time
     */
    record Dust(float[][][] at, float[] ages, float[] lost) {

        /** In which direction the dust leaves the head, up to where it can be seen. It soon begins to bend. */
        private float[] neck() {
            for (int i = 1; ; i++) {
                float[] grain = at[i][COLUMNS / 4]; // where it is densest
                float far = (float) Math.hypot(grain[0], grain[1]);
                if (far > 0.7f * THIN || i == ROWS) {
                    return new float[] {grain[0] / far, grain[1] / far};
                }
            }
        }
    }

    /** Follows grains of dust from where they left the comet to where they are now. @param now place and speed of the comet */
    static Dust dust(Orbit orbit, double day, double[] now) {
        double oldest = 0.85 * orbit.closest / PLANET_SPEED;
        float[][][] at = new float[ROWS + 1][COLUMNS + 1][2];
        float[] lost = new float[ROWS + 1], ages = new float[ROWS + 1];
        for (int i = 0; i <= ROWS; i++) {
            double age = oldest * i / ROWS;
            double[] then = orbit.at(day - age / SECONDS_PER_DAY);
            ages[i] = (float) age;
            lost[i] = (float) orbit.active(Math.hypot(then[0], then[1]));
            for (int k = 0; k <= COLUMNS; k++) {
                double push = orbit.pull() * (FINE + (COARSE - FINE) * k / COLUMNS - 1);
                double x = then[0], y = then[1], vx = then[2], vy = then[3], step = age / STEPS;
                for (int n = 0; n < STEPS; n++) {
                    x += vx * step / 2;
                    y += vy * step / 2;
                    double square = x * x + y * y, a = push / (square * Math.sqrt(square)) * step;
                    vx += a * x;
                    vy += a * y;
                    x += vx * step / 2;
                    y += vy * step / 2;
                }
                at[i][k][0] = (float) (x - now[0]);
                at[i][k][1] = (float) (y - now[1]);
            }
        }
        return new Dust(at, ages, lost);
    }

    /** The shader gets the age of the dust, its size from 0 (fine) to 1, how much left at that time, and the age of the oldest. */
    private static void draw(Dust dust) {
        for (int k = 0; k < COLUMNS; k++) {
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            for (int i = 0; i <= ROWS; i++) {
                for (int side = 0; side < 2; side++) {
                    float seen = Math.min(1f, (float) Math.hypot(dust.at[i][k + side][0], dust.at[i][k + side][1]) / THIN);
                    GL11.glTexCoord4f(dust.ages[i], (float) (k + side) / COLUMNS, dust.lost[i] * seen * seen * (3f - 2f * seen), dust.ages[ROWS]);
                    GL11.glVertex2f(dust.at[i][k + side][0], dust.at[i][k + side][1]);
                }
            }
            GL11.glEnd();
        }
    }
}
