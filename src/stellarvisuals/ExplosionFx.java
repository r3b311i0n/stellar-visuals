package stellarvisuals;

import java.util.Random;

/**
 * What explosions are made of, and how they change over time. All sizes follow the width of the game's own fireball.
 * The preview uses this class too, so it must not know the game.
 */
public final class ExplosionFx {

    /** Burning ships at medium heat. Hotter fire is paler, colder fire darker and more red. */
    private static final float FIRE_RED = 1f, FIRE_GREEN = 0.50f, FIRE_BLUE = 0.08f;

    /** Of blasts. They burn in front of the game's own white flash, so only colour makes them visible. Of ships it is 1. */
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
        return new ExplosionFx(random, strength, 200, 400, 320);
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
     */
    public void ship(float x, float y, float driftX, float driftY, float facing, float halfLength, float halfWidth, float size) {
        float pace = 0.28f + 0.023f * (float) Math.sqrt(size); // large explosions take longer
        float room = room();

        light(FxTiles.FLASH, x, y, driftX, driftY, 0f, size * 1.25f, 1f, 0.26f * pace, 1f, 0.93f, 0.80f);
        light(FxTiles.GLOW, x, y, driftX, driftY, 0f, size * 2.2f, 0.62f, 1.5f * pace, 1f, 0.52f, 0.20f);
        ring(x, y, driftX, driftY, size * 0.35f, size * 1.5f, 0.60f, 0.55f * pace, 1f, 0.80f, 0.58f);

        ball(x, y, driftX, driftY, 0f, size, pace, count(13, room), 1f, 1f, FIRE_RED, FIRE_GREEN, FIRE_BLUE);
        smoke(x, y, driftX, driftY, 0.30f * pace, size, pace, count(9, room), 1f);
        embers(x, y, driftX, driftY, 0f, size, pace, count(8, room), count(10, room));

        // The hull goes up in several places, one after the other
        int bursts = size < 700f ? 2 : Math.min(6, 2 + Math.round(size / 500f));
        for (int i = 0; i < bursts; i++) {
            float along = between(-0.8f, 0.8f) * halfLength, across = between(-0.7f, 0.7f) * halfWidth;
            float cos = (float) Math.cos(facing), sin = (float) Math.sin(facing);
            float atX = x + along * cos - across * sin, atY = y + along * sin + across * cos;
            float delay = 0.6f * (i + between(0.2f, 1f)) / bursts;
            float part = size * between(0.38f, 0.55f);
            light(FxTiles.FLASH, atX, atY, driftX, driftY, delay, part * 1.1f, 0.9f, 0.20f * pace, 1f, 0.90f, 0.72f);
            ball(atX, atY, driftX, driftY, delay, part, pace * 0.85f, count(4, room), 0.95f, 1f,
                    FIRE_RED, FIRE_GREEN, FIRE_BLUE);
            smoke(atX, atY, driftX, driftY, delay + 0.35f * pace, part * 1.2f, pace * 0.9f, 1, 1f);
            embers(atX, atY, driftX, driftY, delay, part * 1.3f, pace * 0.9f, 1, 0);
        }
    }

    /** A quick pop. There can be many at once, so it has to do with very little. */
    public void fighter(float x, float y, float driftX, float driftY, float size) {
        float pace = 0.5f;
        light(FxTiles.FLASH, x, y, driftX, driftY, 0f, size * 1.6f, 1f, 0.16f, 1f, 0.93f, 0.80f);
        light(FxTiles.GLOW, x, y, driftX, driftY, 0f, size * 2.2f, 0.5f, 0.7f, 1f, 0.52f, 0.20f);
        ball(x, y, driftX, driftY, 0f, size * 1.65f, pace, 3, 1f, 1f, FIRE_RED, FIRE_GREEN, FIRE_BLUE);
        smoke(x, y, driftX, driftY, 0.15f, size, pace, 1, 1f);
        embers(x, y, driftX, driftY, 0f, size * 1.4f, pace, 1, 1);
    }

    /**
     * A wreck breaks in two.
     *
     * @param radius of the smaller piece
     */
    public void breakUp(float x, float y, float driftX, float driftY, float radius) {
        float size = radius * 3f;
        light(FxTiles.GLOW, x, y, driftX, driftY, 0f, size, 0.8f, 0.6f, 1f, 0.55f, 0.22f);
        embers(x, y, driftX, driftY, 0f, size, 0.8f, 3, 12);
        smoke(x, y, driftX, driftY, 0f, size, 0.8f, 3, 1f);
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
        ball(x, y, 0f, 0f, 0f, radius * 2.3f, life * 0.75f, count(rapid ? puffs / 3 : puffs, room), BLAST_HEAT, brightness,
                Math.max(PALE, red), Math.max(PALE, green), Math.max(PALE, blue));
        if (!rapid) {
            smoke(x, y, 0f, 0f, 0.2f, radius * 1.6f, 0.8f * life, count(puffs / 4, room), brightness);
        }
    }

    /** Even in the largest battle something of each explosion has to be seen. */
    private float room() {
        return Math.min(smoke.room(0.33f), fire.room(0.33f));
    }

    /** Puffs of fire that are thrown outward and pile up around the centre. */
    private void ball(float x, float y, float driftX, float driftY, float delay, float size, float pace, int puffs, float heat,
                      float alpha, float red, float green, float blue) {
        for (int i = 0; i < puffs; i++) {
            float direction = TURN * (i + random.nextFloat()) / puffs;
            float reach = i < 2 ? 0.04f * size : between(0.12f, 0.27f) * Math.min(1f, puffs / 6f) * size;
            int p = fire.add(FxTiles.fire(random.nextInt(FxTiles.FIRE_PUFFS)), x, y, driftX, driftY,
                    delay + between(0f, 0.07f), pace * between(1.3f, 2.3f));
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

    private void smoke(float x, float y, float driftX, float driftY, float delay, float size, float pace, int puffs, float alpha) {
        for (int i = 0; i < puffs; i++) {
            float direction = TURN * (i + random.nextFloat()) / puffs;
            int p = smoke.add(FxTiles.smoke(random.nextInt(FxTiles.SMOKE_PUFFS)), x, y, driftX, driftY,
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
            // Still lit by the fire at first
            smoke.colour(p, 0.85f, 0.42f, 0.20f);
            smoke.colourAtEnd(p, 0.30f, 0.28f, 0.28f);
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
                light.colour(p, 1f, 0.82f, 0.50f);
                light.colourAtEnd(p, 1f, 0.30f, 0.06f);
            } else {
                light.angle[p] = between(0f, 360f);
                light.spin[p] = between(-25f, 25f);
                light.size[p] = size * between(0.08f, 0.16f);
                light.growth[p] = size * between(0.25f, 0.55f) * slowdown;
                light.flicker[p] = 0.45f;
                light.alpha[p] = Math.min(1f, 0.8f * strength);
                light.colour(p, 1f, 0.66f, 0.30f);
                light.colourAtEnd(p, 0.95f, 0.22f, 0.04f);
            }
        }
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
    private static int count(int full, float room) {
        return Math.max(1, Math.round(full * room));
    }

    private float between(float low, float high) {
        return low + (high - low) * random.nextFloat();
    }
}
