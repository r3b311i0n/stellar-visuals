package stellarvisuals;

import java.util.Arrays;

/**
 * How one shield looks at the moment. The preview uses this class too, so it must not know the game.
 * All angles are in radians, from the direction in which the shield faces.
 */
public final class ShieldSkin {

    private static final float TURN = 2f * (float) Math.PI;

    /** Share of the flux up to which a shield shows no strain. */
    private static final float CALM = 0.7f;
    /** Seconds in which the light follows the flux, or a shield would jump when a ship vents or takes a large hit. */
    private static final float FOLLOWS = 0.35f;

    /** As in the game: seconds in which a shield fades in at most, and out. */
    private static final float FADES_IN = 0.75f, FADES_OUT = 0.35f;
    /** Seconds until nothing is left of a shield after an overload. */
    private static final float BREAKS = 0.5f;
    /** The game sometimes switches the shield off shortly before it reports the overload. */
    private static final float LATE = 0.1f;

    /** Places around the shield that remember hits. */
    static final int PLACES = 144;
    /** As in the game: a hit of 100 flux lights up the shield fully, up to 50 units to both sides, and that takes 5 seconds to fade. */
    private static final float FULL = 100f, REACH = 50f, COOLS = 5f;

    /** Waves that can run along the edge at the same time. */
    static final int WAVES = 8;
    /** Hits this close to the last one, in units and seconds, make its wave stronger instead of a new one. */
    private static final float SAME_PLACE = 25f, SAME_TIME = 0.12f;
    /** Units per second. */
    private static final float SPEED = 300f;
    /** Flux of a hit that makes a wave of force 1, and the strongest there is. */
    private static final float STRONG = 500f, STRONGEST = 1.5f;

    /** How bright the glow of WeaponFx at hits on such a shield is. The shield itself lights up there too. */
    public static final float OTHER_GLOW = 0.4f;

    /** Width of the edge in units, as in the game: 3 for fighters, 4 for frigates, 5 for all others. */
    final float edge;
    /** 0 to 1, so that no two shields look the same. */
    final float seed;
    float time;
    /** Share of the arc that has opened. */
    float opened = 0f;
    /** How far it has faded in, or not yet faded out. */
    float fade = 0f;
    /** 0 up to {@link #CALM} of the ship's flux, 1 when that is full. */
    float strain = 0f;
    /** Light at both ends while the shield opens, 0 to 1. */
    float tips = 0f;
    /** 0 while it is whole, 1 when nothing is left after an overload. */
    float broken = 0f;

    private final float[] warmth = new float[PLACES];
    private boolean warm = false;
    private final float[] angle = new float[WAVES], age = new float[WAVES], force = new float[WAVES];
    private boolean wasOn = false;
    private float offFor = 0f;

    public ShieldSkin(float seed, float edge) {
        this.seed = seed;
        this.edge = edge;
        time = 100f * seed;
    }

    /**
     * @param on         whether it protects the ship
     * @param share      of the arc that has opened. Doesn't matter while it is off
     * @param unfolds    seconds until it is open
     * @param flux       of the ship, 0 to 1
     * @param overloaded the ship
     */
    public void advance(float seconds, boolean on, float share, float unfolds, float flux, boolean overloaded) {
        time += seconds;
        float aim = Math.max(0f, Math.min(1f, (flux - CALM) / (1f - CALM)));
        strain += (aim - strain) * Math.min(1f, seconds / FOLLOWS);
        if (on) {
            if (!wasOn && (broken > 0f || fade <= 0f)) {
                fade = broken = 0f;
                forget();
            }
            opened = share;
            fade = Math.min(1f, fade + seconds / Math.max(0.01f, Math.min(FADES_IN, unfolds)));
            offFor = 0f;
        } else if (fade > 0f) {
            if (broken == 0f && overloaded && offFor <= LATE) {
                broken = 0.001f;
            }
            offFor += seconds;
            if (broken > 0f) {
                broken += seconds / BREAKS;
            } else {
                fade -= seconds / FADES_OUT;
            }
            if (broken >= 1f || fade <= 0f) {
                fade = broken = 0f;
            }
        }
        wasOn = on;
        tips = on && share < 1f ? Math.min(1f, tips + seconds / 0.10f) : Math.max(0f, tips - seconds / 0.35f);
        if (warm) {
            warm = false;
            for (int i = 0; i < PLACES; i++) {
                warmth[i] = Math.max(0f, warmth[i] - seconds / COOLS);
                warm |= warmth[i] > 0f;
            }
        }
        for (int i = 0; i < WAVES; i++) {
            age[i] += seconds;
            if (age[i] >= life(i)) {
                force[i] = 0f;
            }
        }
    }

    boolean isVisible() {
        return fade > 0f && opened > 0f;
    }

    /**
     * @param where  from the direction in which the shield faces
     * @param flux   that the hit costs the ship
     * @param steady for beams, which hit all the time. They light up the edge, but send no waves
     */
    public void hit(float where, float radius, float flux, boolean steady) {
        if (flux <= 0f || radius <= 0f) {
            return;
        }
        for (int i = 0; i < PLACES; i++) {
            float near = 1f - Math.abs(between(where, i * TURN / PLACES)) * radius / REACH;
            if (near > 0f) {
                warmth[i] = Math.min(1f, warmth[i] + near * flux / FULL);
                warm = true;
            }
        }
        if (steady) {
            return;
        }
        float strong = Math.min(STRONGEST, (float) Math.sqrt(flux / STRONG));
        int weakest = 0;
        for (int i = 0; i < WAVES; i++) {
            if (force[i] > 0f && age[i] < SAME_TIME && Math.abs(between(where, angle[i])) * radius < SAME_PLACE) {
                force[i] = Math.min(STRONGEST, (float) Math.hypot(force[i], strong));
                return;
            }
            if (left(i) < left(weakest)) {
                weakest = i;
            }
        }
        if (left(weakest) < strong) {
            angle[weakest] = where;
            age[weakest] = 0f;
            force[weakest] = strong;
        }
    }

    private void forget() {
        Arrays.fill(warmth, 0f);
        Arrays.fill(force, 0f);
        warm = false;
    }

    /** Seconds. */
    private float life(int wave) {
        return 0.35f + 0.45f * Math.min(1f, force[wave]);
    }

    /** Share of its life that a wave still has, from 1 down to 0. */
    private float rest(int wave) {
        return Math.max(0f, 1f - age[wave] / life(wave));
    }

    /** What is left of a wave, from its force down to 0. */
    private float left(int wave) {
        return force[wave] * rest(wave);
    }

    /** From 0 to 1, how much light of hits is left at an angle. The game adds up to 0.45 to its 0.55. */
    public float warmth(float where) {
        if (!warm) {
            return 0f;
        }
        float place = where / TURN * PLACES, floor = (float) Math.floor(place), share = place - floor;
        return warmth[Math.floorMod((int) floor, PLACES)] * (1f - share) + warmth[Math.floorMod((int) floor + 1, PLACES)] * share;
    }

    /**
     * Writes four numbers for each wave: angle of the hit, units it has run, its light, and that of the place where it began.
     *
     * @return how many waves there are
     */
    int waves(float[] into) {
        int count = 0;
        for (int i = 0; i < WAVES; i++) {
            if (force[i] > 0f) { // advance sets it to 0 when a wave ends
                float rest = rest(i), left = left(i);
                into[4 * count] = angle[i];
                into[4 * count + 1] = SPEED * age[i];
                into[4 * count + 2] = left * (float) Math.sqrt(rest);
                into[4 * count + 3] = left * rest * rest;
                count++;
            }
        }
        return count;
    }

    /** The shortest way from one angle to another. */
    static float between(float from, float to) {
        return (float) Math.IEEEremainder(to - from, TURN);
    }

    // For the preview

    public boolean isOn() {
        return wasOn;
    }

    public float opened() {
        return opened;
    }

    public float fade() {
        return fade;
    }
}
