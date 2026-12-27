package stellarvisuals;

/**
 * A fixed number of particles, in plain arrays so that nothing is created during a battle. When it is full, the oldest
 * particle makes room. The preview uses this class too, so it must not know the game.
 */
public final class FxPool {

    /** Above this share of particles in use, new effects should get smaller. */
    private static final float CROWDED = 0.7f;

    public final int capacity;
    final float[] x, y;
    /** Speed of the thing that burst, which particles never lose. */
    final float[] driftX, driftY;
    /** Their own speed, and how quickly it is used up: after 1 / drag seconds about two thirds of it are gone. */
    final float[] speedX, speedY, drag;
    /** In degrees. */
    final float[] angle, spin;
    /** Width at the start, and by how much it grows per second at first. Growth slows down like the speed. */
    final float[] size, growth;
    /** Height compared to the width. */
    final float[] stretch;
    /** Seconds since it appeared, below 0 while it still waits. Then: until it is at full strength, starts to fade, is gone. */
    final float[] age, rise, solid, life;
    final float[] alpha;
    /** Share of the brightness that comes and goes. */
    final float[] flicker;
    /** Colour at the start and at the end. Fire: the colour of medium heat and only the first three, see svfx_fire.frag. */
    final float[] red, green, blue, endRed, endGreen, endBlue;
    /** Fire only: 1 is white-hot. */
    final float[] heat;
    final int[] tile;

    /** The places in use, oldest first, and behind them the free ones. */
    private final int[] order;
    private int alive = 0;
    private int peak = 0;

    public FxPool(int capacity) {
        this.capacity = capacity;
        x = new float[capacity];
        y = new float[capacity];
        driftX = new float[capacity];
        driftY = new float[capacity];
        speedX = new float[capacity];
        speedY = new float[capacity];
        drag = new float[capacity];
        angle = new float[capacity];
        spin = new float[capacity];
        size = new float[capacity];
        growth = new float[capacity];
        stretch = new float[capacity];
        age = new float[capacity];
        rise = new float[capacity];
        solid = new float[capacity];
        life = new float[capacity]; // 0 = unused
        alpha = new float[capacity];
        flicker = new float[capacity];
        red = new float[capacity];
        green = new float[capacity];
        blue = new float[capacity];
        endRed = new float[capacity];
        endGreen = new float[capacity];
        endBlue = new float[capacity];
        heat = new float[capacity];
        tile = new int[capacity];
        order = new int[capacity];
        for (int i = 0; i < capacity; i++) {
            order[i] = i;
        }
    }

    /**
     * Takes a free place, or that of the oldest particle, and clears it. The caller fills in the rest.
     *
     * @param delay seconds until it appears; it already drifts along
     * @return its index in the arrays
     */
    public int add(int picture, float atX, float atY, float drifX, float drifY, float delay, float seconds) {
        if (alive == capacity) {
            int oldest = order[0];
            System.arraycopy(order, 1, order, 0, capacity - 1);
            order[capacity - 1] = oldest;
        } else {
            alive++;
            peak = Math.max(peak, alive);
        }
        int i = order[alive - 1];
        tile[i] = picture;
        x[i] = atX;
        y[i] = atY;
        driftX[i] = drifX;
        driftY[i] = drifY;
        speedX[i] = speedY[i] = drag[i] = 0f;
        angle[i] = spin[i] = 0f;
        size[i] = growth[i] = 0f;
        stretch[i] = 1f;
        age[i] = -delay;
        rise[i] = solid[i] = 0f;
        life[i] = seconds;
        alpha[i] = 1f;
        flicker[i] = 0f;
        heat[i] = 1f;
        colour(i, 1f, 1f, 1f);
        return i;
    }

    void colour(int i, float r, float g, float b) {
        red[i] = endRed[i] = r;
        green[i] = endGreen[i] = g;
        blue[i] = endBlue[i] = b;
    }

    void colourAtEnd(int i, float r, float g, float b) {
        endRed[i] = r;
        endGreen[i] = g;
        endBlue[i] = b;
    }

    /** @param direction in radians */
    void push(int i, float direction, float speed, float slowdown) {
        speedX[i] = speed * (float) Math.cos(direction);
        speedY[i] = speed * (float) Math.sin(direction);
        drag[i] = slowdown;
    }

    public void advance(float amount) {
        int kept = 0;
        for (int n = 0; n < alive; n++) {
            int i = order[n];
            age[i] += amount;
            if (age[i] >= life[i]) {
                continue;
            }
            order[n] = order[kept];
            order[kept++] = i;
            x[i] += driftX[i] * amount;
            y[i] += driftY[i] * amount;
            if (age[i] > 0f) {
                float before = travelled(i, Math.max(0f, age[i] - amount));
                float step = travelled(i, age[i]) - before;
                x[i] += speedX[i] * step;
                y[i] += speedY[i] * step;
                angle[i] += spin[i] * step;
            }
        }
        alive = kept;
    }

    /** Seconds it would have taken without slowing down. */
    private float travelled(int i, float seconds) {
        return drag[i] <= 0f ? seconds : (1f - (float) Math.exp(-drag[i] * seconds)) / drag[i];
    }

    /** It isn't drawn any more. Its place becomes free with the next advance. */
    void remove(int i) {
        life[i] = 0f;
    }

    /** For pools that are filled anew in every frame. */
    void clear() {
        alive = 0;
    }

    boolean isVisible(int i) {
        return age[i] >= 0f && age[i] < life[i];
    }

    float width(int i) {
        return size[i] + growth[i] * travelled(i, age[i]);
    }

    /** From 0 to 1 over its life. */
    float progress(int i) {
        return age[i] / life[i];
    }

    float brightness(int i) {
        float result = alpha[i] * Math.min(1f, (life[i] - age[i]) / (life[i] - solid[i]));
        if (age[i] < rise[i]) {
            result *= age[i] / rise[i];
        }
        if (flicker[i] > 0f) {
            result *= 1f - flicker[i] * (0.5f + 0.5f * (float) Math.sin(age[i] * 23f + i * 1.7f));
        }
        return result;
    }

    /** New effects use fewer particles by this factor. It is 1 while there is plenty of room. */
    float room(float whenFull) {
        float used = alive / (float) capacity;
        return used <= CROWDED ? 1f : 1f - (1f - whenFull) * (used - CROWDED) / (1f - CROWDED);
    }

    /**
     * For places that give off particles all the time: how many are due now. Never more than there is room for: a missing one is
     * less noticeable than an old one that vanishes.
     *
     * @param rest   parts of a particle that have added up so far, for each kind
     * @param amount how many there would be with plenty of room
     * @param luck   around 1, so that they don't come in step
     */
    int due(float[] rest, int kind, float amount, float luck) {
        rest[kind] += amount * room(0f) * luck;
        int whole = (int) rest[kind];
        rest[kind] -= whole;
        return Math.min(whole, capacity - alive);
    }

    /** Index of the n-th oldest particle. Drawing in this order keeps older ones below newer ones. */
    int oldest(int n) {
        return order[n];
    }

    boolean isEmpty() {
        return alive == 0;
    }

    public int alive() {
        return alive;
    }

    public int peak() {
        return peak;
    }
}
