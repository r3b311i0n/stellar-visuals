package stellarvisuals;

/**
 * The fire of exploding ships: puffs, burning pieces of hull that draw trails, and rings that race outward. ShipFire
 * decides how it looks, FxBatch draws it. Everything is made when the ship explodes, nothing during later frames.
 * The preview uses this class too, so it must not know the game.
 */
public final class Blaze {

    /** Points along one trail, and corners of a ring. */
    static final int STEPS = 22, CORNERS = 144;
    /** How often the noise repeats on the way around a wall of fire. Can be divided by 3 like the shader does, or there would be a seam. */
    static final int AROUND = 9;

    /** Fire bursts out at once and then never stops growing, but ever more slowly: how much of its way it covers at first, and how soon. */
    private static final float AT_ONCE = 0.74f, BURST = 11f, SWELL = 0.75f;

    public final FxPool puffs;
    /** Light on the space around the fire, drawn below it: on top it would wash out the billows. And the white flash above all. */
    public final FxPool glow, flash;
    /** The wide light and the sparks of ordinary ships. It adds up, so that ships beside them don't vanish in it. */
    public final FxPool shine;
    /** Small pieces of hull fly below the fire, so that they shoot out of it. Large ones fly above, dark in front of all the light. */
    public final FxPool pieces, chunks;
    public final Trails trails;
    public final Rings rings;
    final Ships ships;

    /** For each puff: the ship it belongs to, and its way as seen from the middle of that. */
    final int[] ship;
    final float[] fromX, fromY, toX, toY;
    /** Its width at first and at the end. */
    final float[] narrow, wide;
    /** Part of the initial burst, or fire that wells up later and only swells. */
    final boolean[] burst;
    /** Burns by itself after the great fire is over, and doesn't care how hot that is. */
    final boolean[] alone;
    /** It turns like a ball that rolls in this direction, by so many radians until it stops. */
    final float[] rollX, rollY, roll;

    Blaze(int puffs, int pieces, int rings, int ships) {
        this.puffs = new FxPool(puffs);
        this.glow = new FxPool(12 * rings); // also at each of the last fires
        this.flash = new FxPool(4 * rings);
        this.shine = new FxPool(15 * ships);
        this.pieces = new FxPool(pieces);
        this.chunks = new FxPool(pieces / 4);
        this.trails = new Trails(pieces + pieces / 4);
        this.rings = new Rings(rings);
        this.ships = new Ships(ships);
        ship = new int[puffs];
        fromX = new float[puffs];
        fromY = new float[puffs];
        toX = new float[puffs];
        toY = new float[puffs];
        narrow = new float[puffs];
        wide = new float[puffs];
        burst = new boolean[puffs];
        alone = new boolean[puffs];
        rollX = new float[puffs];
        rollY = new float[puffs];
        roll = new float[puffs];
    }

    void advance(float amount) {
        if (isEmpty()) {
            return;
        }
        ships.advance(amount);
        puffs.advance(amount);
        for (int n = 0; n < puffs.alive(); n++) {
            int i = puffs.oldest(n), s = ship[i];
            float way = way(i);
            puffs.x[i] = ships.x[s] + fromX[i] + (toX[i] - fromX[i]) * way;
            puffs.y[i] = ships.y[s] + fromY[i] + (toY[i] - fromY[i]) * way;
            puffs.size[i] = narrow[i] + (wide[i] - narrow[i]) * way;
        }
        glow.advance(amount);
        flash.advance(amount);
        shine.advance(amount);
        pieces.advance(amount);
        chunks.advance(amount);
        trails.advance(amount);
        for (int i = 0; i < trails.capacity; i++) {
            if (trails.isVisible(i)) { // each piece is at the end of its trail
                FxPool pool = trails.large[i] ? chunks : pieces;
                float at = trails.distance(i, trails.age[i]);
                pool.x[trails.piece[i]] = trails.x[i] + at * (float) Math.cos(trails.direction[i]);
                pool.y[trails.piece[i]] = trails.y[i] + at * (float) Math.sin(trails.direction[i]);
                // It tumbles: seen from above it gets narrow and wide again, but never turns into a line
                pool.stretch[trails.piece[i]] = 0.66f + 0.34f * (float) Math.cos(trails.seed[i] + trails.tumble[i] * trails.age[i]);
            }
        }
        rings.advance(amount);
    }

    public boolean isEmpty() {
        return puffs.isEmpty() && glow.isEmpty() && flash.isEmpty() && shine.isEmpty() && trails.alive == 0 && rings.alive == 0;
    }

    /** How much of its way a puff has covered, from 0 to 1. */
    float way(int i) {
        float seconds = Math.max(0f, puffs.age[i]) / ships.pace[ship[i]];
        return burst[i] ? grown(seconds) : 1f - (float) Math.exp(-1.1f * seconds);
    }

    /** By how much a puff has turned already, in radians. */
    float rolled(int i) {
        float seconds = Math.max(0f, puffs.age[i]) / ships.pace[ship[i]];
        return roll[i] * (1f - (float) Math.exp(-0.42f * seconds));
    }

    private static float grown(float seconds) {
        return AT_ONCE * (1f - (float) Math.exp(-BURST * seconds)) + (1f - AT_ONCE) * (1f - (float) Math.exp(-SWELL * seconds));
    }

    /**
     * How hot a puff is as a whole. The fire goes out from the rim inwards, so that its heart is the last to glow, and between its
     * domes sooner than on them. The same as in svfx_blaze.frag, which adds large, uneven masses to it.
     *
     * @param own     heat of the puff compared to others, mostly up to 1.08
     * @param away    from the middle, 1 is the rim
     * @param seconds since the explosion, as if it were a super-capital, see {@link Ships#cooling}
     */
    static float heat(float own, float away, float seconds) {
        float clock = Math.max(0f, seconds) * (0.56f + 1.16f * away * away) / 2.1f, cooled = Math.min(1f, clock);
        float whole = (0.96f - 0.20f * away * away) / (1f + (float) Math.pow(clock, 1.7)) + 1.2f * (float) Math.exp(-5.5f * seconds);
        return whole * 1.08f * (float) Math.pow(Math.min(own / 1.08f, 1.06f), 1f + 1.6f * cooled);
    }

    /** What trails and rings have in common. One of the older ones makes room if there are too many. */
    private abstract static class Shapes {
        final int capacity;
        final float[] x, y, driftX, driftY, age, life, seed, heat, alpha;
        int alive = 0;
        private int next = 0;

        Shapes(int capacity) {
            this.capacity = capacity;
            x = new float[capacity];
            y = new float[capacity];
            driftX = new float[capacity];
            driftY = new float[capacity];
            age = new float[capacity];
            life = new float[capacity]; // 0 = unused
            seed = new float[capacity];
            heat = new float[capacity];
            alpha = new float[capacity];
        }

        int add(float atX, float atY, float drifX, float drifY, float seconds, float number) {
            for (int tries = 1; tries <= capacity && life[next] > 0f; tries++) { // once around is the oldest
                next = (next + 1) % capacity;
            }
            int i = next;
            next = (next + 1) % capacity;
            alive += life[i] > 0f ? 0 : 1;
            x[i] = atX;
            y[i] = atY;
            driftX[i] = drifX;
            driftY[i] = drifY;
            age[i] = 0f;
            life[i] = seconds;
            seed[i] = number;
            alpha[i] = 1f;
            return i;
        }

        void advance(float amount) {
            for (int i = 0; i < capacity; i++) {
                if (life[i] <= 0f) {
                    continue;
                }
                age[i] += amount;
                x[i] += driftX[i] * amount;
                y[i] += driftY[i] * amount;
                if (age[i] >= life[i]) {
                    life[i] = 0f;
                    alive--;
                }
            }
        }

        boolean isVisible(int i) {
            return life[i] > 0f;
        }
    }

    /** What all puffs of one explosion share. The seed is a whole number from 0 to 9. */
    static final class Ships extends Shapes {
        /** Radius of the whole fire at the end, and how much slower or faster than for a super-capital everything is. */
        final float[] reach, pace;
        /** How fast the fire cools, compared to everything else, and how many seconds of that are over at the start. */
        final float[] cools, cooled;

        Ships(int capacity) {
            super(capacity);
            reach = new float[capacity];
            pace = new float[capacity];
            cools = new float[capacity];
            cooled = new float[capacity];
        }

        float seconds(int i) {
            return age[i] / pace[i];
        }

        /** The time that says how hot the fire is, see {@link Blaze#heat}. */
        float cooling(int i) {
            return cooled[i] + seconds(i) * cools[i];
        }

        /** Radius of the fire now. */
        float radius(int i) {
            return reach[i] * Math.max(0.2f, grown(seconds(i)));
        }
    }

    /**
     * The fire a flying piece leaves behind. It stays where it is and cools, so the trail is hottest and widest right behind the
     * piece, and thin, torn and faint at its old end.
     */
    static final class Trails extends Shapes {
        /** Where it flies in radians, how far it is thrown at once, and how fast it goes on. Nothing slows it down in space. */
        final float[] direction, thrown, speed;
        /** Half width at the piece, for how long the piece burns, and how long each bit of fire can be seen. */
        final float[] thick, burns, lasts;
        /** How fast the piece tumbles, in radians per second. */
        final float[] tumble;
        /** One of the {@link Blaze#chunks}. */
        final boolean[] large;
        /** Its place in {@link Blaze#pieces} or {@link Blaze#chunks}, which has to vanish at the same moment. */
        final int[] piece;

        Trails(int capacity) {
            super(capacity);
            direction = new float[capacity];
            thrown = new float[capacity];
            speed = new float[capacity];
            thick = new float[capacity];
            burns = new float[capacity];
            lasts = new float[capacity];
            tumble = new float[capacity];
            large = new boolean[capacity];
            piece = new int[capacity];
        }

        /** How far the piece is after this time. */
        float distance(int i, float seconds) {
            return thrown[i] * (1f - (float) Math.exp(-7f * seconds)) + speed[i] * seconds;
        }
    }

    /** Circles that grow: walls of fire, and thin shock fronts made of light. */
    static final class Rings extends Shapes {
        /** Shock fronts need so many seconds to appear. Inside the white flash they would look like discs. */
        static final float HIDDEN = 0.28f;
        final float[] from, to, drag;
        /** From the inner to the outer edge, at the end. */
        final float[] deep;
        final boolean[] fire;

        Rings(int capacity) {
            super(capacity);
            from = new float[capacity];
            to = new float[capacity];
            drag = new float[capacity];
            deep = new float[capacity];
            fire = new boolean[capacity];
        }

        float radius(int i) {
            return from[i] + (to[i] - from[i]) * (1f - (float) Math.exp(-drag[i] * age[i]));
        }
    }
}
