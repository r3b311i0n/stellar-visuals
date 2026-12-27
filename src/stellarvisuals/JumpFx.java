package stellarvisuals;

import java.util.ArrayList;
import java.util.List;

/**
 * What happens when fleets jump: where space opens, and which ship leaves or arrives since when. It only follows what it is told in every
 * frame. The preview uses this class too, so it must not know the game.
 */
public final class JumpFx {

    /** What is there already. In open space the opening is all ours, jump points and gates have a look of their own. */
    public enum Place { SPACE, POINT, GATE }

    /** Seconds a ship shakes before it is gone (the game's), and how long its light stays afterwards. */
    public static final float SHAKE = 1f, AFTER = 0.8f;
    /** Seconds until an arriving ship has its normal shape. */
    public static final float ARRIVE = 0.45f;
    /** Seconds an opening needs to open for ships that arrive, and to close. */
    private static final float OPEN = 0.3f, CLOSE = 0.7f;
    /** Radius of an opening in open space. The largest is as large as a jump point. */
    private static final float SMALLEST = 45f, LARGEST = 150f;
    /** How far it opens while the ability winds up. The rest comes with the jump. */
    public static final float WOUND_UP = 0.8f;

    public static final class Opening {
        final Object jump;
        public Place place;
        public float x, y, radius, light;
        /** From 0 to 1. */
        public float open;
        /** Seconds since it began, and since it began to close (0 before). */
        public float age, closing;
        public final float seed;
        private float want;
        private boolean told;

        Opening(Object jump, float seed) {
            this.jump = jump;
            this.seed = seed;
        }
    }

    public static final class Ship {
        final Object key;
        final boolean leaves;
        /** Half of its length and width in units, heading in degrees, colour of its jump from 0 to 1. */
        public float x, y, half, wide, heading, red, green, blue, light;
        /** From 0 to 1, how close it is to leaving. */
        public float shake;
        /**
         * Seconds since it left or arrived, below 0 before that. The game lets ships that are done wait until the last one has begun to
         * shake, here each goes when its own second is over.
         */
        public float gone = -1f, came = -1f;
        /** The middle of the opening it uses. */
        public float toX, toY;
        public final float seed;
        private boolean absent, told;
        /** Whether the game draws it in this frame. */
        boolean drawn;

        Ship(Object key, boolean leaves, float seed) {
            this.key = key;
            this.leaves = leaves;
            this.seed = seed;
        }
    }

    public final List<Opening> openings = new ArrayList<>();
    public final List<Ship> ships = new ArrayList<>();
    private float seconds;
    private int count;

    /**
     * How large an opening is.
     *
     * @param size radius of the jump point or gate. In open space, how far the ships are from the middle of their fleet
     */
    public static float radius(Place place, float size) {
        return switch (place) {
            case SPACE -> Math.max(SMALLEST, Math.min(LARGEST, (size + 25f) / 0.8f));
            case POINT -> 0.93f * size;
            case GATE -> 0.6f * size;
        };
    }

    /** @param seconds since the last frame, 0 while paused */
    public void begin(float seconds) {
        this.seconds = seconds;
        openings.forEach(o -> o.told = false);
        ships.forEach(s -> s.told = s.drawn = false);
    }

    /**
     * Call in every frame in which a fleet winds up a transverse jump or jumps.
     *
     * @param jump  the same for all frames of one end of a jump
     * @param want  how far it should be open, from 0 to 1
     * @param light how much of the fleet the player sees, from 0 to 1
     */
    public void opening(Object jump, Place place, float x, float y, float radius, float want, float light) {
        Opening opening = null;
        for (Opening o : openings) {
            if (o.jump == jump && o.closing == 0f) {
                opening = o;
            }
        }
        if (opening == null) {
            opening = new Opening(jump, seed());
            openings.add(opening);
        }
        opening.place = place;
        opening.x = x;
        opening.y = y;
        opening.radius = radius;
        opening.want = want;
        opening.light = light;
        opening.told = true;
    }

    /**
     * Call in every frame for every ship of a fleet that jumps.
     *
     * @param leaves  whether its fleet is still on its way out
     * @param shakes  the game's shaking
     * @param present whether the game draws it
     */
    public Ship ship(Object key, boolean leaves, boolean shakes, boolean present) {
        Ship ship = null;
        for (Ship s : ships) {
            if (s.key == key && s.leaves == leaves) {
                ship = s;
            }
        }
        if (ship == null) {
            if (leaves && !present) {
                return null; // it is gone already
            }
            ship = new Ship(key, leaves, seed());
            ship.absent = !leaves && shakes; // it has just arrived. Any other was there before the fleet came into view
            ships.add(ship);
        }
        ship.told = true;
        ship.drawn = present;
        if (leaves) {
            if (shakes || ship.shake > 0f) {
                ship.shake = Math.min(1f, ship.shake + seconds / SHAKE);
            }
            if (ship.gone < 0f && (!present || ship.shake >= 1f)) {
                ship.gone = 0f;
            }
        } else if (!present) {
            ship.absent = true;
        } else if (ship.absent && ship.came < 0f) {
            ship.came = 0f;
        }
        return ship;
    }

    /** Everything that wasn't mentioned in this frame ends. */
    public void finish() {
        for (Opening o : openings) {
            o.age += seconds;
            if (o.told && o.closing == 0f) {
                float step = seconds / OPEN;
                o.open += Math.max(-step, Math.min(step, o.want - o.open));
            } else {
                o.closing += Math.max(seconds, 1e-4f);
            }
        }
        for (Ship s : ships) {
            if (s.gone >= 0f) {
                s.gone += seconds;
            } else if (s.came >= 0f) {
                s.came += seconds;
            }
        }
        openings.removeIf(o -> o.closing >= CLOSE);
        ships.removeIf(s -> !s.told && (s.gone < 0f || s.gone >= AFTER));
    }

    /** From 1 to 0 while it closes. */
    public static float left(Opening o) {
        return 1f - o.closing / CLOSE;
    }

    public boolean isEmpty() {
        return openings.isEmpty() && ships.isEmpty();
    }

    /** Another place on the map: nothing of the old one may stay. */
    public void clear() {
        openings.clear();
        ships.clear();
    }

    private float seed() {
        return (++count * 0.618034f) % 1f;
    }

    /**
     * How far the player's view has come through a jump. The game lets the map fade out, changes the place and lets it fade in, 0.25 s each,
     * and the static takes 0.25 s more to end. So this follows the game's fading, also while paused or sped up.
     */
    public static final class Passage {
        private static final float THIRD = 1f / 3f, LAST = 0.25f;
        /** The map fades in by small steps. If it shows completely after less than this, that may be only for one frame. */
        private static final float NEARLY = 0.85f;
        private float at = -1f, before = 1f;
        private Object from;
        private boolean through;
        /** Seconds of a frame that suddenly showed the whole map, below 0 if the last one didn't do that. */
        private float held = -1f;

        /**
         * @param jumping whether the player's fleet is on a jump
         * @param where   the system the player is in
         * @param shown   how much of the map shows, from 0 to 1
         * @param seconds since the last call
         * @return from 0 to 1, or below 0 if there is nothing to draw
         */
        public float follow(boolean jumping, Object where, float shown, float seconds) {
            if (at < 0f) {
                before = shown;
                if (!jumping || shown >= 1f) {
                    from = where;
                    return -1f;
                }
                at = 0f;
                through = where != from;
            }
            if (shown >= 1f && before < (through ? NEARLY : 1f) && held < 0f) {
                held = seconds; // the end of any other fleet's jump shows the whole map for one frame, so wait for the next one
                return at;
            }
            float late = Math.max(0f, held);
            held = -1f;
            through |= where != from || shown > before;
            before = shown;
            if (!through) {
                at = Math.max(at, (1f - shown) * THIRD);
            } else if (shown < 1f) {
                at = Math.max(at, (1f + shown) * THIRD);
            } else {
                at = Math.max(at, 2f * THIRD) + (seconds + late) / LAST * THIRD;
                if (at >= 1f) {
                    at = -1f;
                    from = where;
                }
            }
            return at;
        }
    }
}
