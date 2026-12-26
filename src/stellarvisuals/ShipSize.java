package stellarvisuals;

import java.util.ArrayList;
import java.util.List;

/**
 * What can be seen of a ship: where the middle of it is, how long and wide it is, and how much hull there is. The explosion of a
 * ship follows from this, not from its class. The preview uses this class too, so it must not know the game.
 */
public final class ShipSize {

    /** How much of a ship's box its hull fills in most ships of the game, as the side of a square, and the least that is believed. */
    private static final float FILLED = 0.68f, LEAST_FILLED = 0.35f;

    /** An outline that covers less of the picture than this is only a rough one. */
    private static final float ROUGH = 0.4f;
    /** Parts of a hull may stick out of its outline this far, as a factor. The rest of the picture is an empty margin. */
    private static final float STICKS_OUT = 1.1f;

    /**
     * Size of the smallest frigate, destroyer and cruiser of the game, and of its largest cruiser for capital ships. A ship of a
     * class is never treated as smaller: the pictures of mechs only show their body, and those of some large ships only a part.
     */
    private static final float[] SMALLEST = {0f, 0f, 54f, 142f, 201f, 273f};

    /** Longer than any fighter of the game. */
    private static final float LARGE_FIGHTER = 75f;

    /** The middle, seen from the ship's own centre: how far ahead and how far to the left. */
    final float ahead, aside;
    /** Along the hull, like the width in pixels. */
    final float length, width;
    /** Of the hull, in square pixels. */
    final float area;
    /** Null if it says little about the hull. */
    private final float[] outline;

    /**
     * @param centerX,centerY the ship's centre in its picture, from the lower left corner
     * @param outline         x and y of each corner, seen from the ship's centre with the bow to the right. May be empty
     */
    public ShipSize(float pictureLength, float pictureWidth, float centerX, float centerY, float[] outline) {
        float back = Float.MAX_VALUE, front = -Float.MAX_VALUE, right = Float.MAX_VALUE, left = -Float.MAX_VALUE;
        double twice = 0;
        for (int i = 0; i + 1 < outline.length; i += 2) {
            float x = outline[i], y = outline[i + 1], nextX = outline[(i + 2) % outline.length], nextY = outline[(i + 3) % outline.length];
            back = Math.min(back, x);
            front = Math.max(front, x);
            right = Math.min(right, y);
            left = Math.max(left, y);
            twice += x * nextY - nextX * y;
        }
        area = (float) Math.abs(twice / 2);
        float outlineLength = Math.max(0f, front - back), outlineWidth = Math.max(0f, left - right);
        if (outlineLength * outlineWidth > ROUGH * pictureLength * pictureWidth) {
            ahead = (back + front) / 2;
            aside = (right + left) / 2;
            length = Math.max(20f, Math.max(outlineLength, Math.min(pictureLength, STICKS_OUT * outlineLength)));
            width = Math.max(20f, Math.max(outlineWidth, Math.min(pictureWidth, STICKS_OUT * outlineWidth)));
            this.outline = outline;
        } else {
            ahead = pictureLength / 2 - centerY;
            aside = centerX - pictureWidth / 2;
            length = Math.max(20f, Math.max(outlineLength, pictureLength));
            width = Math.max(20f, Math.max(outlineWidth, pictureWidth));
            this.outline = null;
        }
    }

    /** If there is hull at this place, seen from the middle of what can be seen: so far towards the bow and to the left. */
    boolean isHull(float along, float across) {
        if (outline == null) {
            return true;
        }
        float x = ahead + along, y = aside + across;
        boolean inside = false;
        for (int i = 0; i + 1 < outline.length; i += 2) {
            float x1 = outline[i], y1 = outline[i + 1], x2 = outline[(i + 2) % outline.length], y2 = outline[(i + 3) % outline.length];
            if (y1 > y != y2 > y && x < x1 + (x2 - x1) * (y - y1) / (y2 - y1)) {
                inside = !inside;
            }
        }
        return inside;
    }

    /** See the other method. */
    public float extent() {
        return extent(length, width, area);
    }

    /** @param sizeClass ordinal of its HullSize. Not for sections, whose class often has nothing to do with their size */
    public float extent(int sizeClass) {
        return Math.max(extent(), SMALLEST[sizeClass]);
    }

    /** A quick pop is enough for fighters, except for those of some mods that are as large as frigates. */
    public boolean isSmallFighter(float radius) {
        return Math.min(Math.max(length, width), 2f * radius) < LARGE_FIGHTER;
    }

    /**
     * How large a ship is, as the length of a ship of the game with a usual shape. The longest side counts for 70%, the area of the
     * hull for 30%, which fits the explosions of the game's own ships best. Length alone would treat long thin ships and wide ones
     * with narrow wings like much heavier ones.
     */
    private static float extent(float length, float width, float area) {
        float side = (float) Math.sqrt(Math.max(area, LEAST_FILLED * length * width)) / FILLED;
        return (float) (Math.pow(Math.max(length, width), 0.7) * Math.pow(side, 0.3));
    }

    /** A ship together with its sections. */
    public static final class Whole {
        private final float x, y, cos, sin, facing;
        private float back = Float.MAX_VALUE, front = -Float.MAX_VALUE, right = Float.MAX_VALUE, left = -Float.MAX_VALUE, area = 0f;
        /** The main section comes first. */
        public final List<ShipFire.Section> sections = new ArrayList<>();

        /** @param facing direction of the bow in radians */
        public Whole(float x, float y, float facing) {
            this.x = x;
            this.y = y;
            this.facing = facing;
            cos = (float) Math.cos(facing);
            sin = (float) Math.sin(facing);
        }

        /**
         * @param partX,partY   centre of this section
         * @param partFacing    direction of its bow in radians
         */
        public void add(ShipSize part, float partX, float partY, float partFacing) {
            float partCos = (float) Math.cos(partFacing), partSin = (float) Math.sin(partFacing);
            float middleX = partX + part.ahead * partCos - part.aside * partSin, middleY = partY + part.ahead * partSin + part.aside * partCos;
            sections.add(new ShipFire.Section(middleX, middleY, partFacing, part.length / 2, part.width / 2, part));
            float dx = middleX - x, dy = middleY - y, ahead = dx * cos + dy * sin, aside = dy * cos - dx * sin;
            float turnCos = (float) Math.abs(Math.cos(partFacing - facing)), turnSin = (float) Math.abs(Math.sin(partFacing - facing));
            float reachAhead = (part.length * turnCos + part.width * turnSin) / 2, reachAside = (part.length * turnSin + part.width * turnCos) / 2;
            back = Math.min(back, ahead - reachAhead);
            front = Math.max(front, ahead + reachAhead);
            right = Math.min(right, aside - reachAside);
            left = Math.max(left, aside + reachAside);
            area += part.area;
        }

        public float length() {
            return front - back;
        }

        public float width() {
            return left - right;
        }

        public float extent() {
            return ShipSize.extent(length(), width(), area);
        }

        public float middleX() {
            return x + (back + front) / 2 * cos - (right + left) / 2 * sin;
        }

        public float middleY() {
            return y + (back + front) / 2 * sin + (right + left) / 2 * cos;
        }
    }
}
