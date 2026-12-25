package stellarvisuals;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * The bolts in hyperspace storms, and the rules when there is one. In every frame call begin, then cell for each storm cell in view, then
 * struck, strike and follow for the fleets, then finish. The preview uses this class too, so it must not know the game.
 */
public final class StormBolts {

    /** Which places have clouds. */
    public interface Ground {
        boolean cloud(float x, float y);

        boolean storm(float x, float y);
    }

    static final int CAPACITY = 32;
    /** Of the flashes that may have a bolt. About a fifth may not, see {@link #cell}, so this gives a third of all. */
    private static final float CHANCE = 0.42f;
    /** Seconds from one line to a fleet to the next. A fleet that moves through a storm is struck more often than that. */
    private static final float PAUSE = 1f;
    /** How fast a stroke on a fleet lights up and fades, per second. The same as the game's flicker. */
    private static final float RISE = 17.5f, FALL = 3.5f;
    /** Seconds until a line that lost its cloud or fleet is gone, and until the branches fade after the first stroke. */
    private static final float LET_GO = 0.1f, BRANCHES = 0.09f;
    /** Units of cloud there have to be beyond the ends of a bolt. */
    private static final float RIM = 40f;

    /** Strength of a strike that only pushes the fleet. One that does damage has 1. */
    public float push = 0.6f;

    /** The last look at a cell. */
    private static final class Cell {
        private float angle, wait;
        private int frame;
    }

    /** The last look at a fleet. */
    private static final class Fleet {
        private Object stroke;
        private float timeout, since = PAUSE;
        /** Whether the last stroke did damage and no line has shown it yet. */
        private boolean hurt;
        private int frame;
    }

    /** Owner of a bolt that lost its cloud or fleet and only fades. */
    private static final Object GONE = new Object();

    /** Whose bolt it is: a Cell, a Fleet, GONE, or null if this place isn't in use. */
    private final Object[] owner = new Object[CAPACITY];
    private final long[] flash = new long[CAPACITY];
    final BoltShape[] shape = new BoltShape[CAPACITY];
    final boolean[] strike = new boolean[CAPACITY];
    final float[] fromX = new float[CAPACITY], fromY = new float[CAPACITY], toX = new float[CAPACITY], toY = new float[CAPACITY];
    /** From end to end, when it began. */
    final float[] length = new float[CAPACITY];
    /** From 0 to 1: the main line, and the side branches, which hardly light up again after the first stroke. */
    final float[] light = new float[CAPACITY], branches = new float[CAPACITY];
    final float[] strength = new float[CAPACITY];
    /** How visible the fleet is. 1 for bolts in the clouds. */
    final float[] visible = new float[CAPACITY];
    private final int[] stroke = new int[CAPACITY], frame = new int[CAPACITY];
    private final boolean[] rising = new boolean[CAPACITY];

    private final Map<Long, Cell> cells = new HashMap<>();
    private final Map<Object, Fleet> fleets = new HashMap<>();
    private int now;
    private float seconds;
    private int started;

    public StormBolts() {
        for (int i = 0; i < CAPACITY; i++) {
            shape[i] = new BoltShape();
        }
    }

    /** @param passed seconds since the last frame, 0 while the game is paused */
    public void begin(float passed) {
        now++;
        seconds = passed;
        for (Fleet fleet : fleets.values()) {
            fleet.since += passed;
        }
    }

    /**
     * A flash gets a bolt only if we saw its waiting time run out. A fleet in a storm cuts that time short again and again, so bolts there
     * would show the player where an unseen fleet is. It also prevents a burst of bolts after loading or when a storm ghost passes.
     *
     * @param x      middle of the cloud as it is drawn
     * @param angle  of the game's flicker, a new one for each flash
     * @param wait   until the next flash, in units of the flicker
     * @param burst  counts the strokes of a flash from 1
     * @param passed since the last frame, in units of the flicker
     */
    public void cell(int i, int j, float x, float y, float angle, float wait, int burst, float brightness, float passed, Ground ground) {
        Cell cell = cells.computeIfAbsent((long) i << 32 | j, key -> new Cell());
        boolean runs = wait <= 0f && burst > 0, same = cell.frame == now - 1 && cell.angle == angle;
        int slot = find(cell);
        if (slot >= 0) {
            if (runs && same) {
                light[slot] = brightness;
                stroke[slot] = burst;
                frame[slot] = now;
            }
        } else if (runs && same && cell.wait > 0f && cell.wait <= 1.5f * passed + 0.03f) {
            Random random = new Random(flash(angle, i, j) * 0x9E3779B97F4A7C15L);
            if (random.nextFloat() < CHANCE) {
                start(cell, x, y, random, brightness, burst, ground);
            }
        }
        cell.angle = angle;
        cell.wait = wait;
        cell.frame = now;
    }

    /** The same for all strokes of a flash. */
    public static long flash(float angle, int i, int j) {
        return (Float.floatToIntBits(angle) * 31L + i) * 1000003L + j;
    }

    /** Looks for a way through the clouds. Long bolts have to end in another stormy cell. */
    private void start(Cell cell, float x, float y, Random random, float brightness, int burst, Ground ground) {
        float wish = Math.max(120f, Math.min(330f, 200f * (float) Math.exp(0.3 * random.nextGaussian())));
        for (int attempt = 0; attempt < 12; attempt++) {
            double direction = random.nextFloat() * 2 * Math.PI;
            float far = Math.max(120f, wish * (1f - 0.04f * attempt)), before = far > 200f ? 80f : far * (0.35f + 0.3f * random.nextFloat());
            float cos = (float) Math.cos(direction), sin = (float) Math.sin(direction);
            float ax = x - before * cos, ay = y - before * sin, bx = ax + far * cos, by = ay + far * sin;
            // A cloud doesn't fill its whole tile, so there has to be one a little beyond the ends too
            boolean inside = ground.cloud(ax, ay) && ground.cloud(bx, by)
                    && ground.cloud(ax - RIM * cos, ay - RIM * sin) && ground.cloud(bx + RIM * cos, by + RIM * sin);
            if (inside && (far <= 200f || ground.storm(bx, by))) {
                int slot = take(cell, random.nextLong(), false, ax, ay, bx, by);
                light[slot] = brightness;
                stroke[slot] = burst;
                strength[slot] = visible[slot] = 1f;
                return;
            }
        }
    }

    /**
     * Call in every frame for each fleet that the player can see.
     *
     * @param newest  what the game added to the fleet with the last stroke, null if there is nothing
     * @param timeout until the next strike that does damage, goes up with each of them
     * @return whether a stroke hit it since the last frame. Then call {@link #strike}
     */
    public boolean struck(Object fleet, Object newest, float timeout) {
        Fleet known = fleets.get(fleet);
        if (known == null) {
            fleets.put(fleet, known = new Fleet()); // what it already has may be old, or from a saved game
        } else if (newest != null && newest != known.stroke) {
            known.hurt = timeout > known.timeout; // never keep it for a later stroke, that is usually only a push
            known.stroke = newest;
            known.timeout = timeout;
            known.frame = now;
            return true;
        }
        known.stroke = newest;
        known.timeout = timeout;
        known.frame = now;
        return false;
    }

    /** Where a line to a ship begins: in the middle of the struck cloud, but neither too near to the ship nor too far away. */
    public static float[] startNear(float cloudX, float cloudY, float shipX, float shipY) {
        float dx = cloudX - shipX, dy = cloudY - shipY;
        if (Math.abs(dx) + Math.abs(dy) < 0.01f) {
            dx = 1f; // right under the middle, so any direction will do
        }
        float far = (float) Math.hypot(dx, dy);
        float wish = Math.max(120f, Math.min(230f, far)) / far;
        return new float[] {shipX + wish * dx, shipY + wish * dy};
    }

    /** Where it ends: inside the outline of the ship, on the side of the storm. The ship is drawn above it and cuts it off. */
    public static float[] endInside(float fromX, float fromY, float shipX, float shipY, float radius) {
        float dx = fromX - shipX, dy = fromY - shipY, part = 0.3f * radius / Math.max(1f, (float) Math.hypot(dx, dy));
        return new float[] {shipX + part * dx, shipY + part * dy};
    }

    /**
     * The next stroke of the same flash lights up the same line again. So does one that does damage. If the fleet has just lost its line,
     * even damage has none until the pause is over, but that is rare.
     *
     * @param flash the same for all strokes of a flash
     */
    public void strike(Object fleet, long flash, float fromX, float fromY, float toX, float toY) {
        Fleet known = fleets.get(fleet);
        int slot = find(known);
        if (takesNew(fleet, flash)) {
            if (slot >= 0) {
                owner[slot] = GONE;
            }
            slot = take(known, flash, true, fromX, fromY, toX, toY);
            light[slot] = 0f;
            stroke[slot] = 0;
            strength[slot] = push;
            visible[slot] = 0f; // until follow is called
            known.since = 0f;
        } else if (slot < 0 || !known.hurt && (push <= 0f || this.flash[slot] != flash)) {
            return;
        }
        if (known.hurt) {
            strength[slot] = 1f;
            known.hurt = false;
        }
        rising[slot] = true;
        stroke[slot]++;
    }

    /** Whether {@link #strike} would begin a new line. If not, it doesn't look at the ends. */
    public boolean takesNew(Object fleet, long flash) {
        Fleet known = fleets.get(fleet);
        int slot = find(known);
        return (known.hurt || push > 0f) && known.since >= PAUSE && (slot < 0 || this.flash[slot] != flash);
    }

    /**
     * The end of the line stays on its ship. Call in every frame for each fleet that the player can see.
     *
     * @param alpha how visible the fleet is
     */
    public void follow(Object fleet, float x, float y, float alpha) {
        int slot = find(fleets.get(fleet));
        if (slot < 0) {
            return;
        }
        float far = (float) Math.hypot(x - fromX[slot], y - fromY[slot]);
        if (far > 1.35f * length[slot] || far < 0.5f * length[slot]) {
            return; // finish lets it go
        }
        toX[slot] = x;
        toY[slot] = y;
        visible[slot] = alpha;
        frame[slot] = now;
    }

    /** @return where the line to this fleet begins, null if it has none */
    public float[] startOf(Object fleet) {
        int slot = find(fleets.get(fleet));
        return slot < 0 ? null : new float[] {fromX[slot], fromY[slot]};
    }

    public void finish() {
        for (int i = 0; i < CAPACITY; i++) {
            if (owner[i] == null) {
                continue;
            }
            if (frame[i] != now) {
                owner[i] = GONE;
            }
            boolean gone = owner[i] == GONE;
            if (gone) {
                light[i] = Math.max(0f, light[i] - seconds / LET_GO);
            } else if (rising[i]) {
                light[i] = Math.min(1f, light[i] + RISE * seconds);
                rising[i] = light[i] < 1f;
            } else if (strike[i]) {
                light[i] = Math.max(0f, light[i] - FALL * seconds);
            }
            branches[i] = stroke[i] <= 1 && !gone ? light[i] : Math.max(branches[i] * (float) Math.exp(-seconds / BRANCHES), 0.08f * light[i]);
            boolean over = light[i] <= 0f && (gone || owner[i] instanceof Fleet fleet && !rising[i] && fleet.since >= PAUSE);
            if (over) {
                owner[i] = null;
            }
        }
        cells.values().removeIf(cell -> cell.frame != now);
        fleets.values().removeIf(fleet -> fleet.frame != now);
    }

    /** After a jump, or when the game was somewhere else for a moment. */
    public void clear() {
        java.util.Arrays.fill(owner, null);
        cells.clear();
        fleets.clear();
    }

    boolean lit(int i) {
        return owner[i] != null && light[i] > 0f && visible[i] > 0f;
    }

    /** Whether it still belongs to a cloud or fleet. If not, it only fades. */
    boolean held(int i) {
        return owner[i] != GONE;
    }

    public boolean isEmpty() {
        for (int i = 0; i < CAPACITY; i++) {
            if (lit(i)) {
                return false;
            }
        }
        return true;
    }

    /** Bolts since the beginning, for the log. */
    public int started() {
        return started;
    }

    private int find(Object whose) {
        for (int i = 0; whose != null && i < CAPACITY; i++) {
            if (owner[i] == whose) {
                return i;
            }
        }
        return -1;
    }

    private int take(Object whose, long seed, boolean toFleet, float ax, float ay, float bx, float by) {
        int slot = 0;
        for (int i = 0; i < CAPACITY && owner[slot] != null; i++) {
            if (owner[i] == null || light[i] < light[slot]) {
                slot = i;
            }
        }
        owner[slot] = whose;
        flash[slot] = seed;
        strike[slot] = toFleet;
        fromX[slot] = ax;
        fromY[slot] = ay;
        toX[slot] = bx;
        toY[slot] = by;
        length[slot] = (float) Math.hypot(bx - ax, by - ay);
        shape[slot].build(seed, length[slot], toFleet);
        branches[slot] = 0f;
        frame[slot] = now;
        rising[slot] = false;
        started++;
        return slot;
    }
}
