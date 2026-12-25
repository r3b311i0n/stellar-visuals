package stellarvisuals;

/**
 * Glowing metal, or soot, on the hulls of ships. Sparks and smoke fly on by themselves, but these keep their place on the ship
 * while it turns and speeds up. The preview uses this class too, so it must not know the game.
 */
public final class HullSpots {

    /** Seconds until a spot is gone after its ship broke up. */
    private static final float LOOSE = 0.8f;

    public final FxPool pool;
    /** Whose hull it is, null if nobody moves it any more. */
    private final Object[] ship;
    /** Where it is on the ship: forward and to the left of its centre. */
    private final float[] forward, left;
    /** Angle compared to the ship, and alpha while the ship is fully visible. */
    private final float[] turned, alpha;

    HullSpots(int capacity) {
        pool = new FxPool(capacity);
        ship = new Object[capacity];
        forward = new float[capacity];
        left = new float[capacity];
        turned = new float[capacity];
        alpha = new float[capacity];
    }

    /**
     * Like FxPool.add, which fills in the rest.
     *
     * @param depth how far inside the edge of the hull
     * @param angle of the picture in degrees
     */
    int add(int tile, WeaponFx.Spot spot, float depth, float angle, float strength, float seconds) {
        float x = spot.x() - depth * (float) Math.cos(spot.direction()), y = spot.y() - depth * (float) Math.sin(spot.direction());
        int i = pool.add(tile, x, y, spot.driftX(), spot.driftY(), 0f, seconds);
        float fromX = x - spot.shipX(), fromY = y - spot.shipY();
        float cos = (float) Math.cos(spot.facing()), sin = (float) Math.sin(spot.facing());
        ship[i] = spot.ship();
        forward[i] = fromX * cos + fromY * sin;
        left[i] = fromY * cos - fromX * sin;
        turned[i] = angle - (float) Math.toDegrees(spot.facing());
        pool.angle[i] = angle;
        pool.alpha[i] = alpha[i] = strength;
        return i;
    }

    /** @return null if it flies on by itself */
    public Object ship(int i) {
        return ship[i];
    }

    /**
     * Where the ship is now. Call it for each one that still has a ship before drawing.
     *
     * @param facing  in radians
     * @param visible from 0 to 1, less for ships that fade away
     */
    public void place(int i, float shipX, float shipY, float facing, float visible) {
        float cos = (float) Math.cos(facing), sin = (float) Math.sin(facing);
        pool.x[i] = shipX + forward[i] * cos - left[i] * sin;
        pool.y[i] = shipY + forward[i] * sin + left[i] * cos;
        pool.angle[i] = turned[i] + (float) Math.toDegrees(facing);
        pool.alpha[i] = alpha[i] * visible;
    }

    /** The ship breaks up. From now on it flies straight on, and soon fades, because the wreck turns away under it. */
    void release(int i, float driftX, float driftY) {
        ship[i] = null;
        pool.driftX[i] = driftX;
        pool.driftY[i] = driftY;
        float shorter = LOOSE / (pool.life[i] - pool.age[i]);
        if (shorter < 1f) { // the rest of its time passes faster, so that nothing jumps
            pool.age[i] *= shorter;
            pool.life[i] *= shorter;
            pool.rise[i] *= shorter;
            pool.solid[i] *= shorter;
            pool.growth[i] /= shorter;
        }
    }

    /** The ship is gone. */
    void remove(int i) {
        ship[i] = null;
        pool.remove(i);
    }

    void clear() {
        for (int n = 0; n < pool.alive(); n++) {
            remove(pool.oldest(n));
        }
    }
}
