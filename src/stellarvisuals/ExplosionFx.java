package stellarvisuals;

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
     */
    private record Shape(float axis, float squeeze, float lopsided) {

        float reach(float direction) {
            if (this == ROUND) {
                return 1f;
            }
            float cos = (float) Math.cos(direction - axis), sin = (float) Math.sin(direction - axis);
            return (1f + lopsided * cos) / (float) Math.sqrt(cos * cos * squeeze + sin * sin / squeeze);
        }
    }

    private static final Shape ROUND = new Shape(0f, 1f, 0f);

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

    /** Width of the picture of a ring with radius 1, see make_effects.py. */
    private static final float RING_WIDTH = 2.39f;

    private static final float TURN = 2f * (float) Math.PI;

    public final FxPool smoke, fire, light;

    /** Colours need a little of everything, or they can't turn white where the fire is hot. */
    private static final float PALE = 0.04f;

    private final Random random;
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
     * @param size       width of the fireball the game would draw
     * @param bright     with the white core and the wide light. Not for wrecks, and not for the modules of a station: they go
     *                   up together, and their light would add up to a white screen
     * @param flare      with a thin line across, as the game has it for destroyers and larger
     */
    public void ship(float x, float y, float driftX, float driftY, float facing, float halfLength, float halfWidth, float size,
                     boolean bright, boolean flare) {
        float pace = 0.28f + 0.023f * (float) Math.sqrt(size); // large explosions take longer
        float room = room();

        if (bright) {
            // One quick rise and one long fall, so that it doesn't flicker
            pulse(FxTiles.FLASH, x, y, driftX, driftY, 0f, size * 1.6f, 1f, 0.04f, 0.42f * pace, 0.15f, CORE);
            pulse(FxTiles.GLOW, x, y, driftX, driftY, 0f, size * 1.4f, 0.80f, 0.04f, 0.75f * pace, 0.15f, CORE);
            pulse(FxTiles.HALO, x, y, driftX, driftY, 0f, size * 3.4f, 0.80f, 0.04f, 1.8f * pace, 0.1f, WIDE);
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
                    1f, 1f, SHIP_GREEN, SHIP_BLUE, 1f, ROUND);
            smoke(atX, atY, driftX, driftY, delay + 0.49f * pace, part * 1.2f, pace * 0.9f, 1, 1f, SHIP_SMOKE, ROUND);
            embers(atX, atY, driftX, driftY, delay, part * 1.3f, pace * 0.9f, 1, 0);
        }
        if (flare) {
            // Belongs to the white flash and goes with it. Over the fire alone it looks out of place
            int p = pulse(FxTiles.FLARE, x, y, driftX, driftY, 0f, size * 3.2f, 0.9f, 0.04f, 0.5f * pace, 0.1f, CORE);
            light.angle[p] = 0f; // always level, like a line in a camera
            light.stretch[p] = 0.22f;
        }
    }

    /**
     * The fire and smoke of a ship. All about its shape is left to chance, so no two ships go up alike: in how many parts, where
     * and when each of them goes up, how it is drawn out, how fine its fire is, and how many tongues shoot out. That is only
     * decided once, and the number of puffs stays about the same, so it costs nothing.
     */
    private void body(float x, float y, float driftX, float driftY, float size, float pace, float room) {
        float luck = random.nextFloat();
        int parts = luck < 0.45f ? 1 : luck < 0.85f ? 2 : 3;
        float[] share = new float[parts], atX = new float[parts], atY = new float[parts];
        float sum = 0f;
        for (int i = 0; i < parts; i++) {
            sum += share[i] = between(0.4f, 1f);
        }
        float axis = between(0f, TURN), apart = between(0.14f, 0.32f) * size, grain = between(0.75f, 1.3f);
        for (int i = 0; i < parts; i++) {
            share[i] /= sum;
            float direction = axis + TURN * (i + between(-0.15f, 0.15f)) / parts;
            atX[i] = x + (1f - share[i]) * apart * (float) Math.cos(direction); // the largest stays closest to the ship
            atY[i] = y + (1f - share[i]) * apart * (float) Math.sin(direction);
            float delay = i == 0 ? 0f : between(0f, 0.22f), width = size * (float) Math.sqrt(share[i]);
            float squeeze = between(0.45f, 1f);
            Shape shape = new Shape(between(0f, TURN), squeeze, between(0f, 0.4f) * squeeze); // both at once would tear puffs off
            ball(atX[i], atY[i], driftX, driftY, delay, width, pace, LASTING, count(14f * share[i] / grain, room), SHIP_HEAT,
                    1f, 1f, SHIP_GREEN, SHIP_BLUE, grain, shape);
            smoke(atX[i], atY[i], driftX, driftY, delay + 0.42f * pace, width, pace, count(9f * share[i], room), 1f, SHIP_SMOKE, shape);
        }
        float direction = between(0f, TURN);
        for (int i = (int) (5f * random.nextFloat() * random.nextFloat()); i > 0; i--) { // up to four, but often none
            int from = random.nextInt(parts);
            tongue(atX[from], atY[from], driftX, driftY, size * between(0.75f, 1.05f), pace, direction, between(0.6f, 1.25f),
                    count(2f + random.nextInt(3), room));
            direction += between(0.6f, 2.6f); // never evenly spread, or it looks like a star
        }
    }

    /** Shoots out of the ball and gets thinner towards its end. */
    private void tongue(float x, float y, float driftX, float driftY, float size, float pace, float direction, float length, int puffs) {
        float bend = between(-0.2f, 0.2f);
        for (int i = 0; i < puffs; i++) {
            puff(x, y, driftX, driftY, 0f, size * (0.88f - 0.14f * i), pace, LASTING, SHIP_HEAT, 1f, 1f, SHIP_GREEN, SHIP_BLUE, 1f,
                    direction + bend * i, (0.24f + 0.08f * i) * length * size);
        }
    }

    /** A quick pop. There can be many at once, so it has to do with very little. */
    public void fighter(float x, float y, float driftX, float driftY, float size) {
        float pace = 0.5f;
        light(FxTiles.FLASH, x, y, driftX, driftY, 0f, size * 1.6f, 1f, 0.16f, 1f, 0.93f, 0.80f);
        light(FxTiles.GLOW, x, y, driftX, driftY, 0f, size * 2.2f, 0.5f, 0.7f, 1f, 0.62f, 0.32f);
        ball(x, y, driftX, driftY, 0f, size * 1.65f, pace, 1f, 3, FIGHTER_HEAT, 1f, 1f, FIGHTER_GREEN, FIGHTER_BLUE, 1f, ROUND);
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
                Math.max(PALE, red), Math.max(PALE, green), Math.max(PALE, blue), 1f, ROUND);
        if (!rapid) {
            smoke(x, y, 0f, 0f, 0.2f, radius * 1.6f, 0.8f * life, count(puffs / 4, room), brightness, BLAST_SMOKE, ROUND);
        }
    }

    /** Even in the largest battle something of each explosion has to be seen. */
    private float room() {
        return Math.min(smoke.room(0.33f), fire.room(0.33f));
    }

    /** Puffs of fire that are thrown outward and pile up around the centre. */
    private void ball(float x, float y, float driftX, float driftY, float delay, float size, float pace, float lasting,
                      int puffs, float heat, float alpha, float red, float green, float blue, float grain,
                      Shape shape) {
        for (int i = 0; i < puffs; i++) {
            float direction = TURN * (i + random.nextFloat()) / puffs;
            float reach = i < 2 ? 0.04f * size : between(0.12f, 0.27f) * Math.min(1f, puffs / 6f) * size;
            puff(x, y, driftX, driftY, delay, size, pace, lasting, heat, alpha, red, green, blue, grain, direction,
                    reach * shape.reach(direction));
        }
    }

    /**
     * @param grain 1 for the usual size, less for finer fire
     * @param reach how far it flies
     */
    private void puff(float x, float y, float driftX, float driftY, float delay, float size, float pace, float lasting,
                      float heat, float alpha, float red, float green, float blue, float grain, float direction, float reach) {
        int p = fire.add(FxTiles.fire(random.nextInt(FxTiles.FIRE_PUFFS)), x, y, driftX, driftY,
                delay + between(0f, 0.07f), pace * lasting * between(1.3f, 2.3f));
        float slowdown = 5.4f / pace;
        fire.push(p, direction, reach * slowdown, slowdown);
        fire.size[p] = size * between(0.10f, 0.16f) * grain;
        fire.growth[p] = size * between(0.18f, 0.30f) * slowdown * grain;
        fire.angle[p] = between(0f, 360f);
        fire.spin[p] = between(-40f, 40f);
        fire.rise[p] = 0.03f;
        fire.solid[p] = fire.life[p] * 0.7f;
        // Weak fire has to be colder instead of more transparent, or it turns into grey fog
        fire.heat[p] = heat * between(0.95f, 1.25f) * (0.4f + 0.6f * strength);
        fire.alpha[p] = 0.95f * alpha;
        fire.colour(p, red, green, blue);
    }

    private void smoke(float x, float y, float driftX, float driftY, float delay, float size, float pace, int puffs, float alpha,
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

    private void embers(float x, float y, float driftX, float driftY, float delay, float size, float pace, int handfuls, int streaks) {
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

    private static void paint(FxPool pool, int p, Tint tint) {
        pool.colour(p, tint.red, tint.green, tint.blue);
        pool.colourAtEnd(p, tint.endRed, tint.endGreen, tint.endBlue);
    }

    /**
     * One picture that rises, holds and fades. If the strength is above 1, it lasts longer, because it can't get brighter.
     *
     * @param rise in seconds
     * @param hold share of its life that it stays at full strength
     */
    private int pulse(int tile, float x, float y, float driftX, float driftY, float delay, float size, float alpha, float rise,
                       float life, float hold, Tint tint) {
        float seconds = life * (0.7f + 0.3f * strength);
        int p = light(tile, x, y, driftX, driftY, delay, size, alpha, seconds, tint.red, tint.green, tint.blue);
        light.rise[p] = rise;
        light.solid[p] = hold * seconds;
        paint(light, p, tint);
        return p;
    }

    /** One picture that only fades. */
    private int light(int tile, float x, float y, float driftX, float driftY, float delay, float size, float alpha, float life,
                      float red, float green, float blue) {
        int p = light.add(tile, x, y, driftX, driftY, delay, life);
        light.size[p] = size;
        light.alpha[p] = Math.min(1f, alpha * strength);
        light.angle[p] = between(0f, 360f);
        light.colour(p, red, green, blue);
        return p;
    }

    private void ring(float x, float y, float driftX, float driftY, float from, float to, float alpha, float life,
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
    private static int count(float full, float room) {
        return Math.max(1, Math.round(full * room));
    }

    private float between(float low, float high) {
        return low + (high - low) * random.nextFloat();
    }
}
