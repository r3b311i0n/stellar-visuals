package stellarvisuals;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;
import java.util.WeakHashMap;

import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.util.vector.Vector2f;

/** Chips and dust that come off asteroids in combat. They are only drawn: nothing can collide with them. */
final class RockDebris {

    private static final int MAX_ROCKS = 220;
    private static final int MAX_PUFFS = 90;

    /** One chip comes off per this share of the asteroid's hit points. */
    private static final float LOSS_PER_CHIP = 0.05f;
    private static final int MAX_CHIPS = 5;
    /** Beams hit in every frame. */
    private static final float SECONDS_BETWEEN_PUFFS = 0.15f;

    /** The game's fireball hides the cloud for more than a second, so it has to stay for a while after it. */
    private static final float CLOUD_SOLID = 2.5f;
    private static final float CLOUD_LIFE = 5f;

    private static final class Bit {
        float x, y, vx, vy, angle, spin, age;
        float size;      // radius of a rock, width of a puff
        float growth;    // units per second
        float solid;     // seconds until it starts to fade
        float life;
        float alpha;
        RockArt.Rock rock; // null for dust
        Color colour;
    }

    private static final class Damage {
        float loss = 0f;
        float sincePuff = SECONDS_BETWEEN_PUFFS;
    }

    private final Random random = new Random(); // not the game's, so battles stay as they would be without us
    private final Deque<Bit> rocks = new ArrayDeque<>();
    private final Deque<Bit> puffs = new ArrayDeque<>();
    private final Map<CombatEntityAPI, Damage> damage = new WeakHashMap<>();

    /** @param loss the share of the asteroid's hit points it lost since the last frame */
    void hit(CombatEntityAPI asteroid, RockArt.Material material, Vector2f at, Vector2f velocityBefore, Vector2f velocity,
             float radius, float loss) {
        Damage d = damage.computeIfAbsent(asteroid, k -> new Damage());
        d.loss += loss;

        // The game doesn't say where a shot hit, but it pushes the asteroid away from there.
        float pushX = velocity.x - velocityBefore.x;
        float pushY = velocity.y - velocityBefore.y;
        boolean pushed = pushX * pushX + pushY * pushY > 0.01f;
        float side = pushed ? (float) Math.atan2(-pushY, -pushX) : angle();

        int chips = (int) (d.loss / LOSS_PER_CHIP);
        d.loss -= chips * LOSS_PER_CHIP;
        for (int i = Math.min(chips, MAX_CHIPS); i > 0; i--) {
            float size = Math.max(0.9f, Math.min(3.4f, radius * between(0.05f, 0.11f)));
            float solid = between(0.6f, 1.1f);
            throwRock(RockArt.pick(material, random.nextInt(), size), at, velocity, side + between(-0.8f, 0.8f),
                    radius * 0.85f, between(20f, 65f), size, solid, solid + 0.8f);
        }
        if (d.sincePuff >= SECONDS_BETWEEN_PUFFS) {
            d.sincePuff = 0f;
            float strength = Math.min(1f, 0.35f + 4f * loss);
            puff(material, at, velocity, side + between(-0.4f, 0.4f), radius * 0.8f, between(6f, 16f),
                    radius * between(0.7f, 1.1f), radius * 0.6f, 0.34f * strength, 0.2f, 1.3f);
        }
    }

    /** Only dust: larger pieces would look solid while ships fly through them, and odd when they fade away. */
    void breakUp(RockArt.Material material, Vector2f at, Vector2f velocity, float radius) {
        float size = Math.min(1f, radius / 37f); // 37 is the game's largest asteroid
        float speed = 0.5f + 0.5f * (float) Math.sqrt(size);

        for (int i = 0; i < 9; i++) {
            puff(material, at, velocity, angle(), radius * 0.5f, speed * between(6f, 22f),
                    radius * between(1.5f, 2.5f), radius * 0.55f, 0.34f, CLOUD_SOLID, CLOUD_LIFE);
        }
    }

    private void throwRock(RockArt.Rock rock, Vector2f at, Vector2f velocity, float direction, float distance, float speed,
                           float radius, float solid, float life) {
        Bit bit = bit(at, velocity, direction, distance, speed, radius, solid, life);
        bit.rock = rock;
        bit.alpha = 1f;
        bit.spin = between(-140f, 140f);
        float grey = between(0.8f, 1f);
        bit.colour = new Color(grey, grey, grey); // the game varies its asteroids in the same way
        add(rocks, bit, MAX_ROCKS);
    }

    private void puff(RockArt.Material material, Vector2f at, Vector2f velocity, float direction, float distance, float speed,
                      float width, float growth, float alpha, float solid, float life) {
        Bit bit = bit(at, velocity, direction, distance, speed, width, solid, life);
        bit.growth = growth;
        bit.alpha = alpha;
        bit.spin = between(-8f, 8f);
        bit.colour = material.dust;
        add(puffs, bit, MAX_PUFFS);
    }

    private Bit bit(Vector2f at, Vector2f velocity, float direction, float distance, float speed, float size, float solid, float life) {
        float cos = (float) Math.cos(direction);
        float sin = (float) Math.sin(direction);
        Bit bit = new Bit();
        bit.x = at.x + distance * cos;
        bit.y = at.y + distance * sin;
        bit.vx = velocity.x + speed * cos;
        bit.vy = velocity.y + speed * sin;
        bit.angle = between(0f, 360f);
        bit.size = size;
        bit.solid = solid;
        bit.life = life;
        return bit;
    }

    private static void add(Deque<Bit> bits, Bit bit, int max) {
        if (bits.size() >= max) {
            bits.removeFirst();
        }
        bits.addLast(bit);
    }

    void advance(float amount) {
        for (Damage d : damage.values()) {
            d.sincePuff += amount;
        }
        advance(rocks, amount);
        advance(puffs, amount);
    }

    private static void advance(Deque<Bit> bits, float amount) {
        for (Iterator<Bit> it = bits.iterator(); it.hasNext(); ) {
            Bit bit = it.next();
            bit.age += amount;
            if (bit.age >= bit.life) {
                it.remove();
                continue;
            }
            bit.x += bit.vx * amount;
            bit.y += bit.vy * amount;
            bit.angle += bit.spin * amount;
            bit.size += bit.growth * amount;
        }
    }

    private static float alpha(Bit bit) {
        return bit.alpha * Math.min(1f, (bit.life - bit.age) / (bit.life - bit.solid));
    }

    void renderDust(ViewportAPI viewport) {
        if (puffs.isEmpty()) {
            return;
        }
        SpriteAPI dust = RockArt.dust();
        dust.setNormalBlend();
        for (Bit bit : puffs) {
            if (viewport.isNearViewport(new Vector2f(bit.x, bit.y), bit.size)) {
                dust.setColor(bit.colour);
                dust.setAlphaMult(viewport.getAlphaMult() * alpha(bit) / (1f + 0.25f * bit.age));
                dust.setAngle(bit.angle);
                dust.setSize(bit.size, bit.size);
                dust.renderAtCenter(bit.x, bit.y);
            }
        }
    }

    void renderRocks(ViewportAPI viewport, Vector2f toLight) {
        if (rocks.isEmpty()) {
            return;
        }
        if (!ShaderLib.areShadersAllowed() || !RockShader.INSTANCE.isUsable()) {
            renderFlat(viewport);
            return;
        }
        RockShader shader = RockShader.INSTANCE;
        shader.begin(true);
        try {
            for (Bit bit : rocks) {
                if (viewport.isNearViewport(new Vector2f(bit.x, bit.y), bit.size * 2f)) {
                    shader.draw(bit.rock.colour, bit.rock.normal, bit.x, bit.y, bit.size * RockArt.EXTENT, bit.angle,
                            toLight.x, toLight.y, bit.rock.material.gloss, bit.colour, viewport.getAlphaMult() * alpha(bit));
                }
            }
        } finally {
            shader.end();
        }
    }

    private void renderFlat(ViewportAPI viewport) {
        for (Bit bit : rocks) {
            if (viewport.isNearViewport(new Vector2f(bit.x, bit.y), bit.size * 2f)) {
                SpriteAPI sprite = bit.rock.colour;
                float width = 2f * bit.size * RockArt.EXTENT;
                sprite.setNormalBlend();
                sprite.setColor(bit.colour);
                sprite.setAlphaMult(viewport.getAlphaMult() * alpha(bit));
                sprite.setAngle(bit.angle);
                sprite.setSize(width, width);
                sprite.renderAtCenter(bit.x, bit.y);
            }
        }
    }

    private float angle() {
        return between(0f, 2f * (float) Math.PI);
    }

    private float between(float low, float high) {
        return low + (high - low) * random.nextFloat();
    }
}
