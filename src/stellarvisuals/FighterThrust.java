package stellarvisuals;

/**
 * Guesses from its movement whether a fighter thrusts. Unlike other ships, most fighters are moved without the game
 * marking them as accelerating.
 */
final class FighterThrust {

    /** At this share of its top speed a fighter surely thrusts. The game uses the same for attack runs. */
    private static final float CRUISE = 0.7f;

    /** Changes of speed below this, in units per second squared, are only corrections of the course. */
    private static final float NOTICEABLE = 30f;

    /** Cosine of the angle between nose and acceleration. In a turn it is close to 0. */
    private static final float FORWARD = 0.25f;
    private static final float BACKWARD = -0.35f;

    /** Seconds over which changes of speed are averaged. */
    private static final float SMOOTH = 0.15f;

    /** Seconds for which a guess counts at least, so that flames don't flicker. */
    private static final float HOLD = 0.5f;
    /** Seconds without thrust after braking. */
    private static final float AFTER_BRAKING = 1.5f;

    private float vx = Float.NaN, vy;
    private float ax = 0f, ay = 0f;
    private float hold = 0f, sinceBraking = AFTER_BRAKING;
    private boolean thrusts = false, brakes = false;

    /**
     * @param facing   in degrees
     * @param x        velocity
     * @param topSpeed without the boost for ships without flux
     */
    void advance(float seconds, float facing, float x, float y, float topSpeed) {
        if (seconds <= 0f) {
            return;
        }
        if (!Float.isNaN(vx)) {
            float share = Math.min(1f, seconds / SMOOTH);
            ax += ((x - vx) / seconds - ax) * share;
            ay += ((y - vy) / seconds - ay) * share;
        }
        vx = x;
        vy = y;
        hold -= seconds;
        sinceBraking += seconds;
        if (hold > 0f) {
            return;
        }
        float cos = (float) Math.cos(Math.toRadians(facing)), sin = (float) Math.sin(Math.toRadians(facing));
        float push = (float) Math.sqrt(ax * ax + ay * ay), along = ax * cos + ay * sin;
        boolean fast = x * cos + y * sin > CRUISE * topSpeed;
        boolean slowsDown = push > NOTICEABLE && along < BACKWARD * push;
        boolean speedsUp = push > NOTICEABLE && along > FORWARD * push;
        boolean on = fast || speedsUp && sinceBraking > AFTER_BRAKING;
        boolean braking = !fast && slowsDown;
        if (on != thrusts || braking != brakes) {
            hold = HOLD;
        }
        thrusts = on;
        brakes = braking;
        if (braking) {
            sinceBraking = 0f;
        }
    }

    boolean thrusts() {
        return thrusts;
    }

    boolean brakes() {
        return brakes;
    }
}
