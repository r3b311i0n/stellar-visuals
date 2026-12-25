package stellarvisuals;

import java.util.Random;

/**
 * The line of one bolt of lightning with its side branches. The main line runs from (0, 0) to (1, 0), {@link BoltBatch} turns and
 * stretches it onto its two ends. The same seed always gives the same bolt. The preview uses this class too, so it must not know the game.
 *
 * Real lightning bends by about 16 degrees at every scale. Splitting a line again and again would leave creases and a zigzag, and a plain
 * random walk curls up. So the direction is the sum of four wobbles that forget at different speeds.
 */
public final class BoltShape {

    private static final int MOST_POINTS = 480, MOST_LINES = 28;
    /** Units between two points. */
    static final float STEP = 4f;
    /** How far each wobble swings, in degrees, and after how many steps it has forgotten most. */
    private static final float[] SWING = {17f, 15f, 20f, 30f}, MEMORY = {1.6f, 5f, 16f, 50f};
    private static final double SHARPEST = Math.toRadians(62);

    /** All points, line after line. */
    final float[] x = new float[MOST_POINTS], y = new float[MOST_POINTS];
    /** From 0 to 1: lines fade towards their ends. */
    final float[] fade = new float[MOST_POINTS];
    /** Line n has the points from first[n] to first[n + 1] - 1. Line 0 is the main one. */
    final int[] first = new int[MOST_LINES + 1];
    final float[] width = new float[MOST_LINES], strength = new float[MOST_LINES];
    int lines;

    private final float[] wobble = new float[SWING.length];
    private Random random = new Random();
    private double heading;

    /**
     * @param length in units from end to end
     * @param strike whether it runs to a fleet. Then all branches point there and the end stays bright
     */
    void build(long seed, float length, boolean strike) {
        random = new Random(seed * 0x9E3779B97F4A7C15L ^ seed >>> 29);
        int steps = Math.max(12, Math.min(130, Math.round(length / (0.8f * STEP))));
        for (int attempt = 0; attempt < 60 && !mainLine(steps); attempt++) {
            // about one in twenty crosses itself or curls up
        }
        lines = 1;
        first[1] = steps + 1;
        width[0] = strength[0] = 1f;
        for (int i = 0; i <= steps; i++) {
            float along = i / (float) steps;
            fade[i] = Math.min(1f, 0.15f + 6f * along) * (strike ? 1f : Math.min(1f, 0.15f + 6f * (1f - along)));
        }
        branches(steps, STEP / length, strike);
    }

    private boolean mainLine(int steps) {
        for (int k = 0; k < wobble.length; k++) {
            wobble[k] = SWING[k] * (float) random.nextGaussian();
        }
        heading = 0;
        x[0] = y[0] = 0f;
        float path = walk(0, steps, 1f, 0);
        float endX = x[steps], endY = y[steps], square = endX * endX + endY * endY, straight = (float) Math.sqrt(square) / path;
        if (straight < 0.55f || straight > 0.94f) {
            return false;
        }
        for (int i = 0; i <= steps; i++) {
            float px = x[i], py = y[i];
            x[i] = (px * endX + py * endY) / square;
            y[i] = (py * endX - px * endY) / square;
            if (Math.abs(y[i]) > 0.4f || x[i] < -0.03f || x[i] > 1.03f) {
                return false;
            }
        }
        return !crosses(0, steps, 0);
    }

    /** Continues from point {@code from} by the given number of steps. @return the length of the way */
    private float walk(int from, int steps, float step, double direction) {
        float path = 0f;
        double last = heading;
        for (int i = from + 1; i <= from + steps; i++) {
            double sum = 0;
            for (int k = 0; k < wobble.length; k++) {
                float keep = (float) Math.exp(-1f / MEMORY[k]);
                float kick = k > 0 ? 1f : random.nextFloat() < 0.1f ? 2f : 0.85f; // a sharp corner now and then
                wobble[k] = wobble[k] * keep + SWING[k] * kick * (float) (Math.sqrt(1 - keep * keep) * random.nextGaussian());
                sum += Math.toRadians(wobble[k]);
            }
            heading = i == from + 1 ? sum : last + Math.max(-SHARPEST, Math.min(SHARPEST, sum - last));
            last = heading;
            float far = step * (float) Math.exp(0.45 * random.nextGaussian() - 0.1);
            path += far;
            x[i] = x[i - 1] + far * (float) Math.cos(direction + heading);
            y[i] = y[i - 1] + far * (float) Math.sin(direction + heading);
        }
        return path;
    }

    private void branches(int steps, float step, boolean strike) {
        // Lightning in a cloud starts in the middle and grows both ways, branches lean away from there
        int origin = strike ? 0 : Math.round(steps * (0.2f + 0.6f * random.nextFloat()));
        int count = 2 + random.nextInt(4) + random.nextInt(4) + random.nextInt(3), big = 1 + random.nextInt(2);
        if (random.nextFloat() < 0.25f) {
            count = (count + 1) / 2;
        }
        int side = random.nextBoolean() ? 1 : -1;
        int last = strike ? Math.round(0.84f * steps) : steps - 2;
        for (int n = 0; n < count; n++) {
            int at = 2 + Math.round((last - 2) * (n + random.nextFloat()) / count);
            float length = n < big ? 0.28f + 0.2f * random.nextFloat() : Math.min(0.3f, 0.05f - 0.09f * (float) Math.log(1f - random.nextFloat()));
            // near the end of a line only short branches are left
            length *= Math.min(1f, 0.35f + 1.3f * Math.abs(at - origin < 0 ? at : steps - at) / steps);
            side = random.nextFloat() < 0.75f ? -side : side;
            int line = branch(at, at >= origin, side, Math.round(length / step), step, n < big ? 0.62f : 0.5f, n < big ? 0.62f : 0.4f);
            if (line > 0 && first[line + 1] - first[line] > 9) {
                for (int k = random.nextInt(3); k > 0; k--) {
                    int size = first[line + 1] - first[line], from = first[line] + 2 + random.nextInt(size - 4);
                    int twig = Math.round(size * (0.25f + 0.3f * random.nextFloat()));
                    branch(from, true, random.nextBoolean() ? 1 : -1, twig, step, 0.36f, 0.22f);
                }
            }
        }
    }

    /** @return its number, or 0 if there is no room for it */
    private int branch(int at, boolean forward, int side, int steps, float step, float thick, float bright) {
        int start = first[lines];
        if (steps < 2 || lines == MOST_LINES || start + steps >= MOST_POINTS) {
            return 0;
        }
        int back = Math.max(0, at - 2), ahead = Math.min(start - 1, at + 2);
        double along = Math.atan2(y[ahead] - y[back], x[ahead] - x[back]) + (forward ? 0 : Math.PI);
        for (int attempt = 0; attempt < 4; attempt++) {
            double angle = Math.toRadians(Math.max(18, Math.min(75, 38 + 13 * random.nextGaussian())));
            java.util.Arrays.fill(wobble, 0f);
            heading = 0;
            x[start] = x[at];
            y[start] = y[at];
            walk(start, steps, step, along + side * angle);
            if (!crosses(start, start + steps, start)) {
                for (int i = 0; i <= steps; i++) {
                    fade[start + i] = fade[at] * (1f - (float) Math.pow(i / (float) steps, 1.5)); // never brighter than where it begins
                }
                width[lines] = thick;
                strength[lines] = bright;
                first[++lines] = start + steps + 1;
                return lines - 1;
            }
            side = -side;
        }
        return 0;
    }

    /** Whether the way between two points crosses itself or, for a branch, any line before it. */
    private boolean crosses(int from, int to, int before) {
        for (int i = from; i < to; i++) {
            for (int j = from; j < i - 1; j++) {
                if (meet(i, j)) {
                    return true;
                }
            }
            for (int line = 0; before > 0 && line < lines; line++) {
                for (int j = first[line]; j < first[line + 1] - 1; j++) {
                    // the first segment touches the line it grows from
                    if ((i > from || x[j] != x[from] && x[j + 1] != x[from]) && meet(i, j)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean meet(int i, int j) {
        return side(i, j) != side(i, j + 1) && side(j, i) != side(j, i + 1);
    }

    /** On which side of the segment from i to i + 1 point p lies. */
    private boolean side(int i, int p) {
        return (x[i + 1] - x[i]) * (y[p] - y[i]) > (y[i + 1] - y[i]) * (x[p] - x[i]);
    }
}
