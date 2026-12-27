package stellarvisuals;

import java.util.Random;

/**
 * What hits and muzzle flashes are made of. All sizes follow the damage of the shot. The game already draws a wide, bright
 * glow for every hit, which HitGlow makes smaller, so ours has to be seen beside it and after it. The preview uses this class too, so it must not know
 * the game.
 */
public final class WeaponFx {

    /** Units on the screen, below which an effect does with fewer particles. */
    private static final float SMALL = 20f;

    /** Guns that fire weak shots faster than this many seconds apart get almost nothing. */
    private static final float RAPID = 0.15f;
    private static final float WEAK = 100f;
    /** Slower guns with a long flash let gas out to the sides. */
    private static final float SLOW = 0.5f;
    private static final float LONG = 45f;

    /**
     * The game's glow at a hit gets no smaller than this radius, or single hits of machine guns could hardly be seen. The Vulcan
     * has 15, and its many hits still add up to a white spot at that size.
     */
    private static final float SMALL_GLOW = 10f;

    /** The largest wound a torpedo can leave. Only the inner third of it is bright. */
    private static final float WOUND = 200f;
    /** Width of a wound where there is hardly any hull. Smaller ones couldn't be seen. */
    private static final float NARROW = 55f;

    public final FxPool smoke = new FxPool(150), flashes = new FxPool(200), sparks = new FxPool(1200);
    /** Hot metal, and the dark spots under it. */
    public final HullSpots glow = new HullSpots(300), soot = new HullSpots(100);
    public final ShieldArcs shields = new ShieldArcs(80);

    private final Random random;
    /** How bright everything is, and above 1 also how much there is of it. 1 is the intended look. */
    private final float strength;
    private float unitsPerPixel = 1f;
    private float time = 0f;

    /** What a shot does to metal. */
    public enum Kind {
        KINETIC, EXPLOSIVE, ENERGY, FRAGMENTS
    }

    /**
     * Where something happens.
     *
     * @param driftX    speed of the ship at this place, never that of the shot
     * @param direction away from the ship, in radians
     * @param ship      whatever the caller uses to find the ship again
     * @param shipX     its centre
     * @param facing    where its bow points, in radians
     */
    public record Spot(float x, float y, float driftX, float driftY, float direction, Object ship, float shipX, float shipY, float facing) {

        /** Another place on the same ship. */
        Spot moved(float byX, float byY) {
            return new Spot(x + byX, y + byY, driftX, driftY, direction, ship, shipX, shipY, facing);
        }

        /** How far it is from the ship's centre towards the bow. */
        float forward() {
            return (x - shipX) * (float) Math.cos(facing) + (y - shipY) * (float) Math.sin(facing);
        }

        /** How far it is from the ship's centre to the left. */
        float left() {
            return (y - shipY) * (float) Math.cos(facing) - (x - shipX) * (float) Math.sin(facing);
        }
    }

    public WeaponFx(Random random, float strength) {
        this.random = random;
        this.strength = strength;
    }

    public void advance(float amount) {
        time += amount;
        smoke.advance(amount);
        flashes.advance(amount);
        sparks.advance(amount);
        glow.pool.advance(amount);
        soot.pool.advance(amount);
        shields.advance(amount);
    }

    /**
     * How large the game's own glow at a hit should be.
     *
     * @param radius in the game. The coloured part is up to three times as wide, the white one half as wide
     * @param share  how much of it should be left, up to 1
     */
    public static float gameGlow(float radius, float share) {
        return Math.max(radius * share, Math.min(radius, SMALL_GLOW));
    }

    /** The same for a shot without a size of its own: the game goes by its shape. */
    public static float usualGlow(String spawnType, float length, float width) {
        return switch (spawnType) {
            case "BALLISTIC" -> 2f * length;
            case "BALLISTIC_AS_BEAM" -> 0.5f * length;
            case "PLASMA" -> 2f * width;
            default -> 0f;
        };
    }

    /** How far the game's muzzle flash reaches. That of plasma cannons is -34 units long. */
    public static float flash(float length, float smallest, float range) {
        return Math.abs(length) + smallest + 0.5f * range;
    }

    /**
     * Seconds until a gun fires its next shot.
     *
     * @param burst shots in a burst
     * @param delay between two of them
     * @param load  until the next burst
     */
    public static float pause(float burst, float delay, float load) {
        return burst > 2f && delay > 0f ? delay : load;
    }

    /** What lies below missiles and shots. */
    public void drawSmoke(FxBatch batch, int picture) {
        batch.drawSmoke(soot.pool, picture);
        batch.drawSmoke(smoke, picture);
    }

    /** What lies above them. */
    public void drawLight(FxBatch batch, int picture) {
        batch.drawArcs(shields, picture);
        batch.drawLight(flashes, picture);
        batch.drawLight(glow.pool, picture);
        batch.drawLight(sparks, picture);
    }

    /** @param unitsPerPixel higher when the view is zoomed out. Then small effects get simpler */
    public void zoom(float unitsPerPixel) {
        this.unitsPerPixel = unitsPerPixel;
    }

    /**
     * A shot hits armour or bare hull.
     *
     * @param hull       the armour is gone here: fewer sparks, more smoke and burning bits
     * @param brightness from 0 to 1, less for shots that were already fading
     * @param red        green, blue: colour of the shot. Only energy weapons show it, metal always glows orange
     */
    public void hit(Spot spot, Kind kind, boolean hull, float damage, float brightness, float red, float green, float blue) {
        float force = (float) Math.sqrt(damage), reach = 6.5f * force; // how far sparks fly
        float some = Math.min(1f, reach / (SMALL * unitsPerPixel)) * brightness * Math.max(1f, strength);
        float metal = hull ? 0.45f : 1f, dark = Math.min(1f, damage / 80f);
        switch (kind) {
            case KINETIC -> {
                streaks(spot, 0.32f, reach * 1.25f, 0.45f, metal * some * (2.5f + 0.24f * force), brightness);
                molten(spot, reach * 0.34f, 0.45f, dark, brightness);
            }
            case EXPLOSIVE -> {
                flash(spot, reach * 1.1f, 0.13f, 0.9f * brightness, 1f, 0.84f, 0.60f);
                streaks(spot, 1.0f, reach, 0.60f, metal * some * (3f + 0.30f * force), brightness);
                molten(spot, reach * 0.42f, 0.7f, dark, brightness);
                puffs(spot, reach * 0.9f, some * damage / 100f, brightness);
            }
            case ENERGY -> {
                flash(spot, reach * 0.8f, 0.12f, 0.7f * brightness, red, green, blue);
                molten(spot, reach * 0.60f, 1.3f, dark, brightness);
                streaks(spot, 0.8f, reach * 0.85f, 0.55f, metal * some * (1.5f + 0.15f * force), brightness);
            }
            case FRAGMENTS -> streaks(spot, 1.2f, reach * 0.9f, 0.60f, metal * some * (2f + 0.12f * force), brightness);
        }
        if (hull) {
            puffs(spot, reach * 0.8f, some * damage / 70f, brightness);
            bits(spot, reach, some * (1f + 0.16f * force), brightness);
        }
    }

    /**
     * A torpedo or a bomb hits metal. Its fire is drawn elsewhere, see ExplosionFx.blast. This is what is left when that fades.
     *
     * @param damage that got through
     * @param room   how much hull there is at this place, because a wound shouldn't be larger than what it is in
     */
    public void wound(Spot spot, float damage, float room, float brightness) {
        float size = Math.min(Math.min(WOUND, Math.max(NARROW, 2.4f * room)), 3.4f * (float) Math.sqrt(damage));
        float seconds = 2.5f + 3f * size / WOUND; // the blast hides the first one
        molten(inside(spot, 0f, 0.12f * size), size, seconds, 1f, brightness);
        for (int i = 0; i < 6; i++) { // or it would be a perfect circle
            molten(inside(spot, between(-1.4f, 1.4f), between(0.08f, 0.30f) * size), size * between(0.25f, 0.55f), seconds * between(0.6f, 1f),
                    0.5f, brightness);
        }
    }

    /**
     * A place on the same ship, further from the edge.
     *
     * @param aside in radians from the way straight in
     */
    private static Spot inside(Spot spot, float aside, float distance) {
        return spot.moved(-distance * (float) Math.cos(spot.direction + aside), -distance * (float) Math.sin(spot.direction + aside));
    }

    /**
     * A shot or a beam hits a shield, and a glow spreads along its edge. No sparks: there is no metal.
     *
     * @param owner     to find the shield again, see ShieldArcs
     * @param beam      null for a shot. For a beam call this in every frame
     * @param direction from the centre of the shield to the hit, in radians
     * @param red       green, blue: colour of the shield
     */
    public void shield(Object owner, Object beam, float radius, float direction, float damage, float brightness, float red, float green, float blue) {
        float force = (float) Math.sqrt(damage), spread = 30f + 6f * force;
        if (beam != null) { // a beam lasts, so its glow swells and ebbs a little
            float wave = (float) Math.sin(8f * time + (beam.hashCode() & 7));
            spread *= 1f + 0.06f * wave;
            brightness *= 0.9f + 0.1f * wave;
        }
        // Torpedoes light up most of a small shield, and long enough to be seen after their blast
        float widest = 1.2f + Math.min(0.9f, damage / 4000f), seconds = Math.min(1.5f, 0.26f + 0.004f * force + damage / 5000f);
        int i = shields.add(owner, beam, radius, direction, Math.min(widest * radius, spread),
                Math.min(0.45f * radius, (22f + 1.7f * force) * Math.max(1f, strength)),
                Math.min(1f, (0.60f + 0.015f * force) * brightness * strength), seconds);
        // As bright as this hue can be
        float most = Math.max(0.01f, Math.max(red, Math.max(green, blue)));
        shields.red[i] = red / most;
        shields.green[i] = green / most;
        shields.blue[i] = blue / most;
    }

    /**
     * A beam burns into armour or bare hull. Call it in every frame while it does: how much appears follows the time.
     *
     * @param damage per second
     * @param width  of the beam
     */
    public void beam(Spot spot, boolean hull, float damage, float width, float brightness, float seconds, float red, float green, float blue) {
        float force = (float) Math.sqrt(damage), reach = Math.min(150f, 28f + 5f * force);
        float some = seconds * brightness * Math.max(1f, strength);
        for (int i = count(18f * some); i > 0; i--) {
            flash(spot, width * between(2.2f, 4.2f), 0.09f, between(0.3f, 0.6f) * brightness, red, green, blue);
        }
        // Many weak spots that overlap. If the beam moves they leave a glowing line
        for (int i = count(14f * some); i > 0; i--) {
            molten(spot, 14f + 1.2f * width + 0.5f * force, 0.85f, 0.35f, 0.5f * brightness);
        }
        streaks(spot, 0.9f, reach, 0.5f, (hull ? 0.6f : 1f) * some * (16f + 1.3f * force), brightness);
        if (hull) {
            puffs(spot, 30f + 0.55f * reach, some * (2f + 0.12f * force), brightness);
            bits(spot, reach, some * (5f + 0.35f * force), brightness);
        }
    }

    /**
     * A gun fires.
     *
     * @param spot      the muzzle, with the direction of the shot
     * @param flash     how far the game's own flash reaches
     * @param damage    of one shot. Some guns of medium size have the longest flash of all
     * @param pause     seconds until the next one. If a gun fires many weak shots per second, each has to be small
     * @param ballistic burns propellant, so there is smoke
     */
    public void muzzle(Spot spot, float flash, float damage, float pause, boolean ballistic, float red, float green, float blue) {
        boolean rapid = pause < RAPID && damage <= WEAK;
        float length = Math.min(flash, 26f + 1.9f * (float) Math.sqrt(damage));
        float detail = Math.min(1f, length / (SMALL * unitsPerPixel));
        if (random.nextFloat() > detail) {
            return;
        }
        float size = length * (rapid ? 1f : ballistic ? 2.3f : 1.8f) * between(0.85f, 1.15f);
        float seconds = rapid ? 0.05f : 0.11f + 0.0005f * length;
        for (int i = count(Math.max(1f, strength)); i > 0; i--) { // a second one on top is the only way to get brighter
            cone(spot, 0f, size, seconds, rapid ? 0.5f : 1f, red, green, blue);
        }
        if (rapid) {
            return;
        }
        if (ballistic) {
            if (length > LONG && pause > SLOW) { // where the game's flash doesn't cover it. No two shots look the same
                cone(spot, between(1.3f, 1.9f), length * between(0.4f, 0.9f), 0.8f * seconds, between(0.3f, 0.6f), red, green, blue);
                cone(spot, -between(1.3f, 1.9f), length * between(0.4f, 0.9f), 0.8f * seconds, between(0.3f, 0.6f), red, green, blue);
            }
            streaks(spot, 0.4f, length * 1.6f, 0.5f, detail * length / 22f, 0.9f);
            smokeTrail(spot, length, detail * Math.min(3f, length / 28f));
        } else {
            flash(spot, length * 1.2f, 0.14f, 0.8f, red, green, blue);
        }
    }

    /** @param aside in radians from the direction of the shot */
    private void cone(Spot spot, float aside, float size, float seconds, float alpha, float red, float green, float blue) {
        if (count(1f, flashes) == 0) {
            return;
        }
        float direction = spot.direction + aside, half = 0.46f * size;
        float cos = (float) Math.cos(direction), sin = (float) Math.sin(direction);
        int p = flashes.add(FxTiles.CONE, spot.x + half * cos, spot.y + half * sin, spot.driftX, spot.driftY, 0f, seconds);
        flashes.angle[p] = (float) Math.toDegrees(direction);
        flashes.size[p] = size;
        flashes.stretch[p] = random.nextBoolean() ? 1f : -1f; // the other way up looks like another picture
        flashes.solid[p] = 0.3f * seconds;
        flashes.alpha[p] = Math.min(1f, alpha * strength);
        flashes.colour(p, red, green, blue);
    }

    /** Thin smoke that the shot pulls out of the barrel. */
    private void smokeTrail(Spot spot, float length, float expected) {
        for (int i = count(expected, smoke); i > 0; i--) {
            float slowdown = 3f;
            int p = smoke.add(FxTiles.smoke(random), spot.x, spot.y, spot.driftX, spot.driftY,
                    between(0.02f, 0.08f), between(0.7f, 1.4f));
            smoke.push(p, spot.direction + between(-0.25f, 0.25f), length * between(0.2f, 0.9f) * slowdown, slowdown);
            smoke.size[p] = length * between(0.22f, 0.34f);
            smoke.growth[p] = length * between(0.35f, 0.55f) * slowdown;
            smoke.angle[p] = between(0f, 360f);
            smoke.spin[p] = between(-30f, 30f);
            smoke.rise[p] = 0.08f;
            smoke.solid[p] = 0.2f * smoke.life[p];
            smoke.alpha[p] = Math.min(1f, between(0.45f, 0.60f) * strength);
            smoke.colour(p, 0.60f, 0.56f, 0.53f);
            smoke.colourAtEnd(p, 0.36f, 0.36f, 0.37f);
        }
    }

    /** Bright metal that is thrown back and cools down at once. */
    private void streaks(Spot spot, float spread, float reach, float width, float expected, float brightness) {
        for (int i = count(expected, sparks); i > 0; i--) {
            float direction = spot.direction + spread * (random.nextFloat() + random.nextFloat() - 1f) * 1.4f;
            float speed = between(0.2f, 1f); // the fast ones are long and burn up at once
            float length = (10f + 0.42f * reach) * between(0.7f, 1f) * (0.45f + 0.55f * speed), slowdown = 6.5f;
            int p = sparks.add(FxTiles.SPARK, spot.x + 0.4f * length * (float) Math.cos(direction),
                    spot.y + 0.4f * length * (float) Math.sin(direction), spot.driftX, spot.driftY, 0f, between(0.24f, 0.38f) * (1.7f - 0.7f * speed));
            sparks.push(p, direction, reach * speed * slowdown, slowdown);
            sparks.angle[p] = (float) Math.toDegrees(direction);
            sparks.size[p] = length;
            sparks.growth[p] = -0.55f * length * slowdown; // as short as it is slow
            sparks.stretch[p] = width;
            sparks.solid[p] = 0.5f * sparks.life[p];
            sparks.alpha[p] = Math.min(1f, between(0.8f, 1f) * brightness * strength);
            sparks.colour(p, 1f, 0.90f, 0.70f);
            sparks.colourAtEnd(p, 1f, 0.36f, 0.08f);
        }
    }

    /**
     * Metal that glows for a while where it was hit.
     *
     * @param dark how likely there is a dark spot under it. Without, the glow looks pale on a bright hull
     */
    private void molten(Spot spot, float size, float seconds, float dark, float brightness) {
        Spot at = inside(spot, 0f, 0.09f * size); // a shot is stopped at the edge of the hull, and there is nothing outside it that could glow
        if (count(dark, soot.pool) > 0) {
            FxPool pool = soot.pool;
            int p = soot.add(FxTiles.smoke(random), at, between(0f, 360f),
                    Math.min(1f, 0.85f * brightness * strength), seconds * 1.4f);
            pool.size[p] = size * 0.55f;
            pool.solid[p] = 0.5f * pool.life[p];
            pool.colour(p, 0.07f, 0.05f, 0.05f);
        }
        if (count(1f, glow.pool) > 0) {
            FxPool pool = glow.pool;
            int p = glow.add(FxTiles.EMBER, at, 0f, Math.min(1f, 0.9f * brightness * strength), seconds * between(0.85f, 1.15f));
            pool.size[p] = size;
            pool.growth[p] = -0.35f * size / pool.life[p];
            pool.solid[p] = 0.3f * pool.life[p];
            pool.colour(p, 1f, 0.62f, 0.24f);
            pool.colourAtEnd(p, 0.95f, 0.17f, 0.02f);
        }
    }

    private void flash(Spot spot, float size, float seconds, float alpha, float red, float green, float blue) {
        if (count(1f, flashes) == 0) {
            return;
        }
        int p = flashes.add(FxTiles.FLASH, spot.x, spot.y, spot.driftX, spot.driftY, 0f, seconds);
        flashes.size[p] = size;
        flashes.angle[p] = between(0f, 360f);
        flashes.alpha[p] = Math.min(1f, alpha * strength);
        flashes.colour(p, red, green, blue);
    }

    private void puffs(Spot spot, float size, float expected, float brightness) {
        for (int i = Math.min(3, count(expected, smoke)); i > 0; i--) {
            float direction = spot.direction + between(-0.9f, 0.9f), slowdown = 2.6f;
            int p = smoke.add(FxTiles.smoke(random), spot.x, spot.y, spot.driftX, spot.driftY,
                    between(0f, 0.05f), between(0.7f, 1.3f));
            smoke.push(p, direction, size * between(0.10f, 0.40f) * slowdown, slowdown);
            smoke.size[p] = size * between(0.25f, 0.40f);
            smoke.growth[p] = size * between(0.35f, 0.55f) * slowdown;
            smoke.angle[p] = between(0f, 360f);
            smoke.spin[p] = between(-30f, 30f);
            smoke.rise[p] = 0.06f;
            smoke.solid[p] = 0.25f * smoke.life[p];
            smoke.alpha[p] = Math.min(1f, between(0.60f, 0.80f) * brightness * strength);
            smoke.colour(p, 0.46f, 0.27f, 0.18f); // still lit by the hit
            smoke.colourAtEnd(p, 0.16f, 0.15f, 0.16f);
        }
    }

    /** Small pieces that burn as they drift away. */
    private void bits(Spot spot, float reach, float expected, float brightness) {
        for (int i = count(expected, sparks); i > 0; i--) {
            float direction = spot.direction + between(-1.3f, 1.3f), slowdown = 2.2f;
            int p = sparks.add(FxTiles.EMBER, spot.x, spot.y, spot.driftX, spot.driftY, between(0f, 0.05f), between(0.5f, 1.3f));
            sparks.push(p, direction, reach * between(0.10f, 0.65f) * slowdown, slowdown);
            sparks.size[p] = between(5f, 9f) + 0.05f * reach;
            sparks.solid[p] = 0.4f * sparks.life[p];
            sparks.flicker[p] = 0.5f;
            sparks.alpha[p] = Math.min(1f, brightness * strength);
            sparks.colour(p, 1f, 0.60f, 0.24f);
            sparks.colourAtEnd(p, 0.85f, 0.16f, 0.03f);
        }
    }

    /** For the log. */
    @Override
    public String toString() {
        return smoke.peak() + " smoke, " + flashes.peak() + " flashes, " + sparks.peak() + " sparks, " + glow.pool.peak() + " glowing and "
                + soot.pool.peak() + " dark spots";
    }

    /** Rounded at random, so that many weak hits together make as much as a strong one. */
    private int count(float expected) {
        return (int) (expected + random.nextFloat());
    }

    /**
     * The same, but fewer the more crowded the pool is, and none if it is full: a missing puff is less noticeable than an older
     * one that suddenly vanishes.
     */
    private int count(float expected, FxPool pool) {
        return Math.min(pool.capacity - pool.alive(), count(expected * pool.room(0f)));
    }

    private float between(float low, float high) {
        return low + (high - low) * random.nextFloat();
    }
}
