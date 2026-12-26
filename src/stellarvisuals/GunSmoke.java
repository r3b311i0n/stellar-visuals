package stellarvisuals;

import java.util.Random;

/**
 * What a gun looks like while it is knocked out: covered in soot with a few glowing cracks, and smoke that rises from it and
 * drifts away over the nearest edge of the hull. GunSmokeRenderer finds the guns. The preview uses this class too, so it must
 * not know the game.
 */
public final class GunSmoke {

    /** What a gun gives off, see Gun.due. */
    private static final int SMOKE = 0, SOOT = 1, GLOW = 2, PARTS = 3;

    /** Per second. A ship that moves faster than STEADY leaves more puffs, or the line gets holes, but thinner ones. */
    private static final float PUFFS = 6.5f, STEADY = 40f, MOST_PUFFS = 10f, THINNEST = 0.35f;
    private static final float SOOTS = 4f, GLOWS = 5f;
    /** Units per second. Between these there is less and less smoke, or a ship that travels would leave a torn line. */
    private static final float FAST = 150f, TOO_FAST = 300f;
    /** Units per second. Nothing flies that fast, so the ship has jumped. */
    private static final float JUMP = 1000f;
    /** How much faster than in one second a gun starts to smoke, and stops again. */
    private static final float COMES = 2f, GOES = 1f;

    /** The next three are the same as for smoke from the hull, see HurtFx. */
    private static final float DRAGGED = 0.35f, SLOWDOWN = 0.45f, TILE = 1.8f;

    public enum Size {
        SMALL(1.7f, 6f, 28f, 26f, 0.95f, 0.8f, 0.23f),
        MEDIUM(2.1f, 8f, 39f, 30f, 1f, 1f, 0.195f),
        LARGE(2.6f, 12f, 55f, 36f, 1.35f, 1.35f, 0.195f);

        /** How long a puff lasts, how wide it is at the start and at the end, and how fast it leaves the ship. */
        final float seconds, from, to, speed;
        /** How large the soot and the cracks are, compared to those on a medium gun, and how dense the soot is. */
        final float soot, cracks, dark;

        Size(float seconds, float from, float to, float speed, float soot, float cracks, float dark) {
            this.seconds = seconds;
            this.from = from;
            this.to = to;
            this.speed = speed;
            this.soot = soot;
            this.cracks = cracks;
            this.dark = dark;
        }
    }

    /** One gun that is knocked out, or was a moment ago. */
    public static final class Gun {
        private final Object ship;
        private final Size size;
        /** From the ship's centre, and the shortest way off the hull in radians from the bow. */
        private final float forward, left, wayOut;
        /** From 0 to 1, because smoke comes and goes slowly. */
        private float strength = 0f;
        private boolean out = true;
        /** Parts of a particle that have added up so far. */
        private final float[] due = new float[PARTS];
        /** Where it was in the last frame, if it is known. */
        private float x, y;
        private boolean known = false;

        /**
         * @param ship    whatever the caller uses to find it again
         * @param outline of the ship, see HurtPlaces
         */
        public Gun(Object ship, Size size, float forward, float left, float[] outline) {
            this.ship = ship;
            this.size = size;
            this.forward = forward;
            this.left = left;
            wayOut = HurtPlaces.wayOut(outline, forward, left, 0f);
        }

        /** Whether it was knocked out in the last frame. */
        public boolean isOut() {
            return out;
        }

        /** It works again, and its smoke has stopped. */
        public boolean isOver() {
            return strength <= 0f;
        }
    }

    // 100 guns at once need about 1900 puffs, 600 spots of soot and 700 cracks
    public final FxPool smoke = new FxPool(2000);
    public final HullSpots soot = new HullSpots(700), glow = new HullSpots(800);

    private final Random random;
    /** How dense everything is. 1 is the intended look: GraphicsLib's smoke hides more of a gun and two to three times as much of a ship. */
    private final float strength;

    public GunSmoke(Random random, float strength) {
        this.random = random;
        this.strength = strength;
    }

    public void advance(float seconds) {
        smoke.advance(seconds);
        soot.pool.advance(seconds);
        glow.pool.advance(seconds);
    }

    /**
     * Call it in every frame that isn't paused, until the gun is over.
     *
     * @param out    whether it is still knocked out
     * @param hidden whether the ship can't be seen fully. Then nothing new appears, or it could give the ship away
     * @param x      centre of the ship
     * @param facing where its bow points, in radians
     */
    public void advance(Gun gun, boolean out, boolean hidden, float x, float y, float facing, float seconds) {
        if (seconds <= 0f) {
            return;
        }
        float cos = (float) Math.cos(facing), sin = (float) Math.sin(facing);
        float atX = x + gun.forward * cos - gun.left * sin, atY = y + gun.forward * sin + gun.left * cos;
        float speedX = (atX - gun.x) / seconds, speedY = (atY - gun.y) / seconds, speed = (float) Math.hypot(speedX, speedY);
        boolean steady = gun.known && speed < JUMP;
        gun.x = atX;
        gun.y = atY;
        gun.known = true;
        gun.out = out;
        gun.strength = out ? Math.min(1f, gun.strength + COMES * seconds) : Math.max(0f, gun.strength - GOES * seconds);
        if (hidden || !steady) {
            return;
        }
        WeaponFx.Spot spot = new WeaponFx.Spot(atX, atY, speedX, speedY, facing + gun.wayOut, gun.ship, x, y, facing);
        float slow = Math.max(0f, Math.min(1f, (TOO_FAST - speed) / (TOO_FAST - FAST)));
        float thin = Math.max(THINNEST, Math.min(1f, 1f - (speed - STEADY) / 160f));
        for (int i = due(gun, SMOKE, Math.min(MOST_PUFFS, PUFFS + Math.max(0f, speed - STEADY) / 16f) * slow, seconds, smoke); i > 0; i--) {
            puff(spot, gun.size, gun.strength * thin * slow);
        }
        for (int i = due(gun, SOOT, SOOTS, seconds, soot.pool); i > 0; i--) {
            blacken(spot, gun.size);
        }
        for (int i = due(gun, GLOW, GLOWS, seconds, glow.pool); i > 0; i--) {
            crack(spot, gun.size);
        }
    }

    /** How many are due now. Never more than there is room for: a missing puff is less noticeable than an old one that vanishes. */
    private int due(Gun gun, int part, float perSecond, float seconds, FxPool pool) {
        gun.due[part] += perSecond * gun.strength * seconds * pool.room(0f) * between(0.7f, 1.3f);
        int whole = (int) gun.due[part];
        gun.due[part] -= whole;
        return Math.min(whole, pool.capacity - pool.alive());
    }

    /** Narrow, dark and dense at the gun, then wide, light and thin. Dark smoke couldn't be seen in space. */
    private void puff(WeaponFx.Spot spot, Size size, float share) {
        float life = size.seconds * between(0.85f, 1.2f), direction = spot.direction() + between(-0.2f, 0.2f), away = 0.14f * size.from;
        int p = smoke.add(FxTiles.smoke(random.nextInt(FxTiles.SMOKE_PUFFS)), spot.x() + between(-away, away), spot.y() + between(-away, away), 0f, 0f, 0f, life);
        smoke.push(p, direction, size.speed * between(0.85f, 1.15f), SLOWDOWN);
        smoke.speedX[p] += DRAGGED * spot.driftX();
        smoke.speedY[p] += DRAGGED * spot.driftY();
        smoke.size[p] = TILE * size.from * between(0.85f, 1.15f);
        smoke.growth[p] = TILE * (size.to - size.from) * SLOWDOWN / (1f - (float) Math.exp(-SLOWDOWN * life));
        smoke.angle[p] = between(0f, 360f);
        smoke.spin[p] = between(-30f, 30f);
        smoke.rise[p] = 0.1f;
        smoke.solid[p] = 0.1f * life;
        smoke.alpha[p] = Math.min(1f, 0.36f * strength * share * between(0.85f, 1.15f));
        smoke.colour(p, 0.19f, 0.175f, 0.165f);
        smoke.colourAtEnd(p, 0.66f, 0.655f, 0.66f);
    }

    /** It stays on the gun, so that one sees at a glance which one is out, even on a fast ship. */
    private void blacken(WeaponFx.Spot spot, Size size) {
        float life = between(1.2f, 1.8f);
        int p = soot.add(FxTiles.smoke(random.nextInt(FxTiles.SMOKE_PUFFS)), beside(spot, 2.5f * size.soot), 0f, between(0f, 360f), size.dark * strength, life);
        soot.pool.size[p] = TILE * 23f * size.soot * between(0.85f, 1.15f);
        soot.pool.rise[p] = 0.4f * life;
        soot.pool.solid[p] = 0.5f * life;
        soot.pool.colour(p, 0.05f, 0.045f, 0.045f);
    }

    /** Small, uneven and dark red. Holes in the hull are wider and orange, and a round spot would look like a lamp. */
    private void crack(WeaponFx.Spot spot, Size size) {
        FxPool pool = glow.pool;
        float life = between(1.2f, 1.6f);
        int p = glow.add(FxTiles.EMBER, beside(spot, 4f * size.cracks), 0f, between(0f, 360f), Math.min(1f, 0.72f * strength), life);
        pool.size[p] = 21f * size.cracks * between(0.75f, 1.25f);
        pool.stretch[p] = 0.6f;
        pool.rise[p] = 0.45f * life;
        pool.solid[p] = 0.55f * life;
        pool.colour(p, 0.95f, 0.21f, 0.06f);
    }

    private WeaponFx.Spot beside(WeaponFx.Spot spot, float away) {
        return new WeaponFx.Spot(spot.x() + between(-away, away), spot.y() + between(-away, away), spot.driftX(), spot.driftY(),
                spot.direction(), spot.ship(), spot.shipX(), spot.shipY(), spot.facing());
    }

    private float between(float low, float high) {
        return low + (high - low) * random.nextFloat();
    }

    /** For the log. */
    @Override
    public String toString() {
        return smoke.peak() + " smoke, " + soot.pool.peak() + " soot and " + glow.pool.peak() + " glowing cracks";
    }
}
