package stellarvisuals;

import java.util.Random;

/**
 * Where each picture is in the sheets from tools/make_effects.py. A tile is one number made of its column, its row and
 * its width, counted in quarters of the sheet from the upper left corner.
 */
final class FxTiles {

    // svfx_fx_light.png. The spark points to the right, which is angle 0.
    static final int GLOW = tile(0, 0, 1);
    static final int SPARK = tile(1, 0, 1);
    static final int EMBER = tile(2, 0, 1);
    /** A handful of embers in one picture. */
    static final int EMBERS = tile(3, 0, 1);
    /** Points to the right too, and starts at the left edge. */
    static final int CONE = tile(0, 1, 1);
    /** Like the glow, but broad. */
    static final int HALO = tile(1, 1, 1);
    /** A thin line across, meant to be stretched. */
    static final int FLARE = tile(2, 1, 1);
    static final int FLASH = tile(0, 2, 2);
    static final int RING = tile(2, 2, 2);

    private static final int SMOKE_PUFFS = 4;
    static final int FIRE_PUFFS = 16;

    private FxTiles() {
    }

    private static int tile(int column, int row, int width) {
        return column | row << 4 | width << 8;
    }

    /** Any of those in svfx_fx_smoke.png. */
    static int smoke(Random random) {
        int number = random.nextInt(SMOKE_PUFFS);
        return tile(number % 2 * 2, number / 2 * 2, 2);
    }

    /** From svfx_fx_fire.png. */
    static int fire(int number) {
        return tile(number % 4, number / 4, 1);
    }

    /** From svfx_fx_blaze.png. Two large ones with many fine billows, and eight small ones. */
    static int blaze(int number, boolean large) {
        return large ? tile(number % 2 * 2, 0, 2) : tile(number % 4, 2 + number / 4 % 2, 1);
    }

    /** From svfx_fx_pieces.png. Eight of each kind. */
    static int piece(int number, boolean large) {
        return fire(large ? number : 8 + number);
    }

    static float left(int tile) {
        return (tile & 15) / 4f;
    }

    /** The game stores pictures upside down, so the first row is at the top end of the coordinates. */
    static float bottom(int tile) {
        return 1f - (tile >> 4 & 15) / 4f - width(tile);
    }

    static float width(int tile) {
        return (tile >> 8) / 4f;
    }
}
