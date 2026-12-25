package stellarvisuals;

/**
 * A fixed number of glowing stretches on the edges of shields. They move with the shield and end where it is open. When all
 * are in use, the one that has faded most makes room. The preview uses this class too, so it must not know the game.
 */
public final class ShieldArcs {

    private static final float TURN = 2f * (float) Math.PI;

    /** How far a glow gets while a beam feeds it, from 0 to 1. It stays as wide and bright as that until the beam ends. */
    private static final float FED = 0.4f;

    public final int capacity;
    /** Whatever the caller uses to find the shield again. */
    private final Object[] shield;
    /** What feeds the glow, null for a shot. */
    private final Object[] beam;
    /** Whether the beam did so since the last advance. */
    private final boolean[] fed;
    final float[] x, y, radius;
    /** Middle and half of the part that the shield covers, in radians. */
    final float[] facing, covered;
    /** From the centre of the shield to the hit, in radians. */
    final float[] direction;
    /** How far the glow spreads to either side in the end, and how far it reaches into the shield. */
    final float[] reach, width;
    final float[] age, life, alpha;
    /** From 0 to 1. Unlike the age this never starts again, or the glow would shrink with every new hit. */
    private final float[] opened;
    final float[] red, green, blue;

    ShieldArcs(int capacity) {
        this.capacity = capacity;
        shield = new Object[capacity];
        beam = new Object[capacity];
        fed = new boolean[capacity];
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
        opened = new float[capacity];
        red = new float[capacity];
        green = new float[capacity];
        blue = new float[capacity];
    }

    /**
     * A shield is hit. If the same place still glows from the last shot, that glow lights up again, or rapid fire would pile up
     * to white. Unless that shot was much stronger: then it would keep glowing as brightly. For a beam call it in every frame: its glow follows it. Nothing is drawn before the next call of {@link #place}.
     *
     * @param source the beam, or null for a shot
     * @return its index in the arrays. The caller fills in the colour
     */
    int add(Object owner, Object source, float shieldRadius, float towards, float spread, float depth, float strength, float seconds) {
        int i = find(owner, source, towards, 0.4f * spread / shieldRadius, 1.5f * spread);
        if (i < 0) {
            i = mostFaded();
            shield[i] = owner;
            beam[i] = source;
            direction[i] = towards;
            radius[i] = reach[i] = width[i] = alpha[i] = age[i] = opened[i] = 0f;
        } else if (source != null && beam[i] == source) {
            direction[i] = towards;
            reach[i] = width[i] = alpha[i] = 0f;
        }
        reach[i] = Math.max(reach[i], spread);
        width[i] = Math.max(width[i], depth);
        alpha[i] = Math.max(alpha[i], strength);
        life[i] = seconds;
        fed[i] = source != null;
        if (source == null) {
            age[i] = 0f;
        }
        return i;
    }

    /** The glow of this beam, or the widest one of the same kind that is near and not too wide to share. */
    private int find(Object owner, Object source, float towards, float near, float widest) {
        int result = -1;
        for (int i = 0; i < capacity; i++) {
            if (shield[i] == owner && (beam[i] == null) == (source == null)) {
                if (source != null && beam[i] == source) {
                    return i;
                }
                if (progress(i) < 0.6f && reach[i] <= widest && (result < 0 || reach[i] > reach[result])
                        && Math.abs(Math.IEEEremainder(direction[i] - towards, TURN)) < near) {
                    result = i;
                }
            }
        }
        return result;
    }

    private int mostFaded() {
        int result = 0;
        for (int i = 0; i < capacity; i++) {
            if (shield[i] == null) {
                return i;
            }
            if (progress(i) > progress(result)) {
                result = i;
            }
        }
        return result;
    }

    void advance(float amount) {
        for (int i = 0; i < capacity; i++) {
            boolean waits = fed[i] && progress(i) >= FED;
            fed[i] = false;
            if (shield[i] != null && !waits) {
                age[i] += amount;
                opened[i] = Math.min(1f, opened[i] + amount / life[i]);
                if (age[i] >= life[i]) {
                    remove(i);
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
        shield[i] = beam[i] = null;
    }

    float progress(int i) {
        return age[i] / life[i];
    }

    /** How far it has spread to either side. */
    float spread(int i) {
        float left = 1f - opened[i];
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
