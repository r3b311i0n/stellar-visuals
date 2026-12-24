package stellarvisuals;

import java.awt.Color;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.dark.shaders.ShaderModPlugin;
import org.dark.shaders.util.TextureData;

/**
 * The asteroid pictures from tools/make_asteroids.py, and which of them an asteroid gets. That is always chosen from
 * a hash, never with the game's own random numbers.
 */
final class RockArt {

    /** Half the width of a picture, in mean radii of its rock. Same as EXTENT in make_asteroids.py. */
    static final float EXTENT = 1.3f;

    /** Smaller rocks use the simple pictures. The detailed ones turn into noise at that size. */
    private static final float PEBBLE_RADIUS = 8f;

    private static final String CATEGORY = "svfx_asteroids";

    enum Material {
        STONY(12, 6, 0f, new Color(150, 139, 126)),
        DARK(3, 2, 0f, new Color(96, 92, 92)),
        METAL(2, 2, RockShader.METAL_GLOSS, new Color(150, 122, 100)),
        ICE(3, 2, RockShader.ICE_GLOSS, new Color(150, 172, 190));

        final float gloss;
        final Color dust;
        private final Rock[] rocks;
        private final Rock[] pebbles;

        Material(int rocks, int pebbles, float gloss, Color dust) {
            this.gloss = gloss;
            this.dust = dust;
            this.rocks = load("rock", rocks);
            this.pebbles = load("pebble", pebbles);
        }

        private Rock[] load(String kind, int count) {
            Rock[] result = new Rock[count];
            for (int i = 0; i < count; i++) {
                result[i] = new Rock(String.format("%s_%s_%02d", kind, name().toLowerCase(java.util.Locale.ROOT), i + 1), this);
            }
            return result;
        }
    }

    /** One rock: its colour picture and the matching normal map. */
    static final class Rock {
        final Material material;
        final String path;
        final SpriteAPI colour;
        final SpriteAPI normal;
        private final String name;

        private Rock(String name, Material material) {
            this.name = name;
            this.material = material;
            this.path = Global.getSettings().getSpriteName(CATEGORY, name);
            this.colour = Global.getSettings().getSprite(CATEGORY, name);
            this.normal = Global.getSettings().getSprite(CATEGORY, name + "_n");
        }
    }

    private RockArt() {
    }

    /** Lets GraphicsLib light our rocks in combat, for example with weapon flashes. */
    static void registerWithGraphicsLib() {
        for (Material material : Material.values()) {
            for (Rock[] set : new Rock[][]{material.rocks, material.pebbles}) {
                for (Rock rock : set) {
                    ShaderModPlugin.ASTEROID_MAP.put(rock.colour.getTextureId(), "svfx_" + rock.name);
                }
            }
        }
        TextureData.readTextureDataCSV("data/lights/svfx_texture_data.csv");
    }

    static SpriteAPI dust() {
        return Global.getSettings().getSprite(CATEGORY, "dust");
    }

    /** @param radius mean radius the rock will be drawn with */
    static Rock pick(Material material, int hash, float radius) {
        Rock[] set = radius < PEBBLE_RADIUS ? material.pebbles : material.rocks;
        return set[(int) (share(hash, 1) * set.length)];
    }

    static Rock pebble(Material material, int number) {
        return material.pebbles[number % material.pebbles.length];
    }

    /** The main material of a cluster. Depends only on its ID, so it survives saving and loading. */
    static Material ofCluster(String terrainId) {
        float share = share(terrainId.hashCode(), 2);
        return share < 0.45f ? Material.STONY : share < 0.65f ? Material.DARK : share < 0.82f ? Material.METAL : Material.ICE;
    }

    /** Clusters are mostly, but not purely, made of their main material. */
    static Material inCluster(Material main, int hash) {
        return share(hash, 3) < 0.85f ? main : outsideClusters(hash);
    }

    static Material outsideClusters(int hash) {
        return share(hash, 4) < 0.9f ? Material.STONY : Material.DARK;
    }

    /** A fixed number from 0 up to, but not including, 1. Different salts give unrelated numbers for the same hash. */
    private static float share(int hash, int salt) {
        int h = (hash + salt * 0x3C6EF372) * 0x9E3779B1;
        h = (h ^ (h >>> 15)) * 0x85EBCA6B;
        return ((h ^ (h >>> 13)) >>> 8) / (float) (1 << 24);
    }
}
