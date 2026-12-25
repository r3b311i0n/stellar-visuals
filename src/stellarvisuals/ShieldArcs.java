package stellarvisuals;

/**
 * A fixed number of glowing stretches on the edges of shields. They move with the shield and end where it is open. When all
 * are in use, the oldest makes room. The preview uses this class too, so it must not know the game.
 */
public final class ShieldArcs {

    private static final float TURN = 2f * (float) Math.PI;

    public final int capacity;
    /** Whatever the caller uses to find the shield again. */
    private final Object[] shield;
    final float[] x, y, radius;
    /** Middle and half of the part that the shield covers, in radians. */
    final float[] facing, covered;
    /** From the centre of the shield to the hit, in radians. */
    final float[] direction;
    /** How far the glow spreads to either side in the end, and how far it reaches into the shield. */
    final float[] reach, width;
    final float[] age, life, alpha;
    final float[] red, green, blue;
    private int next = 0;

    ShieldArcs(int capacity) {
        this.capacity = capacity;
        shield = new Object[capacity];
        x = new float[capacity];
        y = new float[capacity];
        radius = new float[capacity];
        facing = new float[capacity];
        covered = new float[capacity];
        direction = new float[capacity];
        reach = new float[capacity];
        width = new float[capacity];
        age = new float[capacity];
        life = new float[capacity];
        alpha = new float[capacity];
        red = new float[capacity];
        green = new float[capacity];
        blue = new float[capacity];
    }

    /**
     * A shield is hit. If the same place still glows from the last hit, that glow starts again, or rapid fire would pile up
     * to white. Nothing is drawn before the next call of {@link #place}.
     *
     * @return its index in the arrays. The caller fills in the colour
     */
    int add(Object owner, float shieldRadius, float towards, float spread, float depth, float strength, float seconds) {
        int i = 0;
        while (i < capacity && !(shield[i] == owner && progress(i) < 0.6f
                && Math.abs(Math.IEEEremainder(direction[i] - towards, TURN)) * shieldRadius < 0.4f * spread)) {
            i++;
        }
        if (i == capacity) {
            i = next;
            next = (next + 1) % capacity;
            shield[i] = owner;
            direction[i] = towards;
            radius[i] = reach[i] = width[i] = alpha[i] = 0f;
        }
        reach[i] = Math.max(reach[i], spread);
        width[i] = Math.max(width[i], depth);
        alpha[i] = Math.max(alpha[i], strength);
        age[i] = 0f;
        life[i] = seconds;
        return i;
    }

    void advance(float amount) {
        for (int i = 0; i < capacity; i++) {
            if (shield[i] != null) {
                age[i] += amount;
                if (age[i] >= life[i]) {
                    shield[i] = null;
                }
            }
        }
    }

    /** @return whose shield it is, or null if this place isn't in use */
    public Object owner(int i) {
        return shield[i];
    }

    /** Where the shield is now. Call it for each place in use before drawing. */
    public void place(int i, float centreX, float centreY, float shieldRadius, float middle, float halfArc) {
        x[i] = centreX;
        y[i] = centreY;
        radius[i] = shieldRadius;
        facing[i] = middle;
        covered[i] = halfArc;
    }

    /** The shield is gone. */
    public void remove(int i) {
        shield[i] = null;
    }

    float progress(int i) {
        return age[i] / life[i];
    }

    /** How far it has spread to either side. */
    float spread(int i) {
        float left = 1f - progress(i);
        return reach[i] * (1f - 0.7f * left * left);
    }

    /**
     * @param along from -1 to 1, end to end
     * @return how bright it is there: at first in the middle, then two waves run outward
     */
    float brightness(int i, float along) {
        float p = progress(i), out = along * along;
        float shape = (1f - out) * (1f - p + p * (0.15f + 2.4f * out));
        float side = Math.abs((float) Math.IEEEremainder(direction[i] + along * spread(i) / radius[i] - facing[i], TURN));
        // The game fades the last 10 degrees of a shield too
        float inside = covered[i] >= TURN / 2f ? 1f : Math.max(0f, Math.min(1f, (covered[i] - side) / 0.17f));
        return alpha[i] * shape * inside * (float) Math.pow(1f - p, 0.8f);
    }

    int alive() {
        int count = 0;
        for (Object owner : shield) {
            if (owner != null) {
                count++;
            }
        }
        return count;
    }
}
