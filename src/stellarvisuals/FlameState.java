package stellarvisuals;

import java.util.Arrays;

/**
 * How hard the engines of one ship or missile work. The game doesn't tell, so this repeats the rules by which it changes
 * its own flames. The preview uses this class too, so it must not know the game.
 */
public final class FlameState {

    /** Level of an engine that is on but doesn't push. 1 is full thrust, 0 is off. It changes by 1 per second. */
    public static final float IDLE = 0.4f;

    /** Seconds in which braking is ignored after the last thrust, and the other way around. */
    private static final float EXCLUSIVE = 0.05f;

    /** Per second: how fast flames fan out when braking, and how fast the boost of a ship without flux shows. */
    private static final float FAN_SPEED = 3f;
    private static final float BOOST_SPEED = 2f;

    /** The noise in the flames repeats after this many seconds. See svfx_engine.vert. */
    private static final float PERIOD = 100f;

    private final float[] level;
    private float sinceThrust = EXCLUSIVE, sinceBrake = EXCLUSIVE;
    private boolean thrusting = false;
    private boolean wasBoosted = false;
    private float fan = 0f, boost = 0f, hidden = 0f;
    private float sinceBoost = 2f / BOOST_SPEED; // the flash is over
    private float time;

    /** @param start seconds, so that not all flames flicker alike */
    public FlameState(int engines, float start) {
        level = new float[engines];
        Arrays.fill(level, IDLE);
        time = start % PERIOD;
    }

    /**
     * @param seconds in the ship's own time
     * @param thrusts it accelerates forward
     * @param brakes  it brakes, strafes or flies backwards
     * @param boosted it flies faster because it has no flux
     * @param system  its ship system is on and lights its hidden engines
     */
    public void advance(float seconds, boolean thrusts, boolean brakes, boolean boosted, boolean system) {
        sinceThrust += seconds;
        sinceBrake += seconds;
        time = (time + seconds) % PERIOD;
        boolean braking = false;
        if (thrusts && sinceBrake >= EXCLUSIVE) {
            sinceThrust = 0f;
        } else if (brakes && sinceThrust >= EXCLUSIVE) {
            sinceBrake = 0f;
            braking = true;
        }
        thrusting = sinceThrust <= EXCLUSIVE;
        fan = towards(fan, braking ? 1f : 0f, FAN_SPEED * seconds);

        sinceBoost = boosted && !wasBoosted ? 0f : sinceBoost + seconds;
        wasBoosted = boosted;
        boost = towards(boost, boosted ? 1f : 0f, BOOST_SPEED * seconds);
        hidden = system ? towards(hidden, 1f, seconds) : 0f; // the game doesn't fade them out either
    }

    /** Call it for each engine after {@link #advance}. @param broken shot or flamed out */
    public void advanceEngine(int i, float seconds, boolean broken) {
        if (broken) {
            level[i] = towards(level[i], 0f, seconds);
        } else if (level[i] < IDLE) {
            level[i] = towards(level[i], IDLE, seconds);
        } else {
            level[i] = towards(level[i], thrusting ? 1f : IDLE, seconds);
        }
    }

    /** For engines the game has switched off. */
    public void cut(int i) {
        level[i] = 0f;
    }

    private static float towards(float from, float to, float step) {
        return from < to ? Math.min(to, from + step) : Math.max(to, from - step);
    }

    public float level(int i) {
        return level[i];
    }

    /** Level of an engine that is hidden until the ship system is on. */
    public float hiddenLevel(int i) {
        return level[i] * hidden;
    }

    /** 0 to 1: how far the flames fan out. */
    public float fan() {
        return fan;
    }

    /** 0 to 1. */
    public float boost() {
        return boost;
    }

    /** Rises to 1 and falls again within a second after the boost has started. */
    public float flash() {
        return Math.max(0f, 1f - Math.abs(sinceBoost * BOOST_SPEED - 1f));
    }

    public float time() {
        return time;
    }
}
