package stellarvisuals;

import java.util.Arrays;

/**
 * Light where beams leave their weapons: scattered light around the lens and a hot point on it, which flares up when the beam
 * reaches its full strength and cools down after it. One for each barrel and not for each beam, because weapons that fire
 * several short beams per second would flicker otherwise. The preview uses this class too, so it must not know the game.
 */
public final class BeamGlow {

    /** Seconds until the light is there, and until it is gone. */
    private static final float RISE = 0.05f, FALL = 0.22f;
    /** Seconds until the lens has cooled down by two thirds, and the same for the brighter first moment. */
    private static final float COOL = 0.13f, FIRST = 0.09f;
    /** A beam this wide has the largest light. */
    private static final float WIDEST = 40f;

    public final int capacity;
    private final float strength;
    /** Whatever the caller uses to find the barrel again, null if this place is free. */
    private final Object[] weapon;
    private final int[] barrel;
    /** Whether there was a beam since the last advance. */
    private final boolean[] fed;
    /** Whether the next strong beam gets a brighter first moment. */
    private final boolean[] ready;
    private final float[] x, y, direction, alpha;
    /** Of the beam while it fired: its width, how bright it is, and which share of its light this barrel gets. */
    private final float[] width, target, share;
    /** From 0 to 1: the light at the lens, the heat of the lens, what is left of the brighter first moment. */
    private final float[] level, heat, first;
    private final float[] red, green, blue;
    private float time = 0f;
    private int count = 0;

    /** What has to be drawn, see paint. */
    private final FxPool light;

    /** @param capacity so many barrels at once, any more get no light @param strength 1 is the intended look */
    public BeamGlow(int capacity, float strength) {
        this.capacity = capacity;
        this.strength = strength;
        weapon = new Object[capacity];
        barrel = new int[capacity];
        fed = new boolean[capacity];
        ready = new boolean[capacity];
        x = new float[capacity];
        y = new float[capacity];
        direction = new float[capacity];
        alpha = new float[capacity];
        width = new float[capacity];
        target = new float[capacity];
        share = new float[capacity];
        level = new float[capacity];
        heat = new float[capacity];
        first = new float[capacity];
        red = new float[capacity];
        green = new float[capacity];
        blue = new float[capacity];
        light = new FxPool(4 * capacity);
    }

    /**
     * A beam leaves this barrel. Call it in every frame while it does, then place.
     *
     * @param owner      the weapon
     * @param beamWidth  at full charge
     * @param brightness of the beam, from 0 to 1
     * @param barrels    how many beams this weapon fires at once. They share the light, or it would add up to white
     * @param r          g, b: colour of the beam
     * @return its index, or -1 if there is no room
     */
    public int feed(Object owner, int number, float beamWidth, float brightness, int barrels, float r, float g, float b) {
        int i = find(owner, number);
        if (i < 0) {
            return -1;
        }
        if (weapon[i] == null) {
            weapon[i] = owner;
            barrel[i] = number;
            level[i] = heat[i] = first[i] = 0f;
            ready[i] = true;
            count++;
        }
        fed[i] = true;
        width[i] = Math.min(WIDEST, beamWidth);
        target[i] = Math.min(1f, brightness * brightness); // the game draws beams like that
        share[i] = 1f / (float) Math.sqrt(barrels);
        float most = Math.max(0.01f, Math.max(r, Math.max(g, b))); // as bright as this hue can be
        red[i] = r / most;
        green[i] = g / most;
        blue[i] = b / most;
        return i;
    }

    /** @return the place of this barrel, or else a free one, or else -1 */
    private int find(Object owner, int number) {
        int free = -1;
        for (int i = 0; i < capacity; i++) {
            if (weapon[i] == owner && barrel[i] == number) {
                return i;
            }
            if (weapon[i] == null && free < 0) {
                free = i;
            }
        }
        return free;
    }

    /** @param towards in radians @param visible from 0 to 1 */
    public void place(int i, float atX, float atY, float towards, float visible) {
        x[i] = atX;
        y[i] = atY;
        direction[i] = towards;
        alpha[i] = visible;
    }

    public void advance(float amount) {
        time += amount;
        for (int i = 0; i < capacity; i++) {
            if (weapon[i] == null) {
                continue;
            }
            float wanted = fed[i] ? target[i] : 0f;
            level[i] = wanted > level[i] ? Math.min(wanted, level[i] + amount / RISE) : Math.max(wanted, level[i] - amount / FALL);
            heat[i] = Math.max(level[i], heat[i] * (float) Math.exp(-amount / COOL));
            first[i] *= (float) Math.exp(-amount / FIRST);
            if (level[i] < 0.1f) {
                ready[i] = true;
            } else if (ready[i] && level[i] > 0.6f) { // beams that charge up are too faint to see before that
                ready[i] = false;
                first[i] = 1f;
            }
            if (!fed[i] && heat[i] < 0.02f) {
                weapon[i] = null;
            }
            fed[i] = false;
        }
    }

    /** Works out what to draw, also while the game is paused. For FxBatch.drawLight. */
    public FxPool paint() {
        light.clear();
        for (int i = 0; i < capacity; i++) {
            if (weapon[i] == null || alpha[i] <= 0f) {
                continue;
            }
            float w = width[i], start = first[i], shimmer = 1f + 0.05f * (float) (Math.sin(11f * time + 1.7f * i) + Math.sin(17.3f * time + 2.9f * i));
            float visible = share[i] * alpha[i] * strength, bright = level[i] * visible * shimmer;
            float ray = fed[i] ? Math.min(level[i], target[i]) * visible * shimmer : 0f; // without the beam it would hang in space on its own
            // Around the lens, thrown forward along the beam, and a round beginning for the beam, which the game cuts off straight
            glow(i, FxTiles.GLOW, 0.1f * w, w * (4.8f + 2.2f * start), 1f, bright * (0.50f + 0.40f * start), 0.10f, 1f);
            glow(i, FxTiles.GLOW, 2.4f * w, w * (8.5f + 2f * start), 0.34f, ray * (0.50f + 0.2f * start), 0f, 1f);
            glow(i, FxTiles.GLOW, -0.16f * w, 1.5f * w, 1.55f, bright * 0.85f, 0.25f, 1f);
            // The hot point: white while the beam is on, then the deeper colour of the beam
            glow(i, FxTiles.EMBER, 0f, w * (3.0f + 2.0f * start), 1f, heat[i] * visible * (0.75f + 0.25f * start), 0.60f * level[i], 0.35f + 0.65f * heat[i]);
        }
        return light;
    }

    /**
     * @param size    along the beam
     * @param forward how far from the lens
     * @param white   how much white is mixed into the colour
     * @param deep    below 1 for a darker, deeper colour
     */
    private void glow(int i, int tile, float forward, float size, float stretch, float bright, float white, float deep) {
        if (bright < 0.004f) {
            return;
        }
        int p = light.add(tile, x[i] + forward * (float) Math.cos(direction[i]), y[i] + forward * (float) Math.sin(direction[i]), 0f, 0f, 0f, 1f);
        light.angle[p] = (float) Math.toDegrees(direction[i]);
        light.size[p] = size;
        light.stretch[p] = stretch;
        light.alpha[p] = Math.min(1f, bright);
        light.colour(p, tone(red[i], white, deep), tone(green[i], white, deep), tone(blue[i], white, deep));
    }

    private static float tone(float colour, float white, float deep) {
        float hue = deep == 1f ? colour : (float) Math.pow(colour, 1f / deep);
        return (hue * (1f - white) + white) * (0.4f + 0.6f * deep);
    }

    /** The weapon this place belongs to, or null. */
    Object owner(int i) {
        return weapon[i];
    }

    int barrel(int i) {
        return barrel[i];
    }

    /** As it was last placed. */
    float visible(int i) {
        return alpha[i];
    }

    /** Whether there was a beam since the last advance. */
    boolean isFed(int i) {
        return fed[i];
    }

    void clear() {
        Arrays.fill(weapon, null);
    }

    /** For the log: how often a barrel began to glow. */
    int count() {
        return count;
    }
}
