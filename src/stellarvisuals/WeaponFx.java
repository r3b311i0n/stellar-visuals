package stellarvisuals;

import java.util.Random;

/**
 * What hits and muzzle flashes are made of. All sizes follow the damage of the shot. The game already draws a wide, bright
 * glow for every hit, so ours has to be seen beside it and after it. The preview uses this class too, so it must not know
 * the game.
 */
public final class WeaponFx {

    /** Units on the screen, below which an effect does with fewer particles. */
    private static final float SMALL = 20f;

    public final FxPool smoke = new FxPool(150), flashes = new FxPool(200), sparks = new FxPool(1500);
    public final ShieldArcs shields = new ShieldArcs(80);

    private final Random random;
    /** How bright everything is, and above 1 also how much there is of it. 1 is the intended look. */
    private final float strength;
    private float unitsPerPixel = 1f;

    /** What a shot does to metal. */
    public enum Kind {
        KINETIC, EXPLOSIVE, ENERGY, FRAGMENTS
    }

    /**
     * Where something happens.
     *
     * @param driftX    speed of the ship at this place, never that of the shot
     * @param direction away from the ship, in radians
     */
    public record Spot(float x, float y, float driftX, float driftY, float direction) {
    }

    public WeaponFx(Random random, float strength) {
        this.random = random;
        this.strength = strength;
    }

    public void advance(float amount) {
        smoke.advance(amount);
        flashes.advance(amount);
        sparks.advance(amount);
        shields.advance(amount);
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
        float reach = reach(damage);
        float some = Math.min(1f, reach / (SMALL * unitsPerPixel)) * brightness * Math.max(1f, strength);
        float force = (float) Math.sqrt(damage);
        float metal = hull ? 0.45f : 1f, soot = Math.min(1f, damage / 80f);
        switch (kind) {
            case KINETIC -> {
                streaks(spot, 0.32f, reach * 1.25f, 0.45f, metal * some * (2.5f + 0.24f * force), brightness);
                molten(spot, reach * 0.34f, 0.45f, soot, brightness);
            }
            case EXPLOSIVE -> {
                flash(spot, FxTiles.FLASH, reach * 1.1f, 0.13f, 0.9f * brightness, 1f, 0.84f, 0.60f);
                streaks(spot, 1.0f, reach, 0.60f, metal * some * (3f + 0.30f * force), brightness);
                molten(spot, reach * 0.42f, 0.7f, soot, brightness);
                puffs(spot, reach * 0.9f, some * damage / 100f, brightness);
            }
            case ENERGY -> {
                flash(spot, FxTiles.FLASH, reach * 0.8f, 0.12f, 0.7f * brightness, red, green, blue);
                molten(spot, reach * 0.60f, 1.3f, soot, brightness);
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
     * A shot hits a shield, and a glow spreads along its edge. No sparks: there is no metal.
     *
     * @param owner     to find the shield again, see ShieldArcs
     * @param direction from the centre of the shield to the hit, in radians
     * @param red       green, blue: colour of the shield
     */
    public void shield(Object owner, float radius, float direction, float damage, float brightness, float red, float green, float blue) {
        float force = (float) Math.sqrt(damage);
        int i = shields.add(owner, radius, direction, Math.min(1.2f * radius, 30f + 6f * force),
                Math.min(0.45f * radius, (22f + 1.7f * force) * Math.max(1f, strength)),
                Math.min(1f, (0.60f + 0.015f * force) * brightness * strength), 0.26f + 0.004f * force);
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
        for (int i = count(18f * some * flashes.room()); i > 0; i--) {
            flash(spot, FxTiles.FLASH, width * between(2.2f, 4.2f), 0.09f, between(0.3f, 0.6f) * brightness, red, green, blue);
        }
        // Many weak spots that overlap. If the beam moves they leave a glowing line
        for (int i = count(14f * some * sparks.room()); i > 0; i--) {
            molten(spot, 14f + 1.2f * width + 0.5f * force, 0.85f, 0.35f, 0.5f * brightness);
        }
        streaks(spot, 0.9f, reach, 0.5f, (hull ? 0.6f : 1f) * some * (16f + 1.3f * force), brightness);
        if (hull) {
            puffs(spot, 30f + 0.55f * reach, some * (2f + 0.12f * force), brightness);
            bits(spot, reach, some * (5f + 0.35f * force), brightness);
        }
    }

    /** How far sparks fly. */
    private static float reach(float damage) {
        return 6.5f * (float) Math.sqrt(damage);
    }

    /** Bright metal that is thrown back and cools down at once. */
    private void streaks(Spot spot, float spread, float reach, float width, float expected, float brightness) {
        for (int i = count(expected * sparks.room()); i > 0; i--) {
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
     * @param soot how likely there is a dark spot under it. Without, the glow looks pale on a bright hull
     */
    private void molten(Spot spot, float size, float seconds, float soot, float brightness) {
        // A shot is stopped at the edge of the hull, and there is nothing outside it that could glow
        float x = spot.x - 0.09f * size * (float) Math.cos(spot.direction), y = spot.y - 0.09f * size * (float) Math.sin(spot.direction);
        if (random.nextFloat() < soot * smoke.room()) {
            int p = smoke.add(FxTiles.smoke(random.nextInt(FxTiles.SMOKE_PUFFS)), x, y, spot.driftX, spot.driftY, 0f, seconds * 1.4f);
            smoke.size[p] = size * 0.55f;
            smoke.angle[p] = between(0f, 360f);
            smoke.solid[p] = 0.5f * smoke.life[p];
            smoke.alpha[p] = Math.min(1f, 0.85f * brightness * strength);
            smoke.colour(p, 0.07f, 0.05f, 0.05f);
        }
        int p = sparks.add(FxTiles.EMBER, x, y, spot.driftX, spot.driftY, 0f, seconds * between(0.85f, 1.15f));
        sparks.size[p] = size;
        sparks.growth[p] = -0.35f * size / sparks.life[p];
        sparks.solid[p] = 0.3f * sparks.life[p];
        sparks.alpha[p] = Math.min(1f, 0.9f * brightness * strength);
        sparks.colour(p, 1f, 0.62f, 0.24f);
        sparks.colourAtEnd(p, 0.95f, 0.17f, 0.02f);
    }

    private void flash(Spot spot, int tile, float size, float seconds, float alpha, float red, float green, float blue) {
        int p = flashes.add(tile, spot.x, spot.y, spot.driftX, spot.driftY, 0f, seconds);
        flashes.size[p] = size;
        flashes.angle[p] = between(0f, 360f);
        flashes.alpha[p] = Math.min(1f, alpha * strength);
        flashes.colour(p, red, green, blue);
    }

    private void puffs(Spot spot, float size, float expected, float brightness) {
        for (int i = Math.min(3, count(expected * smoke.room())); i > 0; i--) {
            float direction = spot.direction + between(-0.9f, 0.9f), slowdown = 2.6f;
            int p = smoke.add(FxTiles.smoke(random.nextInt(FxTiles.SMOKE_PUFFS)), spot.x, spot.y, spot.driftX, spot.driftY,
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
        for (int i = count(expected * sparks.room()); i > 0; i--) {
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
        return smoke.peak() + " smoke, " + flashes.peak() + " flashes, " + sparks.peak() + " sparks";
    }

    /** Rounded at random, so that many weak hits together make as much as a strong one. */
    private int count(float expected) {
        return (int) (expected + random.nextFloat());
    }

    private float between(float low, float high) {
        return low + (high - low) * random.nextFloat();
    }
}
