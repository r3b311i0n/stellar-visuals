package stellarvisuals;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * The fire of an exploding ship, with its smoke and the burning pieces of its hull. It is made of billows that burst out of the hull
 * at once and then keep growing and boiling. Its shape is left to chance, so no two ships go up alike.
 *
 * Ships larger than anything in the game itself, like the super-capitals of some mods, and stations are rare, so their end has to be
 * a spectacle. All their sections burn in one event that is made for the size of the whole ship, with a flash, shock rings and a
 * torn wall of fire of its own. Ordinary ships get those from ExplosionFx.
 * The preview uses this class too, so it must not know the game.
 */
public final class ShipFire {

    /**
     * A part of the ship with a hull of its own. The first one is the main section.
     *
     * @param x      middle of what can be seen of it
     * @param facing direction of its bow in radians
     */
    public record Section(float x, float y, float facing, float halfLength, float halfWidth) {
    }

    /** A bulge of fire. Lengths in radiuses of the whole fire, direction in radians, both from its middle. */
    private record Dome(float direction, float away, float wide, float heat) {
    }

    /** A puff of the first burst. The highest one is closest to the viewer. */
    private record Puff(Dome dome, float x, float y, float height, float size, float heat, boolean large) {
    }

    /**
     * The largest ship of the game itself has 444. From FULL on it can't get any grander, that is about the size of the smaller
     * super-capitals.
     */
    private static final float LARGEST = 445f, FULL = 620f;

    /** How long the heart of the fire burns, in seconds, and how much sooner its rim goes out. */
    private static final float LASTING = 5.0f, SOONER = 0.38f;

    private static final float TURN = 2f * (float) Math.PI;
    /** Between two neighbours, so that they fill a circle evenly, whatever their number. */
    private static final float GOLDEN = 2.39996f;

    /** Lit by the fire at first, then dark. */
    private static final ExplosionFx.Tint SMOKE = new ExplosionFx.Tint(0.95f, 0.56f, 0.28f, 0.34f, 0.27f, 0.23f);
    /** Closer to the heart of the fire its light stays in the smoke until the end. */
    private static final ExplosionFx.Tint LIT_SMOKE = new ExplosionFx.Tint(1f, 0.60f, 0.30f, 0.62f, 0.36f, 0.20f);

    /** The flash. Its light covers what is behind it, so it has to turn into the colours of the fire. */
    private static final ExplosionFx.Tint WHITE = new ExplosionFx.Tint(1f, 0.99f, 0.97f, 1f, 0.98f, 0.94f);
    private static final ExplosionFx.Tint GOLD = new ExplosionFx.Tint(1f, 0.74f, 0.42f, 1f, 0.56f, 0.20f);
    private static final ExplosionFx.Tint AMBER = new ExplosionFx.Tint(1f, 0.60f, 0.27f, 0.82f, 0.35f, 0.10f);
    private static final ExplosionFx.Tint GROUND = new ExplosionFx.Tint(1f, 0.70f, 0.36f, 0.42f, 0.17f, 0.05f);
    private static final ExplosionFx.Tint DUSK = new ExplosionFx.Tint(0.90f, 0.42f, 0.14f, 0.46f, 0.18f, 0.05f);

    private final ExplosionFx fx;
    private final Blaze blaze;
    private final Random random;
    private final float x, y, driftX, driftY;
    private final List<Section> sections;
    /** Its place in {@link Blaze#ships}. */
    private final int ship;
    /** 0 for ordinary ships, 1 for super-capitals. */
    private final float grandeur;
    /** Fewer billows have to be larger. */
    private final float coarse;
    /** The fire of ordinary ships is drawn out in this direction, in radians, and that much narrower than long. */
    private final float axis, squeeze;
    /** Radius of the ball of fire at the end. */
    private final float reach;
    /** Width of the white flash. As mighty as what the game and GraphicsLib show for the same ship. */
    private final float flash;
    /** How long everything takes. 1 for super-capitals. */
    private final float pace;
    /** How many of everything. 1 for super-capitals, less if the battle is full of fire already. */
    private final float plenty;
    /** Height and place of the waves in the outline of the fire. */
    private final float[] wave = new float[6], phase = new float[6];

    private ShipFire(ExplosionFx fx, Random random, float x, float y, float driftX, float driftY, float reach, float flash,
                    float pace, float plenty, float grandeur, List<Section> sections) {
        this.fx = fx;
        this.blaze = fx.blaze;
        this.random = random;
        this.x = x;
        this.y = y;
        this.driftX = driftX;
        this.driftY = driftY;
        this.sections = sections;
        this.reach = reach;
        this.flash = flash;
        this.pace = pace;
        this.plenty = plenty * blaze.puffs.room(0.33f);
        this.grandeur = grandeur;
        coarse = Math.min(1.45f, (float) Math.pow(plenty, -0.28));
        float free = 1f - Math.min(1f, 2f * grandeur); // giants have to be full on all sides, the others may be of any shape
        axis = between(0f, TURN);
        squeeze = 1f - free * between(0f, 0.45f);
        for (int i = 2; i < wave.length; i++) {
            wave[i] = between(0.3f, 1f) * (0.13f + 0.13f * free) / (float) Math.sqrt(i);
            phase[i] = between(0f, TURN);
        }
        ship = blaze.ships.add(x, y, driftX, driftY, 10f * pace, random.nextInt(10));
        blaze.ships.reach[ship] = reach;
        blaze.ships.pace[ship] = pace;
        blaze.ships.cools[ship] = 1f - 0.28f * free; // short fires would hardly be bright otherwise
        blaze.ships.cooled[ship] = 0f;
    }

    /**
     * @param extent of the whole ship with all sections, see {@link ShipSize}
     * @return 0 for all ships of the game, 1 for super-capitals
     */
    public static float grandeur(float extent) {
        return Math.max(0f, Math.min(1f, (extent - LARGEST) / (FULL - LARGEST)));
    }

    /** Radius of the ball of fire at the end. The smallest one is as large as that of the largest ordinary ship. */
    static float reach(float extent, float grandeur) {
        return 590f + 560f * grandeur + 0.86f * Math.max(0f, extent - FULL);
    }

    /** How long everything takes, compared to super-capitals. */
    static float pace(float grandeur) {
        return 0.62f + 0.38f * grandeur;
    }

    /**
     * @param x        middle of the whole ship
     * @param extent   its size, see {@link ShipSize}
     * @param grandeur above 0, up to 1
     */
    static void giant(ExplosionFx fx, Random random, float x, float y, float driftX, float driftY, float extent, float grandeur,
                      List<Section> sections) {
        ShipFire fire = new ShipFire(fx, random, x, y, driftX, driftY, reach(extent, grandeur),
                2600f + 3200f * grandeur + 3.4f * Math.max(0f, extent - FULL), pace(grandeur), 0.32f + 0.68f * grandeur, grandeur, sections);
        fire.light();
        fire.rings();
        fire.pieces();
        fire.body();
        fire.smoke();
        fire.embers();
        fire.lastFires();
    }

    /**
     * Only the fire of a ship as large as those of the game, with its smoke and pieces.
     *
     * @param size   width of the fireball the game would draw
     * @param bright it has a white flash and loses pieces of its hull
     */
    static void ordinary(ExplosionFx fx, Random random, float x, float y, float driftX, float driftY, Section hull, float size, boolean bright) {
        float share = Math.min(1f, size / 1940f);
        ShipFire fire = new ShipFire(fx, random, x, y, driftX, driftY, 0.305f * size, 0f, 0.13f + 0.011f * (float) Math.sqrt(size),
                0.10f + 0.22f * share, 0f, List.of(hull));
        if (bright) {
            fire.fewPieces(Math.round(1f + 8f * share));
        } else {
            fx.blaze.ships.cooled[fire.ship] = 0.45f; // white fire without the flash around it would look cut out
        }
        fire.body();
        fire.smoke();
    }

    /** How far the fire reaches in a direction, compared to its mean. */
    private float outline(float direction) {
        float sum = 1f;
        for (int i = 2; i < wave.length; i++) {
            sum += wave[i] * (float) Math.cos(i * direction + phase[i]);
        }
        return sum;
    }

    private void light() {
        // Around the fire. It stays bright until the fire itself is as large as the flash was
        shine(blaze.glow, FxTiles.HALO, 7.5f * reach, 1f, 0f, 0.05f, 1.1f, AMBER);
        shine(blaze.glow, FxTiles.HALO, 5.6f * reach, 0.85f, 0f, 0.10f, 2.1f, AMBER);
        shine(blaze.glow, FxTiles.HALO, 4.6f * reach, 1f, 0f, 0.12f, 3.0f, GOLD);
        // Behind the fire, so that no gap in it shows the ship. And at the end the heat that shines through the smoke
        shine(blaze.glow, FxTiles.HALO, 2.9f * reach, 1f, 0f, 0.55f, 4.6f, GROUND);
        shine(blaze.glow, FxTiles.HALO, 3.2f * reach, 0.52f, 0.4f, 0.55f, 7.2f, DUSK);
        // The flash. Without a rise, because the game plays its sound at this very moment. Several on top of each other are white
        // over a wide disc instead of only in the middle. The smallest giants still have most of the light of ordinary ships
        float full = Math.min(1f, 0.25f + 1.5f * grandeur);
        shine(blaze.flash, FxTiles.HALO, 1.3f * flash, 0.9f * full, 0f, 0f, 0.26f, GOLD);
        shine(blaze.flash, FxTiles.FLASH, 1.4f * flash, full, 0f, 0.10f, 0.28f, GOLD);
        for (int i = 0; i < 5; i++) {
            shine(blaze.flash, FxTiles.HALO, 0.90f * flash, full, 0f, 0.20f, 0.40f - 0.03f * i, WHITE);
        }
        int p = shine(blaze.flash, FxTiles.FLARE, reach * 7f, full, 0f, 0.15f, 0.65f / pace, WHITE);
        blaze.flash.angle[p] = 0f; // always level, like a line in a camera
        blaze.flash.stretch[p] = 0.10f;
    }

    /** @param hold share of its life that it stays at full strength */
    private int shine(FxPool pool, int tile, float size, float alpha, float rise, float hold, float seconds, ExplosionFx.Tint tint) {
        return shine(pool, x, y, 0f, tile, size, alpha, rise, hold, seconds, tint);
    }

    private int shine(FxPool pool, float atX, float atY, float delay, int tile, float size, float alpha, float rise, float hold, float seconds,
                      ExplosionFx.Tint tint) {
        int p = pool.add(tile, atX, atY, driftX, driftY, delay * pace, seconds * pace);
        pool.size[p] = size;
        pool.alpha[p] = Math.min(1f, alpha * fx.strength());
        pool.rise[p] = rise * pace;
        pool.solid[p] = hold * seconds * pace;
        pool.angle[p] = between(0f, 360f);
        ExplosionFx.paint(pool, p, tint);
        return p;
    }

    private void rings() {
        Blaze.Rings rings = blaze.rings;
        int wall = rings.add(x, y, driftX, driftY, 1.7f * pace, between(0f, 100f));
        rings.fire[wall] = true;
        rings.from[wall] = reach * 0.45f;
        rings.to[wall] = reach * 1.85f;
        rings.drag[wall] = 1.9f / pace;
        rings.deep[wall] = reach * 0.90f;
        rings.heat[wall] = 1.15f * (0.4f + 0.6f * fx.strength());
        rings.alpha[wall] = Math.min(1f, 3f * grandeur);
        front(0.8f, 3.4f, 1.2f, 1f);
        front(0.6f, 2.3f, 2.4f, 0.45f);
    }

    /** A thin shock front. */
    private void front(float from, float to, float seconds, float alpha) {
        Blaze.Rings rings = blaze.rings;
        int front = rings.add(x, y, driftX, driftY, seconds * pace, 0f);
        rings.fire[front] = false;
        rings.from[front] = reach * from;
        rings.to[front] = reach * to;
        rings.drag[front] = 2.2f / (seconds * pace);
        rings.deep[front] = reach * 0.20f;
        rings.alpha[front] = alpha * Math.min(1f, fx.strength());
    }

    /** Burning pieces of hull. Most of them fly in a few sprays: evenly spread they would look like the spikes of a sea urchin. */
    private void pieces() {
        int sprays = 5 + random.nextInt(4);
        float start = between(0f, TURN);
        for (int i = 0; i < sprays; i++) {
            float direction = start + TURN * (i + between(-0.35f, 0.35f)) / sprays, spread = between(0.06f, 0.24f);
            for (int n = number(between(3f, 8f)); n > 0; n--) {
                float luck = random.nextFloat();
                piece(direction + spread * (float) random.nextGaussian(), between(0.70f, 1.10f), 0.10f + 0.95f * luck * luck,
                        between(0.018f, 0.050f), false);
            }
        }
        for (int n = number(9f); n > 0; n--) {
            piece(between(0f, TURN), between(0.65f, 1.05f), between(0.05f, 0.5f), between(0.015f, 0.035f), false);
        }
        int large = 3 + number(4f);
        for (int i = 0; i < large; i++) {
            piece(start + TURN * (i + between(-0.3f, 0.3f)) / large, between(0.50f, 0.95f), between(0.05f, 0.24f), between(0.085f, 0.15f), true);
        }
    }

    /** For ordinary ships. */
    private void fewPieces(int count) {
        float start = between(0f, TURN);
        for (int i = 0; i < count; i++) {
            float luck = random.nextFloat();
            piece(start + TURN * (i + between(-0.4f, 0.4f)) / count, between(0.6f, 1.05f), 0.10f + 0.95f * luck * luck, between(0.03f, 0.07f), false);
        }
    }

    /**
     * @param thrown how far it gets at once, in radiuses of the fire
     * @param speed  after that, in radiuses per second
     * @param size   its width in the same measure
     */
    private void piece(float direction, float thrown, float speed, float size, boolean large) {
        Blaze.Trails trails = blaze.trails;
        FxPool pool = large ? blaze.chunks : blaze.pieces;
        if (pool.alive() == pool.capacity) {
            return; // or an older trail would lose its piece
        }
        float life = (large ? 6.5f : between(4f, 6f)) * pace;
        int t = trails.add(x, y, driftX, driftY, life, between(0f, 100f));
        trails.direction[t] = direction;
        trails.thrown[t] = thrown * reach;
        trails.speed[t] = speed * reach / pace;
        trails.thick[t] = size * reach * (large ? 0.30f : 0.36f);
        trails.burns[t] = between(1.6f, 3.4f) * pace;
        trails.lasts[t] = (large ? between(0.9f, 1.4f) : between(0.5f, 1.1f)) * pace;
        trails.heat[t] = (large ? 0.80f : 0.95f) * (0.4f + 0.6f * fx.strength());
        trails.tumble[t] = between(0.8f, 3f) * (large ? 0.8f : 2f) / pace;
        trails.large[t] = large;

        int p = pool.add(FxTiles.piece(random.nextInt(8), large), x, y, driftX, driftY, 0f, life);
        trails.piece[t] = p;
        pool.size[p] = size * reach * 1.25f; // the picture has an empty margin
        pool.angle[p] = between(0f, 360f);
        pool.spin[p] = between(20f, 80f) * (random.nextBoolean() ? 1f : -1f) * (large ? 0.6f : 2f) / pace;
        pool.solid[p] = 0.6f * life;
        pool.colour(p, 1f, 0.70f, 0.46f); // in the light of the fire
        pool.colourAtEnd(p, 0.42f, 0.36f, 0.33f);
    }

    /**
     * The ball of fire. Seen from above it is a heap of large domes, each made of many billows. One or two are in the middle, the
     * others around them, so that it is full on all sides, whatever chance decides.
     */
    private void body() {
        List<Dome> domes = new ArrayList<>();
        float start = between(0f, TURN), heart = between(0f, 0.16f);
        domes.add(new Dome(start, heart, between(0.44f, 0.58f), 1.06f));
        int beside = 3 + Math.round(2f * Math.min(1f, 2f * grandeur)) + random.nextInt(4);
        for (int i = 0; i < beside; i++) {
            float direction = start + TURN * (i + between(-0.30f, 0.30f)) / beside;
            float wide = between(0.80f, 1.25f) * (0.22f + 1.1f / beside);
            domes.add(new Dome(direction, (1f - 0.85f * wide) * outline(direction), wide, between(0.92f, 1.08f)));
        }
        for (int i = number(2f + random.nextInt(3)); i > 0; i--) { // smaller ones on top of them, wherever
            float direction = between(0f, TURN);
            domes.add(new Dome(direction, between(0.3f, 0.75f) * outline(direction), between(0.18f, 0.28f), between(1f, 1.12f)));
        }

        List<Puff> puffs = new ArrayList<>();
        Dome ground = new Dome(0f, 0f, 0.80f, 1f); // below all others, so that no gap between them is empty
        fill(puffs, ground, number(38f), -1f);
        for (Dome dome : domes) {
            fill(puffs, dome, number(230f * dome.wide * dome.wide), 0f);
        }
        puffs.sort(Comparator.comparingDouble(Puff::height)); // or the dome drawn last would look like a disc on top of the others
        for (Puff puff : puffs) {
            burst(puff);
        }
        well(domes, start);
    }

    /** Covers a dome with billows of very different size. */
    private void fill(List<Puff> puffs, Dome dome, int count, float height) {
        float middleX = dome.away * (float) Math.cos(dome.direction), middleY = dome.away * (float) Math.sin(dome.direction);
        for (int i = 0; i < count; i++) {
            float share = (float) Math.sqrt((i + random.nextFloat()) / count), turn = i * GOLDEN + between(-0.3f, 0.3f);
            float toX = middleX + share * dome.wide * (float) Math.cos(turn), toY = middleY + share * dome.wide * (float) Math.sin(turn);
            float luck = random.nextFloat();
            boolean large = luck < 0.40f;
            float size = coarse * Math.min(dome.wide, 0.5f) * (large ? between(1.0f, 1.45f) : luck < 0.75f ? between(0.55f, 0.85f) : between(0.30f, 0.50f));
            // A ball with domes on it. Small billows sit on top of large ones
            float away = (float) Math.hypot(toX, toY), top = 0.7f * (float) Math.sqrt(Math.max(0f, 1.2f - away * away))
                    + dome.wide * (float) Math.sqrt(Math.max(0f, 1.1f - share * share)) + (large ? 0f : 0.10f) + between(-0.05f, 0.05f);
            puffs.add(new Puff(dome, toX, toY, height + top, size, dome.heat * (1.10f - 0.46f * share * share), large)); // dark clefts between them
        }
    }

    /** One billow of the first burst, which comes out of all of the hull at once. */
    private void burst(Puff puff) {
        Section from = sections.get(random.nextInt(sections.size()));
        float along = between(-0.8f, 0.8f) * from.halfLength(), across = between(-0.6f, 0.6f) * from.halfWidth();
        float cos = (float) Math.cos(from.facing()), sin = (float) Math.sin(from.facing());
        float away = (float) Math.hypot(puff.x, puff.y);
        int p = billow(puff.large, 0f, ends(away) + between(-0.35f, 0.15f), puff.heat);
        blaze.burst[p] = true;
        path(p, from.x() - x + along * cos - across * sin, from.y() - y + along * sin + across * cos, puff.x * reach, puff.y * reach);
        blaze.narrow[p] = 0.40f * puff.size * reach;
        blaze.wide[p] = puff.size * reach;
        // Each dome boils out of its own middle
        float x = puff.x - puff.dome.away * (float) Math.cos(puff.dome.direction), y = puff.y - puff.dome.away * (float) Math.sin(puff.dome.direction);
        roll(p, x + 0.4f * puff.x, y + 0.4f * puff.y, puff.size);
    }

    /** Fresh fire wells up in the middle of the domes and slides over them to their rims, above what came before. So it keeps boiling. */
    private void well(List<Dome> domes, float start) {
        int count = number(60f); // more, or faster ones, and the same spot turns light and dark too often: see tools/check_flash.py
        for (int i = 0; i < count; i++) {
            float when = (i + random.nextFloat()) / count, delay = 0.25f + 2.7f * when;
            // At first everywhere, at last only in the heart of the fire. At the rim it would outlast what is around it
            Dome dome = domes.get(random.nextFloat() < 0.25f + 0.6f * when ? 0 : random.nextInt(domes.size()));
            if (delay + 1.5f > ends(dome.away + 0.6f * dome.wide)) {
                dome = domes.get(0);
            }
            float direction = start + i * GOLDEN, share = between(0.3f, 0.85f) * (1f - 0.45f * when), far = dome.wide * share;
            float middleX = dome.away * (float) Math.cos(dome.direction), middleY = dome.away * (float) Math.sin(dome.direction);
            float cos = (float) Math.cos(direction), sin = (float) Math.sin(direction);
            float toX = middleX + far * cos, toY = middleY + far * sin;
            boolean large = random.nextFloat() < 0.35f;
            float size = coarse * Math.min(dome.wide, 0.5f) * (large ? between(0.8f, 1.1f) : between(0.35f, 0.75f));
            float life = ends((float) Math.hypot(toX, toY)) - delay + between(-0.3f, 0.15f);
            if (life < 1.3f) {
                continue; // too short to be more than a loose clump
            }
            int p = billow(large, delay, life, dome.heat * (1.10f - 0.40f * share * share));
            path(p, reach * (middleX + 0.15f * far * cos), reach * (middleY + 0.15f * far * sin), reach * toX, reach * toY);
            blaze.narrow[p] = 0.45f * size * reach;
            blaze.wide[p] = size * reach;
            blaze.puffs.rise[p] = 1.6f * pace;
            roll(p, cos, sin, size);
        }
    }

    /** When fire at this distance from the middle has to be gone, in seconds. */
    private static float ends(float away) {
        return LASTING * (1.05f - SOONER * Math.min(1f, away));
    }

    private void path(int p, float fromX, float fromY, float toX, float toY) {
        blaze.fromX[p] = fromX;
        blaze.fromY[p] = fromY;
        float cos = (float) Math.cos(axis), sin = (float) Math.sin(axis), longer = 1f / (float) Math.sqrt(squeeze);
        float along = (toX * cos + toY * sin) * longer, across = (toY * cos - toX * sin) / longer;
        blaze.toX[p] = along * cos - across * sin;
        blaze.toY[p] = along * sin + across * cos;
    }

    /** Small billows turn faster than large ones, which is what shows how large they are. */
    private void roll(int p, float towardsX, float towardsY, float size) {
        float length = Math.max(1e-3f, (float) Math.hypot(towardsX, towardsY));
        blaze.rollX[p] = towardsX / length;
        blaze.rollY[p] = towardsY / length;
        blaze.roll[p] = between(0.56f, 0.84f) * Math.min(1.9f, 0.8f + 0.18f / size);
    }

    /** @param life in seconds, like the delay, if everything took as long as for a super-capital */
    private int billow(boolean large, float delay, float life, float heat) {
        FxPool pool = blaze.puffs;
        int p = pool.add(FxTiles.blaze(random.nextInt(8), large), x, y, 0f, 0f, delay * pace, life * pace);
        blaze.ship[p] = ship;
        blaze.burst[p] = blaze.alone[p] = false;
        pool.angle[p] = between(0f, 360f);
        pool.spin[p] = between(-9f, 9f);
        pool.stretch[p] = random.nextBoolean() ? 1f : -1f; // a mirror image, for more variety
        pool.solid[p] = 0.7f * pool.life[p];
        pool.heat[p] = heat * between(0.94f, 1.06f) * (0.75f + 0.25f * fx.strength()); // colder still, it would look like soot
        return p;
    }

    /** It is there before the fire is gone, and still lit by it. */
    private void smoke() {
        FxPool smoke = fx.smoke;
        int puffs = number(110f);
        for (int i = 0; i < puffs; i++) {
            float share = (float) Math.sqrt((i + random.nextFloat()) / puffs), direction = i * GOLDEN;
            float end = share * reach * 1.08f * outline(direction), slowdown = 1.3f / pace;
            int p = smoke.add(FxTiles.smoke(random.nextInt(FxTiles.SMOKE_PUFFS)), x, y, driftX, driftY, 0f, between(6.6f, 7.8f) * pace);
            smoke.push(p, direction, end * slowdown, slowdown);
            smoke.driftX[p] += 0.05f * end * (float) Math.cos(direction);
            smoke.driftY[p] += 0.05f * end * (float) Math.sin(direction);
            smoke.size[p] = reach * 0.25f * coarse;
            smoke.growth[p] = reach * between(0.16f, 0.42f) * coarse * slowdown;
            smoke.angle[p] = between(0f, 360f);
            smoke.spin[p] = between(-12f, 12f);
            smoke.rise[p] = 1.5f * pace;
            smoke.solid[p] = 4.6f * pace;
            smoke.alpha[p] = Math.min(1f, between(0.29f, 0.45f) * fx.strength());
            ExplosionFx.paint(smoke, p, share < between(0.3f, 0.75f) ? LIT_SMOKE : SMOKE);
        }
    }

    /** Swarms of them fly outward and glitter in the smoke until the end. */
    private void embers() {
        FxPool light = fx.light;
        int swarms = 5 + random.nextInt(4);
        float start = between(0f, TURN);
        for (int s = 0; s < swarms; s++) {
            float towards = start + TURN * (s + between(-0.3f, 0.3f)) / swarms, away = between(0.35f, 0.95f);
            for (int n = number(between(4f, 10f)); n > 0; n--) {
                float direction = towards + 0.22f * (float) random.nextGaussian(), at = reach * away * between(0.6f, 1.25f), slowdown = 0.8f / pace;
                float life = between(2.8f, 4.4f) * pace; // not earlier: on bright fire they would be yellow dots
                int p = light.add(FxTiles.EMBERS, x + at * (float) Math.cos(direction), y + at * (float) Math.sin(direction), driftX, driftY,
                        between(2.6f, 3.3f) * pace, life);
                light.push(p, direction, between(0.15f, 0.55f) * reach * slowdown, slowdown);
                light.size[p] = reach * between(0.07f, 0.16f);
                light.growth[p] = reach * between(0.08f, 0.25f) * slowdown;
                light.angle[p] = between(0f, 360f);
                light.spin[p] = between(-20f, 20f);
                light.rise[p] = 1.2f * pace;
                light.solid[p] = 0.45f * life;
                light.flicker[p] = 0.45f;
                light.alpha[p] = Math.min(1f, 0.9f * fx.strength());
                ExplosionFx.paint(light, p, ExplosionFx.EMBERS);
            }
        }
    }

    /** When the great fire goes out, the wreck below it is still burning in several places. */
    private void lastFires() {
        int fires = Math.round(11f * grandeur);
        for (int i = 0; i < fires; i++) {
            Section on = sections.get(i % 2 == 0 ? 0 : random.nextInt(sections.size()));
            float along = 0.8f * (2f * (i * 0.618f % 1f) - 1f) * on.halfLength(), across = between(0.1f, 0.6f) * (i % 4 < 2 ? 1f : -1f) * on.halfWidth();
            float cos = (float) Math.cos(on.facing()), sin = (float) Math.sin(on.facing());
            float atX = on.x() + along * cos - across * sin, atY = on.y() + along * sin + across * cos, luck = random.nextFloat();
            float delay = 3.3f + 1.5f * (i + random.nextFloat()) / fires, size = (0.09f + 0.15f * luck * luck) * reach, life = between(2.2f, 2.8f);
            shine(blaze.glow, atX, atY, delay, FxTiles.HALO, size * 6f, 0.45f, 0.6f, 0.4f, life + 0.4f, DUSK);
            for (int n = 0; n < 4; n++) {
                float turn = n * GOLDEN + i, away = 0.30f * size * (float) Math.sqrt(n);
                int p = billow(false, delay + 0.12f * n, life, between(0.92f, 1.05f));
                blaze.alone[p] = true;
                path(p, atX - x, atY - y, atX - x + away * (float) Math.cos(turn), atY - y + away * (float) Math.sin(turn));
                blaze.narrow[p] = 0.5f * size;
                blaze.wide[p] = size * between(0.7f, 1.2f);
                blaze.puffs.rise[p] = 1.6f * pace;
                blaze.puffs.alpha[p] = 0.85f;
                roll(p, (float) Math.cos(turn), (float) Math.sin(turn), size / reach);
            }
        }
    }

    /** At least one. */
    private int number(float full) {
        return Math.max(1, Math.round(full * plenty));
    }

    private float between(float low, float high) {
        return low + (high - low) * random.nextFloat();
    }
}
