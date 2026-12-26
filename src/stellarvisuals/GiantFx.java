package stellarvisuals;

import java.util.List;
import java.util.Random;

/**
 * The end of a ship that is larger than anything in the game itself, like the super-capitals of some mods, and of stations. They
 * are rare, so it has to be a spectacle. All sections of the ship burn in one event, which is made for the size of the whole ship.
 * The preview uses this class too, so it must not know the game.
 */
public final class GiantFx {

    /**
     * A part of the ship with a hull of its own. The first one is the main section.
     *
     * @param x      middle of what can be seen of it
     * @param facing direction of its bow in radians
     * @param size   width of the fireball it would have alone
     */
    public record Section(float x, float y, float facing, float halfLength, float halfWidth, float size) {
    }

    /** The largest ship of the game itself has 444. From FULL on it can't get any grander, that is about the size of the
     * smaller super-capitals. */
    private static final float LARGEST = 445f, FULL = 620f;

    private GiantFx() {
    }

    /**
     * @param extent of the whole ship with all sections, see {@link ShipSize}
     * @return 0 for all ships of the game, 1 for super-capitals
     */
    public static float grandeur(float extent) {
        return Math.max(0f, Math.min(1f, (extent - LARGEST) / (FULL - LARGEST)));
    }

    /**
     * @param x        middle of the whole ship
     * @param facing   direction of the bow in radians
     * @param length   of the whole ship, along that direction
     * @param grandeur above 0, up to 1
     */
    static void explode(ExplosionFx fx, Random random, float x, float y, float driftX, float driftY, float facing, float length, float width,
                        float grandeur, List<Section> sections) {
        for (int i = sections.size() - 1; i >= 0; i--) {
            Section s = sections.get(i);
            fx.ship(s.x, s.y, driftX, driftY, s.facing, s.halfLength, s.halfWidth, s.size, i == 0);
        }
    }
}
