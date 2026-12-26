package stellarvisuals;

/**
 * How much of its tint a flame shows while a ship system switches on or off. The game tints flames as strongly as the system is
 * switched on, but only tells the full tint, which also comes and goes a second or two late.
 * This class must not know the game, so that it can be tested without it.
 */
final class FlameTint {

    /** The tint of a system comes and goes within this many seconds. If the system ends earlier, it still comes in full first. */
    private static final float FADE = 1f;
    /** So that a tint that is just disappearing isn't taken for one that stays. */
    private static final float MARGIN = 0.1f;

    private float share = 1f;
    /** The tint of the last system, as the game fades it, from 0 to 1. */
    private float fade = -MARGIN;
    private boolean rises = false;
    /** Something else than a ship system tints the flames, for example Safety Overrides. That is always at full strength. */
    private boolean other;

    /** @param other if something else than a ship system tints the flames from the start. All ships arrive with a system on */
    FlameTint(boolean other) {
        this.other = other;
    }

    /**
     * @param seconds in the ship's own time
     * @param level   from 0 to 1, how far a system that tints the flames is switched on. Below 0 if there is none
     * @param tinted  if the flames have any tint now
     */
    void advance(float seconds, float level, boolean tinted) {
        if (level >= 0f) {
            rises = true;
            fade = Math.min(1f, Math.max(0f, fade) + seconds / FADE);
            share = level;
        } else if (rises) { // the game also keeps the last level
            fade += seconds / FADE;
            rises = fade < 1f;
        } else if (fade > -MARGIN) {
            fade -= seconds / FADE;
        } else {
            other = tinted;
            share = 1f;
        }
    }

    /** From 0 to 1. */
    float share() {
        return other ? 1f : share;
    }
}
