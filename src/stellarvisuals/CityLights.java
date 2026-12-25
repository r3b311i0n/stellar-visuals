package stellarvisuals;

import java.awt.Color;
import java.nio.ByteBuffer;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

/**
 * Paints the lights of a CityPlan into a picture and hands it to the graphics card. Runs only when something about a colony changes.
 * Shared with the preview tool.
 */
public final class CityLights {

    /** How strong everything is, and roads compared with the rest. Changed by the preview tool only. */
    public static float strength = 1f, roads = 1f;

    /**
     * How a colony is doing.
     * @param size    3 to 10, with fractions while it grows
     * @param alive   1, falls to 0 while the lights go out
     * @param damage  0 to 1, share of the districts without light after a bombardment
     */
    public record State(float size, float alive, float damage) {}

    /** Strength of new auroras. */
    public static final float AURORA = 1.3f;
    private static final float TONE = 1.9f;
    /** Brightest value in the picture times the brightness it is drawn with. The game draws the layer twice, more would turn orange yellow. */
    private static final float PEAK = 0.56f;

    private final int width, height;
    private final float[] red, green, blue;
    private final CityPlan plan;
    private final CityLooks.Look look;
    private final State state;
    /** Of the smallest dot, in degrees: about half a pixel on the map at normal zoom, whatever the size of the planet. */
    private final float point;
    /** Cities on small worlds take up more of the ground, or nobody would see them. */
    private final float scale;

    /**
     * @param plan   null if the lights are given by another picture, see trace
     * @param radius of the planet, in units of the map
     * @param width  of the picture, twice its height
     */
    public CityLights(CityPlan plan, CityLooks.Look look, State state, float radius, int width) {
        this.plan = plan;
        this.look = look;
        this.state = state;
        this.width = width;
        height = width / 2;
        red = new float[width * height];
        green = new float[width * height];
        blue = new float[width * height];
        point = Math.max(0.17f, 30f / radius);
        scale = (float) Math.sqrt(150f / Math.max(50f, radius));
        if (plan == null) {
            return;
        }
        float reach = 1f / (float) Math.sqrt(look.few());
        for (CityPlan.Road road : plan.roads) {
            float on = lit(road.from(), road.chance());
            if (on > 0f) {
                road(road, on);
            }
        }
        for (CityPlan.Town village : plan.villages) {
            float on = lit(village.from() + (look.few() < 1f ? 2f : 0f), village.chance());
            if (on > 0f) {
                float bright = (float) Math.exp(2.2 * village.chance() - 1.5) * 0.7f;
                dot(village.x(), village.y(), point * (0.8f + 0.5f * CityPlan.hash(village.rank(), Math.round(village.x() * 9999), 5)), on * bright,
                        village.chance() > 0.6f ? look.road() : look.town(), true);
            }
        }
        for (CityPlan.Town town : plan.towns) {
            float on = lit(town.rank() == 0 ? 0f : town.from() + (1f - look.few()) * 3f, town.chance());
            if (on > 0f) {
                town(town, on, reach);
            }
        }
    }

    /** @return 0 if a place has no light, 1 if it is fully lit. New ones appear within a third of a size. */
    private float lit(float from, float chance) {
        float grown = Math.max(0f, Math.min(1f, (state.size - from) * 3f));
        float alive = Math.max(0f, Math.min(1f, (state.alive * 1.15f - chance) / 0.15f));
        float hit = chance * 7f % 1f < state.damage ? 0.04f : 1f; // another order than the one above
        return grown * alive * hit;
    }

    // ---------------------------------------------------------------- places

    private void town(CityPlan.Town town, float on, float reach) {
        float capital = 1.7f * (float) Math.pow(1.4, Math.min(state.size, 9f) - 3) * scale * reach;
        float r = Math.max(point * 1.5f, capital * (float) Math.pow(town.rank() + 1, -0.5));
        float bright = on * 1.5f * (float) Math.pow(town.rank() + 1, -0.12);
        Color main = blend(look.town(), look.other(), town.chance());
        switch (plan.kind) {
            case OPEN -> city(town, r, bright, main);
            case SEALED -> domes(town, r, bright, main);
            case AFLOAT -> rafts(town, r, bright, main);
        }
    }

    /** A dense middle, ragged suburbs with dark parks between them, and loose lights around it. */
    private void city(CityPlan.Town town, float r, float bright, Color main) {
        float grain = point * 2.7f, seed = town.chance() * 977f;
        boolean large = r > point * 2.2f;
        each(town.x(), town.y(), r * 2.4f, (i, dx, dy, far) -> {
            float land = land(i);
            if (land == 0f) {
                return;
            }
            if (!large) {
                add(i, land * bright * (float) Math.exp(-far * far / (r * r) * 2.2f), main);
                return;
            }
            float ragged = 0.35f + 0.8f * CityPlan.noise(dx / r * 1.3f + seed, dy / r * 1.3f, 11) + 0.55f * CityPlan.noise(dx / r * 3.1f, dy / r * 3.1f + seed, 14);
            float d = far / (r * ragged);
            float light = CityPlan.noise(dx / grain + seed, dy / grain, 12), park = CityPlan.noise(dx / r * 4.2f, dy / r * 4.2f + seed, 13);
            float fine = (0.06f + 4.6f * light * light * light * light) * (park > 0.66f ? 0.25f : 1f);
            add(i, land * bright * 1.1f * (float) Math.exp(-d * d * 4.5f) * (0.25f + 0.75f * fine), look.core());
            add(i, land * bright * 1.5f * (float) Math.exp(-d * 2.1f) * fine, main);
            if (look.air()) {
                add(i, bright * 0.055f * (float) Math.exp(-far / r * 1.5f), main);
            }
        });
        int key = Math.round(town.chance() * 99991), loose = large ? Math.min(70, Math.round(r / point * 2.4f)) : 0;
        for (int k = 0; k < loose; k++) {
            double angle = CityPlan.hash(key, k, 26) * 2 * Math.PI;
            float far = r * (0.7f + 1.9f * CityPlan.hash(key, k, 27) * CityPlan.hash(key, k, 28)), dim = CityPlan.hash(key, k, 29);
            dot(town.x() + (float) Math.cos(angle) * far / 360f / narrow(town.y()), town.y() + (float) Math.sin(angle) * far / 180f, point * (0.75f + 0.5f * dim),
                    bright * (0.2f + 0.95f * dim * dim), dim > 0.5f ? main : look.road(), true);
        }
    }

    /** Many domes close together, the largest in the middle, with crisp edges and dark ground between them. */
    private void domes(CityPlan.Town town, float r, float bright, Color main) {
        int n = Math.max(1, Math.min(60, Math.round(r / point * r / point * 0.55f) + (r > point * 1.6f ? 3 : 0))), key = Math.round(town.chance() * 99991);
        float[] xs = new float[n], ys = new float[n];
        for (int k = 0; k < n; k++) {
            double angle = CityPlan.hash(key, k, 21) * 2 * Math.PI;
            float far = k == 0 ? 0f : r * (0.3f + 0.95f * (float) Math.pow((double) k / n, 0.7)) * (0.7f + 0.6f * CityPlan.hash(key, k, 22));
            ys[k] = town.y() + (float) Math.sin(angle) * far / 180f;
            xs[k] = town.x() + (float) Math.cos(angle) * far / 360f / narrow(town.y());
            float dome = Math.max(point * 0.9f, r * (k == 0 ? 0.26f : 0.03f + 0.13f * CityPlan.hash(key, k, 23) * CityPlan.hash(key, k, 20)));
            boolean amber = k > 0 && CityPlan.hash(key, k, 24) > 0.88f;
            disc(xs[k], ys[k], dome, bright * (k == 0 ? 1f : 0.25f + 0.65f * CityPlan.hash(key, k, 25)), amber ? blend(main, new Color(255, 160, 70), 0.75f) : main);
            if (k > 0 && r > point * 3f) {
                int to = 0;
                for (int e = 1; e < k; e++) {
                    if (CityPlan.distance(xs[e], ys[e], xs[k], ys[k]) < CityPlan.distance(xs[to], ys[to], xs[k], ys[k])) {
                        to = e;
                    }
                }
                line(xs[to], ys[to], xs[k], ys[k], point * 0.5f, bright * 0.09f, look.road());
            }
        }
    }

    /** Floating cities: the great ones are a bright ring around a middle, the others a few platforms side by side. */
    private void rafts(CityPlan.Town town, float r, float bright, Color main) {
        int key = Math.round(town.chance() * 99991);
        if (look.few() < 1f && town.rank() < 5) {
            float ring = 2.1f * scale;
            each(town.x(), town.y(), ring * 1.5f, (i, dx, dy, far) -> {
                float band = (far - ring * 0.8f) / (ring * 0.13f), part = CityPlan.noise((float) (Math.atan2(dy, dx) + Math.PI) * 4f, key, 15);
                add(i, bright * (float) Math.exp(-band * band) * (0.1f + 0.9f * part), look.road());
                add(i, bright * 0.07f * (float) Math.exp(-far / ring * 1.2f), main);
            });
            disc(town.x(), town.y(), ring * 0.4f, bright * 1.3f, main);
            r = ring * 1.6f;
        } else {
            disc(town.x(), town.y(), Math.max(point, r * 0.3f), bright, main);
        }
        int n = Math.min(16, Math.round(r / point * 0.9f));
        for (int k = 0; k < n; k++) {
            double angle = CityPlan.hash(key, k, 21) * 2 * Math.PI;
            float far = r * (0.55f + 0.9f * CityPlan.hash(key, k, 22)), dim = CityPlan.hash(key, k, 23);
            disc(town.x() + (float) Math.cos(angle) * far / 360f / narrow(town.y()), town.y() + (float) Math.sin(angle) * far / 180f,
                    Math.max(point * 0.75f, r * 0.13f * dim), bright * (0.3f + 0.5f * dim), dim > 0.5f ? main : look.road());
        }
    }

    // ---------------------------------------------------------------- roads

    /** Bright near the towns at both ends, only here and there a light far out. */
    private void road(CityPlan.Road road, float on) {
        float[] p = road.points();
        int n = p.length / 2;
        for (int i = 0; i < n - 1; i++) {
            float end = Math.min(i, n - 2 - i), patch = CityPlan.noise(i * 0.23f, road.chance() * 999f, 42);
            float bright = 0.05f + 0.34f * (float) Math.exp(-end / 4f) + 0.28f * Math.max(0f, patch - 0.45f);
            line(p[i * 2], p[i * 2 + 1], p[i * 2 + 2], p[i * 2 + 3], point * 0.6f, on * bright * roads, look.road());
        }
    }

    /** A string of small lights of uneven brightness. */
    private void line(float x1, float y1, float x2, float y2, float size, float bright, Color color) {
        float length = CityPlan.distance(x1, y1, x2, y2), step = size * 0.9f;
        int n = Math.max(1, Math.round(length / step));
        for (int k = 0; k < n; k++) {
            float t = (k + 0.5f) / n, x = x1 + (x2 - x1) * t, y = y1 + (y2 - y1) * t;
            float uneven = CityPlan.hash(Math.round(x * 4096), Math.round(y * 2048), 41);
            dot(x, y, size, bright * (0.1f + 2.7f * uneven * uneven * uneven), color, false);
        }
    }

    // ---------------------------------------------------------------- pixels

    private interface Pixel {
        void at(int i, float dx, float dy, float far);
    }

    /** @param reach in degrees around the place */
    private void each(float x, float y, float reach, Pixel pixel) {
        int top = Math.max(0, (int) Math.floor((y - reach / 180f) * height)), bottom = Math.min(height - 1, (int) Math.ceil((y + reach / 180f) * height));
        for (int v = top; v <= bottom; v++) {
            float narrow = narrow((v + 0.5f) / height), dy = ((v + 0.5f) / height - y) * 180f;
            int half = (int) Math.ceil(Math.min(width / 2f - 1f, reach / 360f / narrow * width)), middle = (int) Math.floor(x * width);
            for (int u = middle - half; u <= middle + half; u++) {
                float dx = ((u + 0.5f) / width - x) * 360f * narrow, far = (float) Math.sqrt(dx * dx + dy * dy);
                if (far <= reach) {
                    pixel.at(v * width + Math.floorMod(u, width), dx, dy, far);
                }
            }
        }
    }

    private static float narrow(float y) {
        return Math.max(0.15f, (float) Math.sin(y * Math.PI));
    }

    /** Soft. @param ashore whether it is missing on water, otherwise it is only weaker there */
    private void dot(float x, float y, float size, float bright, Color color, boolean ashore) {
        each(x, y, size * 2.4f, (i, dx, dy, far) -> {
            float land = land(i);
            add(i, bright * (ashore ? land : 0.4f + 0.6f * land) * (float) Math.exp(-far * far / (2f * size * size) * 1.4f), color);
        });
    }

    /** With a crisp edge and a brighter middle. */
    private void disc(float x, float y, float size, float bright, Color color) {
        each(x, y, size * 1.9f, (i, dx, dy, far) -> {
            float d = far / size, edge = 1f / (1f + (float) Math.pow(d, 7));
            add(i, bright * edge * 0.6f, color);
            add(i, bright * (float) Math.exp(-d * d * 4f) * 0.75f, look.core());
        });
    }

    private float land(int i) {
        if (plan == null || plan.dry == null) {
            return 1f;
        }
        int x = (int) ((i % width + 0.5f) * plan.width / width), y = (int) ((i / width + 0.5f) * plan.height / height);
        return plan.dry[y * plan.width + x] ? 1f : 0f;
    }

    private void add(int i, float light, Color color) {
        red[i] += light * color.getRed();
        green[i] += light * color.getGreen();
        blue[i] += light * color.getBlue();
    }

    static Color blend(Color a, Color b, float share) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * share), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * share),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * share));
    }

    // ---------------------------------------------------------------- picture

    /**
     * Paints the haze or aurora of a world below its lights, looking as it does without us.
     * @param color the game draws it with
     * @param star  light of the star, which our pictures no longer depend on
     */
    public void under(Surface haze, Color color, Color star) {
        float[] tint = seen(color, star);
        for (int i = 0; i < width * height; i++) {
            float x = (i % width + 0.5f) * haze.width() / width - 0.5f + haze.width(), y = Math.max(0f, (i / width + 0.5f) * haze.height() / height - 0.5f);
            int left = (int) x, top = (int) y, right = (left + 1) % haze.width(), below = Math.min(haze.height() - 1, top + 1);
            float u = x - left, v = y - top;
            left %= haze.width();
            float r = mixed(haze, left, right, top, below, u, v, 0) * tint[0], g = mixed(haze, left, right, top, below, u, v, 1) * tint[1],
                    b = mixed(haze, left, right, top, below, u, v, 2) * tint[2], most = Math.max(r, Math.max(g, b));
            if (most > 0.002f) {
                // The tone curve comes later, so it is undone here
                float light = -(float) Math.log(1f - Math.min(0.97f, most / PEAK)) * 255f / TONE / strength / most;
                red[i] += r * light;
                green[i] += g * light;
                blue[i] += b * light;
            }
        }
    }

    private static float[] seen(Color color, Color star) {
        float[] a = color.getRGBColorComponents(null), b = star.getRGBColorComponents(null);
        float alpha = color.getAlpha() / 255f;
        return new float[] {a[0] * b[0] * alpha, a[1] * b[1] * alpha, a[2] * b[2] * alpha};
    }

    /**
     * Draws the lights of a picture of the game sharply: several small ones in place of each of its pixels.
     * @param size  the colony had when the picture was made for it
     * @param color the game draws it with
     * @param star  light of the star, which our pictures no longer depend on
     */
    public void trace(Surface lights, float size, Color color, Color star) {
        float wide = 360f / lights.width();
        float[] tint = seen(color, star);
        for (int i = 0; i < lights.width() * lights.height(); i++) {
            int x = i % lights.width(), y = i / lights.width();
            float r = part(lights, x, y, 0), g = part(lights, x, y, 1), b = part(lights, x, y, 2), most = Math.max(r, Math.max(g, b));
            // Of a smaller colony, some are dark. Neighbours belong together
            float on = lit(size + 0.2f - 6f * CityPlan.hash(x / 6, y / 6, 61), CityPlan.hash(x / 6, y / 6, 62));
            if (most < 0.08f || on == 0f) {
                continue;
            }
            Color own = new Color(r / most * tint[0], g / most * tint[1], b / most * tint[2]);
            for (int k = 0; k < 4; k++) {
                float dim = CityPlan.hash(i, k, 63), u = (x + 0.5f + 1.1f * (CityPlan.hash(i, k, 64) - 0.5f)) / lights.width(),
                        v = (y + 0.5f + 1.1f * (CityPlan.hash(i, k, 65) - 0.5f)) / lights.height();
                dot(u, v, Math.min(wide * 0.6f, point * (0.75f + 0.5f * dim)), on * most * (0.45f + 2.6f * dim * dim), own, true);
            }
        }
    }

    /**
     * Curtains of light in rings around both magnetic poles: a sharp lower edge, rays that fade upwards, and gaps. A still one, for computers
     * without shaders. The same formula as in svfx_aurora.frag.
     */
    public void aurora(Color color, float strong) {
        Color low = Aurora.low(color), high = Aurora.high(color);
        short[] table = Aurora.table();
        for (int v = 0; v < height; v++) {
            double latitude = ((v + 0.5) / height - 0.5) * Math.PI;
            if (Math.abs(latitude) < 0.55) {
                continue;
            }
            int side = latitude > 0 ? 1 : -1;
            for (int u = 0; u < width; u++) {
                double around = (u + 0.5) / width * 2 * Math.PI;
                double px = Math.cos(latitude) * Math.cos(around), py = Math.cos(latitude) * Math.sin(around), pz = Math.sin(latitude) * side;
                double qx = px * Math.cos(Aurora.LEAN) - pz * Math.sin(Aurora.LEAN), qz = px * Math.sin(Aurora.LEAN) + pz * Math.cos(Aurora.LEAN);
                float off = (float) Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, qz))));
                float way = (float) (Math.atan2(py, qx) / (2 * Math.PI) + 1) * Aurora.AROUND - 0.5f;
                for (int k = 0; k < Aurora.BANDS / 2; k++) {
                    int band = k * 2 + (side > 0 ? 1 : 0);
                    float up = Aurora.NEAREST + Aurora.SPAN * value(table, band, way, 0) - off, patch = value(table, band, way, 1);
                    if (up < -9f || up > 18f || patch <= 0f) {
                        continue;
                    }
                    float ray = 0.55f * value(table, band, way, 2) + 0.45f * value(table, band, way, 3), tall = 1.2f + 6f * ray * ray;
                    float hem = (float) Math.exp(-(up - 0.3f) * (up - 0.3f) / 0.35f), veil = up < 0 ? (float) Math.exp(-up * up * 4f) : (float) Math.exp(-up / tall);
                    float light = strong * patch * (0.55f * hem * ray + 0.62f * veil * (0.2f + ray) + 0.07f * (float) Math.exp(-Math.abs(up) / 4f));
                    add(v * width + u, light, blend(low, high, Math.min(1f, Math.max(0f, up / 7f))));
                }
            }
        }
    }

    /** From the first moment of a curtain. @param way direction from the pole, in columns of the table */
    private static float value(short[] table, int band, float way, int what) {
        int left = (int) Math.floor(way), line = band * (Aurora.MOMENTS + 1) * Aurora.AROUND;
        float share = way - left;
        float a = (table[(line + left % Aurora.AROUND) * 4 + what] & 0xffff) / 65535f, b = (table[(line + (left + 1) % Aurora.AROUND) * 4 + what] & 0xffff) / 65535f;
        return a + (b - a) * share;
    }

    private static float mixed(Surface s, int left, int right, int top, int below, float u, float v, int channel) {
        return (part(s, left, top, channel) * (1 - u) + part(s, right, top, channel) * u) * (1 - v) + (part(s, left, below, channel) * (1 - u) + part(s, right, below, channel) * u) * v;
    }

    /** Colour times opacity. */
    private static float part(Surface s, int x, int y, int channel) {
        int i = (y * s.width() + x) * 4;
        return (s.rgba()[i + channel] & 255) / 255f * (s.rgba()[i + 3] & 255) / 255f;
    }

    /** Bright places keep their colour and only turn whiter at the very end, instead of being cut off. */
    public ByteBuffer pixels(ByteBuffer data) {
        data.clear();
        float[] tint = look.tint().getRGBColorComponents(null); // comes back when the game draws it
        for (int i = 0; i < width * height; i++) {
            float most = Math.max(red[i], Math.max(green[i], blue[i])) / 255f;
            if (most < 0.001f) {
                data.putInt(0xff000000); // little-endian: opaque black
                continue;
            }
            float seen = 1f - (float) Math.exp(-most * TONE * strength), white = 0.14f * Math.max(0f, Math.min(1f, (most * strength - 0.9f) / 2.2f));
            data.put(part(red[i], most, seen, white, tint[0] * look.glow())).put(part(green[i], most, seen, white, tint[1] * look.glow())).put(part(blue[i], most, seen, white, tint[2] * look.glow())).put((byte) 255);
        }
        return data.flip();
    }

    /** @return bytes that pixels(ByteBuffer) needs */
    public static int bytes(int width) {
        return width * width * 2;
    }

    private static byte part(float light, float most, float seen, float white, float tint) {
        float share = light / most / 255f;
        return (byte) Math.min(255, Math.round(255f * PEAK * seen * (share + (1f - share) * white) / tint));
    }

    /** Puts the picture into a texture, which gets this size and smaller versions for the distance. */
    public void upload(int texture) {
        upload(texture, width, pixels(BufferUtils.createByteBuffer(bytes(width))));
    }

    /** @param width of the picture, twice its height, or 2 for a black one that needs no memory */
    static void upload(int texture, int width, ByteBuffer pixels) {
        upload(texture, width, pixels, true);
    }

    /**
     * @param pixels null to only reserve the memory
     * @param small  whether smaller versions are needed too
     */
    static void upload(int texture, int width, ByteBuffer pixels, boolean small) {
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT);
        GL11.glPushClientAttrib(GL11.GL_CLIENT_PIXEL_STORE_BIT);
        try {
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 4);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_ROWS, 0);
            GL11.glPixelStorei(GL11.GL_UNPACK_SKIP_PIXELS, 0);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL14.GL_GENERATE_MIPMAP, small ? GL11.GL_TRUE : GL11.GL_FALSE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, small ? GL11.GL_LINEAR_MIPMAP_LINEAR : GL11.GL_LINEAR);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
            GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, Math.max(2, width / 2), 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        } finally {
            GL11.glPopClientAttrib();
            GL11.glPopAttrib();
        }
    }

    /** A picture the graphics card holds. */
    public record Surface(byte[] rgba, int width, int height) {

        /** Takes a smaller version if the picture is very large and has one. */
        public static Surface read(int texture) {
            GL11.glPushAttrib(GL11.GL_TEXTURE_BIT);
            GL11.glPushClientAttrib(GL11.GL_CLIENT_PIXEL_STORE_BIT);
            try {
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
                GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
                GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
                GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
                int level = 0, w = size(0, GL11.GL_TEXTURE_WIDTH), h = size(0, GL11.GL_TEXTURE_HEIGHT);
                while (w > 1024 && size(level + 1, GL11.GL_TEXTURE_WIDTH) > 0) {
                    level++;
                    w = size(level, GL11.GL_TEXTURE_WIDTH);
                    h = size(level, GL11.GL_TEXTURE_HEIGHT);
                }
                if (w < CityPlan.W || h < CityPlan.H) {
                    return null;
                }
                ByteBuffer data = BufferUtils.createByteBuffer(w * h * 4);
                GL11.glGetTexImage(GL11.GL_TEXTURE_2D, level, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, data);
                byte[] rgba = new byte[w * h * 4];
                data.get(rgba);
                return new Surface(rgba, w, h);
            } finally {
                GL11.glPopClientAttrib();
                GL11.glPopAttrib();
            }
        }

        private static int size(int level, int what) {
            return GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, level, what);
        }
    }
}
