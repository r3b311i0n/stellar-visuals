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
    private static final float TILE = 1.8f;
    /** Units outside the view where nothing new appears. Slightly more than smoke can drift. */
    private static final float MARGIN = 300f;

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

    // 15 badly damaged ships at the same time need about 600 puffs
    public final FxPool smoke = new FxPool(900);
    public final HullSpots glow = new HullSpots(350);

    private final Random random;
    /** How dense the smoke is. 1 is the intended look, where it never hides more than half of what is behind it. */
    private final float strength;
    private float left = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE, right = Float.MAX_VALUE, top = Float.MAX_VALUE;

    public HurtFx(Random random, float strength) {
        this.random = random;
        this.strength = strength;
    }

    /** What the player can see. */
    public void view(float left, float bottom, float width, float height) {
        this.left = left - MARGIN;
        this.bottom = bottom - MARGIN;
        right = left + width + MARGIN;
        top = bottom + height + MARGIN;
    }

    public void advance(float seconds) {
        smoke.advance(seconds);
        glow.pool.advance(seconds);
    }

    /**
     * One place, in every frame while it smokes.
     *
     * @param spot  with the speed of the ship at this place, and the shortest way off the hull
     * @param speed the same as one number
     */
    void smoulder(HurtPlaces.Place place, WeaponFx.Spot spot, float speed, Size size, float seconds) {
        if (spot.x() < left || spot.x() > right || spot.y() < bottom || spot.y() > top) {
            return;
        }
        float slow = Math.max(0f, Math.min(1f, (TOO_FAST - speed) / (TOO_FAST - FAST)));
        float puffs = Math.min(MOST_PUFFS, PUFFS + Math.max(0f, speed - STEADY) / 12f) * slow;
        for (int i = due(place, SMOKE, puffs, seconds, smoke); i > 0; i--) {
            puff(spot, size, place.strength * slow);
        }
        for (int i = due(place, GLOW, GLOWS, seconds, glow.pool); i > 0; i--) {
            hotMetal(spot, size, place.strength);
        }
    }

    /** How many are due now. Never more than there is room for: a missing puff is less noticeable than an old one that vanishes. */
    private int due(HurtPlaces.Place place, int part, float perSecond, float seconds, FxPool pool) {
        place.due[part] += perSecond * place.strength * seconds * pool.room(0f) * between(0.7f, 1.3f);
        int whole = (int) place.due[part];
        place.due[part] -= whole;
        return Math.min(whole, pool.capacity - pool.alive());
    }

    private void puff(WeaponFx.Spot spot, Size size, float share) {
        float life = size.seconds * between(0.8f, 1.2f), direction = spot.direction() + between(-0.35f, 0.35f);
        int p = smoke.add(FxTiles.smoke(random.nextInt(FxTiles.SMOKE_PUFFS)), spot.x() + between(-3f, 3f), spot.y() + between(-3f, 3f), 0f, 0f, 0f, life);
        smoke.push(p, direction, size.speed * between(0.8f, 1.2f), SLOWDOWN);
        smoke.speedX[p] += DRAGGED * spot.driftX();
        smoke.speedY[p] += DRAGGED * spot.driftY();
        smoke.size[p] = TILE * size.from * between(0.85f, 1.15f);
        smoke.growth[p] = TILE * (size.to - size.from) * SLOWDOWN / (1f - (float) Math.exp(-SLOWDOWN * life));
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
        WeaponFx.Spot at = new WeaponFx.Spot(spot.x() + between(-away, away), spot.y() + between(-away, away), spot.driftX(), spot.driftY(),
                spot.direction(), spot.ship(), spot.shipX(), spot.shipY(), spot.facing());
        int p = glow.add(wide ? FxTiles.GLOW : FxTiles.EMBER, at, 0f, 0f, Math.min(1f, (wide ? 0.30f : 0.55f) * strength * share), life);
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
