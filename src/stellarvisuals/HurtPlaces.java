package stellarvisuals;

import java.util.Arrays;

/**
 * Where one damaged ship smokes: places on its hull whose armour is gone, more of them the less hull is left. A place stays where
 * it is until its armour comes back. HurtFx knows how it looks. The preview uses this class too, so it must not know the game.
 */
public final class HurtPlaces {

    /** Share of the hull below which a ship starts to smoke, and below which it does so in as many places as it can. */
    private static final float SMOKES = 0.50f, ALL = 0.20f;
    /** Some ships repair themselves in battle. They need this much more hull until it gets better, or smoke would come and go. */
    private static final float MARGIN = 0.04f;

    /** Share of its armour that a cell may still have. Repairs after a battle add a little to every cell. */
    private static final float OPEN = 0.3f;
    /** With more than this it is closed again. */
    private static final float CLOSED = 0.5f;

    /** Units from the edge of the hull. The pictures of some ships don't quite fill their outline. */
    private static final float INSIDE = 5f;
    /** Cells between two places. */
    private static final float APART = 2.5f;
    /** A ship with fewer cells than this on its hull is too small or has no proper outline. */
    private static final int FEWEST = 3;
    /** Directions to try for the way off the hull. */
    private static final int WAYS = 48;
    /** Units. Smoke has to stay off the hull for at least this far, narrow notches don't count. */
    private static final float CLEAR = 8f;

    /** Seconds between two looks at the armour. */
    private static final float PAUSE = 0.5f;
    /** Units per second. Nothing flies that fast, so the ship has jumped. */
    private static final float JUMP = 1000f;

    /** Knows where something else smokes already, see SmokeRenderer. */
    public interface Neighbour {
        boolean smokesAt(float x, float y);
    }

    /** One place that smokes. */
    static final class Place {
        final int cell;
        /** The shortest way off the hull, in radians from the bow. */
        final float wayOut;
        /** From 0 to 1, because smoke comes and goes slowly. */
        float strength = 0f;
        /** Parts of a puff and of a glowing spot that have added up so far. */
        final float[] due = new float[HurtFx.PARTS];
        /** Where it was in the last frame, if it is known. */
        float x, y;
        boolean known = false;

        Place(int cell, float wayOut) {
            this.cell = cell;
            this.wayOut = wayOut;
        }
    }

    private final Object ship;
    private final HurtFx.Size size;
    private final float cellSize;
    private final int most;
    /** The cells on the hull: where they are in the armour grid, and on the ship, forward and to the left of its centre. */
    private final int[] column, row;
    private final float[] forward, left;
    private final float[] outline;
    /** From 0 to 1, always the same for the same ship. */
    private final float[] chance;

    private final Place[] places;
    private float time = 0f, nextLook;

    /**
     * @param ship     whatever the caller uses to find it again
     * @param outline  x and y of both ends of each side, forward and to the left of the ship's centre
     * @param columns  size of the armour grid. Columns go from left to right, rows towards the bow
     * @param leftOf   how many columns are to the left of the ship's centre
     * @param below    how many rows are behind it
     * @param seed     different for each ship
     */
    public HurtPlaces(Object ship, HurtFx.Size size, boolean module, float[] outline, int columns, int rows, int leftOf, int below,
                      float cellSize, int seed) {
        this.ship = ship;
        this.size = size;
        this.cellSize = cellSize;
        this.outline = outline;
        most = module ? Math.min(2, size.places) : size.places;
        places = new Place[most];
        int[] column = new int[columns * rows], row = new int[columns * rows];
        float[] forward = new float[columns * rows], left = new float[columns * rows];
        int found = 0;
        for (int c = 0; c < columns; c++) {
            for (int r = 0; r < rows; r++) {
                float x = (r - below + 0.5f) * cellSize, y = (leftOf - c - 0.5f) * cellSize;
                if (isInside(outline, x, y) && distanceToEdge(outline, x, y) >= INSIDE) {
                    column[found] = c;
                    row[found] = r;
                    forward[found] = x;
                    left[found++] = y;
                }
            }
        }
        this.column = Arrays.copyOf(column, found);
        this.row = Arrays.copyOf(row, found);
        this.forward = Arrays.copyOf(forward, found);
        this.left = Arrays.copyOf(left, found);
        chance = new float[found];
        java.util.Random random = new java.util.Random(seed * 31L + 7L);
        for (int i = 0; i < found; i++) {
            chance[i] = random.nextFloat();
        }
        nextLook = PAUSE * random.nextFloat(); // not all ships in the same frame
    }

    private static boolean isInside(float[] outline, float x, float y) {
        boolean inside = false;
        for (int i = 0; i + 3 < outline.length; i += 4) {
            float y1 = outline[i + 1], y2 = outline[i + 3];
            if (y1 > y != y2 > y && x < outline[i] + (y - y1) / (y2 - y1) * (outline[i + 2] - outline[i])) {
                inside = !inside;
            }
        }
        return inside;
    }

    private static float distanceToEdge(float[] outline, float x, float y) {
        float nearest = Float.MAX_VALUE;
        for (int i = 0; i + 3 < outline.length; i += 4) {
            float x1 = outline[i], y1 = outline[i + 1], alongX = outline[i + 2] - x1, alongY = outline[i + 3] - y1;
            float length2 = alongX * alongX + alongY * alongY;
            float share = length2 <= 0f ? 0f : Math.max(0f, Math.min(1f, ((x - x1) * alongX + (y - y1) * alongY) / length2));
            nearest = Math.min(nearest, (float) Math.hypot(x1 + share * alongX - x, y1 + share * alongY - y));
        }
        return nearest;
    }

    /**
     * The nearest point of the outline would be simpler, but behind it there can be more hull, for example beside a slanted notch.
     *
     * @param from units from here that are known to be hull
     * @return in radians from the bow. For a place that isn't on the hull, away from the ship's centre
     */
    static float wayOut(float[] outline, float x, float y, float from) {
        if (!isInside(outline, x, y)) { // guns often stick out over the edge
            return (float) Math.atan2(y, x);
        }
        float shortest = 600f, result = (float) Math.PI;
        for (int i = 0; i < WAYS; i++) {
            float direction = (float) (2 * Math.PI * i / WAYS), cos = (float) Math.cos(direction), sin = (float) Math.sin(direction);
            for (float d = from; d < shortest; d += 2f) {
                if (!isInside(outline, x + d * cos, y + d * sin) && !isInside(outline, x + (d + CLEAR) * cos, y + (d + CLEAR) * sin)) {
                    shortest = d;
                    result = direction;
                }
            }
        }
        return result;
    }

    public boolean canSmoke() {
        return column.length >= FEWEST;
    }

    /**
     * Call it in every frame that isn't paused.
     *
     * @param hidden    whether the ship can't be seen fully. Then nothing new appears, or it could give the ship away
     * @param x         centre of the ship
     * @param facing    where its bow points, in radians
     * @param hull      share of its hull that is left
     * @param armour    by column and row. Only read, because the game fights with it
     * @param full      the most a cell can have
     * @param neighbour what to stay away from if there is a choice, or null. Never a reason not to smoke: ships under fire nearly
     *                  always have disabled weapons
     */
    public void advance(float seconds, boolean hidden, float x, float y, float facing, float hull, float[][] armour, float full,
                        Neighbour neighbour, HurtFx fx) {
        if (seconds <= 0f || full <= 0f) {
            return;
        }
        time += seconds;
        float cos = (float) Math.cos(facing), sin = (float) Math.sin(facing);
        boolean looks = time >= nextLook;
        if (looks) {
            nextLook = time + PAUSE;
            choose(hull, armour, full, neighbour == null ? null : (forward, left) ->
                    neighbour.smokesAt(x + forward * cos - left * sin, y + forward * sin + left * cos));
        }
        int allowed = wanted(hull - MARGIN);
        for (int i = 0; i < most; i++) {
            Place place = places[i];
            if (place == null) {
                continue;
            }
            int cell = place.cell;
            float atX = x + forward[cell] * cos - left[cell] * sin, atY = y + forward[cell] * sin + left[cell] * cos;
            float speedX = (atX - place.x) / seconds, speedY = (atY - place.y) / seconds, speed = (float) Math.hypot(speedX, speedY);
            boolean steady = place.known && speed < JUMP;
            place.x = atX;
            place.y = atY;
            place.known = true;
            boolean lasts = i < allowed && armour[column[cell]][row[cell]] <= CLOSED * full;
            float target = lasts ? 1f : 0f;
            place.strength = target > place.strength ? Math.min(target, place.strength + seconds) : Math.max(target, place.strength - seconds);
            if (!lasts && place.strength <= 0f) {
                places[i] = null;
            } else if (!hidden && steady) {
                fx.smoulder(place, new WeaponFx.Spot(atX, atY, speedX, speedY, facing + place.wayOut, ship, x, y, facing), speed, size, seconds);
            }
        }
    }

    /** In how many places a ship smokes. */
    private int wanted(float hull) {
        return hull >= SMOKES ? 0 : 1 + (int) ((most - 1) * Math.min(1f, (SMOKES - hull) / (SMOKES - ALL)) + 0.001f);
    }

    /** @param neighbour here with places on the ship, forward and to the left of its centre */
    private void choose(float hull, float[][] armour, float full, Neighbour neighbour) {
        int wanted = wanted(hull);
        for (int i = 0; i < wanted; i++) {
            if (places[i] == null) {
                int cell = best(armour, full, neighbour);
                if (cell < 0) {
                    return; // nothing is open. It has lost its hull in another way
                }
                places[i] = new Place(cell, wayOut(outline, forward[cell], left[cell], INSIDE));
            }
        }
    }

    /** @return the cell with the least armour in and around it, away from those that smoke already, or -1 */
    private int best(float[][] armour, float full, Neighbour neighbour) {
        int best = -1;
        float lowest = Float.MAX_VALUE;
        for (int i = 0; i < column.length; i++) {
            float share = armour[column[i]][row[i]] / full;
            if (share > OPEN || !isFree(i)) {
                continue;
            }
            int around = 0;
            for (int c = column[i] - 1; c <= column[i] + 1; c++) {
                for (int r = row[i] - 1; r <= row[i] + 1; r++) {
                    if (c >= 0 && r >= 0 && c < armour.length && r < armour[c].length && armour[c][r] <= OPEN * full) {
                        around++;
                    }
                }
            }
            float rating = 4f * share - around / 9f + 0.5f * chance[i];
            if (neighbour != null && neighbour.smokesAt(forward[i], left[i])) {
                rating += 10f; // only if nothing else is open
            }
            if (rating < lowest) {
                lowest = rating;
                best = i;
            }
        }
        return best;
    }

    private boolean isFree(int cell) {
        for (Place place : places) {
            if (place != null && Math.hypot(forward[cell] - forward[place.cell], left[cell] - left[place.cell]) < APART * cellSize) {
                return false;
            }
        }
        return true;
    }

    /** How many places smoke now. */
    public int smoking() {
        int result = 0;
        for (Place place : places) {
            result += place != null && place.strength > 0f ? 1 : 0;
        }
        return result;
    }
}
