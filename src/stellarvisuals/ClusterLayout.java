package stellarvisuals;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

/**
 * Where the dust and pebbles of an asteroid cluster are. The same seed and radius always give the same layout.
 * Uses nothing from the game, so tools/ShaderPreview.java can draw it too.
 */
public final class ClusterLayout {

    /** Opacity of a single puff of dust. They overlap. */
    public static final float DUST_ALPHA = 0.085f;
    public static final float PEBBLE_ALPHA = 0.85f;

    /** Position relative to the cluster's centre. Size is the width of dust, but the radius of a pebble.
     * Take the picture number modulo how many there are. */
    public record Piece(float x, float y, float size, float angle, int picture) {}

    public final float radius;
    public final List<Piece> dust = new ArrayList<>();
    public final List<Piece> pebbles = new ArrayList<>();

    public ClusterLayout(int seed, float radius) {
        this.radius = radius;
        Random random = new Random(seed * 0x9E3779B97F4A7C15L);
        float area = radius * radius;

        float scale = Math.min(1f, Math.max(0.55f, radius / 700f));
        for (int i = Math.round(Math.min(60, Math.max(18, area * 5e-5f))); i > 0; i--) {
            float size = scale * (260 + 380 * random.nextFloat());
            add(dust, random, 0, 0, (radius - 0.3f * size) * (float) Math.sqrt(random.nextFloat()), size);
        }

        // Half of the pebbles form loose groups, the rest is spread evenly.
        int count = Math.round(Math.min(800, Math.max(90, area * 9e-4f)));
        int groups = 4 + (int) (radius / 110f);
        for (int g = 0; g < groups; g++) {
            float a = angle(random);
            float d = 0.85f * radius * (float) Math.sqrt(random.nextFloat());
            float width = 40 + 90 * random.nextFloat();
            for (int i = 0; i < count / 2 / groups; i++) {
                add(pebbles, random, d * (float) Math.cos(a), d * (float) Math.sin(a),
                        width * (float) Math.abs(random.nextGaussian()), pebble(random));
            }
        }
        while (pebbles.size() < count) {
            add(pebbles, random, 0, 0, radius * (float) Math.sqrt(random.nextFloat()), pebble(random));
        }
        pebbles.sort(Comparator.comparingInt(Piece::picture)); // same pictures together, which draws faster
    }

    private static float pebble(Random random) {
        return 0.9f + 2.4f * (float) Math.pow(random.nextFloat(), 2.5);
    }

    private static float angle(Random random) {
        return random.nextFloat() * 2f * (float) Math.PI;
    }

    private static void add(List<Piece> list, Random random, float x, float y, float distance, float size) {
        float a = angle(random);
        list.add(new Piece(x + distance * (float) Math.cos(a), y + distance * (float) Math.sin(a), size,
                360f * random.nextFloat(), random.nextInt(12)));
    }
}
