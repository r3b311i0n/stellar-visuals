package stellarvisuals;

import java.util.List;
import java.util.Random;

/**
 * What explosions are made of, and how they change over time. All sizes follow the width of the game's own fireball.
 * The preview uses this class too, so it must not know the game.
 */
public final class ExplosionFx {

    /** How a ship is lit while it blows up. */
    public enum Flash {
        /** With the white core, the wide light and the line across. */
        OWN,
        /** It goes up together with others, and one of them has the flash. More of them would add up to a white screen. */
        SHARED,
        /** A wreck, or a section that blows up after its ship. There is little left to burn. */
        NONE
    }

    /** A colour at the start and one at the end. */
    record Tint(float red, float green, float blue, float endRed, float endGreen, float endBlue) {
    }

    /** Fighters have no white core, so their fire has to be hotter. */
    private static final float FIGHTER_HEAT = 1.8f, FIGHTER_GREEN = 0.62f, FIGHTER_BLUE = 0.18f;

    /** Of missiles that are shot down. How hot their fire is, and how much of their speed it keeps. */
    private static final float MISSILE_HEAT = 1.05f, MISSILE_DRIFT = 0.12f;

    /** Smoke is still lit by the fire at first. */
    private static final Tint BLAST_SMOKE = new Tint(0.85f, 0.42f, 0.20f, 0.30f, 0.28f, 0.28f);
    private static final Tint SHIP_SMOKE = new Tint(0.78f, 0.56f, 0.39f, 0.30f, 0.28f, 0.28f);
    static final Tint EMBERS = new Tint(1f, 0.80f, 0.52f, 1f, 0.42f, 0.12f);
    private static final Tint STREAKS = new Tint(1f, 0.90f, 0.70f, 1f, 0.48f, 0.16f);

    /** The white core of a ship explosion, the wide light around it, and the glow that hugs its fire. */
    private static final Tint CORE = new Tint(1f, 0.96f, 0.88f, 1f, 0.70f, 0.36f);
    private static final Tint WIDE = new Tint(1f, 0.68f, 0.36f, 1f, 0.50f, 0.18f);
    private static final Tint GLOW = new Tint(1f, 0.72f, 0.40f, 1f, 0.46f, 0.14f);

    /** Of blasts. They burn in front of the game's own white flash, so only colour makes them visible. */
    private static final float BLAST_HEAT = 0.56f;

    /**
     * The white light of larger explosions than this grows more slowly than their fire, or the capital ships of some mods would
     * turn the whole screen white. The game's own capital ships are smaller.
     */
    private static final float LARGE = 1800f;

    /**
     * How wide the game's fireballs are for ships of these sizes (see {@link ShipSize}), fitted to 105 of its ships. Destroyers get far
     * wider ones than frigates, so there is a steep part between 120 and 140. A smooth curve made those of destroyers a fifth too small.
     */
    private static final float[] EXTENTS = {48f, 120f, 140f, 230f, 440f}, WIDTHS = {401f, 571f, 930f, 1172f, 1925f};

    /** The game has a thin line across for destroyers and larger. Here it fades in between these sizes of a ship. */
    private static final float FLARE_FROM = 120f, FLARE_FULL = 165f;

    /** The line across may not last longer than this, in seconds. */
    private static final float LONGEST_FLARE = 0.6f;

    /** Width of the picture of a ring with radius 1, see make_effects.py. */
    private static final float RING_WIDTH = 2.39f;

    private static final float TURN = 2f * (float) Math.PI;

    public final FxPool smoke, fire, light;
    /** Fire of ships, see ShipFire. The pool above is for blasts and fighters. */
    public final Blaze blaze;

    /** Colours need a little of everything, or they can't turn white where the fire is hot. */
    private static final float PALE = 0.04f;

    private final Random random;
    /** How hot fire is, and how bright or thick everything else. 1 is the intended look. */
    private final float strength;

    private ExplosionFx(Random random, float strength, int smoke, int fire, int light, Blaze blaze) {
        this.random = random;
        this.strength = strength;
        this.smoke = new FxPool(smoke);
        this.fire = new FxPool(fire);
        this.light = new FxPool(light);
        this.blaze = blaze;
    }

    public static ExplosionFx forShips(Random random, float strength) {
        return new ExplosionFx(random, strength, 400, 400, 700, new Blaze(2000, 200, 12, 60));
    }

    /** Separate, so that heavy fire can't push out a ship that is still exploding. */
    public static ExplosionFx forBlasts(Random random, float strength) {
        return new ExplosionFx(random, strength, 48, 160, 32, new Blaze(0, 0, 0, 0));
    }

    /** Separate again, because a whole volley can be shot down within a second. */
    public static ExplosionFx forMissiles(Random random, float strength) {
        return new ExplosionFx(random, strength, 160, 200, 400, new Blaze(0, 0, 0, 0));
    }

    /**
     * Width of the fireball for a ship of this size. The game takes it from the radius for collisions and the class instead, and for
     * most of its own ships this is within a few percent of that. But in mods the class says little about the size, a section as
     * large as a capital ship can be a frigate, and the radius can be anything.
     */
    public static float fireball(float extent) {
        int last = EXTENTS.length - 1;
        if (extent <= EXTENTS[0] || extent >= EXTENTS[last]) {
            int end = extent <= EXTENTS[0] ? 0 : last;
            return WIDTHS[end] * (float) Math.pow(extent / EXTENTS[end], 0.81f);
        }
        int i = 1;
        while (extent > EXTENTS[i]) {
            i++;
        }
        return WIDTHS[i - 1] + (WIDTHS[i] - WIDTHS[i - 1]) * (extent - EXTENTS[i - 1]) / (EXTENTS[i] - EXTENTS[i - 1]);
    }

    public float strength() {
        return strength;
    }

    public void advance(float amount) {
        smoke.advance(amount);
        fire.advance(amount);
        light.advance(amount);
        blaze.advance(amount);
    }

    /**
     * A ship blows up.
     *
     * @param facing     direction of the bow in radians
     * @param halfLength of the hull, along that direction
     * @param size       width of the fireball
     */
    public void ship(float x, float y, float driftX, float driftY, float facing, float halfLength, float halfWidth, float size,
                     Flash flash) {
        boolean bright = flash == Flash.OWN;
        float pace = pace(size);
        float room = room();
        if (bright) {
            glare(x, y, driftX, driftY, size, pace, 1f);
        } else {
            pulse(blaze.shine, FxTiles.GLOW, x, y, driftX, driftY, size * 2.2f, 0.62f, 0.04f, 1.5f * pace, 0f, GLOW);
        }
        shockRing(x, y, driftX, driftY, size, pace, bright ? 2f : 1.5f, bright ? 0.85f : 0.60f);
        ShipFire.ordinary(this, random, x, y, driftX, driftY, new ShipFire.Section(x, y, facing, halfLength, halfWidth, null), size, flash);
        // On bright fire they would be yellow dots and lines. So embers come later, and sparks fly out from below it
        embers(x, y, driftX, driftY, 0.5f * pace, size, pace, count(8, room));
        streaks(blaze.shine, x, y, driftX, driftY, size, pace, count(10, room));
    }

    private static float pace(float size) {
        return 0.28f + 0.023f * (float) Math.sqrt(size); // large explosions take longer
    }

    /**
     * The white flash and the wide light. One quick rise and one long fall, so that it doesn't flicker.
     *
     * @param share how much of it there is, up to 1
     */
    private void glare(float x, float y, float driftX, float driftY, float size, float pace, float share) {
        float wide = Math.min(size, LARGE + 0.4f * (size - LARGE));
        // All of it lies behind the fire. In front of it, white light would turn orange into lemon yellow
        pulse(blaze.shine, FxTiles.FLASH, x, y, driftX, driftY, wide * 1.6f, share, 0.04f, 0.42f * pace, 0.15f, CORE);
        pulse(blaze.shine, FxTiles.GLOW, x, y, driftX, driftY, wide * 1.4f, 0.80f * share, 0.04f, 0.75f * pace, 0.15f, CORE);
        pulse(blaze.shine, FxTiles.HALO, x, y, driftX, driftY, wide * 3.4f, 0.80f * share, 0.04f, 1.8f * pace, 0.1f, WIDE);
        // As long as the fire burns, or its edge would look cut out
        pulse(blaze.shine, FxTiles.GLOW, x, y, driftX, driftY, size * 1.9f, 0.55f * share, 0.1f, 2f * pace, 0.3f, GLOW);
        float line = share * (size - fireball(FLARE_FROM)) / (fireball(FLARE_FULL) - fireball(FLARE_FROM));
        if (line > 0f) {
            // Belongs to the white flash and goes with it. Over the fire alone it looks out of place
            int p = pulse(blaze.shine, FxTiles.FLARE, x, y, driftX, driftY, wide * 3.2f, 0.9f * Math.min(1f, line), 0.04f, 0.5f * pace, 0.1f, CORE);
            blaze.shine.angle[p] = 0f; // always level, like a line in a camera
            blaze.shine.stretch[p] = 0.22f;
            blaze.shine.life[p] = Math.min(blaze.shine.life[p], LONGEST_FLARE);
        }
    }

    /** A ship larger than those of the game goes up, with all of its sections. See ShipFire for the parameters. */
    public void giant(float x, float y, float driftX, float driftY, float spin, float extent, float grandeur, List<ShipFire.Section> sections) {
        float share = 1f - ShipFire.takenOver(grandeur), size = fireball(extent);
        if (share > 0f) {
            // So that there is no leap between ordinary ships and the smallest giants
            glare(x, y, driftX, driftY, size, pace(size), share);
            shockRing(x, y, driftX, driftY, size, pace(size), 2f, 0.85f * share);
        }
        ShipFire.giant(this, random, x, y, driftX, driftY, spin, extent, grandeur, sections);
    }

    /** A quick pop. There can be many at once, so it has to do with very little. */
    public void fighter(float x, float y, float driftX, float driftY, float size) {
        float pace = 0.5f;
        light(FxTiles.FLASH, x, y, driftX, driftY, size * 1.6f, 1f, 0.16f, 1f, 0.93f, 0.80f);
        light(FxTiles.GLOW, x, y, driftX, driftY, size * 2.2f, 0.5f, 0.7f, 1f, 0.62f, 0.32f);
        ball(x, y, driftX, driftY, size * 1.65f, pace, 3, FIGHTER_HEAT, 1f, 1f, FIGHTER_GREEN, FIGHTER_BLUE);
        smoke(x, y, driftX, driftY, 0.15f, size, pace, 1, 1f, SHIP_SMOKE);
        embers(x, y, driftX, driftY, 0f, size * 1.4f, pace, 1);
        streaks(light, x, y, driftX, driftY, size * 1.4f, pace, 1);
    }

    /**
     * A missile is shot down: a small sister of the pop above, in the colour the game has for it. It drifts on a little, while the
     * game's own puff stands still.
     *
     * @param speedX of the missile
     * @param size   width of the game's puff
     */
    public void missile(float x, float y, float speedX, float speedY, float size, float red, float green, float blue) {
        float driftX = MISSILE_DRIFT * speedX, driftY = MISSILE_DRIFT * speedY, pace = 0.42f;
        Tint tint = burning(red, green, blue);
        light(FxTiles.FLASH, x, y, driftX, driftY, size * 1.7f, 1f, 0.13f, tint.red, tint.green, tint.blue);
        light(FxTiles.GLOW, x, y, driftX, driftY, size * 2.3f, 0.5f, 0.6f, tint.endRed, tint.endGreen, tint.endBlue);
        ball(x, y, driftX, driftY, size * 2.2f, pace, count(3, room()), MISSILE_HEAT, 1f, tint.endRed, tint.endGreen, tint.endBlue);
        smoke(x, y, driftX, driftY, 0.12f, size * 1.2f, pace, 1, 0.8f, new Tint(0.28f + 0.5f * tint.endRed, 0.28f + 0.45f * tint.endGreen,
                0.28f + 0.3f * tint.endBlue, 0.30f, 0.28f, 0.28f)); // still lit by the fire at first
        sparks(x, y, driftX, driftY, size, tint);
    }

    /** A decoy flare is shot down. It has no warhead, so there is no fire: only gas that glows, as soft as the game's puff, and sparks. */
    public void flare(float x, float y, float speedX, float speedY, float size, float red, float green, float blue) {
        float driftX = MISSILE_DRIFT * speedX, driftY = MISSILE_DRIFT * speedY, slowdown = 4f;
        Tint tint = burning(red, green, blue);
        light(FxTiles.GLOW, x, y, driftX, driftY, size * 1.9f, 0.75f, 0.45f, tint.endRed, tint.endGreen, tint.endBlue);
        for (int i = count(3, room()); i > 0; i--) {
            int p = smoke.add(FxTiles.smoke(random), x + size * between(-0.15f, 0.15f), y + size * between(-0.15f, 0.15f),
                    driftX, driftY, 0f, between(0.7f, 1.0f));
            smoke.drag[p] = slowdown;
            smoke.size[p] = size * 0.94f;
            smoke.growth[p] = size * between(0.60f, 0.85f) * slowdown;
            smoke.angle[p] = between(0f, 360f);
            smoke.spin[p] = between(-20f, 20f);
            smoke.rise[p] = 0.03f;
            smoke.solid[p] = 0.1f;
            smoke.alpha[p] = Math.min(1f, 0.55f * strength);
            smoke.colour(p, tint.endRed, Math.min(1f, 1.1f * tint.endGreen), Math.min(1f, 1.5f * tint.endBlue));
            smoke.colourAtEnd(p, 0.75f * tint.endRed, 0.6f * tint.endGreen, 0.5f * tint.endBlue);
        }
        sparks(x, y, driftX, driftY, size * 1.2f, tint);
    }

    /**
     * The colours the game has for missiles are meant for soft puffs. Our fire turns white where it is hot, so it needs a deeper one.
     *
     * @return pale at the start, for things that are white-hot at first, and deep at the end
     */
    private static Tint burning(float red, float green, float blue) {
        return new Tint(0.6f + 0.4f * red, 0.6f + 0.4f * green, 0.6f + 0.4f * blue, Math.max(PALE, (float) Math.pow(red, 1.35f)),
                Math.max(PALE, (float) Math.pow(green, 1.35f)), Math.max(PALE, (float) Math.pow(blue, 1.7f)));
    }

    /** Three of them. Compared to such a small fire they are larger than those of ships, or nobody would see them. */
    private void sparks(float x, float y, float driftX, float driftY, float size, Tint tint) {
        for (int i = 0; i < 3; i++) {
            float direction = between(0f, TURN), slowdown = 5f;
            int p = light.add(FxTiles.SPARK, x, y, driftX, driftY, between(0f, 0.04f), between(0.35f, 0.75f));
            light.push(p, direction, size * between(0.5f, 1.1f) * slowdown, slowdown);
            light.angle[p] = (float) Math.toDegrees(direction);
            light.size[p] = size * between(0.28f, 0.50f);
            light.stretch[p] = 0.45f;
            light.solid[p] = 0.4f * light.life[p];
            light.alpha[p] = Math.min(1f, strength);
            paint(light, p, tint);
        }
    }

    /**
     * A wreck breaks in two.
     *
     * @param radius of the smaller piece
     */
    public void breakUp(float x, float y, float driftX, float driftY, float radius) {
        float size = radius * 3f;
        light(FxTiles.GLOW, x, y, driftX, driftY, size, 0.8f, 0.6f, 1f, 0.68f, 0.38f);
        embers(x, y, driftX, driftY, 0f, size, 0.8f, 3);
        streaks(light, x, y, driftX, driftY, size, 0.8f, 12);
        smoke(x, y, driftX, driftY, 0f, size, 0.8f, 3, 1f, SHIP_SMOKE);
    }

    /**
     * A torpedo, mine or shell goes off. The game itself draws a wide glow and many sparks, so this only adds dense fire
     * and a thin ring. The ring ends where the damage ends, and the fire stays inside it. Like the game's glow it stays where
     * it is, even if a fast torpedo caused it.
     *
     * @param radius     where the damage ends
     * @param brightness from 0 to 1, for weapons whose blasts are meant to be faint
     * @param rapid      the weapon fires several of them per second, so each has to be small
     */
    public void blast(float x, float y, float radius, float red, float green, float blue, float brightness, boolean rapid) {
        float life = Math.min(1f, 0.25f + 0.004f * radius) * (rapid ? 0.5f : 1f);
        float room = room();
        ring(x, y, 0f, 0f, radius * 1.6f, radius * RING_WIDTH, (rapid ? 0.3f : 0.6f) * Math.min(1f, 175f / radius) * brightness,
                life * 0.6f, (1f + red) / 2f, (1f + green) / 2f, (1f + blue) / 2f);
        int puffs = Math.min(12, 3 + Math.round(radius / 20f));
        ball(x, y, 0f, 0f, radius * 2.3f, life * 0.75f, count(rapid ? puffs / 3 : puffs, room), BLAST_HEAT, brightness,
                Math.max(PALE, red), Math.max(PALE, green), Math.max(PALE, blue));
        if (!rapid) {
            smoke(x, y, 0f, 0f, 0.2f, radius * 1.6f, 0.8f * life, count(puffs / 4, room), brightness, BLAST_SMOKE);
        }
    }

    /** Even in the largest battle something of each explosion has to be seen. */
    private float room() {
        return Math.min(smoke.room(0.33f), fire.room(0.33f));
    }

    /** Puffs of fire that are thrown outward and pile up around the centre. */
    private void ball(float x, float y, float driftX, float driftY, float size, float pace, int puffs, float heat, float alpha,
                      float red, float green, float blue) {
        for (int i = 0; i < puffs; i++) {
            float direction = TURN * (i + random.nextFloat()) / puffs;
            float reach = i < 2 ? 0.04f * size : between(0.12f, 0.27f) * Math.min(1f, puffs / 6f) * size;
            int p = fire.add(FxTiles.fire(random.nextInt(FxTiles.FIRE_PUFFS)), x, y, driftX, driftY, between(0f, 0.07f), pace * between(1.3f, 2.3f));
            float slowdown = 5.4f / pace;
            fire.push(p, direction, reach * slowdown, slowdown);
            fire.size[p] = size * between(0.10f, 0.16f);
            fire.growth[p] = size * between(0.18f, 0.30f) * slowdown;
            fire.angle[p] = between(0f, 360f);
            fire.spin[p] = between(-40f, 40f);
            fire.rise[p] = 0.03f;
            fire.solid[p] = fire.life[p] * 0.7f;
            // Weak fire has to be colder instead of more transparent, or it turns into grey fog
            fire.heat[p] = heat * between(0.95f, 1.25f) * (0.4f + 0.6f * strength);
            fire.alpha[p] = 0.95f * alpha;
            fire.colour(p, red, green, blue);
        }
    }

    private void smoke(float x, float y, float driftX, float driftY, float delay, float size, float pace, int puffs, float alpha,
                       Tint tint) {
        for (int i = 0; i < puffs; i++) {
            float direction = TURN * (i + random.nextFloat()) / puffs;
            int p = smoke.add(FxTiles.smoke(random), x, y, driftX, driftY,
                    delay + between(0f, 0.25f) * pace, pace * between(2.6f, 3.9f));
            float slowdown = 1.6f / pace;
            float reach = between(0.14f, 0.32f) * Math.min(1f, puffs / 3f); // a single one belongs in the centre
            smoke.push(p, direction, reach * size * slowdown, slowdown);
            smoke.size[p] = size * between(0.20f, 0.30f);
            smoke.growth[p] = size * between(0.16f, 0.26f) * slowdown;
            smoke.angle[p] = between(0f, 360f);
            smoke.spin[p] = between(-14f, 14f);
            smoke.rise[p] = 0.5f * pace;
            smoke.solid[p] = smoke.life[p] * 0.6f;
            smoke.alpha[p] = between(0.37f, 0.50f) * strength * alpha;
            paint(smoke, p, tint);
        }
    }

    /** Handfuls of small bits that drift and glitter. */
    private void embers(float x, float y, float driftX, float driftY, float delay, float size, float pace, int handfuls) {
        for (int i = 0; i < handfuls; i++) {
            float direction = between(0f, TURN), slowdown = 1.5f / pace, reach = between(0.05f, 0.35f);
            int p = light.add(FxTiles.EMBERS, x, y, driftX, driftY, delay + between(0f, 0.08f), pace * between(2.0f, 3.6f));
            light.push(p, direction, reach * size * slowdown, slowdown);
            light.solid[p] = light.life[p] * 0.4f;
            light.angle[p] = between(0f, 360f);
            light.spin[p] = between(-25f, 25f);
            light.size[p] = size * between(0.08f, 0.16f);
            light.growth[p] = size * between(0.25f, 0.55f) * slowdown;
            light.flicker[p] = 0.45f;
            light.alpha[p] = Math.min(1f, 0.8f * strength);
            paint(light, p, EMBERS);
        }
    }

    /** Sparks that shoot outward. */
    private void streaks(FxPool pool, float x, float y, float driftX, float driftY, float size, float pace, int count) {
        for (int i = 0; i < count; i++) {
            float direction = between(0f, TURN), slowdown = 2.6f / pace, reach = between(0.35f, 0.75f);
            int p = pool.add(FxTiles.SPARK, x, y, driftX, driftY, between(0f, 0.08f), pace * between(0.5f, 1.1f));
            pool.push(p, direction, reach * size * slowdown, slowdown);
            pool.solid[p] = pool.life[p] * 0.4f;
            pool.angle[p] = (float) Math.toDegrees(direction);
            pool.size[p] = size * between(0.07f, 0.12f);
            pool.stretch[p] = 0.5f;
            pool.alpha[p] = Math.min(1f, strength);
            paint(pool, p, STREAKS);
        }
    }

    static void paint(FxPool pool, int p, Tint tint) {
        pool.colour(p, tint.red, tint.green, tint.blue);
        pool.colourAtEnd(p, tint.endRed, tint.endGreen, tint.endBlue);
    }

    /**
     * One picture that rises, holds and fades. If the strength is above 1, it lasts longer, because it can't get brighter.
     *
     * @param rise in seconds
     * @param hold share of its life that it stays at full strength
     */
    private int pulse(FxPool pool, int tile, float x, float y, float driftX, float driftY, float size, float alpha, float rise, float life,
                      float hold, Tint tint) {
        float seconds = life * (0.7f + 0.3f * strength);
        int p = light(pool, tile, x, y, driftX, driftY, size, alpha, seconds, tint.red, tint.green, tint.blue);
        pool.rise[p] = rise;
        pool.solid[p] = hold * seconds;
        paint(pool, p, tint);
        return p;
    }

    /** One picture that only fades. */
    private int light(int tile, float x, float y, float driftX, float driftY, float size, float alpha, float life, float red, float green,
                      float blue) {
        return light(light, tile, x, y, driftX, driftY, size, alpha, life, red, green, blue);
    }

    private int light(FxPool pool, int tile, float x, float y, float driftX, float driftY, float size, float alpha, float life, float red,
                      float green, float blue) {
        int p = pool.add(tile, x, y, driftX, driftY, 0f, life);
        pool.size[p] = size;
        pool.alpha[p] = Math.min(1f, alpha * strength);
        pool.angle[p] = between(0f, 360f);
        pool.colour(p, red, green, blue);
        return p;
    }

    /** @param width at the end, compared to the fireball */
    private void shockRing(float x, float y, float driftX, float driftY, float size, float pace, float width, float alpha) {
        ring(x, y, driftX, driftY, size * 0.35f, size * width, alpha, 0.58f * pace, 1f, 0.94f, 0.86f);
    }

    private void ring(float x, float y, float driftX, float driftY, float from, float to, float alpha, float life,
                      float red, float green, float blue) {
        int p = light(FxTiles.RING, x, y, driftX, driftY, from, alpha, life, red, green, blue);
        light.drag[p] = 2.2f / life;
        light.growth[p] = (to - from) / 0.89f * light.drag[p];
        light.colourAtEnd(p, red * red * red, green * green * green, blue * blue * blue); // the same, but deeper
    }

    /** For the log. */
    @Override
    public String toString() {
        return smoke.peak() + " smoke, " + fire.peak() + " fire, " + light.peak() + " light"
                + (blaze.puffs.peak() == 0 ? "" : ", " + blaze.puffs.peak() + " fire of ships, " + blaze.pieces.peak() + " pieces");
    }

    /** At least one. */
    private static int count(float full, float room) {
        return Math.max(1, Math.round(full * room));
    }

    private float between(float low, float high) {
        return low + (high - low) * random.nextFloat();
    }
}
