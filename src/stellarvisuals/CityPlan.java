package stellarvisuals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Random;

/**
 * Where a world has its cities, towns and roads. The same world always gets the same plan. Everything has a size of the colony from
 * which on it exists, so a growing colony gets more places and never moves old ones. Shared with the preview tool.
 */
public final class CityPlan {

    /** How people live on a world. */
    public enum Kind {
        /** With air: towns along coasts and on plains, roads between them. */
        OPEN,
        /** Without air, in ice or poison: tight groups of domes, short straight links. */
        SEALED,
        /** Without land: floating cities, no roads. */
        AFLOAT
    }

    /**
     *  @param x longitude, 0 to 1 from left to right in the picture
     *  @param y latitude, 0 to 1 from the first to the last line of the picture
     *  @param from size of the colony at which it appears
     *  @param rank 0 is the capital
     *  @param chance 0 to 1, decides who loses the light first
     */
    public record Town(float x, float y, float from, int rank, float chance) {}

    /** @param points x and y in turn, x may go beyond 0 to 1 */
    public record Road(float[] points, float from, float chance) {}

    /** The surface is looked at in this many fields. */
    static final int W = 256, H = 128;
    /** Largest colony with new towns. Beyond it, only the cities grow. */
    private static final int LARGEST = 8;

    private static final float[] NARROW = new float[H], HARD = new float[W * H];

    static {
        for (int i = 0; i < W * H; i++) {
            NARROW[i / W] = (float) Math.sin((i / W + 0.5) / H * Math.PI);
            HARD[i] = noise(i % W * 0.37f, i / W * 0.41f, 7);
        }
    }

    public final Kind kind;
    public final List<Town> towns = new ArrayList<>();
    /** Villages and lonely lights. */
    public final List<Town> villages = new ArrayList<>();
    public final List<Road> roads = new ArrayList<>();
    /** Width and height of the surface picture, and whether each of its pixels is dry ground. Null if everything is. */
    public final int width, height;
    public final boolean[] dry;

    private final Random random;
    private final float[] ground = new float[W * H];
    private final boolean[] water = new boolean[W * H];

    /**
     * @param seed    the same for the same world
     * @param look    of the world. If its surface has hardly any land, the cities float
     * @param surface its lines are in the order the graphics card returns them, and so are those of the light picture
     */
    public CityPlan(long seed, CityLooks.Look look, CityLights.Surface surface) {
        random = new Random(seed);
        width = surface.width();
        height = surface.height();
        byte[] rgba = surface.rgba();
        Kind kind = look.kind();
        boolean[] dry = look.wet() ? findLand(rgba, width, height) : null; // on cold and airless worlds, blue is ice or rock
        double land = survey(rgba, dry);
        if (land < 0.03) {
            kind = Kind.AFLOAT;
        }
        if (kind == Kind.AFLOAT) {
            dry = null;
            Arrays.fill(water, false);
            for (int i = 0; i < W * H; i++) {
                ground[i] = climate(i / W);
            }
        }
        this.dry = dry;
        this.kind = kind;
        settle(look.few());
        if (kind != Kind.AFLOAT) {
            connect();
        }
        spread();
    }

    // ---------------------------------------------------------------- the surface

    /** Water is bluer than the rest of the picture, snow is bright and grey. */
    private static boolean[] findLand(byte[] rgba, int width, int height) {
        int[] count = new int[513];
        for (int i = 0; i < width * height; i += 3) {
            count[(int) ((blue(rgba, i) + 1f) * 256f)]++;
        }
        int half = width * height / 6, middle = 0;
        while ((half -= count[middle]) > 0) {
            middle++;
        }
        float limit = Math.max(0.10f, Math.min(0.30f, middle / 256f - 1f + 0.5f));
        boolean[] dry = new boolean[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                // Averaged with its neighbours, or the grain of the picture would leave gaps
                int i = y * width + x, right = y * width + (x + 1) % width, below = Math.min(y + 1, height - 1) * width + x;
                float r = (red(rgba, i) + red(rgba, right) + red(rgba, below)) / 3f, g = (green(rgba, i) + green(rgba, right) + green(rgba, below)) / 3f,
                        b = (blueOf(rgba, i) + blueOf(rgba, right) + blueOf(rgba, below)) / 3f;
                float most = Math.max(1f, Math.max(r, Math.max(g, b))), least = Math.min(r, Math.min(g, b));
                boolean snow = least > 184f && (most - least) / most < 0.16f;
                dry[i] = (b - r) / most <= limit && !snow;
            }
        }
        return dry;
    }

    private static float blue(byte[] rgba, int i) {
        float r = red(rgba, i), g = green(rgba, i), b = blueOf(rgba, i);
        return (b - r) / Math.max(1f, Math.max(r, Math.max(g, b)));
    }

    private static int red(byte[] rgba, int i) {
        return rgba[i * 4] & 255;
    }

    private static int green(byte[] rgba, int i) {
        return rgba[i * 4 + 1] & 255;
    }

    private static int blueOf(byte[] rgba, int i) {
        return rgba[i * 4 + 2] & 255;
    }

    /**
     * Rates every field: near a coast is good, flat is better than broken ground, poles, water and lava are bad.
     * @return share of the land between the polar circles
     */
    private double survey(byte[] rgba, boolean[] dry) {
        float[] light = new float[W * H], rough = new float[W * H];
        double land = 0, all = 0;
        for (int y = 0; y < H; y++) {
            int top = y * height / H, bottom = Math.max(top + 1, (y + 1) * height / H);
            for (int x = 0; x < W; x++) {
                int left = x * width / W, right = Math.max(left + 1, (x + 1) * width / W), n = 0, solid = 0, lava = 0;
                float sum = 0;
                for (int v = top; v < bottom; v++) {
                    for (int u = left; u < right; u++) {
                        int i = v * width + u;
                        sum += red(rgba, i) + green(rgba, i) + blueOf(rgba, i);
                        solid += dry == null || dry[i] ? 1 : 0;
                        lava += red(rgba, i) > 170 && red(rgba, i) - blueOf(rgba, i) > 120 && green(rgba, i) < 120 ? 1 : 0;
                        n++;
                    }
                }
                int i = y * W + x;
                light[i] = sum / n;
                water[i] = solid < n * 0.7f;
                ground[i] = lava > n / 4 ? 0.02f : 1f;
                double area = Math.sin((y + 0.5) / H * Math.PI);
                if (Math.abs(y - H / 2) < H / 3) {
                    all += area;
                    land += water[i] ? 0 : area;
                }
            }
        }
        // How much the brightness changes around a field: craters, ridges and cracks
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                float sum = 0;
                for (int v = -2; v <= 2; v++) {
                    for (int u = -2; u <= 2; u++) {
                        sum += Math.abs(light[Math.max(0, Math.min(H - 1, y + v)) * W + (x + u + W) % W] - light[y * W + x]);
                    }
                }
                rough[y * W + x] = sum;
            }
        }
        float[] sorted = rough.clone();
        Arrays.sort(sorted);
        float[] coast = distances();
        for (int i = 0; i < W * H; i++) {
            float place = Arrays.binarySearch(sorted, rough[i]);
            float flat = 1f - 0.75f * Math.abs(place) / (W * H);
            float shore = dry == null ? 1f : 0.25f + (float) Math.exp(-coast[i] / 1.6f);
            ground[i] = water[i] ? 0f : ground[i] * flat * flat * shore * climate(i / W);
        }
        return land / all;
    }

    /** @return from 1 at the equator to 0 at the poles, times how narrow the fields are there */
    private static float climate(int y) {
        double latitude = Math.abs((y + 0.5) / H - 0.5) * 180;
        double warm = Math.max(0, Math.min(1, (68 - latitude) / 22));
        return (float) (warm * warm * (3 - 2 * warm) * Math.cos(Math.toRadians(latitude)));
    }

    /** @return fields to the next water */
    private float[] distances() {
        float[] far = new float[W * H];
        for (int i = 0; i < far.length; i++) {
            far[i] = water[i] ? 0f : 99f;
        }
        for (int pass = 0; pass < 2; pass++) { // twice, because the picture goes on at its other side
            for (int y = 0; y < H; y++) {
                for (int x = 0; x < W; x++) {
                    nearer(far, x, y, -1, 0, 1f);
                    nearer(far, x, y, 0, -1, 1f);
                    nearer(far, x, y, -1, -1, 1.41f);
                    nearer(far, x, y, 1, -1, 1.41f);
                }
            }
            for (int y = H - 1; y >= 0; y--) {
                for (int x = W - 1; x >= 0; x--) {
                    nearer(far, x, y, 1, 0, 1f);
                    nearer(far, x, y, 0, 1, 1f);
                    nearer(far, x, y, 1, 1, 1.41f);
                    nearer(far, x, y, -1, 1, 1.41f);
                }
            }
        }
        return far;
    }

    private static void nearer(float[] far, int x, int y, int dx, int dy, float step) {
        if (y + dy >= 0 && y + dy < H) {
            int i = y * W + x;
            far[i] = Math.min(far[i], far[(y + dy) * W + (x + dx + W) % W] + step);
        }
    }

    // ---------------------------------------------------------------- towns

    /** @return number of towns of a colony, grows by the same factor with each size */
    private float townsAt(float size) {
        return atThree() * (float) Math.pow(factor(), size - 3);
    }

    /** @return size of the colony that has this many towns */
    private float sizeOf(int rank) {
        return rank < 1 ? 0f : 3f + (float) (Math.log((rank + 0.5) / atThree()) / Math.log(factor()));
    }

    private float atThree() {
        return kind == Kind.AFLOAT ? 5f : 4.4f;
    }

    private float factor() {
        return kind == Kind.OPEN ? 1.95f : 1.8f;
    }

    /** Towns attract each other, which makes crowded regions and empty ones. The order never depends on the size of the colony. */
    private void settle(float few) {
        int most = (int) townsAt(LARGEST);
        float[] pull = new float[W * H];
        Arrays.fill(pull, 1f);
        for (int k = 0; k < most; k++) {
            int field = draw(pull);
            if (field < 0) {
                break;
            }
            float x = (field % W + random.nextFloat()) / W, y = (field / W + random.nextFloat()) / H;
            towns.add(new Town(x, y, sizeOf(k), k, random.nextFloat()));
            float apart = kind == Kind.AFLOAT && few < 1f && k < 5 ? 38f : (kind == Kind.AFLOAT ? 5f : 1.6f) + 5f / (float) Math.sqrt(k + 1), strong = kind == Kind.AFLOAT ? 0f : 3f / (1f + 0.15f * k);
            for (int v = 0; v < H; v++) {
                double latitude = ((v + 0.5) / H - 0.5) * Math.PI, narrow = Math.cos(latitude);
                float dy = ((v + 0.5f) / H - y) * 180f;
                if (Math.abs(dy) > 45f) {
                    continue;
                }
                for (int u = 0; u < W; u++) {
                    float dx = (u + 0.5f) / W - x;
                    dx = (float) ((dx - Math.round(dx)) * 360f * narrow);
                    float far = dx * dx + dy * dy;
                    if (far < apart * apart) {
                        pull[v * W + u] = 0f;
                    } else if (far < 2000f && pull[v * W + u] > 0f) {
                        pull[v * W + u] += strong * (float) Math.exp(-far / (2 * 14f * 14f));
                    }
                }
            }
        }
    }

    private int draw(float[] pull) {
        double sum = 0;
        for (int i = 0; i < W * H; i++) {
            sum += ground[i] * pull[i];
        }
        if (sum <= 0) {
            return -1;
        }
        double goal = random.nextDouble() * sum;
        for (int i = 0; i < W * H; i++) {
            goal -= ground[i] * pull[i];
            if (goal <= 0 && ground[i] * pull[i] > 0) {
                return i;
            }
        }
        return -1;
    }

    // ---------------------------------------------------------------- roads

    /** Two towns get a road if no third one is closer to both. Worked out size by size, so that no road of a smaller colony vanishes. */
    private void connect() {
        boolean[][] linked = new boolean[towns.size()][towns.size()];
        for (int size = 3; size <= LARGEST; size++) {
            int n = Math.min(towns.size(), Math.round(townsAt(size)));
            float longest = kind == Kind.SEALED ? 9f + 1.5f * (size - 3) : 13f + 6f * (size - 3);
            float[][] far = new float[n][n];
            for (int a = 0; a < n; a++) {
                for (int b = 0; b < a; b++) {
                    far[a][b] = far[b][a] = distance(towns.get(a).x, towns.get(a).y, towns.get(b).x, towns.get(b).y);
                }
            }
            for (int a = 0; a < n; a++) {
                for (int b = 0; b < a; b++) {
                    if (linked[a][b] || far[a][b] > longest) {
                        continue;
                    }
                    boolean free = true;
                    for (int c = 0; c < n && free; c++) {
                        free = c == a || c == b || Math.max(far[a][c], far[b][c]) >= far[a][b];
                    }
                    if (free) {
                        linked[a][b] = true;
                        float[] path = path(towns.get(a), towns.get(b), far[a][b]);
                        if (path != null) {
                            roads.add(new Road(path, Math.max(Math.max(towns.get(a).from, towns.get(b).from) + 0.15f, size - 0.6f), random.nextFloat()));
                        }
                    }
                }
            }
        }
    }

    /** @return degrees between two places */
    static float distance(float x1, float y1, float x2, float y2) {
        double a = (0.5 - y1) * Math.PI, b = (0.5 - y2) * Math.PI;
        double cos = Math.sin(a) * Math.sin(b) + Math.cos(a) * Math.cos(b) * Math.cos((x1 - x2) * 2 * Math.PI);
        return (float) Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cos))));
    }

    /** The easiest way over land, over narrow water if there is no other. Links between domes are nearly straight. */
    private float[] path(Town a, Town b, float far) {
        int start = field(a.x, a.y), goal = field(b.x, b.y);
        if (kind == Kind.SEALED || start == goal) {
            float dx = b.x - a.x;
            dx -= Math.round(dx);
            return bend(new float[]{a.x, a.y, a.x + dx, b.y}, far, kind == Kind.SEALED ? 0.02f : 0.08f);
        }
        float[] cost = new float[W * H];
        int[] from = new int[W * H];
        Arrays.fill(cost, Float.MAX_VALUE);
        PriorityQueue<float[]> open = new PriorityQueue<>((p, q) -> Float.compare(p[0], q[0]));
        cost[start] = 0f;
        open.add(new float[]{0f, start, 0f});
        float limit = far / 1.4f * 6f + 12f; // a long way round is no road
        while (!open.isEmpty()) {
            float[] next = open.poll();
            int i = (int) next[1], x = i % W, y = i / W;
            if (i == goal) {
                break;
            }
            if (next[2] > cost[i]) {
                continue;
            }
            float narrow = NARROW[y];
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int v = y + dy, k = v * W + (x + dx + W) % W;
                    if (dx == 0 && dy == 0 || v < 0 || v >= H) {
                        continue;
                    }
                    float step = dy == 0 ? narrow : dx == 0 ? 1f : (float) Math.sqrt(narrow * narrow + 1f);
                    float hard = water[k] ? 9f : 1f + 1.6f * HARD[k];
                    float sum = cost[i] + step * hard;
                    if (sum < cost[k] && sum < limit) {
                        cost[k] = sum;
                        from[k] = i;
                        open.add(new float[]{sum + distance((k % W + 0.5f) / W, (v + 0.5f) / H, b.x, b.y) / 1.41f, k, sum});
                    }
                }
            }
        }
        if (cost[goal] == Float.MAX_VALUE) {
            return null;
        }
        List<Integer> way = new ArrayList<>();
        for (int i = goal; i != start; i = from[i]) {
            way.add(0, i);
        }
        float[] points = new float[way.size() * 2 + 2];
        points[0] = a.x;
        points[1] = a.y;
        for (int i = 0; i < way.size(); i++) {
            boolean last = i == way.size() - 1;
            float x = last ? b.x : (way.get(i) % W + 0.5f) / W, y = last ? b.y : (way.get(i) / W + 0.5f) / H;
            points[i * 2 + 2] = points[i * 2] + (x - points[i * 2]) - Math.round(x - points[i * 2]);
            points[i * 2 + 3] = y;
        }
        // The way runs along the fields, so its corners are cut
        for (int pass = 0; pass < 2; pass++) {
            float[] round = points.clone();
            for (int i = 2; i < points.length - 2; i++) {
                round[i] = (points[i - 2] + 2f * points[i] + points[i + 2]) / 4f;
            }
            points = round;
        }
        return bend(points, far, 0.02f);
    }

    /** Adds points in between and lets the line wander a little. */
    private float[] bend(float[] points, float length, float amount) {
        float shift = random.nextFloat() * 99f;
        List<float[]> fine = new ArrayList<>();
        int pieces = points.length / 2 - 1, steps = Math.max(2, Math.round(length / pieces / 0.7f));
        for (int i = 0; i < pieces; i++) {
            for (int s = i == 0 ? 0 : 1; s <= steps; s++) {
                float t = (float) s / steps;
                float x = points[i * 2] + (points[i * 2 + 2] - points[i * 2]) * t, y = points[i * 2 + 1] + (points[i * 2 + 3] - points[i * 2 + 1]) * t;
                float along = (i + t) / pieces, sway = (float) Math.sin(along * Math.PI) * length * amount;
                x += (noise(along * length * 0.35f, shift, 1) - 0.5f) * 2f * sway / 360f;
                y += (noise(along * length * 0.35f, shift, 2) - 0.5f) * 2f * sway / 180f;
                fine.add(new float[]{x, y});
            }
        }
        float[] all = new float[fine.size() * 2];
        for (int i = 0; i < fine.size(); i++) {
            all[i * 2] = fine.get(i)[0];
            all[i * 2 + 1] = fine.get(i)[1];
        }
        return all;
    }

    private static int field(float x, float y) {
        return Math.max(0, Math.min(H - 1, (int) (y * H))) * W + Math.floorMod((int) Math.floor(x * W), W);
    }

    // ---------------------------------------------------------------- villages

    /** Half of the small lights line up along roads, the others lie around towns or alone. */
    private void spread() {
        for (Road road : roads) {
            int n = road.points.length / 2;
            for (int i = 1; i < n - 1; i++) {
                if (random.nextFloat() < (kind == Kind.SEALED ? 0.16f : 0.42f)) {
                    float off = (float) random.nextGaussian() * 0.16f;
                    villages.add(new Town(road.points[i * 2] + off / 360f, road.points[i * 2 + 1] + off / 180f, road.from + random.nextFloat() * 1.8f, 0, random.nextFloat()));
                }
            }
        }
        float three = kind == Kind.SEALED ? 10f : 20f, factor = kind == Kind.OPEN ? 2.35f : 2f;
        int most = (int) (three * Math.pow(factor, LARGEST - 3 - 1.5));
        for (int k = 0; k < most; k++) {
            float from = 3f + (float) (Math.log((k + 0.5) / three) / Math.log(factor));
            Town near = towns.isEmpty() ? null : towns.get((int) (Math.pow(random.nextFloat(), 1.6) * Math.min(towns.size(), Math.max(1, townsAt(from)))));
            for (int attempt = 0; attempt < 6; attempt++) {
                float x, y;
                if (near != null && random.nextFloat() < 0.7f) {
                    double angle = random.nextFloat() * 2 * Math.PI, far = 0.8 - Math.log(1 - random.nextFloat() * 0.98) * (kind == Kind.SEALED ? 1.6 : 3.2);
                    y = near.y + (float) (Math.sin(angle) * far / 180);
                    x = near.x + (float) (Math.cos(angle) * far / 360 / Math.max(0.3, Math.sin(near.y * Math.PI)));
                } else {
                    x = random.nextFloat();
                    y = 0.5f + (float) (Math.asin(random.nextFloat() * 2 - 1) / Math.PI);
                }
                if (y > 0.04f && y < 0.96f && ground[field(x, y)] > random.nextFloat() * 0.35f) {
                    villages.add(new Town(x - (float) Math.floor(x), y, Math.max(from, near == null ? 0 : near.from), 0, random.nextFloat()));
                    break;
                }
            }
        }
    }

    // ---------------------------------------------------------------- noise

    /** @return smooth random values from 0 to 1 */
    static float noise(float x, float y, int layer) {
        int i = (int) Math.floor(x), j = (int) Math.floor(y);
        float u = x - i, v = y - j;
        u = u * u * (3 - 2 * u);
        v = v * v * (3 - 2 * v);
        float top = hash(i, j, layer) + (hash(i + 1, j, layer) - hash(i, j, layer)) * u;
        float low = hash(i, j + 1, layer) + (hash(i + 1, j + 1, layer) - hash(i, j + 1, layer)) * u;
        return top + (low - top) * v;
    }

    static float hash(int x, int y, int layer) {
        int h = x * 374761393 + y * 668265263 + layer * 1274126177;
        h = (h ^ h >>> 13) * 1274126177;
        return ((h ^ h >>> 16) & 0xffffff) / (float) 0x1000000;
    }
}
