package stellarvisuals;

/**
 * Turns the state of an engine into the size and brightness of its flame. At idle and at full thrust that is what the game
 * draws. In between, the game's flame only gets longer at the very end, while ours grows all the way.
 * The preview uses this class too, so it must not know the game.
 */
public final class FlameShape {

    public enum Kind {
        SHIP(1f, 1f), FIGHTER(0.66f, 1f), MISSILE(2f, 1.5f);

        /** The game gives them glows of different size. */
        private final float glow;
        /** Most of a missile's light comes from its glow, and players have to see torpedoes coming. */
        private final float light;

        Kind(float glow, float light) {
            this.glow = glow;
            this.light = light;
        }
    }

    /** Share of the full size at idle. */
    private static final float IDLE_LENGTH = 0.2f;
    private static final float IDLE_WIDTH = 0.505f;

    /** Added length while the ship has no flux. */
    private static final float BOOST_LENGTH = 0.25f;

    /** In units. The flame starts this wide and ends after this length. 0 means there is none. */
    float length, width;
    /** 0 at idle, 1 at full thrust. */
    float thrust;
    /** How far it opens towards its end, 0 to 1. */
    float fan;
    /** Of everything, 0 to 1. Only lower if the engine starts or goes out. */
    float strength;
    /** 1, or less if a ship system makes the flame wider: its share of the new width. */
    float narrow;
    /** Radius and brightness of the glow around the nozzle. */
    float glowRadius, glowStrength;

    /**
     * @param slotLength size of the flame according to the ship's data
     * @param glowSize   the same for the glow, 1 is normal
     * @param level      see FlameState
     * @param moreLength shares added by ship systems and hullmods, can be negative
     */
    public void set(Kind kind, float slotLength, float slotWidth, float glowSize, float level, FlameState state,
                    float moreLength, float moreWidth, float moreGlow) {
        strength = Math.min(1f, level / FlameState.IDLE);
        thrust = Math.max(0f, (level - FlameState.IDLE) / (1f - FlameState.IDLE));
        fan = kind == Kind.FIGHTER ? 0f : state.fan(); // fighters only get wider

        float longer = thrust * (0.6f + 0.4f * thrust);
        length = slotLength * (1f + BOOST_LENGTH * state.boost() + moreLength) * (IDLE_LENGTH + (1f - IDLE_LENGTH) * longer);
        float wider = 1f - (1f - thrust) * (1f - thrust);
        float plainWidth = slotWidth * (IDLE_WIDTH + (1f - IDLE_WIDTH) * wider) * (1f + state.fan());
        width = plainWidth * (1f + moreWidth);
        narrow = 1f / Math.max(1f, 1f + moreWidth);

        // Same as in the game, see G.Object(float) there
        float light = 0.75f * Math.max(0.6f, 0.75f * (float) Math.sqrt(state.flash()));
        float size = plainWidth * kind.glow * (2f + state.boost() + 2f * moreGlow) * Math.min(1f, 0.15f + 1.7f * light);
        glowStrength = Math.min(strength, light) * kind.light;
        glowRadius = Math.max(0f, glowSize * (size + 0.5f * Math.min(size, 15f) * state.boost() * (1f + state.flash())));
        if (length <= 0f || width <= 0f || strength <= 0f) {
            length = width = 0f;
        }
    }
}
