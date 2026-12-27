package stellarvisuals;

import java.util.Random;

/**
 * What badly damaged ships look like: smoke that drifts away over the nearest edge of the hull, and hot metal in the hole it
 * comes from. HurtPlaces knows where. The preview uses this class too, so it must not know the game.
 */
public final class HurtFx {

    /** What a place gives off, see HurtPlaces.Place.due. */
    static final int SMOKE = 0, GLOW = 1, PARTS = 2;

    /** Puffs per second of a place that stands still or moves up to this fast. Faster ones need more, or the line gets holes. */
    private static final float PUFFS = 5f, STEADY = 50f, MOST_PUFFS = 12f;
    private static final float GLOWS = 5f;
    /** Units per second. Between these new smoke gets thinner until there is none, or a ship that travels would leave a torn line. */
    private static final float FAST = 150f, TOO_FAST = 300f;
    /** Part of the ship's speed that the smoke keeps at first. */
    private static final float DRAGGED = 0.35f;
    /** How soon a puff gets slower. Much sooner, and smoke would gather into a ball beside a ship that stands still. */
    private static final float SLOWDOWN = 0.45f;
    /** The pictures of smoke only fill about half of their tile. */
    static final float TILE = 1.8f;

    public enum Size {
        FRIGATE(2, 1.6f, 9f, 30f, 0.20f, 28f),
        DESTROYER(2, 2.0f, 11f, 38f, 0.165f, 32f),
        CRUISER(3, 2.4f, 13f, 46f, 0.14f, 36f),
        CAPITAL(5, 2.8f, 15f, 56f, 0.115f, 42f);

        /** In how many places it can smoke at once. */
        final int places;
        /** How long a puff lasts, how wide it is at the start and at the end, how dense it is, and how fast it leaves the ship. */
        final float seconds, from, to, alpha, speed;

        Size(int places, float seconds, float from, float to, float alpha, float speed) {
            this.places = places;
            this.seconds = seconds;
            this.from = from;
            this.to = to;
            this.alpha = alpha;
            this.speed = speed;
        }
    }

    // Ships outside the view smoke too, or those that come into view while the game is paused would have none. FxBatch leaves out
    // what can't be seen. 15 capital ships that smoke in all their places need about 1100 puffs.
    public final FxPool smoke = new FxPool(1500);
    public final HullSpots glow = new HullSpots(800);

    private final Random random;
    /** How dense the smoke is. 1 is the intended look, where it never hides more than half of what is behind it. */
    private final float strength;

    public HurtFx(Random random, float strength) {
        this.random = random;
        this.strength = strength;
    }

    public void advance(float seconds) {
        smoke.advance(seconds);
        glow.pool.advance(seconds);
    }

    /** The smoke covers the hot metal it comes from. */
    public void draw(FxBatch batch, int smokePicture, int lightPicture) {
        batch.drawLight(glow.pool, lightPicture);
        batch.drawSmoke(smoke, smokePicture);
    }

    /**
     * One place, in every frame while it smokes.
     *
     * @param spot  with the speed of the ship at this place, and the shortest way off the hull
     * @param speed the same as one number
     */
    void smoulder(HurtPlaces.Place place, WeaponFx.Spot spot, float speed, Size size, float seconds) {
        float slow = slow(speed);
        float puffs = Math.min(MOST_PUFFS, PUFFS + Math.max(0f, speed - STEADY) / 12f) * slow;
        for (int i = smoke.due(place.due, SMOKE, puffs * place.strength * seconds, between(0.7f, 1.3f)); i > 0; i--) {
            puff(spot, size, place.strength * slow);
        }
        for (int i = glow.pool.due(place.due, GLOW, GLOWS * place.strength * seconds, between(0.7f, 1.3f)); i > 0; i--) {
            hotMetal(spot, size, place.strength);
        }
    }

    /** Share of the smoke that is left at this speed. For GunSmoke too. */
    static float slow(float speed) {
        return Math.max(0f, Math.min(1f, (TOO_FAST - speed) / (TOO_FAST - FAST)));
    }

    /**
     * How a puff leaves the ship, gets slower and wider. For GunSmoke too.
     *
     * @param from  width at the start, without the empty edge of the picture
     * @param scale of the width at the start, so that no two are the same
     */
    static void drift(FxPool smoke, int p, WeaponFx.Spot spot, float direction, float speed, float from, float to, float scale) {
        smoke.push(p, direction, speed, SLOWDOWN);
        smoke.speedX[p] += DRAGGED * spot.driftX();
        smoke.speedY[p] += DRAGGED * spot.driftY();
        smoke.size[p] = TILE * from * scale;
        smoke.growth[p] = TILE * (to - from) * SLOWDOWN / (1f - (float) Math.exp(-SLOWDOWN * smoke.life[p]));
    }

    private void puff(WeaponFx.Spot spot, Size size, float share) {
        float life = size.seconds * between(0.8f, 1.2f), direction = spot.direction() + between(-0.35f, 0.35f);
        int p = smoke.add(FxTiles.smoke(random), spot.x() + between(-3f, 3f), spot.y() + between(-3f, 3f), 0f, 0f, 0f, life);
        drift(smoke, p, spot, direction, size.speed * between(0.8f, 1.2f), size.from, size.to, between(0.85f, 1.15f));
        smoke.angle[p] = between(0f, 360f);
        smoke.spin[p] = between(-25f, 25f);
        smoke.rise[p] = 0.25f;
        smoke.solid[p] = 0.12f * life; // gets thinner almost from the start, for the same reason as SLOWDOWN
        smoke.alpha[p] = Math.min(1f, size.alpha * strength * share * between(0.85f, 1.15f));
        smoke.colour(p, 0.275f, 0.22f, 0.187f); // still warm
        smoke.colourAtEnd(p, 0.70f, 0.70f, 0.71f); // as dark as at the start, it couldn't be seen in space
    }

    /** Small, uneven spots, and a faint wide one that lights up the hull around them. A single round one would look like a lamp. */
    private void hotMetal(WeaponFx.Spot spot, Size size, float share) {
        FxPool pool = glow.pool;
        boolean wide = random.nextFloat() < 0.4f;
        float life = between(0.9f, 1.6f), away = wide ? 2f : 6f;
        WeaponFx.Spot at = spot.moved(between(-away, away), between(-away, away));
        int p = glow.add(wide ? FxTiles.GLOW : FxTiles.EMBER, at, 0f, Math.min(1f, (wide ? 0.30f : 0.55f) * strength * share), life);
        pool.size[p] = (wide ? 34f + 1.4f * size.from : 10f + 0.9f * size.from) * between(0.6f, 1.2f);
        pool.rise[p] = 0.35f * life;
        pool.solid[p] = 0.45f * life;
        pool.flicker[p] = 0.3f;
        pool.colour(p, 1f, 0.46f, 0.14f);
        pool.colourAtEnd(p, 0.95f, 0.22f, 0.04f);
    }

    private float between(float low, float high) {
        return low + (high - low) * random.nextFloat();
    }

    /** For the log. */
    @Override
    public String toString() {
        return smoke.peak() + " smoke and " + glow.pool.peak() + " glowing spots";
    }
}
