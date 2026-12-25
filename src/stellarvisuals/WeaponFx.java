package stellarvisuals;

import java.util.Random;

/**
 * What hits and muzzle flashes are made of. All sizes follow the damage of the shot. The game already draws a wide, bright
 * glow for every hit, so ours has to be seen beside it and after it. The preview uses this class too, so it must not know
 * the game.
 */
public final class WeaponFx {

    public final FxPool sparks = new FxPool(1500);

    private final Random random;
    /** How bright everything is. 1 is the intended look. */
    private final float strength;

    /**
     * Where something happens.
     *
     * @param driftX    speed of the ship at this place, never that of the shot
     * @param direction away from the ship, in radians
     */
    public record Spot(float x, float y, float driftX, float driftY, float direction) {
    }

    public WeaponFx(Random random, float strength) {
        this.random = random;
        this.strength = strength;
    }

    public void advance(float amount) {
        sparks.advance(amount);
    }

    /**
     * A shot hits armour.
     *
     * @param brightness from 0 to 1, less for shots that were already fading
     */
    public void armour(Spot spot, float damage, float brightness) {
        float reach = 5.5f * (float) Math.sqrt(damage);
        float direction = spot.direction + between(-1f, 1f);
        int p = sparks.add(FxTiles.SPARK, spot.x, spot.y, spot.driftX, spot.driftY, 0f, 0.3f);
        sparks.push(p, direction, reach * 6f, 6f);
        sparks.angle[p] = (float) Math.toDegrees(direction);
        sparks.size[p] = 0.4f * reach;
        sparks.stretch[p] = 0.5f;
        sparks.alpha[p] = Math.min(1f, brightness * strength);
        sparks.colour(p, 1f, 0.72f, 0.36f);
    }

    /** For the log. */
    @Override
    public String toString() {
        return sparks.peak() + " sparks";
    }

    private float between(float low, float high) {
        return low + (high - low) * random.nextFloat();
    }
}
