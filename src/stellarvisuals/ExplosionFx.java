package stellarvisuals;

import java.util.List;
import java.util.Random;

/**
 * What explosions are made of, and how they change over time. All sizes follow the width of the game's own fireball.
 * The preview uses this class too, so it must not know the game.
 */
public final class ExplosionFx {

    /** A colour at the start and one at the end. */
    private record Tint(float red, float green, float blue, float endRed, float endGreen, float endBlue) {
    }

    /**
     * How far fire and smoke reach in each direction. The surface stays about the same.
     *
     * @param axis     direction in which it reaches furthest, in radians
     * @param squeeze  width divided by length
     * @param lopsided how much further it reaches forward than backward, from 0 to 1
     * @param grain    1 for puffs of the usual size, less for finer fire
     * @param awayX    how far all of it flies from the place where it went up
     */
    private record Shape(float axis, float squeeze, float lopsided, float grain, float awayX, float awayY) {

        float reach(float direction) {
            if (this == ROUND) {
                return 1f;
            }
            float cos = (float) Math.cos(direction - axis), sin = (float) Math.sin(direction - axis);
            return (1f + lopsided * cos) / (float) Math.sqrt(cos * cos * squeeze + sin * sin / squeeze);
        }
    }

    private static final Shape ROUND = new Shape(0f, 1f, 0f, 1f, 0f, 0f);

    /** Fire of ships at medium heat. Hotter fire is paler, colder fire darker and more red. */
    private static final float SHIP_HEAT = 1.33f, SHIP_GREEN = 0.64f, SHIP_BLUE = 0.20f;
    /** How much longer the fire of ships burns than that of everything else. */
    private static final float LASTING = 1.1f;
    /** Fighters have no white core, so their fire has to be hotter. */
    private static final float FIGHTER_HEAT = 1.8f, FIGHTER_GREEN = 0.62f, FIGHTER_BLUE = 0.18f;

    /** Smoke is still lit by the fire at first. */
    private static final Tint BLAST_SMOKE = new Tint(0.85f, 0.42f, 0.20f, 0.30f, 0.28f, 0.28f);
    private static final Tint SHIP_SMOKE = new Tint(0.78f, 0.56f, 0.39f, 0.30f, 0.28f, 0.28f);
    private static final Tint EMBERS = new Tint(1f, 0.80f, 0.52f, 1f, 0.42f, 0.12f);
    private static final Tint STREAKS = new Tint(1f, 0.90f, 0.70f, 1f, 0.48f, 0.16f);

    /** The white core of a ship explosion, the wide light around it, and the glow that hugs its fire. */
    private static final Tint CORE = new Tint(1f, 0.96f, 0.88f, 1f, 0.70f, 0.36f);
    private static final Tint WIDE = new Tint(1f, 0.68f, 0.36f, 1f, 0.50f, 0.18f);
    private static final Tint GLOW = new Tint(1f, 0.72f, 0.40f, 1f, 0.46f, 0.14f);

    /** Of blasts. They burn in front of the game's own white flash, so only colour makes them visible. */
    private static final float BLAST_HEAT = 0.56f;

    /** How much of a puff is thick enough to be seen as fire, from its middle, counted in its width. */
    private static final float DENSE = 0.35f;

    /**
     * The white light of larger explosions than this grows more slowly than their fire, or the capital ships of some mods would
     * turn the whole screen white. The game's own capital ships are smaller.
     */
    private static final float LARGE = 1800f;

    /**
     * How wide the game's fireballs are for ships of these lengths, fitted to 105 of its ships. Destroyers get far wider ones than
     * frigates, so there is a steep part between 115 and 140. A smooth curve made those of destroyers a fifth too small.
     */
    private static final float[] LENGTHS = {48f, 115f, 140f, 230f, 440f}, WIDTHS = {420f, 540f, 922f, 1157f, 1899f};

    /**
     * Length of the smallest frigate, destroyer and cruiser of the game, and of its largest cruiser for capital ships. A ship of
     * a class is never treated as smaller: the pictures of mechs only show their body, and those of some large ships only a part.
     */
    private static final float[] SHORTEST = {0f, 0f, 48f, 136f, 194f, 284f};

    /** The game has a thin line across for destroyers and larger. Here it fades in between these lengths of a ship. */
    private static final float FLARE_FROM = 115f, FLARE_FULL = 165f;

    /** The line across may not last longer than this, in seconds. */
    private static final float LONGEST_FLARE = 0.6f;

    /** Width of the picture of a ring with radius 1, see make_effects.py. */
    private static final float RING_WIDTH = 2.39f;

    private static final float TURN = 2f * (float) Math.PI;

    public final FxPool smoke, fire, light;

    /** Colours need a little of everything, or they can't turn white where the fire is hot. */
    private static final float PALE = 0.04f;

    private final Random random;
    /** The puffs of the ship that is just blowing up. */
    private final int[] body = new int[64];
    private int bodySize = 0;
    /** How hot fire is, and how bright or thick everything else. 1 is the intended look. */
    private final float strength;

    private ExplosionFx(Random random, float strength, int smoke, int fire, int light) {
        this.random = random;
        this.strength = strength;
        this.smoke = new FxPool(smoke);
        this.fire = new FxPool(fire);
        this.light = new FxPool(light);
    }

    public static ExplosionFx forShips(Random random, float strength) {
        return new ExplosionFx(random, strength, 200, 400, 400);
    }

    /** Separate, so that heavy fire can't push out a ship that is still exploding. */
    public static ExplosionFx forBlasts(Random random, float strength) {
        return new ExplosionFx(random, strength, 48, 160, 32);
    }

    /**
     * Width of the fireball for a ship of this length. The game takes it from the radius for collisions and the class instead, and
     * for most of its own ships this is within a few percent of that. But in mods the class says little about the size, a section as
     * long as a capital ship can be a frigate, and the radius can be anything.
     */
    public static float fireball(float length) {
        int last = LENGTHS.length - 1;
        if (length <= LENGTHS[0] || length >= LENGTHS[last]) {
            int end = length <= LENGTHS[0] ? 0 : last;
            return WIDTHS[end] * (float) Math.pow(length / LENGTHS[end], 0.81f);
        }
        int i = 1;
        while (length > LENGTHS[i]) {
            i++;
        }
        return WIDTHS[i - 1] + (WIDTHS[i] - WIDTHS[i - 1]) * (length - LENGTHS[i - 1]) / (LENGTHS[i] - LENGTHS[i - 1]);
    }

    /**
     * @param visible   as far as it can be seen
     * @param sizeClass ordinal of its HullSize
     */
    public static float length(float visible, int sizeClass) {
        return Math.max(visible, SHORTEST[sizeClass]);
    }

    public float strength() {
        return strength;
    }

    public void advance(float amount) {
        smoke.advance(amount);
        fire.advance(amount);
        light.advance(amount);
    }

    /**
     * A ship blows up.
     *
     * @param facing     direction of the bow in radians
     * @param halfLength of the hull, along that direction
     * @param size       width of the fireball
     * @param bright     with the white core, the wide light and the line across. Not for wrecks, and not for modules that go up
     *                   together with their ship: their light would add up to a white screen
     */
    public void ship(float x, float y, float driftX, float driftY, float facing, float halfLength, float halfWidth, float size,
                     boolean bright) {
        float pace = 0.28f + 0.023f * (float) Math.sqrt(size); // large explosions take longer
        float room = room();
        float glare = Math.min(size, LARGE + 0.4f * (size - LARGE));

        if (bright) {
            // One quick rise and one long fall, so that it doesn't flicker
            pulse(FxTiles.FLASH, x, y, driftX, driftY, 0f, glare * 1.6f, 1f, 0.04f, 0.42f * pace, 0.15f, CORE);
            pulse(FxTiles.GLOW, x, y, driftX, driftY, 0f, glare * 1.4f, 0.80f, 0.04f, 0.75f * pace, 0.15f, CORE);
            pulse(FxTiles.HALO, x, y, driftX, driftY, 0f, glare * 3.4f, 0.80f, 0.04f, 1.8f * pace, 0.1f, WIDE);
            // As long as the fire burns, or its edge would look cut out
            pulse(FxTiles.GLOW, x, y, driftX, driftY, 0f, size * 1.9f, 0.55f, 0.1f, 2f * pace, 0.3f, GLOW);
        } else {
            pulse(FxTiles.GLOW, x, y, driftX, driftY, 0f, size * 2.2f, 0.62f, 0.04f, 1.5f * pace, 0f, GLOW);
        }
        ring(x, y, driftX, driftY, size * 0.35f, size * (bright ? 2f : 1.5f), bright ? 0.85f : 0.60f, 0.58f * pace, 1f, 0.94f, 0.86f);

        body(x, y, driftX, driftY, size, pace, room);
        embers(x, y, driftX, driftY, 0f, size, pace, count(8, room), count(10, room));

        // The hull goes up in several places, one after the other
        int bursts = size < 700f ? 2 : Math.min(6, 2 + Math.round(size / 500f));
        for (int i = 0; i < bursts; i++) {
            float along = between(-0.8f, 0.8f) * halfLength, across = between(-0.7f, 0.7f) * halfWidth;
            float cos = (float) Math.cos(facing), sin = (float) Math.sin(facing);
            float atX = x + along * cos - across * sin, atY = y + along * sin + across * cos;
            float delay = 0.6f * (i + between(0.2f, 1f)) / bursts;
            float part = size * between(0.38f, 0.55f);
            // They swell instead of flashing: several flashes within a second would be hard on the eyes
            pulse(FxTiles.GLOW, atX, atY, driftX, driftY, delay, part * 1.3f, 0.7f, 0.08f, 0.8f * pace, 0.1f, EMBERS);
            ball(atX, atY, driftX, driftY, delay, part, pace * 0.85f, LASTING, count(4, room), 0.95f * SHIP_HEAT,
                    1f, 1f, SHIP_GREEN, SHIP_BLUE, ROUND);
            smoke(atX, atY, driftX, driftY, delay + 0.49f * pace, part * 1.2f, pace * 0.9f, 1, 1f, SHIP_SMOKE, ROUND);
            embers(atX, atY, driftX, driftY, delay, part * 1.3f, pace * 0.9f, 1, 0);
        }
        float line = bright ? (size - fireball(FLARE_FROM)) / (fireball(FLARE_FULL) - fireball(FLARE_FROM)) : 0f;
        if (line > 0f) {
            // Belongs to the white flash and goes with it. Over the fire alone it looks out of place
            int p = pulse(FxTiles.FLARE, x, y, driftX, driftY, 0f, glare * 3.2f, 0.9f * Math.min(1f, line), 0.04f, 0.5f * pace, 0.1f, CORE);
            light.angle[p] = 0f; // always level, like a line in a camera
            light.stretch[p] = 0.22f;
            light.life[p] = Math.min(light.life[p], LONGEST_FLARE);
        }
    }

    /** A ship larger than those of the game goes up, with all of its sections. See GiantFx for the parameters. */
    public void giant(float x, float y, float driftX, float driftY, float facing, float length, float width, float grandeur,
                      List<GiantFx.Section> sections) {
        GiantFx.explode(this, random, x, y, driftX, driftY, facing, length, width, grandeur, sections);
    }

    /**
     * The fire and smoke of a ship. All about its shape is left to chance, so no two ships go up alike: in how many parts, where
     * and when each of them goes up, how it is drawn out, how fine its fire is, and how many tongues shoot out. That is only
     * decided once, and the number of puffs stays about the same, so it costs nothing.
     */
    private void body(float x, float y, float driftX, float driftY, float size, float pace, float room) {
        bodySize = 0;
        float luck = random.nextFloat();
        int parts = luck < 0.45f ? 1 : luck < 0.85f ? 2 : 3;
        float[] share = new float[parts], delay = new float[parts], width = new float[parts];
        float sum = 0f;
        for (int i = 0; i < parts; i++) {
            sum += share[i] = i == 0 ? 1f : between(0.4f, 1f); // the first is the largest, and stays on the ship
        }
        Shape[] shape = new Shape[parts];
        float axis = between(0f, TURN), grain = between(0.75f, 1.3f);
        for (int i = 0; i < parts; i++) {
            share[i] /= sum;
            width[i] = size * (float) Math.sqrt(share[i]);
            // The others start on the ship too, and fly off. Fire that appears beside a small ship looks odd
            delay[i] = i == 0 ? 0f : between(0f, 0.22f);
            float direction = axis + TURN * (i + between(-0.15f, 0.15f)) / parts, away = i == 0 ? 0f : between(0.16f, 0.34f) * size;
            float squeeze = between(0.45f, 1f);
            shape[i] = new Shape(between(0f, TURN), squeeze, between(0f, 0.4f) * squeeze, grain,
                    away * (float) Math.cos(direction), away * (float) Math.sin(direction));
            ball(x, y, driftX, driftY, delay[i], width[i], pace, LASTING, count(Math.max(4f, 14f * share[i] / grain), room), SHIP_HEAT,
                    1f, 1f, SHIP_GREEN, SHIP_BLUE, shape[i]);
            smoke(x + shape[i].awayX, y + shape[i].awayY, driftX, driftY, delay[i] + 0.42f * pace, width[i], pace,
                    count(9f * share[i], room), 1f, SHIP_SMOKE, shape[i]);
        }
        float direction = between(0f, TURN);
        for (int i = (int) (5f * random.nextFloat() * random.nextFloat()); i > 0; i--) { // up to four, but often none
            int from = random.nextInt(parts);
            tongue(x, y, driftX, driftY, delay[from], size * between(0.75f, 1.05f), 0.28f * width[from], pace, direction,
                    between(0.6f, 1.25f), count(2f + random.nextInt(3), room), shape[from]);
            direction += between(0.6f, 2.6f); // never evenly spread, or it looks like a star
        }
    }

    /**
     * Shoots out of a ball of fire and gets much thinner towards its end. A long one with a thick end looks like a column.
     *
     * @param start how far from the middle of that ball it begins
     * @param shape of that ball
     */
    private void tongue(float x, float y, float driftX, float driftY, float delay, float size, float start, float pace,
                        float direction, float length, int puffs, Shape shape) {
        float bend = between(-0.2f, 0.2f);
        for (int i = 0; i < puffs; i++) {
            puff(x, y, driftX, driftY, delay, size * (0.80f - 0.19f * i), pace, LASTING, SHIP_HEAT, 1f, 1f, SHIP_GREEN, SHIP_BLUE,
                    direction + bend * i, start + 0.07f * i * length * size, shape);
        }
    }

    /** A quick pop. There can be many at once, so it has to do with very little. */
    public void fighter(float x, float y, float driftX, float driftY, float size) {
        float pace = 0.5f;
        light(FxTiles.FLASH, x, y, driftX, driftY, 0f, size * 1.6f, 1f, 0.16f, 1f, 0.93f, 0.80f);
        light(FxTiles.GLOW, x, y, driftX, driftY, 0f, size * 2.2f, 0.5f, 0.7f, 1f, 0.62f, 0.32f);
        ball(x, y, driftX, driftY, 0f, size * 1.65f, pace, 1f, 3, FIGHTER_HEAT, 1f, 1f, FIGHTER_GREEN, FIGHTER_BLUE, ROUND);
        smoke(x, y, driftX, driftY, 0.15f, size, pace, 1, 1f, SHIP_SMOKE, ROUND);
        embers(x, y, driftX, driftY, 0f, size * 1.4f, pace, 1, 1);
    }

    /**
     * A wreck breaks in two.
     *
     * @param radius of the smaller piece
     */
    public void breakUp(float x, float y, float driftX, float driftY, float radius) {
        float size = radius * 3f;
        light(FxTiles.GLOW, x, y, driftX, driftY, 0f, size, 0.8f, 0.6f, 1f, 0.68f, 0.38f);
        embers(x, y, driftX, driftY, 0f, size, 0.8f, 3, 12);
        smoke(x, y, driftX, driftY, 0f, size, 0.8f, 3, 1f, SHIP_SMOKE, ROUND);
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
        ball(x, y, 0f, 0f, 0f, radius * 2.3f, life * 0.75f, 1f, count(rapid ? puffs / 3 : puffs, room), BLAST_HEAT, brightness,
                Math.max(PALE, red), Math.max(PALE, green), Math.max(PALE, blue), ROUND);
        if (!rapid) {
            smoke(x, y, 0f, 0f, 0.2f, radius * 1.6f, 0.8f * life, count(puffs / 4, room), brightness, BLAST_SMOKE, ROUND);
        }
    }

    /** Even in the largest battle something of each explosion has to be seen. */
    float room() {
        return Math.min(smoke.room(0.33f), fire.room(0.33f));
    }

    /** Puffs of fire that are thrown outward and pile up around the centre. */
    void ball(float x, float y, float driftX, float driftY, float delay, float size, float pace, float lasting,
                      int puffs, float heat, float alpha, float red, float green, float blue, Shape shape) {
        for (int i = 0; i < puffs; i++) {
            float direction = TURN * (i + random.nextFloat()) / puffs;
            float reach = i < 2 ? 0.04f * size : between(0.12f, 0.27f) * Math.min(1f, puffs / 6f) * size;
            puff(x, y, driftX, driftY, delay, size, pace, lasting, heat, alpha, red, green, blue, direction,
                    reach * shape.reach(direction), shape);
        }
    }

    /**
     * @param reach how far it flies in this direction, besides what all of its shape does
     */
    void puff(float x, float y, float driftX, float driftY, float delay, float size, float pace, float lasting,
                      float heat, float alpha, float red, float green, float blue, float direction, float reach,
                      Shape shape) {
        int p = fire.add(FxTiles.fire(random.nextInt(FxTiles.FIRE_PUFFS)), x, y, driftX, driftY,
                delay + between(0f, 0.07f), pace * lasting * between(1.3f, 2.3f));
        float slowdown = 5.4f / pace;
        fire.push(p, direction, reach * slowdown, slowdown);
        fire.speedX[p] += shape.awayX * slowdown;
        fire.speedY[p] += shape.awayY * slowdown;
        fire.size[p] = size * between(0.10f, 0.16f) * shape.grain;
        fire.growth[p] = size * between(0.18f, 0.30f) * slowdown * shape.grain;
        fire.angle[p] = between(0f, 360f);
        fire.spin[p] = between(-40f, 40f);
        fire.rise[p] = 0.03f;
        fire.solid[p] = fire.life[p] * 0.7f;
        // Weak fire has to be colder instead of more transparent, or it turns into grey fog
        fire.heat[p] = heat * between(0.95f, 1.25f) * (0.4f + 0.6f * strength);
        fire.alpha[p] = 0.95f * alpha;
        fire.colour(p, red, green, blue);
        if (shape != ROUND) {
            attach(p);
        }
    }

    /** Pulls a puff closer if it would touch none of those before it. Otherwise a clump of fire hangs loose beside the ship now and then. */
    private void attach(int p) {
        float x = fire.speedX[p] / fire.drag[p], y = fire.speedY[p] / fire.drag[p]; // where it comes to rest
        float gap = Float.MAX_VALUE, towardsX = 0f, towardsY = 0f;
        for (int i = 0; i < bodySize; i++) {
            int other = body[i];
            float dx = fire.speedX[other] / fire.drag[other] - x, dy = fire.speedY[other] / fire.drag[other] - y;
            float distance = (float) Math.sqrt(dx * dx + dy * dy), between = distance - DENSE * (fullWidth(p) + fullWidth(other));
            if (between < gap) {
                gap = between;
                towardsX = dx / Math.max(1f, distance);
                towardsY = dy / Math.max(1f, distance);
            }
        }
        if (bodySize > 0 && gap > 0f) {
            fire.speedX[p] += gap * towardsX * fire.drag[p];
            fire.speedY[p] += gap * towardsY * fire.drag[p];
        }
        if (bodySize < body.length) {
            body[bodySize++] = p;
        }
    }

    private float fullWidth(int p) {
        return fire.size[p] + fire.growth[p] / fire.drag[p];
    }

    void smoke(float x, float y, float driftX, float driftY, float delay, float size, float pace, int puffs, float alpha,
                       Tint tint, Shape shape) {
        for (int i = 0; i < puffs; i++) {
            float direction = TURN * (i + random.nextFloat()) / puffs;
            int p = smoke.add(FxTiles.smoke(random.nextInt(FxTiles.SMOKE_PUFFS)), x, y, driftX, driftY,
                    delay + between(0f, 0.25f) * pace, pace * between(2.6f, 3.9f));
            float slowdown = 1.6f / pace;
            float reach = between(0.14f, 0.32f) * Math.min(1f, puffs / 3f); // a single one belongs in the centre
            smoke.push(p, direction, reach * shape.reach(direction) * size * slowdown, slowdown);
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

    void embers(float x, float y, float driftX, float driftY, float delay, float size, float pace, int handfuls, int streaks) {
        for (int i = 0; i < handfuls + streaks; i++) {
            boolean streak = i >= handfuls;
            float direction = between(0f, TURN);
            float slowdown = (streak ? 2.6f : 1.5f) / pace;
            float reach = streak ? between(0.35f, 0.75f) : between(0.05f, 0.35f);
            int p = light.add(streak ? FxTiles.SPARK : FxTiles.EMBERS, x, y, driftX, driftY, delay + between(0f, 0.08f),
                    pace * (streak ? between(0.5f, 1.1f) : between(2.0f, 3.6f)));
            light.push(p, direction, reach * size * slowdown, slowdown);
            light.solid[p] = light.life[p] * 0.4f;
            if (streak) {
                light.angle[p] = (float) Math.toDegrees(direction);
                light.size[p] = size * between(0.07f, 0.12f);
                light.stretch[p] = 0.5f;
                light.alpha[p] = Math.min(1f, strength);
                paint(light, p, STREAKS);
            } else {
                light.angle[p] = between(0f, 360f);
                light.spin[p] = between(-25f, 25f);
                light.size[p] = size * between(0.08f, 0.16f);
                light.growth[p] = size * between(0.25f, 0.55f) * slowdown;
                light.flicker[p] = 0.45f;
                light.alpha[p] = Math.min(1f, 0.8f * strength);
                paint(light, p, EMBERS);
            }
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
    int pulse(int tile, float x, float y, float driftX, float driftY, float delay, float size, float alpha, float rise,
                       float life, float hold, Tint tint) {
        float seconds = life * (0.7f + 0.3f * strength);
        int p = light(tile, x, y, driftX, driftY, delay, size, alpha, seconds, tint.red, tint.green, tint.blue);
        light.rise[p] = rise;
        light.solid[p] = hold * seconds;
        paint(light, p, tint);
        return p;
    }

    /** One picture that only fades. */
    int light(int tile, float x, float y, float driftX, float driftY, float delay, float size, float alpha, float life,
                      float red, float green, float blue) {
        int p = light.add(tile, x, y, driftX, driftY, delay, life);
        light.size[p] = size;
        light.alpha[p] = Math.min(1f, alpha * strength);
        light.angle[p] = between(0f, 360f);
        light.colour(p, red, green, blue);
        return p;
    }

    void ring(float x, float y, float driftX, float driftY, float from, float to, float alpha, float life,
                      float red, float green, float blue) {
        int p = light(FxTiles.RING, x, y, driftX, driftY, 0f, from, alpha, life, red, green, blue);
        light.drag[p] = 2.2f / life;
        light.growth[p] = (to - from) / 0.89f * light.drag[p];
        light.colourAtEnd(p, red * red * red, green * green * green, blue * blue * blue); // the same, but deeper
    }

    /** For the log. */
    @Override
    public String toString() {
        return smoke.peak() + " smoke, " + fire.peak() + " fire, " + light.peak() + " light";
    }

    /** At least one. */
    static int count(float full, float room) {
        return Math.max(1, Math.round(full * room));
    }

    float between(float low, float high) {
        return low + (high - low) * random.nextFloat();
    }
}
