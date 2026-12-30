import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.imageio.ImageIO;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;

/**
 * Compiles the star shaders and draws them off-screen, without starting the game. Run through tools/preview.sh.
 * Arguments: output.png, then one per tile: effect:star:time[:zoom]
 *   effect = corona, neutron, blackhole, gargantua, game (how the star looks without us)     star = yellow, white, blue, orange, red, brown, neutron, blackhole     zoom = visible half-width in star radii
 * or rocks:scene[:option], boom:hull:seconds:look[:option...], blast:projectile:seconds:look[:option...] or
 * engines:hull:state:look[:option...] or trails:scene:look[:option...] or hit:surface:weapon:seconds:look[:option...]
 * or beamhit:surface:weapon:seconds:look[:option...] or beam:weapon:seconds:look[:option...] or muzzle:weapon:seconds:look[:option...] or rings:scene:look[:option...]
 * or clouds:sheet:look[:option...] or storm:scene:seconds:look[:option...] or giant:look[:option...]
 * or hurt:hull:seconds:look[:option...] or shield:hull:seconds:look[:option...] or pop:missile:seconds:look[:option...]
 * or jump:scene:seconds:look[:option...] or hole:kind:seconds:look[:option...] or pulsar:radius:seconds:look[:option...]
 * or orbit:world:seconds:look[:option...] or gas:stars:seconds:look[:option...] or comet:system:seconds:look[:option...]
 * or shade:family:seconds:look[:option...],
 * see Shades, Comets, Gas, Orbits, Pulsars, Holes, Giants, Rings, Rocks, Clouds, Storms, Booms, Blasts, Pops, Engines, Trails, Weapons, Hurts, Shields and Jumps at the end.
 * The disc and halo only approximate how the game draws a star; the effects themselves are the real shaders.
 */
public class ShaderPreview {
    static final int TILE = Integer.getInteger("tile", 480);
    static final Path mod = Path.of(System.getProperty("mod"));
    static final Path core = Path.of(System.getProperty("core"));
    /** How often to repeat what is timed, 0 to time nothing. */
    static final int MEASURE = Integer.getInteger("measure", 0);

    record Star(String surface, Color tint, Color atmosphere) {}

    static String type(String name) {
        return switch (name) {
            case "blue", "orange", "red" -> "star_" + name + "_giant";
            case "brown" -> "star_browndwarf";
            case "blackhole" -> "black_hole";
            default -> "star_" + name;
        };
    }

    static Star star(String name) throws Exception {
        String type = type(name);
        String surface = name.equals("blackhole") ? null : name;
        return new Star(surface, colour(type, "starCoronaColor"), colour(type, "atmosphereColor"));
    }

    /** A colour from planets.json: ours if we override it, otherwise vanilla's. */
    static Color colour(String type, String key) throws Exception {
        return colour(type, key, List.of(mod, core));
    }

    static Color colour(String type, String key, List<Path> roots) throws Exception {
        for (Path root : roots) {
            String json = Files.readString(root.resolve("data/config/planets.json"));
            var m = java.util.regex.Pattern.compile("\"" + type + "\":\\{(?:(?!\\n\\s*\\},).)*?\\n\\s*\"" + key
                    + "\":\\[(\\d+),(\\d+),(\\d+),(\\d+)", java.util.regex.Pattern.DOTALL).matcher(json);
            if (m.find()) {
                return new Color(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                        Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)));
            }
        }
        throw new IllegalArgumentException(type + " has no " + key);
    }

    public static void main(String[] args) throws Exception {
        List<String> tiles = new ArrayList<>();
        for (String arg : List.of(args).subList(1, args.length)) {
            tiles.addAll(tiles(arg));
        }
        int cols = Math.min(Integer.getInteger("cols", 4), tiles.size());
        int rows = (tiles.size() + cols - 1) / cols;

        Pbuffer buffer = new Pbuffer(TILE, TILE, new PixelFormat(8, 0, 0), null);
        buffer.makeCurrent();
        System.out.println("GL " + GL11.glGetString(GL11.GL_VERSION) + " / " + GL11.glGetString(GL11.GL_RENDERER));

        BufferedImage sheet = args[0].endsWith(".raw") ? null : new BufferedImage(cols * TILE, rows * TILE, BufferedImage.TYPE_INT_RGB);
        var raw = args[0].endsWith(".raw") ? new java.io.FileOutputStream(args[0]).getChannel() : null;
        ByteBuffer pixels = raw == null ? null : BufferUtils.createByteBuffer(TILE * TILE * 3);
        for (int i = 0; i < tiles.size(); i++) {
            draw(tiles.get(i).split(":"));
            int err = GL11.glGetError();
            if (err != 0) throw new IllegalStateException("GL error " + err + " in " + tiles.get(i));
            if (raw != null) {
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
                GL11.glReadPixels(0, 0, TILE, TILE, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, pixels);
                while (pixels.hasRemaining()) {
                    raw.write(pixels);
                }
                pixels.clear();
            } else {
                read(sheet, (i % cols) * TILE, (i / cols) * TILE);
            }
        }
        if (raw != null) {
            raw.close();
        } else {
            ImageIO.write(sheet, "png", new File(args[0]));
            System.out.println("Wrote " + args[0]);
        }
        buffer.destroy();
    }

    /** What an argument stands for: one picture, or those of a strip, a film or a sheet. */
    static List<String> tiles(String arg) {
        return switch (arg.split(":")[0]) {
            case "boom" -> moments(arg, Booms.STRIP, i -> (i - 9) / 30f); // it goes up after a third of a second
            case "pop" -> moments(arg, Pops.STRIP, i -> (i - 9) / 30f);
            case "beam" -> moments(arg, Beams.STRIP, i -> (i - 9) / 30f);
            case "blast" -> moments(arg, Blasts.STRIP, null);
            case "field" -> Flares.tiles(arg, Fields.STRIP);
            case "storm" -> moments(arg, Storms.STRIP, null);
            case "hurt" -> moments(arg, Hurts.STRIP, i -> 3f + i / 30f);
            case "shield", "hole" -> moments(arg, null, i -> i / 30f);
            case "engines" -> Engines.tiles(arg);
            case "jump" -> Jumps.tiles(arg);
            case "flare", "sun", "pulsar", "gas", "comet", "shade" -> Flares.tiles(arg, null);
            case "orbit" -> Flares.tiles(arg, Orbits.strip(arg.split(":")[1]));
            case "hit", "muzzle" -> Weapons.tiles(arg);
            default -> List.of(arg);
        };
    }

    /**
     * One picture for each moment of a strip or a film.
     *
     * @param strip what takes the place of "strip", null if there is none
     * @param film  the time of each picture of a film, null if there is none. "film3" are three seconds with 30 pictures each
     */
    static List<String> moments(String arg, List<String> strip, java.util.function.IntFunction<Object> film) {
        var part = java.util.regex.Pattern.compile(":(?:strip|film([0-9]+)):").matcher(arg);
        if (!part.find()) return List.of(arg);
        String seconds = part.group(1);
        if (seconds == null) return strip.stream().map(time -> part.replaceFirst(":" + time + ":")).toList();
        return java.util.stream.IntStream.range(0, 30 * Integer.parseInt(seconds)).mapToObj(i -> part.replaceFirst(":" + film.apply(i) + ":")).toList();
    }

    static void draw(String[] t) throws Exception {
        switch (t[0]) {
            case "hole" -> Holes.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "giant" -> Giants.draw(t[1], options(t, 2));
            case "city" -> Cities.draw(t[1], t[2], options(t, 3));
            case "orbit" -> Orbits.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "sun" -> Suns.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "pulsar" -> Pulsars.draw(Float.parseFloat(t[1]), Float.parseFloat(t[2]), t[3], options(t, 4));
            case "shade" -> Shades.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "comet" -> Comets.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "gas" -> Gas.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "flare" -> Flares.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "field" -> Fields.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "storm" -> new Storms(t[1], Float.parseFloat(t[2]), t[3], options(t, 4)).draw();
            case "clouds" -> Clouds.draw(t[1], t[2], options(t, 3));
            case "rings" -> Rings.draw(t[1], t[2], options(t, 3));
            case "rocks" -> Rocks.draw(t[1], t.length > 2 ? t[2] : "");
            case "boom" -> Booms.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "blast" -> Blasts.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "pop" -> Pops.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "engines" -> Engines.draw(t[1], t[2], t[3], options(t, 4));
            case "trails" -> Trails.draw(t[1], t[2], options(t, 3));
            case "hit" -> Weapons.hit(t[1], t[2], Float.parseFloat(t[3]), t[4], options(t, 5));
            case "beamhit" -> Weapons.beamHit(t[1], t[2], Float.parseFloat(t[3]), t[4], options(t, 5));
            case "beam" -> Beams.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "hurt" -> Hurts.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "jump" -> Jumps.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "shield" -> Shields.draw(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            case "hitload" -> Weapons.battle(Float.parseFloat(t[1]), t[2], options(t, 3));
            case "muzzle" -> Weapons.muzzle(t[1], Float.parseFloat(t[2]), t[3], options(t, 4));
            default -> star(t[0], t[1], Float.parseFloat(t[2]), t.length > 3 ? Float.parseFloat(t[3]) : 3.2f);
        }
    }

    static List<String> options(String[] t, int from) {
        return List.of(t).subList(from, t.length);
    }

    /** The number among the options, in most scenes how large it is in pixels per unit. */
    static float zoom(List<String> options, float otherwise) {
        for (String option : options) {
            if (option.matches("[0-9.]+")) otherwise = Float.parseFloat(option);
        }
        return otherwise;
    }

    /** @param zoom half of what can be seen, in radii of the star */
    static void star(String effect, String name, float time, float zoom) throws Exception {
        Rocks.area(zoom);
        GL11.glClearColor(0.012f, 0.014f, 0.024f, 1f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        if (effect.equals("game")) {
            GL11.glEnable(GL11.GL_BLEND);
            gameSun(name, time);
        } else {
            sun(star(name), effect, shader("star", effect, true), time);
        }
    }

    /** A star with the colours the game gives it without us. */
    static Star gameStar(String name) throws Exception {
        String type = type(name);
        return new Star(null, colour(type, "starCoronaColor", List.of(core)), colour(type, "atmosphereColor", List.of(core)));
    }

    /** The picture the game puts on it without us. Unknown Skies gives most generated stars another one. */
    static Path gamePicture(String name) throws Exception {
        String json = Files.readString(core.resolve("data/config/planets.json"));
        return core.resolve(find(json.substring(json.indexOf("\"" + type(name) + "\":{")), "\"texture\":\"([^\"]+)\""));
    }

    /** A star of radius 1 as it looks without us, black holes and neutron stars too: game:name:seconds[:zoom] */
    static void gameSun(String name, float time) throws Exception {
        Star star = gameStar(name);
        sunPrograms();
        if (name.equals("blackhole")) {
            black();
        } else {
            String key = "game " + name;
            if (!surfaces.containsKey(key)) surfaces.put(key, texture(gamePicture(name)));
            surface(surfaces.get(key), time);
        }
        band(star);
        halo(star);
    }

    interface Drawing {
        void draw() throws Exception;
    }

    /** The time in nanoseconds, once the graphics card has drawn everything. */
    static long finished() {
        GL11.glFinish();
        return System.nanoTime();
    }

    static int disc = 0, band = 0, halo = 0;

    static void sunPrograms() throws Exception {
        if (disc == 0) {
            String vert = Files.readString(mod.resolve("data/shaders/svfx_star.vert"));
            disc = program(vert, """
                    #version 120
                    varying vec2 pos;
                    uniform sampler2D tex;
                    uniform float time;
                    void main() {
                        float r2 = dot(pos, pos);
                        if (r2 > 1.0) discard;
                        vec3 n = vec3(pos, sqrt(1.0 - r2));
                        vec2 uv = vec2(atan(n.x, n.z) / 6.28319 + 0.5 + time * 0.008, acos(-n.y) / 3.14159);
                        gl_FragColor = vec4(texture2D(tex, uv).rgb * (0.72 + 0.28 * n.z), 1.0);
                    }""", "disc");
            // The game's own bright band on the star's edge, fitted to in-game screenshots.
            band = program(vert, """
                    #version 120
                    varying vec2 pos;
                    uniform vec4 colour;
                    void main() {
                        float h = length(pos) - 1.0;
                        gl_FragColor = vec4(colour.rgb, colour.a * 0.82 * (h < 0.0 ? exp(h / 0.040) : exp(-h / 0.025)));
                    }""", "band");
            halo = texture(core.resolve("graphics/fx/star_halo.png"));
        }
    }

    /** The game's own static halo. In the game it is the last thing drawn of a star, also over its disc. */
    static void halo(Star star) throws Exception {
        sunPrograms();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, halo);
        Color c = star.tint();
        GL11.glColor4ub((byte) c.getRed(), (byte) c.getGreen(), (byte) c.getBlue(), (byte) c.getAlpha());
        quad(5.12f, 0f, 1f);
        GL11.glColor4f(1, 1, 1, 1);
    }

    static void band(Star star) throws Exception {
        sunPrograms();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL20.glUseProgram(band);
        Color a = star.atmosphere();
        GL20.glUniform4f(GL20.glGetUniformLocation(band, "colour"),
                a.getRed() / 255f, a.getGreen() / 255f, a.getBlue() / 255f, a.getAlpha() / 255f);
        quad(1.4f, -1.4f, 1.4f);
        GL20.glUseProgram(0);
    }

    static final Map<String, Integer> surfaces = new HashMap<>();

    /** A star of radius 1 in the middle, with the shader called name. */
    static void sun(Star star, String name, int effect, float time) throws Exception {
        halo(star);
        effect(effect, star, time, extent(name, false), false);
        if (star.surface() != null) {
            if (!surfaces.containsKey(star.surface())) {
                surfaces.put(star.surface(), texture(mod.resolve("graphics/svfx/stars/svfx_star_" + star.surface() + ".jpg")));
            }
            surface(surfaces.get(star.surface()), time);
        } else {
            black();
        }
        band(star);
        effect(effect, star, time, extent(name, true), true);
    }

    static void surface(int picture, float time) {
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, picture);
        GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ZERO);
        GL20.glUseProgram(disc);
        GL20.glUniform1f(GL20.glGetUniformLocation(disc, "time"), time);
        quad(1f, -1f, 1f);
        GL20.glUseProgram(0);
    }

    static void black() {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ZERO);
        GL11.glColor4f(0f, 0f, 0f, 1f);
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        for (int n = 0; n < 90; n++) {
            GL11.glVertex2d(Math.cos(n * Math.PI / 45), Math.sin(n * Math.PI / 45));
        }
        GL11.glEnd();
    }

    static float extent(String effect, boolean front) throws Exception {
        return number("StarRenderer", switch (effect) {
            case "corona" -> front ? "RIM_EXTENT" : "CORONA_EXTENT";
            case "neutron" -> "NEUTRON_EXTENT";
            case "blackhole", "gargantua" -> "BLACK_HOLE_EXTENT";
            default -> throw new IllegalArgumentException("Unknown effect " + effect);
        });
    }

    static final Map<String, Float> numbers = new HashMap<>();

    /** A constant from one of our classes that need the game, so that preview and game can't drift apart. */
    static float number(String type, String name) throws Exception {
        String key = type + "." + name;
        if (!numbers.containsKey(key)) {
            numbers.put(key, Float.parseFloat(find(Files.readString(mod.resolve("src/stellarvisuals/" + type + ".java")), name + " = ([0-9.]+)f")));
        }
        return numbers.get(key);
    }

    static String find(String text, String pattern) {
        var m = java.util.regex.Pattern.compile(pattern).matcher(text);
        if (!m.find()) throw new IllegalStateException("No match for " + pattern);
        return m.group(1);
    }

    /** A file from the game's data folder. */
    static String json(String file) throws Exception {
        return json(core.resolve("data/" + file));
    }

    /** Without comments. */
    static String json(Path file) throws Exception {
        return Files.readString(file).replaceAll("#[^\\n]*", "");
    }

    static final Map<String, List<String[]>> tables = new HashMap<>();

    /** One value of the row with this ID, from a table in the game's data folder. */
    static String cell(String table, String id, String column) throws Exception {
        List<String[]> rows = tables.get(table);
        if (rows == null) {
            rows = Files.readAllLines(core.resolve("data/" + table), java.nio.charset.StandardCharsets.ISO_8859_1).stream()
                    .map(line -> line.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)", -1)).toList();
            tables.put(table, rows);
        }
        List<String> columns = List.of(rows.get(0));
        int name = columns.indexOf("id"), at = columns.indexOf(column);
        for (String[] row : rows) {
            if (row.length > Math.max(name, at) && row[name].equals(id)) return row[at];
        }
        throw new IllegalArgumentException("No " + id + " in " + table);
    }

    static void effect(int program, Star star, float time, float extent, boolean front) {
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL20.glUseProgram(program);
        GL20.glUniform1f(GL20.glGetUniformLocation(program, "time"), time);
        GL20.glUniform1f(GL20.glGetUniformLocation(program, "seed"), (star.tint().hashCode() & 0xFFFF) / 65536f);
        GL20.glUniform3f(GL20.glGetUniformLocation(program, "tint"),
                star.tint().getRed() / 255f, star.tint().getGreen() / 255f, star.tint().getBlue() / 255f);
        GL20.glUniform1f(GL20.glGetUniformLocation(program, "alpha"), 1f);
        GL20.glUniform1f(GL20.glGetUniformLocation(program, "extent"), extent);
        GL20.glUniform1f(GL20.glGetUniformLocation(program, "front"), front ? 1f : 0f);
        quad(extent, -extent, extent);
        GL20.glUseProgram(0);
    }

    static void quad(float half, float texMin, float texMax) {
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(texMin, texMin);
        GL11.glVertex2f(-half, -half);
        GL11.glTexCoord2f(texMin, texMax);
        GL11.glVertex2f(-half, half);
        GL11.glTexCoord2f(texMax, texMax);
        GL11.glVertex2f(half, half);
        GL11.glTexCoord2f(texMax, texMin);
        GL11.glVertex2f(half, -half);
        GL11.glEnd();
    }

    /** A file of the mod, or the draft that this property names. */
    static Path draft(String property, String usual) {
        String own = System.getProperty(property, "");
        return own.isEmpty() ? mod.resolve(usual) : Path.of(own);
    }

    static final Map<String, Integer> shaders = new HashMap<>();

    /**
     * One of our shaders. A property with the name of frag, such as FLARE in front of preview.sh, takes another file in its place.
     *
     * @param common whether it needs svfx_common.frag
     */
    static int shader(String vert, String frag, boolean common) throws Exception {
        Integer known = shaders.get(frag);
        if (known == null) {
            Path folder = mod.resolve("data/shaders");
            known = program(Files.readString(folder.resolve("svfx_" + vert + ".vert")), (common ? Files.readString(folder.resolve("svfx_common.frag")) + "\n" : "")
                    + Files.readString(draft(frag, "data/shaders/svfx_" + frag + ".frag")), frag);
            shaders.put(frag, known);
        }
        return known;
    }

    static int program(String vert, String frag, String name) {
        int p = GL20.glCreateProgram();
        GL20.glAttachShader(p, compile(GL20.GL_VERTEX_SHADER, vert, name));
        GL20.glAttachShader(p, compile(GL20.GL_FRAGMENT_SHADER, frag, name));
        GL20.glLinkProgram(p);
        if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
            throw new IllegalStateException(name + " link failed:\n" + GL20.glGetProgramInfoLog(p, 4000));
        }
        return p;
    }

    static int compile(int type, String source, String name) {
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, source);
        GL20.glCompileShader(s);
        String log = GL20.glGetShaderInfoLog(s, 4000);
        if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            throw new IllegalStateException(name + " compile failed:\n" + log);
        }
        if (!log.isBlank()) System.out.println(name + ": " + log.strip());
        return s;
    }

    static int texture(Path file) throws Exception {
        return texture(ImageIO.read(file.toFile()));
    }

    static int texture(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
        ByteBuffer data = BufferUtils.createByteBuffer(w * h * 4);
        for (int y = h - 1; y >= 0; y--) {
            for (int x = 0; x < w; x++) {
                int p = argb[y * w + x] >>> 24 == 0 ? 0 : argb[y * w + x]; // fully clear pixels lose their colour in the game too
                data.put((byte) (p >> 16)).put((byte) (p >> 8)).put((byte) p).put((byte) (p >> 24));
            }
        }
        data.flip();
        int id = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, data);
        return id;
    }

    static void read(BufferedImage sheet, int left, int top) {
        ByteBuffer px = BufferUtils.createByteBuffer(TILE * TILE * 4);
        GL11.glReadPixels(0, 0, TILE, TILE, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, px);
        int[] row = new int[TILE];
        for (int y = 0; y < TILE; y++) {
            for (int x = 0; x < TILE; x++) {
                int i = (y * TILE + x) * 4;
                row[x] = (px.get(i) & 255) << 16 | (px.get(i + 1) & 255) << 8 | (px.get(i + 2) & 255);
            }
            sheet.setRGB(left, top + TILE - 1 - y, TILE, 1, row, 0, TILE);
        }
    }

    /**
     * Asteroids at the sizes they have in the game, 1 unit = 1 pixel. Scenes:
     *   campaign, campaign-old     loose rocks on a belt band beside a planet; star on the left. Option: band column 0-3
     *   cluster, cluster-old       a cluster 550 units in radius, best with TILE=1100. Option: stony, dark, metal, ice
     *   combat, combat-old         the four combat sizes beside a ship, light from the upper right. Option: zoom
     *   turn                       one rock at eight angles, light from the left. Option: rock name
     *   breakup                    the dust left by the largest rock. Option: seconds since it was destroyed
     *   measure                    prints the brightness of every rock when lit
     * "-old" is the unmodded game. Everything uses the game's own pictures and our real shader.
     */
    static class Rocks {
        static final float EXTENT = 1.3f; // as in make_asteroids.py
        static final Color WHITE = Color.WHITE;
        static final Map<Path, Picture> loaded = new HashMap<>();
        static int old;

        record Picture(int texture, int width, int height) {}

        /** The game's own look on the map. */
        static int old() {
            if (old == 0) {
                // The game's own campaign look: a grey picture under a soft shadow on the side away from the star
                old = program("""
                        #version 120
                        varying vec2 uv; varying vec2 across;
                        void main() { gl_Position = ftransform(); gl_FrontColor = gl_Color; uv = gl_MultiTexCoord0.xy; across = gl_MultiTexCoord1.xy; }""", """
                        #version 120
                        varying vec2 uv; varying vec2 across;
                        uniform sampler2D colourMap; uniform sampler2D shadow;
                        void main() { vec4 c = texture2D(colourMap, uv) * gl_Color; c.rgb *= 1.0 - texture2D(shadow, across).a; gl_FragColor = c; }""", "old");
            }
            return old;
        }

        static void draw(String scene, String option) throws Exception {
            float zoom = scene.startsWith("combat") && !option.isEmpty() ? Float.parseFloat(option) : 1f;
            view(zoom);
            if (!scene.equals("measure")) {
                picture(core.resolve("graphics/backgrounds/background4.jpg"), 0, 0, 1024, 1024, 0, WHITE, 1f, false);
            }

            boolean before = scene.endsWith("-old");
            Random random = new Random(7);
            switch (scene.replace("-old", "")) {
                case "campaign" -> {
                    int column = option.isEmpty() ? 0 : Integer.parseInt(option);
                    Path band = before ? core.resolve("graphics/planets/rings_asteroids0.png") : ours("rings_asteroids");
                    float v = TILE / (before ? 512f : 1024f);
                    region(band, -230, -240, 26, 240, column / 4f, 0f, (column + 1) / 4f, v);
                    planet(150, 70, 62);
                    for (int i = 0; i < 26; i++) {
                        float radius = 4 + 12 * random.nextFloat();
                        float x = -102 + 75 * (float) Math.max(-1.4, Math.min(1.4, random.nextGaussian()));
                        campaignRock(before, radius < 9 ? "pebble_stony_0" + (1 + i % 6) : stony(i), x, -225 + 450 * random.nextFloat(),
                                radius, 360 * random.nextFloat(), -1f, 0f);
                    }
                    for (int i = 0; i < 4; i++) {
                        campaignRock(before, stony(i * 3 + 1), 75 + 48 * i, -90, 7 + 3 * i, 70 * i, -1f, 0f);
                    }
                }
                case "cluster" -> {
                    String material = option.isEmpty() ? "stony" : option;
                    // How many pictures of large and small rocks there are, and the colour of the dust
                    String source = Files.readString(mod.resolve("src/stellarvisuals/RockArt.java")), type = material.toUpperCase() + "\\(";
                    int big = Integer.parseInt(find(source, type + "([0-9]+)")), small = Integer.parseInt(find(source, type + "[0-9]+, ([0-9]+)"));
                    float size = 550;
                    if (!before) {
                        Color dust = Booms.rgb(find(source, type + ".*new Color\\(([0-9, ]+)").replace(" ", ""));
                        // The game's own layout, from the jar
                        var layout = new stellarvisuals.ClusterLayout(material.hashCode(), size);
                        for (var p : layout.dust) {
                            picture(ours("dust"), p.x(), p.y(), p.size(), p.size(), p.angle(), dust, stellarvisuals.ClusterLayout.DUST_ALPHA, false);
                        }
                        for (var p : layout.pebbles) {
                            rock("pebble_" + material + "_0" + (1 + p.picture() % small), p.x(), p.y(), p.size(), p.angle(),
                                    -0.8f, 0.6f, false, WHITE, stellarvisuals.ClusterLayout.PEBBLE_ALPHA);
                        }
                    }
                    random = new Random(11);
                    for (int i = Math.max(10, (int) (size * size * 3.14f / 80000)); i > 0; i--) { // as AsteroidFieldGenPlugin does
                        float a = 6.2832f * random.nextFloat(), u = random.nextFloat(), d = size * (1 - u * u), radius = 4 + 12 * random.nextFloat();
                        String name = radius < 9 ? "pebble_" + material + "_0" + (1 + i % small) : String.format("rock_%s_%02d", material, 1 + i % big);
                        campaignRock(before, name, d * (float) Math.cos(a), d * (float) Math.sin(a), radius, 360 * random.nextFloat(), -0.8f, 0.6f);
                    }
                }
                case "combat" -> {
                    picture(core.resolve("graphics/ships/hammerhead/hammerhead_base.png"), 0, 0, 108, 164, 0, WHITE, 1f, false);
                    // The game takes the radius from the size of the vanilla picture
                    float[][] sizes = {{23, 20}, {38, 37}, {53, 53}, {88, 83}};
                    float[][] spots = {{-95, 30}, {-100, -55}, {105, -60}, {110, 62}, {-60, 98}, {62, -108}, {-28, -108}, {20, 105}};
                    for (int i = 0; i < 8; i++) {
                        int size = i < 4 ? i : 7 - i;
                        float scale = i < 4 ? 1f : 0.8f;
                        float w = sizes[size][0] * scale, h = sizes[size][1] * scale, grey = 0.8f + 0.2f * random.nextFloat();
                        float angle = 360 * random.nextFloat();
                        Color tint = new Color(grey, grey, grey);
                        if (before) {
                            picture(core.resolve("graphics/asteroids/asteroid" + (size + 1) + ".png"), spots[i][0], spots[i][1], w, h, angle, tint, 1f, false);
                        } else {
                            float radius = (w + h) * 0.25f * number("CombatAsteroids", "HITBOX");
                            rock(radius < 8 ? "pebble_stony_01" : stony(i * 5 + 3), spots[i][0], spots[i][1], radius, angle, 0.7071f, 0.7071f, true, tint, 1f);
                        }
                    }
                }
                case "turn" -> {
                    String name = option.isEmpty() ? "rock_stony_08" : option;
                    for (int i = 0; i < 8; i++) {
                        float x = -174 + 116 * (i % 4);
                        rock(name, x, 175 - 116 * (i / 4), 42, i * 45, -1f, 0f, true, WHITE, 1f);
                        rock(name, x, -60 - 116 * (i / 4), 42, i * 45, -1f, 0f, false, WHITE, 1f);
                    }
                }
                case "breakup" -> breakup(Float.parseFloat(option), random);
                case "measure" -> measure();
                default -> throw new IllegalArgumentException("Unknown scene " + scene);
            }
        }

        /** An empty tile. @param zoom pixels per unit */
        static void view(float zoom) {
            area(TILE / 2f / zoom);
        }

        /** @param half of what can be seen, in units */
        static void area(float half) {
            GL11.glViewport(0, 0, TILE, TILE);
            GL11.glClearColor(0f, 0f, 0f, 1f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            GL11.glOrtho(-half, half, -half, half, -1e4, 1e4); // deep enough for planets and stars
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
        }

        /** The game's default sky, the part that is seen beside a planet. */
        static void sky(float zoom) throws Exception {
            float half = TILE / 2f / zoom, crop = Math.min(0.8f, TILE / 2048f);
            region(core.resolve("graphics/backgrounds/background4.jpg"), -half, -half, half, half, 0.2f, 0.2f, 0.2f + crop, 0.2f + crop);
        }

        static String stony(int i) {
            return String.format("rock_stony_%02d", 1 + i % 12);
        }

        static Path ours(String name) {
            return mod.resolve("graphics/svfx/asteroids/svfx_" + name + ".png");
        }

        /** @param radius what the game calls the asteroid's radius; the vanilla pictures don't fill it */
        static void campaignRock(boolean before, String name, float x, float y, float radius, float angle, float lightX, float lightY) throws Exception {
            if (!before) {
                rock(name, x, y, radius * number("CampaignAsteroidRenderer", "VISIBLE_RADIUS"), angle, lightX, lightY, false, WHITE, 1f);
                return;
            }
            int file = radius < 7 ? 1 : radius < 10 ? 2 : radius < 13 ? 3 : 4;
            GL20.glUseProgram(old());
            GL20.glUniform1i(GL20.glGetUniformLocation(old, "shadow"), 1);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            bind(core.resolve("graphics/fx/ship_shadow_mask.png"));
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            bind(core.resolve("graphics/asteroids/asteroid" + file + ".png"));
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            float cos = (float) Math.cos(Math.toRadians(angle)), sin = (float) Math.sin(Math.toRadians(angle));
            GL11.glBegin(GL11.GL_QUADS);
            for (int[] c : new int[][]{{-1, -1}, {1, -1}, {1, 1}, {-1, 1}}) {
                float dx = c[0] * cos - c[1] * sin, dy = c[0] * sin + c[1] * cos;
                // The mask is dark on its left, so its left has to point away from the light
                GL13.glMultiTexCoord2f(GL13.GL_TEXTURE1, 0.5f + 0.5f * (dx * lightX + dy * lightY), 0.5f + 0.5f * (dy * lightX - dx * lightY));
                GL11.glTexCoord2f(0.5f + 0.5f * c[0], 0.5f + 0.5f * c[1]);
                GL11.glVertex2f(x + radius * dx, y + radius * dy);
            }
            GL11.glEnd();
            GL20.glUseProgram(0);
        }

        /** Same as RockShader.draw. */
        static void rock(String name, float x, float y, float radius, float angle, float lightX, float lightY, boolean combat, Color tint, float alpha) throws Exception {
            int rock = shader("rock", "rock", false);
            GL20.glUseProgram(rock);
            GL20.glUniform1i(GL20.glGetUniformLocation(rock, "colourMap"), 0);
            GL20.glUniform1i(GL20.glGetUniformLocation(rock, "normalMap"), 1);
            GL20.glUniform1f(GL20.glGetUniformLocation(rock, "darkSide"), number("RockShader", combat ? "COMBAT_DARK_SIDE" : "CAMPAIGN_DARK_SIDE"));
            GL20.glUniform1f(GL20.glGetUniformLocation(rock, "gain"), number("RockShader", combat ? "COMBAT_GAIN" : "CAMPAIGN_GAIN"));
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            bind(ours(name + "_n"));
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            float cos = (float) Math.cos(Math.toRadians(angle)), sin = (float) Math.sin(Math.toRadians(angle));
            float gloss = name.contains("ice") ? number("RockShader", "ICE_GLOSS") : name.contains("metal") ? number("RockShader", "METAL_GLOSS") : 0f;
            GL13.glMultiTexCoord4f(GL13.GL_TEXTURE1, lightX * cos + lightY * sin, lightY * cos - lightX * sin, number("RockShader", "LIGHT_HEIGHT"), gloss);
            picture(ours(name), x, y, 2 * EXTENT * radius, 2 * EXTENT * radius, angle, tint, alpha, false);
            GL20.glUseProgram(0);
        }

        static void breakup(float time, Random random) throws Exception {
            float radius = 37, lx = 0.7071f, ly = 0.7071f;
            if (time < 0) {
                rock("rock_stony_08", 0, 0, radius, 20, lx, ly, true, WHITE, 1f);
                return;
            }
            float fade = Math.max(0, Math.min(1, (5f - time) / 2.5f));
            for (int i = 0; i < 9; i++) {
                float a = 6.2832f * random.nextFloat(), d = radius * 0.5f + time * (6 + 16 * random.nextFloat()), s = radius * (1.5f + 0.55f * time + random.nextFloat());
                picture(ours("dust"), d * (float) Math.cos(a), d * (float) Math.sin(a), s, s, 360 * random.nextFloat() + 6 * time,
                        new Color(150, 139, 126), 0.34f * fade / (1 + 0.25f * time), false);
            }
            Booms.fireball(60 * (float) Math.sqrt(radius), 2f, time, new Color(255, 165, 100), random);
        }

        /** Mean and brightest 2% over the rock, averaged over eight directions of light. */
        static void measure() throws Exception {
            for (boolean combat : new boolean[]{false, true}) {
                Map<String, double[]> materials = new java.util.TreeMap<>();
                File[] files = mod.resolve("graphics/svfx/asteroids").toFile().listFiles((d, n) -> n.matches("svfx_(rock|pebble)_[a-z]+_\\d+\\.png"));
                for (File file : files) {
                    String name = file.getName().replace("svfx_", "").replace(".png", "");
                    BufferedImage solid = ImageIO.read(file);
                    int n = solid.getWidth();
                    double[] m = materials.computeIfAbsent(name.replaceAll("_\\d+", ""), k -> new double[]{0, 0, 999, 0, 0});
                    double sum = 0, count = 0;
                    List<Double> all = new ArrayList<>();
                    for (int turn = 0; turn < 8; turn++) {
                        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
                        rock(name, (n - TILE) / 2f, (n - TILE) / 2f, n / 2f / EXTENT, 0, (float) Math.cos(turn * Math.PI / 4), (float) Math.sin(turn * Math.PI / 4), combat, WHITE, 1f);
                        ByteBuffer px = BufferUtils.createByteBuffer(n * n * 4);
                        GL11.glReadPixels(0, 0, n, n, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, px);
                        for (int p = 0; p < n * n; p++) {
                            if ((solid.getRGB(p % n, n - 1 - p / n) >>> 24) < 250) continue;
                            double l = 0.2126 * (px.get(p * 4) & 255) + 0.7152 * (px.get(p * 4 + 1) & 255) + 0.0722 * (px.get(p * 4 + 2) & 255);
                            sum += l;
                            count++;
                            all.add(l);
                        }
                    }
                    all.sort(null);
                    double mean = sum / count, top = all.get((int) (all.size() * 0.98));
                    m[0] += mean;
                    m[1]++;
                    m[2] = Math.min(m[2], mean);
                    m[3] = Math.max(m[3], mean);
                    m[4] = Math.max(m[4], top);
                }
                materials.forEach((name, m) -> System.out.printf("%s %-14s lit mean %.0f (%.0f-%.0f), brightest 2%% up to %.0f%n",
                        combat ? "combat  " : "campaign", name, m[0] / m[1], m[2], m[3], m[4]));
            }
        }

        static void planet(float x, float y, float radius) throws Exception {
            int p = program("""
                    #version 120
                    varying vec2 pos;
                    void main() { gl_Position = ftransform(); pos = gl_MultiTexCoord0.xy; }""", """
                    #version 120
                    varying vec2 pos;
                    uniform sampler2D tex;
                    void main() {
                        float r2 = dot(pos, pos);
                        if (r2 > 1.0) discard;
                        vec3 n = vec3(pos, sqrt(1.0 - r2));
                        vec2 uv = vec2(atan(n.x, n.z) / 6.28319 + 0.5, acos(-n.y) / 3.14159);
                        gl_FragColor = vec4(texture2D(tex, uv).rgb * clamp(0.62 - 0.75 * n.x, 0.03, 1.0), 1.0);
                    }""", "planet");
            GL20.glUseProgram(p);
            bind(core.resolve("graphics/planets/barren02.jpg"));
            GL11.glPushMatrix();
            GL11.glTranslatef(x, y, 0);
            quad(radius, -1f, 1f);
            GL11.glPopMatrix();
            GL20.glUseProgram(0);
        }

        /** At its own size. */
        static void picture(Path file, float x, float y, float angle, Color c, float alpha, boolean additive) throws Exception {
            Picture picture = load(file);
            picture(file, x, y, picture.width, picture.height, angle, c, alpha, additive);
        }

        static void picture(Path file, float x, float y, float w, float h, float angle, Color c, float alpha, boolean additive) throws Exception {
            bind(file);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, additive ? GL11.GL_ONE : GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, alpha);
            GL11.glPushMatrix();
            GL11.glTranslatef(x, y, 0);
            GL11.glRotatef(angle, 0, 0, 1);
            corners(-w / 2, -h / 2, w / 2, h / 2, 0, 0, 1, 1);
            GL11.glPopMatrix();
        }

        static void region(Path file, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1) throws Exception {
            bind(file);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            corners(x0, y0, x1, y1, u0, v0, u1, v1);
        }

        static void corners(float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1) {
            GL11.glBegin(GL11.GL_QUADS);
            GL11.glTexCoord2f(u0, v0);
            GL11.glVertex2f(x0, y0);
            GL11.glTexCoord2f(u1, v0);
            GL11.glVertex2f(x1, y0);
            GL11.glTexCoord2f(u1, v1);
            GL11.glVertex2f(x1, y1);
            GL11.glTexCoord2f(u0, v1);
            GL11.glVertex2f(x0, y1);
            GL11.glEnd();
        }

        static int bind(Path file) throws Exception {
            int texture = load(file).texture;
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            return texture;
        }

        /** Like the game: trilinear mipmaps up to 1024 px, and for the pictures in CloudSheets. */
        static Picture load(Path file) throws Exception {
            Picture picture = loaded.get(file);
            if (picture == null) {
                BufferedImage img = ImageIO.read(file.toFile());
                picture = new Picture(texture(img), img.getWidth(), img.getHeight());
                if (Math.max(picture.width, picture.height) <= 1024 || file.getFileName().toString().startsWith("svfx_nebula")) {
                    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
                    GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
                }
                loaded.put(file, picture);
            }
            return picture;
        }
    }

    /**
     * Black holes with the sky behind them: hole:kind:seconds:look[:option...]
     *   kind = purple, gargantua
     *   look = game (without anything of ours), straight (our disc, but nothing bends the sky), ours (LENS=file in front of preview.sh takes another shader)
     *   options = a number (pixels per unit, the game allows 0.33 to 2), sky-US_background134n or sky-background4 (a picture of Unknown Skies or the game),
     *             flies or flies40 (a fleet flies past, with a burn of 20 or 40), flies20@4 (it is closest after 4 seconds, 2 if not given), past300 (how far
     *             below the hole it passes), follow (the hole stays in the middle and only the sky moves, which flickers much less than a real flight), at700,300 (the hole's place, in units from the middle of the picture), two (a second hole on the right),
     *             plain (without dust), fade0.5 (while the map appears), seed3 (other stars and dust), size0.25 (everything of the sky at a quarter of its size, for
     *             pictures with a quarter of the screen's pixels)
     * MEASURE=300 in front prints the time per frame. As in the game, neither the picture of the sky nor its points of light get larger with the zoom. The picture stands
     * still, the points move with three speeds (see BackgroundAndStars).
     */
    static class Holes {
        static final float RADIUS = 175f; // the game makes them 150 to 200 large
        static stellarvisuals.LensBatch batch;

        static void draw(String kind, float time, String look, List<String> options) throws Exception {
            float zoom = 1f, burn = 0f, closest = 2f, past = 300f, x = 0f, y = 0f, fade = 1f, size = 1f;
            String sky = "background4";
            int seed = 1;
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                else if (option.startsWith("sky-")) sky = option.substring(4);
                else if (option.matches("flies[0-9]*(@[0-9.]+)?")) {
                    String[] p = (option.substring(5) + " ").split("@");
                    burn = p[0].isBlank() ? 20f : Float.parseFloat(p[0]);
                    if (p.length > 1) closest = Float.parseFloat(p[1]);
                }
                else if (option.matches("past-?[0-9.]+")) past = Float.parseFloat(option.substring(4));
                else if (option.matches("at-?[0-9.]+,-?[0-9.]+")) {
                    String[] p = option.substring(2).split(",");
                    x = Float.parseFloat(p[0]);
                    y = Float.parseFloat(p[1]);
                }
                else if (option.matches("size[0-9.]+")) size = Float.parseFloat(option.substring(4));
                else if (option.matches("fade[0-9.]+")) fade = Float.parseFloat(option.substring(4));
                else if (option.matches("seed[0-9]+")) seed = Integer.parseInt(option.substring(4));
                else if (!List.of("two", "plain", "follow").contains(option)) throw new IllegalArgumentException("Unknown option " + option);
            }
            if (burn > 0f) {
                x -= 20f * burn * (time - closest); // speedPerBurnLevel
                y += past;
            }
            boolean game = look.equals("game"), gold = kind.equals("gargantua");
            float moved = burn > 0f ? -x : 0f, picture = 0f;
            if (options.contains("follow")) {
                picture = moved;
                x = 0f;
                y = 0f;
            }
            float[][] holes = options.contains("two") ? new float[][] {{x, y}, {x + 900f, y + 250f}} : new float[][] {{x, y}};
            Rocks.view(zoom);
            sky(sky, zoom, size, moved, picture, seed);

            if (batch == null) {
                batch = new stellarvisuals.LensBatch(shader("jump", "lens", false));
            }
            if (MEASURE > 0) {
                long start = 0;
                for (int i = -20; i < MEASURE; i++) {
                    if (i == 0) {
                        start = finished();
                    }
                    batch.draw(x, y, RADIUS, 1f);
                }
                System.out.printf("%s: %.2f ms per frame%n", kind, (finished() - start) / 1e6 / MEASURE);
            }
            for (float[] hole : holes) {
                if (look.equals("ours")) {
                    batch.draw(hole[0], hole[1], RADIUS, fade);
                }
            }
            String effect = gold ? "gargantua" : "blackhole";
            for (float[] hole : holes) {
                GL11.glPushMatrix();
                GL11.glTranslatef(hole[0], hole[1], 0f);
                GL11.glPushMatrix();
                GL11.glScalef(RADIUS, RADIUS, 1f);
                if (game) {
                    gameSun("blackhole", time);
                } else {
                    sun(star("blackhole"), effect, shader("star", effect, true), time);
                }
                GL11.glPopMatrix();
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                if (!options.contains("plain")) {
                    for (Rings.Band band : Rings.disc(new Random(seed + 7L))) {
                        Rings.band(band, Rings.sheet(band.kind(), game ? "vanilla" : "ours"), gold && !game ? Rings.WARM : Rings.PURPLE, -2f * time);
                    }
                }
                GL11.glPopMatrix();
            }
            GL11.glColor4f(1f, 1f, 1f, 1f);
        }

        /** @param size of everything, 1 for a picture with the pixels of the screen. @param moved how far the fleet has flown to the right. @param picture the same for the picture */
        static void sky(String name, float zoom, float size, float moved, float picture, int seed) throws Exception {
            float half = TILE / 2f / zoom, crop = TILE / size / 2048f;
            Path file = core.resolve(name.startsWith("US_") ? "../mods/Unknown Skies/graphics/backgrounds/" + name + ".jpg" : "graphics/backgrounds/" + name + ".jpg");
            Rocks.region(file, -half, -half, half, half, 0.5f - crop / 2 + picture / 2048f, 0.5f - crop / 2, 0.5f + crop / 2 + picture / 2048f, 0.5f + crop / 2);
            Random random = new Random(seed);
            Color grey = new Color(191, 191, 191);
            float wide = 2200f; // more than the screen, then they begin again
            for (float speed : new float[] {1f, 0.5f, 0.25f}) {
                for (int i = 0; i < 0.25f * wide * wide / 10000f; i++) {
                    float at = random.nextFloat() * wide - speed * moved - picture, up = (random.nextFloat() - 0.5f) * wide, across = (6.5f + 4.5f * random.nextFloat() * random.nextFloat()) * size / zoom;
                    at = ((at % wide) + wide) % wide - wide / 2;
                    Rocks.picture(core.resolve("graphics/backgrounds/star" + random.nextInt(4) + ".png"), at * size / zoom, up * size / zoom, across, across, 0f, grey, 200 / 255f, true);
                }
            }
        }
    }

    /**
     * Rings of dust, ice and asteroids, drawn as com.fs.starfarer.campaign.RingBand does: rings:scene:look[:option...]
     *   scene = bands     all eight bands as flat strips, dust on the left. TILE=2048 shows them at their full size
     *           disc      the accretion disc of a black hole as AccretionDiskGenPlugin makes it. Its number (disc2) changes the chance
     *           bands from inside to outside, such as dust1@1800+ice0@2150. dust, ice, asteroids or special, 0-3, and the radius
     *   look  = vanilla, ours (RINGS=folder in front of preview.sh takes svfx_rings_dust.png and svfx_rings_ice.png from there)
     *   options = a number (pixels per unit, the game allows 0.33 to 2), whole (all of it instead of its right side), planet (one inside),
     *             bright (in front of a nebula), black, light200-150-100 (colour of the star's light), warm (Gargantua), turn30 (degrees)
     */
    static class Rings {
        static final Color PURPLE = new Color(125, 90, 125), WARM = new Color(125, 84, 51); // the second as RingLight.warmed

        record Band(String kind, int index, float radius, float turns, float angle) {}

        static void draw(String scene, String look, List<String> options) throws Exception {
            float zoom = scene.equals("bands") ? TILE / 2048f : 1f, turn = 0f;
            Color light = scene.startsWith("disc") ? PURPLE : new Color(255, 223, 183);
            boolean whole = options.contains("whole");
            List<Band> bands = new ArrayList<>();
            if (scene.startsWith("disc")) {
                bands = disc(new Random(scene.hashCode()));
            } else if (!scene.equals("bands")) {
                Random random = new Random(5);
                for (String part : scene.split("\\+")) {
                    String[] p = part.split("@");
                    int digit = p[0].length() - 1;
                    bands.add(new Band(p[0].substring(0, digit), p[0].charAt(digit) - '0', Float.parseFloat(p[1]), 0f, 360f * random.nextFloat()));
                }
            }
            float outer = 0f, middle = 0f;
            for (Band band : bands) {
                outer = Math.max(outer, band.radius + 128f);
                middle += band.radius / bands.size();
            }
            if (whole) {
                zoom = TILE / 2f / (outer * 1.05f);
            }
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                if (option.startsWith("turn")) turn = Float.parseFloat(option.substring(4));
                if (option.equals("warm")) light = WARM;
                if (option.startsWith("light")) light = Booms.rgb(option.substring(5).replace('-', ','));
            }
            Rocks.view(zoom);
            float half = TILE / 2f / zoom;
            if (!options.contains("black")) {
                Rocks.picture(core.resolve("graphics/backgrounds/background" + (options.contains("bright") ? 5 : 4) + ".jpg"), 0, 0, 2 * half, 2 * half, 0, Color.WHITE, 1f, false);
            }
            if (scene.equals("bands")) {
                for (int i = 0; i < 8; i++) {
                    Path sheet = sheet(i < 4 ? "dust" : "ice", look);
                    float x = -1024f + 256f * i, height = repeat(sheet).height();
                    Rocks.region(sheet, x, -half, x + 256f, half, (i % 4) / 4f, 0f, (i % 4 + 1) / 4f, 2 * half / height);
                }
                return;
            }
            if (!whole) {
                GL11.glTranslatef(-middle, 0f, 0f);
            }
            if (options.contains("planet")) {
                Rocks.planet(0f, 0f, 0.35f * (bands.get(0).radius - 128f));
            }
            for (Band band : bands) {
                band(band, sheet(band.kind, look), light, turn);
            }
        }

        /** The accretion disc of a black hole as AccretionDiskGenPlugin makes it. */
        static List<Band> disc(Random random) {
            List<Band> bands = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                bands.add(new Band(random.nextBoolean() ? "ice" : "dust", random.nextInt(2), 2978f - 89.6f * i, 2f + random.nextFloat() * 5f, 360f * random.nextFloat()));
            }
            return bands;
        }

        static Rocks.Picture repeat(Path sheet) throws Exception {
            Rocks.bind(sheet);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
            return Rocks.load(sheet);
        }

        static Path sheet(String kind, String look) {
            if (look.equals("vanilla") || kind.equals("special")) {
                return core.resolve("graphics/planets/rings_" + kind + "0.png");
            }
            if (kind.equals("asteroids")) {
                return Rocks.ours("rings_asteroids");
            }
            return draft("rings", "graphics/svfx/rings").resolve("svfx_rings_" + kind + ".png");
        }

        /** See RingBand.render. A band in a disc winds inwards and fades in its first and last turn. */
        static void band(Band band, Path sheet, Color light, float turn) throws Exception {
            var picture = repeat(sheet);
            float strongest = Math.max(light.getRed(), Math.max(light.getGreen(), light.getBlue()));
            float share = 1f - 0.33f + 0.33f * 255f / strongest; // a third of the way to full brightness
            float red = light.getRed() * share / 255f, green = light.getGreen() * share / 255f, blue = light.getBlue() * share / 255f;
            float width = 256f, inner = band.radius - width / 2f, segments = Math.round(2 * Math.PI * band.radius / 50f);
            float step = Math.max(1f, Math.round(50f / picture.height() * segments)) / segments;
            float left = band.index * 256f / picture.width(), right = left + 256f / picture.width() - 0.001f;
            boolean spiral = band.turns > 0f;
            float turns = spiral ? Math.max(2f, inner / (width * band.turns)) : 1f, v = 0f;
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glPushMatrix();
            GL11.glRotatef(band.angle + turn, 0f, 0f, 1f);
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            for (int i = 0; spiral ? i < segments * turns : i <= segments; i++) {
                float in = inner, alpha = 1f, angle = (float) (2 * Math.PI * i / segments);
                if (spiral) {
                    in *= (float) Math.sqrt(1f - i / (segments * turns));
                    alpha = i > segments * (turns - 1) ? (segments * turns - i) / segments : i / segments;
                }
                GL11.glColor4f(red, green, blue, Math.max(0f, Math.min(1f, alpha)));
                float cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
                GL11.glTexCoord2f(left, v);
                GL11.glVertex2f(cos * in, sin * in);
                GL11.glTexCoord2f(right, v);
                GL11.glVertex2f(cos * (in + width), sin * (in + width));
                v += step * in / inner;
            }
            GL11.glEnd();
            GL11.glPopMatrix();
        }
    }

    /**
     * Nebulas and hyperspace clouds: clouds:sheet:look[:option...]
     *   sheet = nebula (violet), blue, amber, hyper
     *   look  = vanilla, ours (CLOUDS=folder in front of preview.sh takes svfx_nebula*.png and svfx_hyperspace*.png from there)
     *   options = a number (pixels per unit; the game allows 0.33 to 2 on the map, 0.5 to 2 in battle), battle (as battle clouds),
     *             storm (hyperspace, half of it storming), glow (its flashes at full strength), abyss0.5 (how deep in the abyss),
     *             alone (each of the 16 clouds by itself, turned, as in the starscape view of the sector map), cells (the picture as it is),
     *             ships (a fleet, or warships in battle), black, bright, at3 (another place), move12 (units to the side), 5s (time, for the wobble)
     * Follows BaseTiledTerrain.renderSubArea, NebulaTerrainPlugin, HyperspaceTerrainPlugin.renderQuad and combat.entities.terrain.Cloud,
     * with their random seeds. Only which tiles are filled is made up.
     */
    static class Clouds {
        static final int WIDE = 128;

        static void draw(String kind, String look, List<String> options) throws Exception {
            boolean hyper = kind.equals("hyper"), battle = options.contains("battle");
            float zoom = 1f, time = 0f, abyss = 0f, move = 0f;
            int at = 0;
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                if (option.matches("[0-9.]+s")) time = Float.parseFloat(option.replace("s", ""));
                if (option.matches("at[0-9]+")) at = Integer.parseInt(option.substring(2));
                if (option.startsWith("abyss")) abyss = Float.parseFloat(option.substring(5));
                if (option.startsWith("move")) move = Float.parseFloat(option.substring(4));
            }
            Path sheet = sheet(kind, look);
            Rocks.view(zoom);
            float half = TILE / 2f / zoom;
            if (!options.contains("black")) {
                // The game's backgrounds keep their size when the map is zoomed
                String back = hyper ? "hyperspace_bg_cool" : options.contains("bright") ? "background3" : "background4";
                sky(back, half);
                if (abyss > 0) {
                    GL11.glDisable(GL11.GL_TEXTURE_2D);
                    GL11.glColor4f(0f, 0f, 0f, Math.min(1f, abyss));
                    Rocks.corners(-half, -half, half, half, 0, 0, 1, 1);
                    GL11.glEnable(GL11.GL_TEXTURE_2D);
                }
            }
            Rings.repeat(sheet);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            if (options.contains("cells")) {
                Rocks.corners(-half, -half, half, half, 0, 0, 1, 1);
                return;
            }
            if (options.contains("alone")) {
                Random random = new Random(3);
                for (int i = 0; i < 16; i++) {
                    GL11.glBegin(GL11.GL_QUADS);
                    quad((i % 4 - 1.5f) * half / 2, (1.5f - i / 4) * half / 2, half / 4, random.nextFloat() * 360f, i % 4, 3 - i / 4, null);
                    GL11.glEnd();
                }
                return;
            }
            if (battle) {
                float x = at * 1700f, y = at * 900f;
                GL11.glTranslatef(-x - move, -y, 0f);
                battle(x, y, half);
                if (options.contains("ships")) {
                    ship("onslaught", x - 60, y - 40, 35, 1f);
                    ship("lasher", x + 200, y + 160, 200, 1f);
                    ship("wolf", x + 150, y - 190, 120, 1f);
                    ship("talon", x - 210, y + 180, 300, 1f);
                }
                return;
            }
            float size = hyper ? 200f : 400f, x = (at * 9 + 0.5f) * size, y = (at * 5 + 0.5f) * size;
            GL11.glTranslatef(-x - move, -y, 0f);
            if (hyper) {
                hyper(x, y, half, options, look, sheet, time, 1f - Math.min(1f, abyss), null);
                return;
            }
            tiles(x, y, half, size, 0, 1f, null, null);
            if (options.contains("ships")) {
                fleet(x, y);
                Rings.repeat(sheet);
            }
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1f, 1f, 1f, 0.2f);
            tiles(x, y, half, size, 0, 1f, null, null);
        }

        /** The middle of a background. */
        static void sky(String name, float half) throws Exception {
            float crop = Math.min(1f, TILE / 2048f);
            Rocks.region(core.resolve("graphics/backgrounds/" + name + ".jpg"), -half, -half, half, half, 0.5f - crop / 2, 0.5f - crop / 2, 0.5f + crop / 2, 0.5f + crop / 2);
        }

        static Path sheet(String kind, String look) {
            if (look.equals("vanilla")) {
                return core.resolve("graphics/terrain/" + switch (kind) {
                    case "nebula" -> "nebula";
                    case "blue" -> "nebula512_blue";
                    case "amber" -> "nebula_amber";
                    case "glow" -> "deep_hyperspace_blue_glow";
                    default -> "deep_hyperspace2";
                } + ".png");
            }
            return draft("clouds", "graphics/svfx/clouds").resolve("svfx_" + switch (kind) {
                case "nebula" -> "nebula";
                case "glow" -> "hyperspace_glow";
                case "hyper" -> "hyperspace";
                default -> "nebula_" + kind;
            } + ".png");
        }

        /** 0 to 1, smooth, about the same over a few tiles */
        static float smooth(float x, float y, int seed) {
            int left = (int) Math.floor(x), low = (int) Math.floor(y);
            float fx = x - left, fy = y - low;
            fx = fx * fx * (3 - 2 * fx);
            fy = fy * fy * (3 - 2 * fy);
            float[] v = new float[4];
            for (int i = 0; i < 4; i++) {
                v[i] = new Random((left + i % 2) * 73856093L ^ (low + i / 2) * 19349663L ^ seed * 83492791L).nextFloat();
            }
            return (v[0] * (1 - fx) + v[1] * fx) * (1 - fy) + (v[2] * (1 - fx) + v[3] * fx) * fy;
        }

        /** Starts inside a cloud, not far from its edge */
        static boolean filled(int i, int j) {
            i += 6;
            j += 11;
            return 0.65f * smooth(i / 5f, j / 5f, 1) + 0.35f * smooth(i / 2f, j / 2f, 2) > 0.44f;
        }

        /** Clouds of the map. @param pass 0 all tiles, 1 storms, 2 flashes. @param wobble null for nebulas, or the time for hyperspace */
        static void tiles(float x, float y, float half, float size, int pass, float light, float[] wobble, Storms storm) {
            float big = 2.5f * size;
            int reach = (int) Math.ceil((half + big) / size), ci = (int) Math.floor(x / size), cj = (int) Math.floor(y / size);
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = ci - reach; i <= ci + reach; i++) {
                for (int j = cj - reach; j <= cj + reach; j++) {
                    if (!filled(i, j)) continue;
                    // The game takes both from one Random(tileSeed) that runs over all tiles
                    Random cell = new Random(i * 341873128712L + j * 132897987541L);
                    int column = (int) (cell.nextFloat() * 4), row = (int) (cell.nextFloat() * 4);
                    Random random = new Random((long) (i + (float) j * WIDE) * 1000000);
                    float angle = random.nextFloat() * 360f, off = big * 0.25f;
                    float cx = (i + 0.5f) * size - off / 2 + off * random.nextFloat(), cy = (j + 0.5f) * size - off / 2 + off * random.nextFloat();
                    if (wobble == null) {
                        quad(cx, cy, big / 2, angle, column, row, null);
                        continue;
                    }
                    long seed = (long) (cx - big / 2 + (cy - big / 2) * WIDE) * 1000000;
                    random = new Random(seed);
                    angle = random.nextFloat() * 360f;
                    float[] corners = new float[8];
                    for (int c = 0; c < 4; c++) {
                        corner(random, 2 * big, wobble[0], corners, c);
                    }
                    boolean storms = storm != null ? storm.storms(i, j) : smooth(i / 4f, j / 4f, 9) > 0.5f;
                    float strength = pass == 0 ? 1f : storms ? pass == 1 ? 1f : 0.35f + 0.65f * new Random(seed + 5).nextFloat() : 0f;
                    if (pass == 2 && new Random(seed + 9).nextFloat() > 0.3f) strength = 0f; // only some flash at the same time
                    if (pass == 2 && storm != null) strength = storm.flash(i, j);
                    if (strength == 0f) continue;
                    GL11.glColor4f(light, light, light, strength);
                    if (pass == 2) {
                        random = new Random(seed + 1234);
                        for (int c = 0; c < 8; c++) {
                            corners[c] += random.nextFloat() * 150f - 75f;
                        }
                    }
                    quad(cx, cy, pass == 2 ? big * 0.75f : big / 2, angle, column, row, corners);
                }
            }
            GL11.glEnd();
        }

        /** HyperspaceTerrainPlugin.getThetaAndRadius */
        static void corner(Random random, float around, float time, float[] corners, int c) {
            double min = -2 * Math.PI * (random.nextFloat() * 3 + 1), max = 2 * Math.PI * (random.nextFloat() * 3 + 1);
            double rate = Math.toRadians(30 + 70 * random.nextFloat()) / 2;
            double theta = min + (max - min) * swing(random.nextFloat() + time / (2 * (max - min) / rate));
            double radius = around * 0.025 * swing(random.nextFloat() + time / 8);
            corners[2 * c] = (float) (Math.sin(theta) * radius);
            corners[2 * c + 1] = (float) (Math.cos(theta) * radius);
        }

        static double swing(double progress) {
            progress -= (int) progress;
            return progress < 0.5 ? progress * 2 : (1 - progress) * 2;
        }

        /** @param storm null for clouds without lightning */
        static void hyper(float x, float y, float half, List<String> options, String look, Path sheet, float time, float light, Storms storm)
                throws Exception {
            float[] wobble = {time};
            GL11.glColor4f(light, light, light, 1f);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE); // BASE, on TERRAIN_6
            tiles(x, y, half, 200f, 0, light, wobble, storm);
            if (options.contains("glow") || storm != null) { // FLASH, on TERRAIN_6A
                Rings.repeat(sheet("glow", look));
                tiles(x, y, half, 200f, 2, light, wobble, storm);
            }
            if (storm != null) storm.below(); // TERRAIN_6B
            Rings.repeat(sheet);
            GL11.glColor4f(light, light, light, 1f);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA); // BASE_OVER, on TERRAIN_7
            tiles(x, y, half, 200f, 0, light, wobble, storm);
            if (storm != null) storm.above(); // TERRAIN_7A
            if (options.contains("ships")) {
                fleet(x, y);
                Rings.repeat(sheet);
            }
            if (options.contains("storm") || options.contains("glow") || storm != null) { // GLOW, on TERRAIN_8
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                tiles(x, y, half, 200f, 1, light, wobble, storm);
            }
            if (storm != null) storm.struck(); // TERRAIN_8
        }

        /** Squares of 312.5 units on a grid of 125, never turned. The thickness is made up, its spread is the game's. */
        static void battle(float x, float y, float half) {
            int reach = (int) Math.ceil(half / 125f) + 2, ci = Math.round(x / 125f), cj = Math.round(y / 125f);
            GL11.glBegin(GL11.GL_QUADS);
            for (int i = ci - reach; i <= ci + reach; i++) {
                for (int j = cj - reach; j <= cj + reach; j++) {
                    Random random = new Random(i * 341873128712L + j * 132897987541L);
                    float dense = 0.6f * smooth(i / 6f, j / 6f, 4) + 0.4f * smooth(i / 2f, j / 2f, 5);
                    if (random.nextFloat() > 2.4f * (dense - 0.25f)) continue;
                    GL11.glColor4f(1f, 1f, 1f, Math.max(0.25f, Math.min(1f, 1.8f * smooth(i / 1.7f, j / 1.7f, 6) - 0.4f)));
                    quad(i * 125f + 62.5f, j * 125f + 62.5f, 156.25f, 0f, (int) (random.nextFloat() * 4), (int) (random.nextFloat() * 4), null);
                }
            }
            GL11.glEnd();
        }

        /** Same corners and order as BaseTiledTerrain.renderQuad, row 0 at the bottom of the picture. @param corners how far each one is moved */
        static void quad(float cx, float cy, float half, float angle, int column, int row, float[] corners) {
            float cos = half * (float) Math.cos(Math.toRadians(angle)), sin = half * (float) Math.sin(Math.toRadians(angle));
            float[] m = corners == null ? new float[8] : corners;
            float u = column * 0.25f, v = row * 0.25f;
            GL11.glTexCoord2f(u, v);
            GL11.glVertex2f(cx - cos + sin + m[0], cy - sin - cos + m[1]);
            GL11.glTexCoord2f(u, v + 0.25f);
            GL11.glVertex2f(cx - cos - sin + m[2], cy - sin + cos + m[3]);
            GL11.glTexCoord2f(u + 0.25f, v + 0.25f);
            GL11.glVertex2f(cx + cos - sin + m[4], cy + sin + cos + m[5]);
            GL11.glTexCoord2f(u + 0.25f, v);
            GL11.glVertex2f(cx + cos + sin + m[6], cy + sin - cos + m[7]);
        }

        /** In the sizes of the game, see the constructor of CampaignFleetMemberView. */
        static void fleet(float x, float y) throws Exception {
            ship("onslaught", x, y, 60, 0.07f);
            ship("eagle", x + 28, y - 11, 60, 0.08f);
            ship("hammerhead", x - 25, y + 9, 60, 0.09f);
            ship("wolf", x + 6, y + 27, 60, 0.11f);
        }

        static void ship(String name, float x, float y, float facing, float scale) throws Exception {
            var hull = Booms.hull(name);
            Rocks.picture(hull.sprite(), x, y, hull.width() * scale, hull.height() * scale, facing - 90, Color.WHITE, 1f, false);
        }
    }

    /**
     * Gas and ice giants, drawn step by step as in the game's Planet.render3d: giant:look[:option...]
     *   look  = gas_giant, ice_giant, US_gas_giant, US_gas_giantB, US_fluorescent (as they are without us), or one of our pictures: cream, ...
     *   options = r350 (radius in pixels; 700, 350 and 117 are the campaign map at zoom 0.5, 1 and 3, 640 is the colony screen), R350 (radius in
     *             units, for the edge band), h1 (height of the light: the game swings from 1 to 0 and back), from20 (direction of the star in degrees),
     *             battle (the type's own light), white (white star), tint180-160-150, turn90, pitch100, tilt-10, haze0 (strength of our haze),
     *             edge0.5 (strength of the edge band), cloud220-174-96-200 and rim140-100-45-140 (colours of clouds and edge), skyclouds1
     *             (another cloud picture instead of the haze), above90 (how far the clouds have turned), bare (no clouds, no
     *             edge), live10 (our clouds have drifted for 10 seconds; MEASURE=300 in front also measures how long that takes),
     *             star255-240-220 (colour of the light), far1550 (distance of the star in units), air0.5 (thickness of the edge band),
     *             night235-38-8-145 (the game's picture of clouds glows in that colour at night, as on Aka Mainyu),
     *             heat205-165-255-150 (our picture of its heat instead, HEAT=file tries another one), cool (the heat is hidden, as in lists and battles)
     * GIANTS=folder shows drafts.
     */
    static class Giants {
        record Type(String surface, String clouds, Color cloud, Color edge, float thickness, float tilt, float pitch, float[] light, boolean glows) {}

        static final float[] SIDE = {5, -2, 3};
        static final String US = "../mods/Unknown Skies/graphics/planets/", US_CLOUDS = US + "US_clouds_textureGiant.png", BANDS = "graphics/planets/clouds_banded01.png";
        /** From the planets.json of the game and of Unknown Skies */
        static final Map<String, Type> TYPES = Map.of(
                "gas_giant", new Type("graphics/planets/gas_giant.jpg", BANDS, new Color(220, 174, 96, 200), new Color(140, 100, 45, 140), 0.18f, -10, -15, SIDE, false),
                "ice_giant", new Type("graphics/planets/ice_giant.jpg", BANDS, new Color(83, 153, 199, 150), new Color(30, 90, 140, 130), 0.2f, 65, -25, new float[]{0, 0, 10}, false),
                "US_gas_giant", new Type(US + "US_planet_textureBlueGiant.jpg", US_CLOUDS, new Color(150, 174, 220, 100), new Color(50, 74, 120, 100), 0.18f, -10, -15, SIDE, false),
                "US_gas_giantB", new Type(US + "US_planet_textureOrangeGiant.jpg", US_CLOUDS, new Color(150, 174, 220, 100), new Color(140, 100, 45, 140), 0.18f, 0, 0, SIDE, false),
                "US_fluorescent", new Type(US + "US_planet_textureFluorescent.jpg", US_CLOUDS, new Color(107, 112, 253, 100), new Color(39, 20, 211, 100), 0.25f, -15, 15, SIDE, true));

        static final Map<Path, Integer> textures = new HashMap<>();

        static void draw(String look, List<String> options) throws Exception {
            float r = 0.42f * TILE, units = 350, height = 0.75f, from = 25, turn = 90, haze = 1, strength = 1, distance = 3000, air = Float.NaN;
            Color tint = Color.WHITE, star = new Color(255, 223, 183), night = null, heat = null;
            Type type = TYPES.get(look);
            Path surface, clouds;
            if (type != null) {
                surface = core.resolve(type.surface);
                clouds = core.resolve(type.clouds);
            } else {
                Path folder = draft("giants", "graphics/svfx/planets");
                surface = folder.resolve("svfx_giant_" + look + ".jpg");
                clouds = folder.resolve("svfx_giant_haze.png");
                boolean glows = look.equals("fluorescent");
                Color edge = glows ? new Color(39, 20, 211, 100) : average(surface, 0.62f, 140);
                type = new Type(null, null, glows ? new Color(150, 150, 255, 255) : average(surface, 1.12f, 255), edge, glows ? 0.25f : 0.18f, -10, -15, SIDE, glows);
            }
            float tilt = type.tilt, pitch = type.pitch;
            Color cloud = type.cloud, rim = type.edge;
            boolean battle = false, bare = false, cool = false;
            float live = -1, above = Float.NaN;
            for (String option : options) {
                if (option.matches("live[0-9.]+")) live = Float.parseFloat(option.substring(4));
                else if (option.matches("r[0-9.]+")) r = Float.parseFloat(option.substring(1));
                else if (option.matches("R[0-9.]+")) units = Float.parseFloat(option.substring(1));
                else if (option.matches("h[0-9.]+")) height = Float.parseFloat(option.substring(1));
                else if (option.startsWith("from")) from = Float.parseFloat(option.substring(4));
                else if (option.startsWith("turn")) turn = Float.parseFloat(option.substring(4));
                else if (option.startsWith("pitch")) pitch = Float.parseFloat(option.substring(5));
                else if (option.startsWith("tilt")) tilt = Float.parseFloat(option.substring(4));
                else if (option.startsWith("haze")) haze = Float.parseFloat(option.substring(4));
                else if (option.startsWith("edge")) strength = Float.parseFloat(option.substring(4));
                else if (option.startsWith("cloud")) cloud = color(option.substring(5));
                else if (option.startsWith("rim")) rim = color(option.substring(3));
                else if (option.startsWith("above")) above = Float.parseFloat(option.substring(5));
                else if (option.startsWith("sky")) clouds = clouds.resolveSibling("svfx_giant_" + option.substring(3) + ".png");
                else if (option.equals("battle")) battle = true;
                else if (option.equals("white")) star = Color.WHITE;
                else if (option.startsWith("star")) star = color(option.substring(4));
                else if (option.startsWith("far")) distance = Float.parseFloat(option.substring(3));
                else if (option.startsWith("air")) air = Float.parseFloat(option.substring(3));
                else if (option.startsWith("night")) night = color(option.substring(5));
                else if (option.startsWith("heat")) heat = color(option.substring(4));
                else if (option.equals("bare")) bare = true;
                else if (option.equals("cool")) cool = true;
                else if (option.startsWith("tint")) tint = color(option.substring(4));
                else throw new IllegalArgumentException("Unknown option " + option);
            }
            Rocks.view(1f);
            Rocks.sky(1f);

            // CampaignPlanet.render: the light stands at the star, 0.75 * distance * (1.5 * height - 0.5) above the plane
            float far = distance * r / units;
            float x = (float) Math.cos(Math.toRadians(from)) * far, y = (float) Math.sin(Math.toRadians(from)) * far, z = far * 0.75f * (1.5f * height - 0.5f);
            if (battle) {
                x = type.light[0] * r; // the constant is in planet radii
                y = type.light[1] * r;
                z = type.light[2] * r;
            }
            light(x, y, z, star);

            if (live >= 0) {
                flow(surface, live, false);
                if (Files.exists(wind(clouds))) flow(clouds, live, true);
            }
            GL11.glEnable(GL11.GL_LIGHTING);
            smooth(surface);
            material(tint, 1f);
            sphere(r, tilt, pitch, turn);
            material(tint, 0.37f);
            sphere(r + 0.25f, tilt, pitch, turn);
            sphere(r + 0.5f, tilt, pitch, turn);
            if (type.glows || heat != null) { // without the light of the star
                Color glow = heat != null ? heat : new Color(255, 255, 255, 200);
                int warm = heat == null ? 0 : smooth(System.getenv("HEAT") != null ? Path.of(System.getenv("HEAT")) : mod.resolve(stellarvisuals.TidalLock.HEAT));
                GL11.glDisable(GL11.GL_LIGHTING);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GL11.glColor4f(glow.getRed() / 255f, glow.getGreen() / 255f, glow.getBlue() / 255f, glow.getAlpha() / 255f);
                if (cool) stellarvisuals.TidalLock.glow(warm, false);
                sphere(r, tilt, pitch, turn);
                if (cool) stellarvisuals.TidalLock.glow(warm, true);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glEnable(GL11.GL_LIGHTING);
            }
            if (night != null) night(smooth(core.resolve(BANDS)), night, x, y, z, r, tilt, pitch, turn);
            if (!bare && Files.exists(clouds)) {
                smooth(clouds);
                material(cloud, cloud.getAlpha() / 255f * haze);
                sphere(r, tilt, pitch, Float.isNaN(above) ? turn * 1.7f : above);
            }
            dark();
            if (battle) { // there the band is equally bright all around
                x = y = 0;
                z = 1;
            }
            if (Float.isNaN(air)) air = type.thickness;
            if (!bare) edge(rim, air, 62, r, units, x, y, z, star, strength, 1.5);
            if (!bare && night != null) edge(night, air, 62, r, units, -x, -y, z, star, 0.2f * strength, 2);
            if (!bare && heat != null) edge(heat, air, 62, r, units, -x, -y, z, star, 0.2f * strength, 2);
            if (!bare && type.glows) edge(new Color(255, 255, 255, 200), type.thickness, 62, r, units, -x, -y, z, star, 0.2f * strength, 2);
            moving.forEach(stellarvisuals.GiantFlow::end); // the next tile may want the still pictures
            moving.clear();
            GL11.glColor4f(1, 1, 1, 1);
        }

        static Color color(String text) {
            String[] c = text.split("-");
            return new Color(Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2]), c.length > 3 ? Integer.parseInt(c[3]) : 255);
        }

        /** The star's light on a planet, and what else the game sets before it draws one. */
        static void light(float x, float y, float z, Color star) {
            GL11.glEnable(GL11.GL_LIGHT0);
            GL11.glLight(GL11.GL_LIGHT0, GL11.GL_POSITION, floats(x, y, z, 1));
            GL11.glLight(GL11.GL_LIGHT0, GL11.GL_DIFFUSE, floats(star.getRed() / 255f, star.getGreen() / 255f, star.getBlue() / 255f, 1));
            GL11.glLight(GL11.GL_LIGHT0, GL11.GL_AMBIENT, floats(1, 1, 1, 1));
            GL11.glLight(GL11.GL_LIGHT0, GL11.GL_SPECULAR, floats(0, 0, 0, 1));
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        }

        static void dark() {
            GL11.glDisable(GL11.GL_LIGHTING);
            GL11.glDisable(GL11.GL_LIGHT0);
            GL11.glDisable(GL11.GL_CULL_FACE);
        }

        /** Lights that a planet has at night: they are lit from the other side, less steeply, and drawn twice. */
        static void night(int picture, Color glow, float x, float y, float z, float r, float tilt, float pitch, float turn) {
            float[] c = glow.getRGBColorComponents(null);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, picture);
            GL11.glLight(GL11.GL_LIGHT0, GL11.GL_POSITION, floats(-x, -y, -0.75f * z, 1));
            GL11.glMaterial(GL11.GL_FRONT, GL11.GL_AMBIENT, floats(0, 0, 0, glow.getAlpha() / 255f));
            GL11.glMaterial(GL11.GL_FRONT, GL11.GL_DIFFUSE, floats(c[0], c[1], c[2], glow.getAlpha() / 255f));
            sphere(r, tilt, pitch, turn);
            sphere(r, tilt, pitch, turn);
            GL11.glLight(GL11.GL_LIGHT0, GL11.GL_POSITION, floats(x, y, z, 1));
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        }

        /** Lets the clouds drift for some seconds, with the class the game uses. Draws into the loaded picture. */
        static void flow(Path surface, float seconds, boolean clouds) throws Exception {
            int wind = smooth(wind(surface)), picture = smooth(surface);
            var flow = new stellarvisuals.GiantFlow(shader("giant", "giant", false), picture, wind, clouds);
            if (MEASURE > 0) {
                long start = finished();
                for (int i = 0; i < MEASURE; i++) flow.draw(0.1f);
                System.out.printf("%.3f ms for each new picture%n", (finished() - start) / 1e6 / MEASURE);
            }
            flow.draw(seconds);
            moving.add(flow);
        }

        static final List<stellarvisuals.GiantFlow> moving = new ArrayList<>();

        static Path wind(Path picture) {
            Path wind = picture.resolveSibling(picture.getFileName().toString().replaceAll("[.]...$", "_wind.png"));
            return Files.exists(wind) ? wind : mod.resolve("graphics/svfx/planets").resolve(wind.getFileName());
        }

        /** The bright band around the planet, 64 parts, brightest exactly on the edge */
        static void edge(Color color, float thickness, float least, float r, float units, float x, float y, float z, Color star, float strength, double power) throws Exception {
            float wide = Math.max(units * thickness, least) * r / units, inner = r - 0.4f * wide, outer = r + 0.6f * wide;
            float plane = (float) Math.sqrt(x * x + y * y), q = plane / (float) Math.sqrt(plane * plane + z * z);
            float alpha = color.getAlpha() / 255f, bright = 1;
            float[] c = color.getRGBColorComponents(null), s = star.getRGBColorComponents(null);
            if (!star.equals(Color.WHITE)) {
                float mix = 0.8f * Math.min(1, (3 - s[0] - s[1] - s[2]) / 3f);
                for (int i = 0; i < 3; i++) c[i] += (s[i] - c[i]) * mix;
                bright = 0.3f * s[0] + 0.59f * s[1] + 0.11f * s[2];
                alpha = 1;
            }
            smooth(core.resolve("graphics/planets/atmosphere2.png"));
            GL11.glBegin(GL11.GL_QUAD_STRIP);
            for (int i = 0; i <= 64; i++) {
                double angle = i * Math.PI / 32;
                double away = Math.abs(Math.IEEEremainder(angle - Math.atan2(y, x), 2 * Math.PI)) / Math.PI;
                GL11.glColor4f(c[0] * bright, c[1] * bright, c[2] * bright, strength * alpha * (float) (1 - q + q * Math.pow(1 - away, power)));
                GL11.glTexCoord2f(0.5f, 0.01f);
                GL11.glVertex2d(Math.cos(angle) * inner, Math.sin(angle) * inner);
                GL11.glTexCoord2f(0.5f, 0.99f);
                GL11.glVertex2d(Math.cos(angle) * outer, Math.sin(angle) * outer);
            }
            GL11.glEnd();
        }

        static void sphere(float r, float tilt, float pitch, float turn) {
            GL11.glPushMatrix();
            GL11.glRotatef(tilt, 0, 0, 1);
            GL11.glRotatef(pitch, 1, 0, 0);
            GL11.glRotatef(turn, 0, 1, 0);
            GL11.glRotatef(-90, 1, 0, 0);
            var ball = new org.lwjgl.util.glu.Sphere();
            ball.setTextureFlag(true);
            ball.draw(r, 32, 32);
            GL11.glPopMatrix();
        }

        static void material(Color c, float alpha) {
            float[] v = c.getRGBColorComponents(null);
            GL11.glMaterial(GL11.GL_FRONT, GL11.GL_AMBIENT, floats(v[0] * 0.2f, v[1] * 0.2f, v[2] * 0.2f, alpha));
            GL11.glMaterial(GL11.GL_FRONT, GL11.GL_DIFFUSE, floats(v[0], v[1], v[2], alpha));
            GL11.glMaterial(GL11.GL_FRONT, GL11.GL_SPECULAR, floats(0, 0, 0, 1));
        }

        static java.nio.FloatBuffer floats(float... values) {
            return BufferUtils.createFloatBuffer(4).put(values).flip();
        }

        /** With mipmaps and repeating, as the game loads them */
        static int smooth(Path file) throws Exception {
            Integer id = textures.get(file);
            if (id == null) {
                textures.put(file, id = texture(file));
                GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
            }
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
            return id;
        }

        /** The average colour of a surface, times a factor */
        static Color average(Path file, float factor, int alpha) throws Exception {
            BufferedImage img = ImageIO.read(file.toFile());
            double[] sum = new double[4];
            for (int y = 0; y < img.getHeight(); y += 4) {
                double weight = Math.sin((y + 0.5) / img.getHeight() * Math.PI);
                for (int x = 0; x < img.getWidth(); x += 4) {
                    int p = img.getRGB(x, y);
                    sum[0] += weight * (p >> 16 & 255);
                    sum[1] += weight * (p >> 8 & 255);
                    sum[2] += weight * (p & 255);
                    sum[3] += weight;
                }
            }
            return new Color((int) Math.min(255, sum[0] / sum[3] * factor), (int) Math.min(255, sum[1] / sum[3] * factor),
                    (int) Math.min(255, sum[2] / sum[3] * factor), alpha);
        }
    }

    /**
     * City lights, on a planet drawn step by step as in the game's Planet.render3d: city:world:look[:option...]
     *   world = one of tools/worlds.tsv (the colonized worlds of the game)
     *   look  = none, vanilla (the lights the world has without us), ours
     *   options = r150 (radius in pixels, normally the size on the campaign map at normal zoom), zoom2 (that much larger), h0.3 (height of the light: the
     *             game swings from 1 to 0 and back), from20 (direction of the star), turn90, above90 (how far the clouds have turned), bare (no
     *             clouds, no air), size6 (another size of the colony), alive0.5, damage0.4, flat (only the picture of the lights), seed3 (other places),
     *             strong1.5, roads2 (try other values), white (white star), aurora (paint the glow of the world below the lights),
     *             far4000 (distance of the star), keep (use our picture of the lights again for the next tiles of this world, for films),
     *             curtains1 (draw an aurora of our own instead), t12 (the moving aurora of Nachiketa and Raesvelg after 12 seconds, without it the still one)
     * MEASURE=1 in front prints how long planning and painting take. Runs the classes in the jar, so build first.
     */
    static class Cities {
        static final Map<String, Map<String, String>> worlds = new HashMap<>();
        /** Pictures of our lights that were painted with "keep". */
        static final Map<String, Integer> kept = new HashMap<>();

        static Map<String, String> world(String id) throws Exception {
            if (worlds.isEmpty()) {
                List<String> lines = Files.readAllLines(mod.resolve("tools/worlds.tsv"));
                String[] names = lines.get(1).split("\t");
                for (String line : lines.subList(2, lines.size())) {
                    String[] fields = line.split("\t", -1);
                    Map<String, String> world = new HashMap<>();
                    for (int i = 0; i < fields.length; i++) world.put(names[i], fields[i]);
                    worlds.put(fields[0], world);
                }
            }
            if (!worlds.containsKey(id)) throw new IllegalArgumentException("Unknown world " + id);
            return worlds.get(id);
        }

        static void draw(String id, String style, List<String> options) throws Exception {
            Map<String, String> w = world(id);
            float units = Float.parseFloat(w.get("radius")), r = units, height = 0.4f, from = 35, turn = 90, above = 200, size = Float.parseFloat(w.get("size")), alive = 1, damage = 0;
            float curtains = 0, moved = -1, distance = 3000;
            boolean bare = false, flat = false, aurora = false, keep = options.contains("keep");
            long seed = stellarvisuals.CityLooks.seed(id);
            Color star = Giants.color(w.get("star"));
            stellarvisuals.CityLights.strength = stellarvisuals.CityLights.roads = 1f;
            for (String option : options) {
                if (option.matches("r[0-9.]+")) r = Float.parseFloat(option.substring(1));
                else if (option.startsWith("zoom")) r = units * Float.parseFloat(option.substring(4));
                else if (option.matches("h[0-9.]+")) height = Float.parseFloat(option.substring(1));
                else if (option.startsWith("from")) from = Float.parseFloat(option.substring(4));
                else if (option.startsWith("turn")) turn = Float.parseFloat(option.substring(4));
                else if (option.startsWith("above")) above = Float.parseFloat(option.substring(5));
                else if (option.startsWith("size")) size = Float.parseFloat(option.substring(4));
                else if (option.startsWith("alive")) alive = Float.parseFloat(option.substring(5));
                else if (option.startsWith("damage")) damage = Float.parseFloat(option.substring(6));
                else if (option.startsWith("strong")) stellarvisuals.CityLights.strength = Float.parseFloat(option.substring(6));
                else if (option.startsWith("roads")) stellarvisuals.CityLights.roads = Float.parseFloat(option.substring(5));
                else if (option.startsWith("seed")) seed += Long.parseLong(option.substring(4));
                else if (option.equals("bare")) bare = true;
                else if (option.equals("flat")) flat = true;
                else if (option.startsWith("far")) distance = Float.parseFloat(option.substring(3));
                else if (option.equals("aurora")) aurora = true;
                else if (option.matches("t[0-9.]+")) moved = Float.parseFloat(option.substring(1));
                else if (option.startsWith("curtains")) curtains = Float.parseFloat(option.substring(8));
                else if (option.equals("white")) star = Color.WHITE;
                else if (!option.equals("keep")) throw new IllegalArgumentException("Unknown option " + option);
            }
            Path surface = core.resolve(w.get("surface")), known = core.resolve(w.get("glow")); // the lights that the world has without us
            int lights = 0;
            Color glow = w.get("glowColor").isEmpty() ? Color.WHITE : Giants.color(w.get("glowColor"));
            boolean night = Boolean.parseBoolean(w.get("night"));
            if (style.equals("vanilla") && !w.get("glow").isEmpty()) {
                lights = Giants.smooth(known);
            } else if (style.equals("ours") && keep && kept.containsKey(id)) {
                lights = kept.get(id);
                glow = stellarvisuals.CityLooks.light(stellarvisuals.CityLooks.of(id, w.get("type"), java.util.Set.of(w.get("conditions").split(" "))::contains), star);
                night = true;
            } else if (style.equals("ours")) {
                int loaded = Giants.smooth(surface), width = units < 90 ? 1024 : 2048;
                long start = System.nanoTime();
                var ground = stellarvisuals.CityLights.Surface.read(loaded);
                long read = System.nanoTime();
                java.util.Set<String> conditions = java.util.Set.of(w.get("conditions").split(" "));
                var look = stellarvisuals.CityLooks.of(id, w.get("type"), conditions::contains);
                var plan = look.traced() ? null : new stellarvisuals.CityPlan(seed, look, ground);
                long planned = System.nanoTime();
                var picture = new stellarvisuals.CityLights(plan, look, new stellarvisuals.CityLights.State(size, alive, damage), units, width);
                if (aurora) {
                    picture.under(stellarvisuals.CityLights.Surface.read(Giants.smooth(known)), glow, star);
                }
                if (look.traced()) {
                    picture.trace(stellarvisuals.CityLights.Surface.read(Giants.smooth(known)), Float.parseFloat(w.get("size")), glow, star);
                }
                boolean moving = moved >= 0 && look.sky() == stellarvisuals.CityLooks.Sky.AURORA;
                if (!moving && (curtains > 0 || look.sky() == stellarvisuals.CityLooks.Sky.AURORA)) picture.aurora(glow, curtains > 0 ? curtains : stellarvisuals.CityLights.AURORA);
                lights = GL11.glGenTextures();
                picture.upload(lights);
                if (moving) {
                    var flow = new stellarvisuals.AuroraFlow(shader("giant", "aurora", false), lights, width, picture.pixels(BufferUtils.createByteBuffer(stellarvisuals.CityLights.bytes(width))), glow, look, moved);
                    flow.draw(0);
                    if (MEASURE > 0) {
                        long begin = finished();
                        for (int i = 0; i < 300; i++) flow.draw(0);
                        System.out.printf("aurora of %s: %.3f ms for one picture%n", id, (finished() - begin) / 300e6);
                    }
                    flow.end();
                }
                long end = finished();
                if (MEASURE > 0 && plan != null) {
                    System.out.printf("%s: read %.1f, plan %.1f, paint %.1f ms, %s, %d towns, %d villages, %d roads%n", id, (read - start) / 1e6, (planned - read) / 1e6, (end - planned) / 1e6,
                            plan.kind, plan.towns.size(), plan.villages.size(), plan.roads.size());
                }
                glow = stellarvisuals.CityLooks.light(look, star);
                night = true;
                if (keep) kept.put(id, lights);
            }
            Rocks.view(1f);
            if (flat) {
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                GL11.glDisable(GL11.GL_BLEND);
                GL11.glColor4f(1, 1, 1, 1);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, lights);
                GL11.glBegin(GL11.GL_QUADS);
                for (int[] c : new int[][]{{0, 0}, {1, 0}, {1, 1}, {0, 1}}) {
                    GL11.glTexCoord2f(c[0], c[1]);
                    GL11.glVertex2f((c[0] - 0.5f) * TILE, (c[1] - 0.5f) * TILE / 2f);
                }
                GL11.glEnd();
                GL11.glEnable(GL11.GL_BLEND);
                if (style.equals("ours") && !keep) GL11.glDeleteTextures(lights);
                return;
            }
            Rocks.sky(1f);

            float far = distance * r / units, tilt = Float.parseFloat(w.get("tilt")), pitch = Float.parseFloat(w.get("pitch"));
            float x = (float) Math.cos(Math.toRadians(from)) * far, y = (float) Math.sin(Math.toRadians(from)) * far, z = far * 0.75f * (1.5f * height - 0.5f);
            Giants.light(x, y, z, star);
            GL11.glEnable(GL11.GL_LIGHTING);
            Color tint = Giants.color(w.get("tint"));
            Giants.smooth(surface);
            Giants.material(tint, 1f);
            Giants.sphere(r, tilt, pitch, turn);
            Giants.material(tint, 0.37f);
            Giants.sphere(r + 0.25f, tilt, pitch, turn);
            Giants.sphere(r + 0.5f, tilt, pitch, turn);
            if (lights != 0 && night) {
                Giants.night(lights, glow, x, y, z, r, tilt, pitch, turn);
            } else if (lights != 0) {
                float[] c = glow.getRGBColorComponents(null);
                GL11.glDisable(GL11.GL_LIGHTING);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, lights);
                GL11.glColor4f(c[0], c[1], c[2], glow.getAlpha() / 255f);
                Giants.sphere(r, tilt, pitch, turn);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glEnable(GL11.GL_LIGHTING);
            }
            if (!bare && !w.get("clouds").isEmpty()) {
                Color cloud = Giants.color(w.get("cloudColor"));
                Giants.smooth(core.resolve(w.get("clouds")));
                Giants.material(cloud, cloud.getAlpha() / 255f);
                Giants.sphere(r, tilt, pitch, above);
            }
            Giants.dark();
            float thickness = Float.parseFloat(w.get("thickness")), least = Float.parseFloat(w.get("thicknessMin"));
            if (!bare && thickness > 0) {
                Giants.edge(Giants.color(w.get("rim")), thickness, least, r, units, x, y, z, star, 1, 1.5);
                if (lights != 0) Giants.edge(glow, thickness, least, r, units, -x, -y, z, star, 0.2f, 2);
            }
            if (style.equals("ours") && !keep) GL11.glDeleteTextures(lights);
            GL11.glColor4f(1, 1, 1, 1);
        }
    }

    /**
     * A planet on its way around its star, seen by somebody who flies along with it: orbit:world:seconds:look[:option...]
     *   world   = duzahk1 (Aka Mainyu, which its text calls tidally locked), eventide (one day per year, says its text, and the game stops its spin), yav (a
     *             generated giant with an ion storm) or yod2b (the size of a moon of Dassault-Mikoyan with an ion storm, but not its picture)
     *   seconds = since it was at the place where a new game puts it. A day has 10. strip for six moments of one orbit, film8 for eight seconds,
     *             film12x20 for 240 seconds in 12 (one orbit of Aka Mainyu)
     *   look    = game (without us), ours (Aka Mainyu always turns the same side to the star, Eventide has slow clouds), before (our other effects only)
     *   options = a number (pixels per unit), wind15 (degrees that the clouds of ours move over the surface in a second),
     *             slow20 (the clouds move that much slower than everything else, for films of a whole orbit), bare (no clouds, no air), nomark (without
     *             the dot that shows where the star is), nostorm (without the ion storm), notail (without the gas behind the planet), seed3 (another storm),
     *             ground30-22-70 (colour below the heat). ION=file tries another shader for the storm, TAIL=file for its tail
     * The magnetic field of Aka Mainyu's star and Eventide's mirrors are missing. Drawn by Giants and Cities. Build first, TidalLock is in the jar.
     */
    static class Orbits {
        /** @param from direction from the star at the beginning, as in the scripts of the game's systems */
        record Path(float radius, float distance, float days, float from, Color star) {}

        static Path path(String world) {
            return switch (world) {
                case "duzahk1" -> new Path(230, 1550, 24, 0, new Color(255, 240, 220));
                case "yav" -> new Path(285, 3641, 161, 0, new Color(196, 204, 255));
                case "yod2b" -> new Path(75, 2800, 300, 0, new Color(255, 235, 205));
                case "eventide" -> new Path(150, 4000, 200, 30, new Color(255, 235, 205));
                default -> throw new IllegalArgumentException("Unknown world " + world);
            };
        }

        static List<String> strip(String world) {
            return java.util.stream.IntStream.range(0, 6).mapToObj(i -> number(path(world).days * 10 * i / 6)).toList();
        }

        static String number(double value) {
            return String.format(java.util.Locale.ROOT, "%.4f", value);
        }

        static String text(Color c) {
            return c.getRed() + "-" + c.getGreen() + "-" + c.getBlue() + "-" + c.getAlpha();
        }

        static void draw(String world, float time, String look, List<String> options) throws Exception {
            Path path = path(world);
            String ground = text(stellarvisuals.TidalLock.HOT_GROUND);
            boolean yav = world.equals("yav"), moon = world.equals("yod2b");
            float storm = yav ? 438 : moon ? 150 : 300, seed = 0.37f;
            Color rim = yav ? new Color(156, 135, 91, 140) : new Color(138, 118, 255, 245);
            float zoom = world.equals("duzahk1") ? 0.45f : 1f, slow = 1;
            float wind = world.equals("eventide") ? stellarvisuals.TidalLock.SLOW_CLOUDS : stellarvisuals.TidalLock.WIND;
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                else if (option.matches("wind-?[0-9.]+")) wind = Float.parseFloat(option.substring(4));
                else if (option.matches("slow[0-9.]+")) slow = Float.parseFloat(option.substring(4));
                else if (option.startsWith("ground")) ground = option.substring(6);
                else if (option.matches("seed[0-9.]+")) seed = Float.parseFloat(option.substring(4)) * 0.37f % 1;
                else if (!List.of("bare", "nomark", "nostorm", "notail").contains(option)) throw new IllegalArgumentException("Unknown option " + option);
            }
            // CircularOrbit.advance: clockwise. BaseLocation: the light sinks for 10 days and rises for 10. CampaignPlanet.render: where it stands
            float days = time / 10, star = 180 + path.from - 360 * days / path.days, height = Math.abs(1 - days / 10 % 2);
            float above = (float) Math.toDegrees(Math.atan(0.75 * (1.5 * height - 0.5))), r = path.radius * zoom, blown = time / slow;
            List<String> all = new ArrayList<>(List.of("r" + number(r), "from" + number(star), "h" + number(height), "far" + path.distance));
            if (options.contains("bare")) all.add("bare");
            if (moon) {
                all.addAll(List.of("R" + path.radius, "turn" + number(2 * time), "star255-235-205", "rim138-118-255-245", "air0.35"));
                Giants.draw("cream", all);
                storm(path, zoom, star, time, look, options, storm, rim, seed);
            } else if (yav) { // a giant that the game's generator made. It turns as any other
                all.addAll(List.of("R" + path.radius, "tilt12", "turn" + number(90 + 2 * time), "star196-204-255", "rim156-135-91-140", "air0.5", "night120-180-255-70"));
                Giants.draw("cream", all);
                storm(path, zoom, star, time, look, options, storm, rim, seed);
            } else if (world.equals("eventide")) {
                float turn = 90, clouds = look.equals("ours") ? wind : 9;
                all.addAll(List.of("turn" + turn, "above" + number(200 + clouds * blown), "keep"));
                Cities.draw(world, switch (look) {
                    case "game" -> "vanilla";
                    case "ours", "before" -> "ours";
                    default -> throw new IllegalArgumentException("Unknown look " + look);
                }, all);
            } else {
                // Tilt turns the planet on the screen, pitch around a level line, turn around its own axis, in this order from outside to inside
                float tilt = 30, pitch = -5, turn = 90 - 3 * time;
                switch (look) {
                    case "game" -> wind = 18; // its clouds turn by 15 one way and the surface by 3 the other way
                    case "before" -> wind = -0.75f;
                    case "ours" -> {
                        double around = Math.toRadians(star), up = Math.toRadians(above);
                        var stand = stellarvisuals.TidalLock.facing(new float[] {(float) (Math.cos(around) * Math.cos(up)), (float) (Math.sin(around) * Math.cos(up)), (float) Math.sin(up)});
                        tilt = stand.tilt();
                        pitch = stand.pitch();
                        turn = stand.angle();
                    }
                    default -> throw new IllegalArgumentException("Unknown look " + look);
                }
                // Duzahk.java and, for ours, what GiantLooks makes of it
                all.addAll(List.of("R" + path.radius, "tilt" + number(tilt), "pitch" + number(pitch), "turn" + number(turn), "above" + number(turn + 110 + wind * blown),
                        "star255-240-220", "cloud220-174-96-200", "rim138-118-255-245", "air0.5"));
                all.add(look.equals("ours") ? "heat" + text(stellarvisuals.TidalLock.HEAT_COLOR) : "night235-38-8-145");
                if (look.equals("game")) all.add("tint16-16-255");
                else all.addAll(List.of("skyclouds2", "live" + number(blown)));
                if (look.equals("before")) all.add("tint16-15-236");
                if (look.equals("ours")) all.add("tint" + ground);
                Giants.draw(look.equals("game") ? "gas_giant" : "amber", all);
                storm(path, zoom, star, time, look, options, storm, rim, seed);
            }
            if (!options.contains("nomark")) mark(star, path.star);
        }

        /** The ion storm: ours, or the game's strip. @param storm how far it reaches from the planet. @param rim colour of the planet's edge */
        static void storm(Path path, float zoom, float star, float time, String look, List<String> options, float storm, Color rim, float seed) throws Exception {
            if (look.equals("ours") && !options.contains("bare") && !options.contains("nostorm")) {
                var ring = new stellarvisuals.FlareRing(shader("flare", "ion", true));
                float units = 1 / zoom, key = seed, first = zoom;
                if (!options.contains("notail")) {
                    var tail = new stellarvisuals.FlareRing(shader("flare", "tail", true));
                    Pulsars.scaled(zoom, () -> {
                        if (MEASURE > 0) {
                            long start = finished();
                            for (int i = 0; i < MEASURE; i++) tail.drawTail(0, 0, path.radius, path.radius + storm, rim, star, key, time, 1);
                            System.out.printf("%.3f ms for each tail at %.2f pixels per unit%n", (finished() - start) / 1e6 / MEASURE, first);
                        }
                        tail.drawTail(0, 0, path.radius, path.radius + storm, rim, star, key, time, 1);
                    });
                }
                Pulsars.scaled(zoom, () -> {
                    if (MEASURE > 0) {
                        long start = finished();
                        for (int i = 0; i < MEASURE; i++) ring.drawStorm(0, 0, path.radius, path.radius + storm, rim, star, 100, null, key, time, units, 1);
                        System.out.printf("%.3f ms for each ion storm at %.2f pixels per unit%n", (finished() - start) / 1e6 / MEASURE, first);
                    }
                    ring.drawStorm(0, 0, path.radius, path.radius + storm, rim, star, 100, null, key, time, units, 1);
                });
            } else if (!options.contains("bare") && !options.contains("nostorm")) { // StarCoronaAkaMainyuTerrainPlugin, on the side of the star only
                Pulsars.scaled(zoom, () -> Flares.vanilla(path.radius + 50, path.radius + storm, new Color(rim.getRed(), rim.getGreen(), rim.getBlue(), 155), null, 1, 0, null, time, false,
                        angle -> Math.max(0, 1 - com.fs.starfarer.api.util.Misc.getAngleDiff(star, angle) / 50)));
            }
        }

        static void mark(float direction, Color color) {
            float x = (float) Math.cos(Math.toRadians(direction)) * 0.47f * TILE, y = (float) Math.sin(Math.toRadians(direction)) * 0.47f * TILE;
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, 1);
            GL11.glBegin(GL11.GL_TRIANGLE_FAN);
            for (int i = 0; i < 24; i++) GL11.glVertex2d(x + Math.cos(i * Math.PI / 12) * 0.014 * TILE, y + Math.sin(i * Math.PI / 12) * 0.014 * TILE);
            GL11.glEnd();
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glColor4f(1, 1, 1, 1);
        }
    }

    /**
     * Magnetic fields: field:world:seconds:look[:option...]. "strip" instead of the seconds makes one tile per moment in STRIP.
     *   world = barad, balar (has an aurora in the game), mazalot (a colony), rock (no air, never has storms), air (like Earth), small (air, radius 60),
     *           us (Magnetic from Unknown Skies), star (a part of the ring around a star, star1701 for another inner radius)
     *   look  = vanilla (the game's own class draws it), ours
     *   options = a number (pixels per unit, the game allows 0.33 to 2), storm or storm40-60-1 (direction, arc, strength), palette1 (other colours of
     *             the storm, 0 to 5), x1.5 (brighter than ours normally is), from20 (direction of the star), h0.3 (height of the light), seed0.3, nebula, black, alone
     *             (without the planet), pitch50 (its north pole leans towards us), turn200 (how far the planet has turned), ice (magnetic poles
     *             of an ice giant, far from the axis), hidden (the game's strip as FieldRenderer hides it), aurora or aurora1.5 (at the poles, only
     *             with ours, and how strong), ambient (light from everywhere, as in nebulas), left (the other side
     *             of the ring around a star, where its pattern begins and ends), life12 (a whole storm that rises and falls for 12 seconds each),
     *             spins4 (turns by 4 degrees per second), fleet (a fleet flies upwards through the field, once every 4 seconds)
     * Runs the classes in the jar, so build first.
     */
    static class Fields {
        static final List<String> STRIP = List.of("0", "10", "20", "40");
        static final String US = "../mods/Unknown Skies/graphics/planets/";

        record World(Path surface, Path clouds, Color cloud, Color rim, float thickness, float least, float tilt, float pitch, float radius,
                     float inner, float outer, Color base, int palette) {}

        /** From MagFieldGenPlugin, the last one from Unknown Skies */
        static final String[] PALETTES = {
                "140-100-235 180-110-210 150-140-190 140-190-210 90-200-170 65-230-160 20-220-70",
                "50-20-110-130 150-30-120-150 200-50-130-190 250-70-150-240 200-80-130-255 75-0-160 127-0-255",
                "90-180-140 130-145-190 165-110-225 95-55-240 45-0-250 20-0-240 10-0-150",
                "90-180-40 130-145-90 165-110-145 95-55-160 45-0-130 20-0-130 10-0-150",
                "55-60-140 65-85-155 175-105-165 90-130-180 105-150-190 120-175-205 135-200-220",
                "25-250-100-150"};

        static World world(String name) throws Exception {
            Color violet = new Color(50, 25, 100, 70);
            Path planets = core.resolve("graphics/planets"), own = mod.resolve("graphics/svfx/planets");
            return switch (name) {
                case "barad" -> new World(own.resolve("svfx_giant_amber.jpg"), own.resolve("svfx_giant_clouds2.png"), new Color(220, 174, 96, 200),
                        new Color(140, 100, 45, 140), 0.18f, 62, -10, -15, 300, 350, 600, new Color(50, 20, 100, 40), 0);
                case "balar" -> new World(own.resolve("svfx_giant_balar.jpg"), own.resolve("svfx_giant_haze.png"), Giants.average(own.resolve("svfx_giant_balar.jpg"), 1.12f, 255),
                        Giants.average(own.resolve("svfx_giant_balar.jpg"), 0.62f, 140), 0.2f, 62, 65, -25, 340, 390, 590, new Color(50, 20, 100, 50), 3);
                case "mazalot" -> new World(planets.resolve("terran_eccentric.jpg"), planets.resolve("clouds_banded01.png"), new Color(190, 180, 170, 240),
                        new Color(140, 150, 165, 140), 0.1f, 40, 30, 10, 165, 215, 415, new Color(50, 20, 100, 50), 3);
                case "small" -> new World(planets.resolve("marslike.jpg"), planets.resolve("clouds_banded01.png"), new Color(220, 160, 100, 220),
                        new Color(165, 140, 115, 140), 0.1f, 20, 20, 20, 60, 60, 310, violet, 0);
                case "rock" -> new World(planets.resolve("barren00.jpg"), null, null, null, 0, 0, -27, 2, 60, 60, 310, violet, 0);
                case "air" -> new World(planets.resolve("terran.jpg"), planets.resolve("clouds_banded01.png"), new Color(235, 240, 250, 225),
                        new Color(60, 160, 215, 160), 0.25f, 40, 20, 30, 110, 110, 360, violet, 1);
                case "us" -> new World(core.resolve(US + "US_planet_textureMagnetic.jpg"), core.resolve(US + "US_clouds_textureMedium.png"), Color.WHITE,
                        new Color(140, 150, 165, 140), 0.1f, 40, 10, 0, 150, 150, 260, new Color(50, 175, 200, 100), 5);
                default -> {
                    if (!name.matches("star[0-9]*")) throw new IllegalArgumentException("Unknown world " + name);
                    int inner = name.length() > 4 ? Integer.parseInt(name.substring(4)) : 1406;
                    yield new World(null, null, null, null, 0, 0, 0, 0, 0, inner, inner + 400, violet, 1);
                }
            };
        }

        static int city = 0;

        /** Lights that a world has at night: the game's picture, or city lights of ours. */
        static void night(String name, boolean ours, boolean aurora, java.util.function.BiConsumer<Integer, Color> draw) throws Exception {
            if (name.equals("balar") && !aurora) {
                draw.accept(Giants.smooth(core.resolve("graphics/planets/clouds_aurorae.png")), new Color(0, 255, 205, 64));
            } else if (name.equals("mazalot") && !ours) {
                draw.accept(Giants.smooth(core.resolve("graphics/planets/sindria_glow.png")), new Color(240, 175, 200, 255));
            } else if (name.equals("mazalot")) {
                Map<String, String> w = Cities.world(name);
                var look = stellarvisuals.CityLooks.of(name, w.get("type"), java.util.Set.of(w.get("conditions").split(" "))::contains);
                if (city == 0) {
                    var ground = stellarvisuals.CityLights.Surface.read(Giants.smooth(core.resolve(w.get("surface"))));
                    var plan = new stellarvisuals.CityPlan(stellarvisuals.CityLooks.seed(name), look, ground);
                    city = GL11.glGenTextures();
                    new stellarvisuals.CityLights(plan, look, new stellarvisuals.CityLights.State(Float.parseFloat(w.get("size")), 1, 0), 165, 2048).upload(city);
                }
                draw.accept(city, stellarvisuals.CityLooks.light(look, new Color(255, 223, 183)));
            }
        }

        static void draw(String name, float time, String look, List<String> options) throws Exception {
            World w = world(name);
            float aurora = 0;
            float zoom = 1f, from = 150, height = 0.6f, seed = 0.37f, bright = 1f;
            int palette = w.palette;
            float[] storm = null;
            float pitch = w.pitch, turned = 90;
            boolean ice = name.equals("balar"), falling = false;
            float life = 0;
            for (String option : options) {
                if (option.matches("life[0-9.]+")) life = Float.parseFloat(option.substring(4));
                else if (option.startsWith("aurora")) aurora = option.length() == 6 ? 1 : Float.parseFloat(option.substring(6));
                else if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                else if (option.equals("storm")) storm = new float[] {name.startsWith("star") ? 0 : 35, name.startsWith("star") ? 30 : 60, 1};
                else if (option.startsWith("storm")) {
                    String[] s = option.substring(5).split("-");
                    storm = new float[] {Float.parseFloat(s[0]), Float.parseFloat(s[1]), Float.parseFloat(s[2])};
                } else if (option.startsWith("palette")) palette = Integer.parseInt(option.substring(7));
                else if (option.startsWith("x")) bright = Float.parseFloat(option.substring(1));
                else if (option.startsWith("from")) from = Float.parseFloat(option.substring(4));
                else if (option.startsWith("pitch")) pitch = Float.parseFloat(option.substring(5));
                else if (option.startsWith("turn")) turned = Float.parseFloat(option.substring(4));
                else if (option.startsWith("spins")) turned += Float.parseFloat(option.substring(5)) * time;
                else if (option.equals("ice")) ice = true;
                else if (option.startsWith("seed")) seed = Float.parseFloat(option.substring(4));
                else if (option.matches("h[0-9.]+")) height = Float.parseFloat(option.substring(1));
                else if (!List.of("nebula", "black", "alone", "hidden", "ambient", "left", "fleet").contains(option)) throw new IllegalArgumentException("Unknown option " + option);
            }
            if (life > 0 && storm != null) {
                float age = Math.min(2, time / life);
                falling = age > 1;
                storm[2] *= falling ? 2 - age : age;
            }
            Rocks.view(zoom);
            if (!options.contains("black")) {
                Rocks.sky(zoom);
            }
            if (options.contains("nebula")) {
                Rings.repeat(Clouds.sheet("nebula", "ours"));
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                Clouds.tiles(200, 200, TILE / 2f / zoom, 400, 0, 1f, null, null);
            }
            if (name.startsWith("star")) {
                GL11.glTranslatef((options.contains("left") ? 0.5f : -0.5f) * (w.inner + w.outer), 0, 0);
            }
            if (w.surface != null && !options.contains("alone")) {
                globe(name, w, pitch, turned, from, height, !look.equals("vanilla"), aurora > 0);
            }
            List<Color> colors = java.util.Arrays.stream(PALETTES[palette].split(" ")).map(Giants::color).toList();
            var flare = storm == null ? null : new stellarvisuals.FieldRing.Storm(storm[0], storm[1], storm[2], falling, colors);
            if (look.equals("vanilla")) {
                vanilla(w, time, flare, options.contains("hidden"));
                return;
            }
            var shades = name.equals("balar") ? stellarvisuals.PolarLight.Colors.of(new Color(0, 255, 205)) : stellarvisuals.PolarLight.Colors.of(colors);
            var ring = new stellarvisuals.FieldRing(shader("field", "field", true));
            float[] pole = name.startsWith("star") ? null : stellarvisuals.FieldRing.axes(w.tilt, pitch, turned, seed, ice);
            float[] wind = options.contains("ambient") ? null : new float[] {(float) Math.cos(Math.toRadians(from)), (float) Math.sin(Math.toRadians(from))};
            List<stellarvisuals.FieldRing.Wake> wakes = List.of();
            if (options.contains("fleet")) {
                float x = pole == null ? w.inner + 0.45f * (w.outer - w.inner) : 0.5f * (w.radius + w.outer), y = 150 * (time % 4) - 300;
                wakes = List.of(new stellarvisuals.FieldRing.Wake(x, y, 1));
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glColor4f(0.6f, 0.65f, 0.7f, 1);
                GL11.glBegin(GL11.GL_TRIANGLES);
                GL11.glVertex2f(x - 8, y - 10);
                GL11.glVertex2f(x + 8, y - 10);
                GL11.glVertex2f(x, y + 14);
                GL11.glEnd();
                GL11.glColor4f(1, 1, 1, 1);
                GL11.glEnable(GL11.GL_TEXTURE_2D);
            }
            String before = Storms.state();
            if (aurora > 0 && pole != null) {
                var polar = new stellarvisuals.PolarLight(shader("polar", "polar", false));
                double at = Math.toRadians(from), up = 0.75 * (1.5 * height - 0.5), length = Math.sqrt(1 + up * up);
                float[] sun = options.contains("ambient") ? null : new float[] {(float) (Math.cos(at) / length), (float) (Math.sin(at) / length), (float) (up / length)};
                polar.draw(0, 0, w.radius, pole, sun, shades, flare, time, 1f / zoom, aurora);
                if (MEASURE > 0) {
                    long start = finished();
                    for (int i = 0; i < 300; i++) polar.draw(0, 0, w.radius, pole, sun, shades, flare, time, 1f / zoom, 0.0001f);
                    System.out.printf("aurora of %s at zoom %.2f: %.3f ms%n", name, zoom, (finished() - start) / 300e6);
                }
            }
            ring.draw(0, 0, w.radius, w.inner, w.outer, w.base, shades, flare, wakes, pole, wind, ice, seed, time, 1f / zoom, bright);
            if (MEASURE > 0) {
                long start = finished();
                for (int i = 0; i < 300; i++) ring.draw(0, 0, w.radius, w.inner, w.outer, w.base, shades, flare, wakes, pole, wind, ice, seed, time, 1f / zoom, 0.001f);
                System.out.printf("%s at zoom %.2f: %.3f ms%n", name, zoom, (finished() - start) / 300e6);
            }
            if (!before.equals(Storms.state())) throw new IllegalStateException("GL state changed from " + before + " to " + Storms.state());
        }

        /** The planet as the game draws it, see Giants.draw. */
        static void globe(String name, World w, float pitch, float turned, float from, float height, boolean ours, boolean aurora) throws Exception {
            float r = w.radius, far = 3000;
            float x = (float) Math.cos(Math.toRadians(from)) * far, y = (float) Math.sin(Math.toRadians(from)) * far, z = far * 0.75f * (1.5f * height - 0.5f);
            Color star = new Color(255, 223, 183);
            Giants.light(x, y, z, star);
            GL11.glEnable(GL11.GL_LIGHTING);
            Giants.smooth(w.surface);
            Giants.material(Color.WHITE, 1f);
            Giants.sphere(r, w.tilt, pitch, turned);
            Giants.material(Color.WHITE, 0.37f);
            Giants.sphere(r + 0.25f, w.tilt, pitch, turned);
            Giants.sphere(r + 0.5f, w.tilt, pitch, turned);
            night(name, ours, aurora, (picture, glow) -> Giants.night(picture, glow, x, y, z, r, w.tilt, pitch, turned));
            if (w.clouds != null) {
                Giants.smooth(w.clouds);
                Giants.material(w.cloud, w.cloud.getAlpha() / 255f);
                Giants.sphere(r, w.tilt, pitch, turned + 110);
            }
            Giants.dark();
            if (w.thickness > 0) {
                Giants.edge(w.rim, w.thickness, w.least, r, r, x, y, z, star, 1, 1.5);
            }
            GL11.glColor4f(1, 1, 1, 1);
        }

        /**
         * The game's AuroraRenderer with the answers of MagneticFieldTerrainPlugin. FlareManager's part is repeated here, because it needs the running game.
         */
        static void vanilla(World w, float time, stellarvisuals.FieldRing.Storm storm, boolean hidden) throws Exception {
            var sprite = strip(hidden);
            var renderer = new com.fs.starfarer.api.impl.campaign.terrain.AuroraRenderer(new com.fs.starfarer.api.impl.campaign.terrain.AuroraRenderer.AuroraRendererDelegate() {
                float inside(float angle) {
                    if (storm == null) return -1;
                    float from = ((angle - storm.direction() + storm.arc() / 2) % 360 + 360) % 360;
                    return from <= storm.arc() ? from / storm.arc() : -1;
                }

                float shape(float angle) {
                    return inside(angle) < 0 ? 0 : (float) Math.sqrt(storm.strength());
                }

                public float getAuroraInnerRadius() { return w.inner; }
                public float getAuroraOuterRadius() { return w.outer; }
                public org.lwjgl.util.vector.Vector2f getAuroraCenterLoc() { return new org.lwjgl.util.vector.Vector2f(); }
                public float getAuroraAlphaMultForAngle(float angle) { return 1; }
                public float getAuroraShortenMult(float angle) { return 0.8f * shape(angle); }
                public float getAuroraInnerOffsetMult(float angle) { return shape(angle); }
                public float getAuroraThicknessMult(float angle) { return 1; }
                public float getAuroraThicknessFlat(float angle) { return 0; }
                public float getAuroraTexPerSegmentMult() { return 1; }
                public float getAuroraBandWidthInTexture() { return 256; }
                public com.fs.starfarer.api.graphics.SpriteAPI getAuroraTexture() { return sprite; }
                public com.fs.starfarer.api.impl.campaign.terrain.RangeBlockerUtil getAuroraBlocker() { return null; }

                public Color getAuroraColorForAngle(float angle) {
                    float place = inside(angle) * (storm == null ? 0 : storm.colors().size() - 1);
                    if (inside(angle) < 0 || storm == null) return w.base;
                    Color one = storm.colors().get((int) place), two = storm.colors().get((int) Math.ceil(place));
                    return mix(w.base, mix(one, two, place - (int) place), storm.strength());
                }
            });
            var phase = renderer.getClass().getDeclaredField("phaseAngle");
            phase.setAccessible(true);
            phase.set(renderer, (36 + 18 * time) % 360);
            renderer.render(1f);
            GL11.glColor4f(1, 1, 1, 1);
        }

        /** The picture the game draws all its strips with. Hidden as FieldRenderer does it. */
        static com.fs.starfarer.api.graphics.SpriteAPI strip(boolean hidden) throws Exception {
            Path picture = core.resolve("graphics/planets/aurorae.png");
            Giants.smooth(picture);
            return (com.fs.starfarer.api.graphics.SpriteAPI) java.lang.reflect.Proxy.newProxyInstance(Fields.class.getClassLoader(),
                    new Class<?>[] {com.fs.starfarer.api.graphics.SpriteAPI.class}, (self, method, args) -> switch (method.getName()) {
                        case "bindTexture" -> {
                            Giants.smooth(picture);
                            yield null;
                        }
                        case "getTextureWidth", "getTextureHeight" -> 1f;
                        case "getWidth" -> hidden ? 1e9f : 512f;
                        case "getHeight" -> 512f;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        /** Misc.interpolateColor */
        /** Misc.interpolateColor. */
        static Color mix(Color a, Color b, float share) {
            return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * share), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * share),
                    Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * share), Math.round(a.getAlpha() + (b.getAlpha() - a.getAlpha()) * share));
        }
    }

    /**
     * Solar flares and coronas: flare:star:seconds:look[:option...]
     *   star  = yellow, orange, red (a giant), dwarf, blue (a supergiant), white, brown, askonia, asphodel, with the sizes the generator gives them
     *   look  = none (only the star), vanilla (the game's own class draws the corona and the flare), game (the same, and the star is the game's too), ours
     *   options = a number (pixels per unit, the game allows 0.33 to 2), large (the default), largest, small or calm (no flare), at30 (its direction),
     *             arc45, s0.3 (how far it has come up, 0 to 1), falling (it is on its way down again), life20 (it comes up in 20 seconds and goes away in the next 20, the game takes 10 to 20 for each with small and 30 to 100 with large ones), planet-20-1500-120 (one that casts a shadow: direction, distance, radius. Can be
     *             given more than once), look0.6 (the middle of the picture lies that far out, from the middle of the star to the end of the
     *             flare. 0.6 is the default, 0 the star), black (no background, no star), hidden (the game's strip as we hide it), x1.5 (strength),
     *             seed0.3
     * Runs the classes in the jar, so build first. FLARE=file tries another shader than svfx_flare.frag.
     */
    static class Flares {
        record World(String star, float radius, float size) {}

        /** film6 instead of the seconds is a film of six seconds, film6x5 shows 30 seconds in that time. */
        static List<String> tiles(String arg, List<String> strip) {
            var film = java.util.regex.Pattern.compile("(:film[0-9]+)x([0-9.]+):").matcher(arg);
            float fast = film.find() ? Float.parseFloat(film.group(2)) : 1f;
            return moments(film.replaceFirst("$1:"), strip, i -> String.format(java.util.Locale.ROOT, "%.4f", i / 30f * fast));
        }

        static final Map<String, World> WORLDS = Map.of("yellow", new World("yellow", 850, 850), "red", new World("red", 1200, 1200),
                "dwarf", new World("red", 550, 550), "blue", new World("blue", 1350, 1500), "white", new World("white", 550, 550),
                "brown", new World("brown", 425, 425), "orange", new World("orange", 700, 700), "askonia", new World("red", 1000, 1500), "asphodel", new World("red", 1724, 2016));

        record Planet(float angle, float distance, float radius) {}

        static void draw(String name, float time, String look, List<String> options) throws Exception {
            World w = WORLDS.get(name);
            boolean game = look.equals("game");
            Star star = game ? gameStar(w.star) : star(w.star);
            float zoom = 0.33f, direction = 30, arc = 45, longer = 1.25f, flat = 350, strength = 1, middle = 0.6f, bright = 1, seed = 0.37f;
            boolean calm = false, falling = options.contains("falling");
            List<Planet> planets = new ArrayList<>();
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                else if (option.equals("small")) { arc = 15; longer = 1.025f; flat = 75; }
                else if (option.equals("largest")) { arc = 60; longer = 1.5f; flat = 500; }
                else if (option.equals("calm")) calm = true;
                else if (option.matches("at[0-9.]+")) direction = Float.parseFloat(option.substring(2));
                else if (option.matches("arc[0-9.]+")) arc = Float.parseFloat(option.substring(3));
                else if (option.matches("s[0-9.]+")) strength = Float.parseFloat(option.substring(1));
                else if (option.matches("life[0-9.]+")) {
                    float age = Math.min(2, time / Float.parseFloat(option.substring(4)));
                    falling = age > 1;
                    strength = falling ? 2 - age : age;
                }
                else if (option.matches("x[0-9.]+")) bright = Float.parseFloat(option.substring(1));
                else if (option.matches("seed[0-9.]+")) seed = Float.parseFloat(option.substring(4));
                else if (option.matches("look[0-9.]+")) middle = Float.parseFloat(option.substring(4));
                else if (option.startsWith("planet-")) {
                    String[] p = option.split("-");
                    planets.add(new Planet(Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3])));
                } else if (!List.of("large", "black", "hidden", "falling").contains(option)) throw new IllegalArgumentException("Unknown option " + option);
            }
            float inner = w.radius + 50, outer = w.radius + w.size, reach = inner + (outer - inner) * longer + flat;
            Rocks.view(zoom);
            if (!options.contains("black")) {
                Rocks.sky(zoom);
            }
            double way = Math.toRadians(direction);
            GL11.glTranslated(-Math.cos(way) * middle * reach, -Math.sin(way) * middle * reach, 0);
            if (!options.contains("black")) {
                GL11.glPushMatrix();
                GL11.glScalef(w.radius, w.radius, 1);
                GL11.glEnable(GL11.GL_BLEND);
                if (game) gameSun(w.star, time); else sun(star, "corona", shader("star", "corona", true), time);
                GL11.glPopMatrix();
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                for (Planet p : planets) {
                    double at = Math.toRadians(p.angle);
                    GL11.glColor4f(0.25f, 0.24f, 0.23f, 1);
                    GL11.glBegin(GL11.GL_TRIANGLE_FAN);
                    for (int i = 0; i < 60; i++) {
                        GL11.glVertex2d(Math.cos(at) * p.distance + p.radius * Math.cos(i * Math.PI / 30), Math.sin(at) * p.distance + p.radius * Math.sin(i * Math.PI / 30));
                    }
                    GL11.glEnd();
                }
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                GL11.glColor4f(1, 1, 1, 1);
            }
            if (look.equals("none")) return;
            var shadows = shadows(planets, outer);
            Color tint = new Color(star.tint().getRed(), star.tint().getGreen(), star.tint().getBlue());
            var flare = calm ? null : new stellarvisuals.FieldRing.Storm(direction, arc, strength, falling, List.of(tint));
            if (look.equals("vanilla") || game) {
                vanilla(inner, outer, new Color(tint.getRed(), tint.getGreen(), tint.getBlue(), 25), flare, longer, flat, shadows, time, options.contains("hidden"));
                return;
            }
            var ring = new stellarvisuals.FlareRing(shader("flare", "flare", true));
            stellarvisuals.FlareRing.Shadows limits = shadows.isAnythingShortened() ? shadows::getCurrMaxAt : null; // the same rule as in FlareRenderer
            var ours = flare == null ? null : new stellarvisuals.FlareRing.Flare(direction, arc, strength, falling, stellarvisuals.FlareRing.shown(outer, reach), tint);
            String before = Storms.state();
            ring.draw(0, 0, w.radius, outer, tint, ours, limits, seed, time, 1f / zoom, bright);
            if (!before.equals(Storms.state())) throw new IllegalStateException("GL state changed from " + before + " to " + Storms.state());
            if (MEASURE > 0) {
                long start = finished();
                for (int i = 0; i < 200; i++) ring.draw(0, 0, w.radius, outer, tint, ours, limits, seed, time, 1f / zoom, 0.01f);
                System.out.printf("%s at zoom %.2f: %.3f ms%n", name, zoom, (finished() - start) / 200e6);
            }
        }

        /** The game's helper class Misc asks for a few settings when it is first used, which don't matter here, and later for angles. */
        static {
            com.fs.starfarer.api.Global.setSettings((com.fs.starfarer.api.SettingsAPI) java.lang.reflect.Proxy.newProxyInstance(Flares.class.getClassLoader(),
                    new Class<?>[] {com.fs.starfarer.api.SettingsAPI.class}, (self, method, args) -> {
                        if (method.getName().equals("getAngleInDegreesFast") && args.length == 2) {
                            var from = (org.lwjgl.util.vector.Vector2f) args[0];
                            var to = (org.lwjgl.util.vector.Vector2f) args[1];
                            return (float) Math.toDegrees(Math.atan2(to.y - from.y, to.x - from.x));
                        }
                        Class<?> type = method.getReturnType();
                        return type == float.class ? (Object) 1f : type == int.class ? (Object) 1 : type == boolean.class ? (Object) false
                                : type == Color.class ? Color.WHITE : null;
                    }));
        }

        /** The game's own class works out the shadows of planets. It only gets stand-ins for them. */
        static com.fs.starfarer.api.impl.campaign.terrain.RangeBlockerUtil shadows(List<Planet> planets, float band) {
            var blocker = new com.fs.starfarer.api.impl.campaign.terrain.RangeBlockerUtil(360, band + 1000f);
            List<Object> all = new ArrayList<>();
            for (Planet p : planets) {
                double at = Math.toRadians(p.angle);
                all.add(stand(com.fs.starfarer.api.campaign.PlanetAPI.class, Map.of("getRadius", p.radius,
                        "getLocation", new org.lwjgl.util.vector.Vector2f((float) Math.cos(at) * p.distance, (float) Math.sin(at) * p.distance))));
            }
            Object system = stand(com.fs.starfarer.api.campaign.LocationAPI.class, Map.of("getPlanets", all));
            blocker.updateAndSync((com.fs.starfarer.api.campaign.SectorEntityToken) stand(com.fs.starfarer.api.campaign.SectorEntityToken.class,
                    Map.of("getContainingLocation", system, "getLocation", new org.lwjgl.util.vector.Vector2f())), null, 0.5f);
            return blocker;
        }

        static Object stand(Class<?> type, Map<String, Object> answers) {
            return java.lang.reflect.Proxy.newProxyInstance(Flares.class.getClassLoader(), new Class<?>[] {type}, (self, method, args) -> {
                if (method.getName().equals("equals")) return self == args[0];
                if (!answers.containsKey(method.getName())) throw new UnsupportedOperationException(method.getName());
                return answers.get(method.getName());
            });
        }

        /** The game's AuroraRenderer with the answers of StarCoronaTerrainPlugin and FlareManager, which need the running game. */
        static void vanilla(float inner, float outer, Color base, stellarvisuals.FieldRing.Storm flare, float longer, float flat,
                            com.fs.starfarer.api.impl.campaign.terrain.RangeBlockerUtil shadows, float time, boolean hidden) throws Exception {
            vanilla(inner, outer, base, flare, longer, flat, shadows, time, hidden, angle -> 1f);
        }

        /** @param bright how strong the corona is in each direction, 0 to 1 */
        static void vanilla(float inner, float outer, Color base, stellarvisuals.FieldRing.Storm flare, float longer, float flat,
                            com.fs.starfarer.api.impl.campaign.terrain.RangeBlockerUtil shadows, float time, boolean hidden,
                            java.util.function.Function<Float, Float> bright) throws Exception {
            var sprite = Fields.strip(hidden);
            var renderer = new com.fs.starfarer.api.impl.campaign.terrain.AuroraRenderer(new com.fs.starfarer.api.impl.campaign.terrain.AuroraRenderer.AuroraRendererDelegate() {
                float shape(float angle) {
                    return flare != null && com.fs.starfarer.api.util.Misc.isInArc(flare.direction(), flare.arc(), angle) ? (float) Math.sqrt(flare.strength()) : 0;
                }

                public float getAuroraInnerRadius() { return inner; }
                public float getAuroraOuterRadius() { return outer; }
                public org.lwjgl.util.vector.Vector2f getAuroraCenterLoc() { return new org.lwjgl.util.vector.Vector2f(); }
                public float getAuroraAlphaMultForAngle(float angle) { return bright.apply(angle); }
                public float getAuroraShortenMult(float angle) { return 0.85f + 0.05f * shape(angle); }
                public float getAuroraInnerOffsetMult(float angle) { return shape(angle); }
                public float getAuroraThicknessMult(float angle) { return 1 + (longer - 1) * shape(angle); }
                public float getAuroraThicknessFlat(float angle) { return flat * shape(angle); }
                public float getAuroraTexPerSegmentMult() { return 1; }
                public float getAuroraBandWidthInTexture() { return 256; }
                public com.fs.starfarer.api.graphics.SpriteAPI getAuroraTexture() { return sprite; }
                public com.fs.starfarer.api.impl.campaign.terrain.RangeBlockerUtil getAuroraBlocker() { return shadows; }
                public Color getAuroraColorForAngle(float angle) { return shape(angle) == 0 ? base : Fields.mix(base, flare.colors().get(0), flare.strength()); }
            });
            var phase = renderer.getClass().getDeclaredField("phaseAngle");
            phase.setAccessible(true);
            phase.set(renderer, (36 + 18 * time) % 360);
            renderer.render(1f);
            GL11.glColor4f(1, 1, 1, 1);
        }
    }

    /**
     * The surface of a star, as the game turns and draws it: sun:star:seconds:look[:option...]
     *   star  = as for flares
     *   look  = vanilla (only our picture, with all our other effects), game (nothing of ours, with the game's picture), ours
     *   options = a number (pixels per unit, the game allows 0.33 to 2), look0.6 (the middle of the picture lies that many radii to the right of the
     *             star's middle), us-White_2 (the picture of that name from Unknown Skies), picture-file.jpg (from graphics/svfx/stars), radius300,
     *             tilt20, pitch10, seed0.3, plain (without corona, rim and halo), x0.5 (strength)
     * Runs the classes in the jar, so build first. SURFACE=file tries another shader than svfx_surface.frag, STARS=folder other pictures.
     */
    static class Suns {
        static final Map<Path, float[]> averages = new HashMap<>();

        /** As the game's getAverageColor. */
        static float[] average(Path picture) throws Exception {
            if (averages.containsKey(picture)) return averages.get(picture);
            var image = ImageIO.read(picture.toFile());
            long[] sum = new long[3];
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int c = image.getRGB(x, y);
                    for (int i = 0; i < 3; i++) sum[i] += c >> 16 - 8 * i & 255;
                }
            }
            long pixels = (long) image.getWidth() * image.getHeight();
            averages.put(picture, new float[] {sum[0] / pixels / 255f, sum[1] / pixels / 255f, sum[2] / pixels / 255f});
            return averages.get(picture);
        }

        static void draw(String name, float time, String look, List<String> options) throws Exception {
            Flares.World w = Flares.WORLDS.get(name);
            boolean game = look.equals("game");
            Star star = game ? gameStar(w.star) : star(w.star);
            float zoom = 0.33f, middle = 0, seed = 0.37f, bright = 1, radius = w.radius, tilt = 0, pitch = 0;
            Path stars = draft("stars", "graphics/svfx/stars");
            Path picture = game ? gamePicture(w.star) : stars.resolve("svfx_star_" + star.surface() + ".jpg");
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                else if (option.startsWith("us-")) picture = core.resolve(Fields.US + "US_star_texture" + option.substring(3) + ".jpg");
                else if (option.startsWith("picture-")) picture = stars.resolve(option.substring(8));
                else if (option.matches("look-?[0-9.]+")) middle = Float.parseFloat(option.substring(4));
                else if (option.matches("seed[0-9.]+")) seed = Float.parseFloat(option.substring(4));
                else if (option.matches("radius[0-9.]+")) radius = Float.parseFloat(option.substring(6));
                else if (option.matches("tilt-?[0-9.]+")) tilt = Float.parseFloat(option.substring(4));
                else if (option.matches("pitch-?[0-9.]+")) pitch = Float.parseFloat(option.substring(5));
                else if (option.matches("x[0-9.]+")) bright = Float.parseFloat(option.substring(1));
                else if (!option.equals("plain")) throw new IllegalArgumentException("Unknown option " + option);
            }
            float turned = 90 + 3 * time;
            Rocks.view(zoom);
            Rocks.sky(zoom);
            GL11.glTranslatef(-middle * radius, 0, 0);
            boolean plain = options.contains("plain");
            int corona = shader("star", "corona", true);
            GL11.glPushMatrix();
            GL11.glScalef(radius, radius, 1);
            if (!plain && !game) {
                effect(corona, star, time, extent("corona", false), false);
            }
            GL11.glPopMatrix();

            // Planet.render3d: a star gets no light, so no shading either. The same sphere three times, a little larger and weaker
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            Giants.smooth(picture);
            GL11.glColor4f(1, 1, 1, 1);
            Giants.sphere(radius, tilt, pitch, turned);
            GL11.glColor4f(1, 1, 1, 0.37f);
            Giants.sphere(radius + 0.25f, tilt, pitch, turned);
            Giants.sphere(radius + 0.5f, tilt, pitch, turned);
            GL11.glColor4f(1, 1, 1, 1);
            GL11.glDisable(GL11.GL_CULL_FACE);

            GL11.glPushMatrix();
            GL11.glScalef(radius, radius, 1);
            band(star);
            GL11.glPopMatrix();
            if (look.equals("ours")) {
                var surface = new stellarvisuals.StarSurface(shader("star", "surface", true));
                float[] tint = average(picture);
                String before = Storms.state();
                surface.draw(0, 0, radius, tilt, pitch, turned, tint, seed, time, 1f / zoom, bright);
                if (!before.equals(Storms.state())) throw new IllegalStateException("GL state changed from " + before + " to " + Storms.state());
                if (MEASURE > 0) {
                    long start = finished();
                    for (int i = 0; i < 200; i++) surface.draw(0, 0, radius, tilt, pitch, turned, tint, seed, time, 1f / zoom, 0.0001f);
                    System.out.printf("%s at zoom %.2f: %.3f ms%n", name, zoom, (finished() - start) / 200e6);
                }
            } else if (!look.equals("vanilla") && !game) {
                throw new IllegalArgumentException("Unknown look " + look);
            }
            if (!plain) {
                GL11.glPushMatrix();
                GL11.glScalef(radius, radius, 1);
                if (!game) effect(corona, star, time, extent("corona", true), true);
                halo(star);
                GL11.glPopMatrix();
            }
        }
    }

    /**
     * A neutron star with all that the game draws around it, its corona and its two beams: pulsar:radius:seconds:look[:option...]
     * The scenes neutron:neutron and game:neutron leave both out.
     *   radius = of the star in units, the game makes them 150 to 250
     *   look  = game (nothing of ours), ours
     *   options = a number (pixels per unit, the game allows 0.33 to 2), at30 (where a beam points), spin-1.5 (degrees per second, the game's
     *             turn by -1 to -2), seed3 (another moment), nobeam,
     *             sky-US_background153 (another sky, as for black holes)
     */
    static class Pulsars {
        static void draw(float radius, float time, String look, List<String> options) throws Exception {
            boolean game = look.equals("game");
            if (!game && !look.equals("ours")) throw new IllegalArgumentException("Unknown look " + look);
            Star star = game ? gameStar("neutron") : star("neutron");
            float zoom = 0.33f, at = 30, spin = -1.5f;
            String sky = null;
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                else if (option.matches("at-?[0-9.]+")) at = Float.parseFloat(option.substring(2));
                else if (option.matches("spin-?[0-9.]+")) spin = Float.parseFloat(option.substring(4));
                else if (option.startsWith("sky-")) sky = option.substring(4);
                else if (option.matches("seed[0-9]+")) time += 50 * Integer.parseInt(option.substring(4));
                else if (!option.equals("nobeam")) throw new IllegalArgumentException("Unknown option " + option);
            }
            float now = time;
            Rocks.view(zoom);
            if (sky == null) Rocks.sky(zoom); else Holes.sky(sky, zoom, 1f, 0f, 0f, 1);
            sunPrograms();
            if (!game) scaled(radius, () -> effect(shader("star", "neutron", true), star, now, extent("neutron", false), false));

            // Planet.render3d, see Suns
            GL11.glEnable(GL11.GL_CULL_FACE);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            Giants.smooth(game ? gamePicture("neutron") : mod.resolve("graphics/svfx/stars/svfx_star_neutron.jpg"));
            GL11.glColor4f(1, 1, 1, 1);
            Giants.sphere(radius, 0, 0, 90 + 3 * time);
            GL11.glDisable(GL11.GL_CULL_FACE);
            scaled(radius, () -> band(star));
            if (!game) scaled(radius, () -> effect(shader("star", "neutron", true), star, now, extent("neutron", true), true));

            // StarSystemGenerator.setPulsarIfNeutron: a corona of 300 units and beams 100 times as long as the radius
            Color tint = star.tint();
            if (!game) scaled(radius, () -> effect(shader("star", "haze", true), star, now, 1 + 300 / radius, false));
            else Flares.vanilla(radius + 50, radius + 300, new Color(tint.getRed(), tint.getGreen(), tint.getBlue(), 25), null, 1, 0, null, time, false);
            if (!options.contains("nobeam")) beams(radius, radius * 101, at + spin * time, time, new Color(tint.getRed(), tint.getGreen(), tint.getBlue(), 200));
            GL11.glEnable(GL11.GL_BLEND);
            scaled(radius, () -> halo(star));
        }

        static void scaled(float radius, Drawing drawing) throws Exception {
            GL11.glPushMatrix();
            GL11.glScalef(radius, radius, 1);
            drawing.draw();
            GL11.glPopMatrix();
        }

        /** The game's own class draws them, with the answers of PulsarBeamTerrainPlugin. */
        static void beams(float radius, float far, float at, float time, Color color) throws Exception {
            Path picture = core.resolve("graphics/fx/beam_pulsar.png");
            var sprite = (com.fs.starfarer.api.graphics.SpriteAPI) java.lang.reflect.Proxy.newProxyInstance(Pulsars.class.getClassLoader(),
                    new Class<?>[] {com.fs.starfarer.api.graphics.SpriteAPI.class}, (self, method, args) -> switch (method.getName()) {
                        case "bindTexture" -> {
                            Giants.smooth(picture);
                            yield null;
                        }
                        case "getTextureWidth", "getTextureHeight" -> 1f;
                        case "getWidth" -> 512f;
                        case "getHeight" -> 256f;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            for (int side = 0; side < 2; side++) {
                var renderer = new com.fs.starfarer.api.impl.campaign.terrain.PulsarRenderer(new com.fs.starfarer.api.impl.campaign.terrain.PulsarRenderer.PulsarRendererDelegate() {
                    public float getPulsarInnerRadius() { return radius; }
                    public float getPulsarOuterRadius() { return far; }
                    public float getPulsarInnerWidth() { return radius; }
                    public float getPulsarOuterWidth() { return far; }
                    public org.lwjgl.util.vector.Vector2f getPulsarCenterLoc() { return new org.lwjgl.util.vector.Vector2f(); }
                    public Color getPulsarColorForAngle(float angle) { return color; }
                    public com.fs.starfarer.api.graphics.SpriteAPI getPulsarTexture() { return sprite; }
                    public com.fs.starfarer.api.impl.campaign.terrain.RangeBlockerUtil getPulsarBlocker() { return null; }
                    public float getPulsarScrollSpeed() { return 50; }
                });
                renderer.setCurrAngle(at + 180 * side);
                renderer.advance(time);
                renderer.render(1f);
            }
            GL11.glColor4f(1, 1, 1, 1);
        }
    }

    /**
     * Stars close to each other with all that the game draws around them, and gas that flows between them: gas:stars:seconds:look[:option...]
     *   stars = their types from planets.json with their radii, and how far apart they are: blue_giant-1188+black_hole-170@3170, or the place of
     *           each: red_giant-1214@0,0+orange-688@3118,1802+orange-690@3118,-1802. python tools/check_streams.py prints those of the newest
     *           save and of systems made up like the game's generator does
     *   look  = game (nothing of ours), before (all but the gas), ours
     *   options = a number (pixels per unit, the game allows 0.33 to 2. Without it all stars fit into the picture), gap or receiver (what lies in
     *             the middle of the picture, with a number the gap if not given), turn30 (degrees), seed3 (other gas), gargantua, zones (circles
     *             in which the stars harm fleets), away300 (the middle lies that far below it), x0.5 (strength), black (only the gas)
     * Runs the classes in the jar, so build first. STREAM=file tries another shader than svfx_stream.frag.
     */
    static class Gas {
        /** @param zone how far from its middle it harms fleets */
        record Body(String type, float radius, float x, float y, Star look, Path picture, float zone) {
            boolean hole() { return type.equals("black_hole"); }
            boolean neutron() { return type.equals("star_neutron"); }

            void at(Drawing drawing) throws Exception {
                GL11.glPushMatrix();
                GL11.glTranslatef(x, y, 0);
                drawing.draw();
                GL11.glPopMatrix();
            }

            void scaled(Drawing drawing) throws Exception {
                at(() -> Pulsars.scaled(radius, drawing));
            }
        }

        static Path picture(String type, boolean game) throws Exception {
            Path root = game ? core : mod;
            String json = Files.readString(root.resolve("data/config/planets.json"));
            return root.resolve(find(json.substring(json.indexOf("\"" + type + "\":{")), "\"texture\":\"([^\"]+)\""));
        }

        static List<Body> bodies(String text, float turn, boolean game) throws Exception {
            List<Body> bodies = new ArrayList<>();
            for (String part : text.split("\\+")) {
                String[] p = part.split("@"), size = p[0].split("-"), at = p.length > 1 ? p[1].split(",") : new String[] {"0"};
                String type = size[0].startsWith("star_") || size[0].equals("black_hole") ? size[0] : "star_" + size[0];
                float x = Float.parseFloat(at[0]), y = at.length > 1 ? Float.parseFloat(at[1]) : 0, radius = Float.parseFloat(size[1]);
                double way = Math.toRadians(turn);
                List<Path> roots = game ? List.of(core) : List.of(mod, core);
                float corona = Math.max(Float.parseFloat(cell("campaign/procgen/star_gen_data.csv", type, "coronaMin")),
                        radius * Float.parseFloat(cell("campaign/procgen/star_gen_data.csv", type, "coronaMult")));
                bodies.add(new Body(type, radius, (float) (x * Math.cos(way) - y * Math.sin(way)), (float) (x * Math.sin(way) + y * Math.cos(way)),
                        new Star(null, colour(type, "starCoronaColor", roots), colour(type, "atmosphereColor", roots)),
                        type.equals("black_hole") ? null : picture(type, game), radius + (type.equals("star_neutron") ? 300 : corona)));
            }
            return bodies;
        }

        /** What the renderer in the game will tell GasStream about them. */
        static List<stellarvisuals.GasStream.Flow> flows(List<Body> bodies, float seed, boolean gargantua) {
            List<stellarvisuals.GasStream.Star> stars = new ArrayList<>();
            for (Body b : bodies) {
                stars.add(new stellarvisuals.GasStream.Star("star" + stars.size(), stellarvisuals.GasStream.Kind.of(b.type), stellarvisuals.GasStream.wind(b.type), b.x, b.y, b.radius,
                        gargantua && b.hole() ? stellarvisuals.GasStream.GOLD : b.look.tint(), -1, (seed + 0.31f * stars.size()) % 1, true));
            }
            return stellarvisuals.GasStream.flows(stars);
        }

        static void draw(String text, float time, String look, List<String> options) throws Exception {
            boolean game = look.equals("game");
            if (!List.of("game", "before", "ours").contains(look)) throw new IllegalArgumentException("Unknown look " + look);
            float zoom = 0, turn = 0, seed = 0.37f, strength = 1, away = 0;
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                else if (option.matches("turn-?[0-9.]+")) turn = Float.parseFloat(option.substring(4));
                else if (option.matches("seed[0-9.]+")) seed = (0.37f + 0.39f * Float.parseFloat(option.substring(4))) % 1;
                else if (option.matches("away-?[0-9.]+")) away = Float.parseFloat(option.substring(4));
                else if (option.matches("x[0-9.]+")) strength = Float.parseFloat(option.substring(1));
                else if (!List.of("gap", "receiver", "gargantua", "zones", "black").contains(option)) throw new IllegalArgumentException("Unknown option " + option);
            }
            List<Body> bodies = bodies(text, turn, game);
            var flows = flows(bodies, seed, options.contains("gargantua"));
            float left = Float.MAX_VALUE, right = -left, low = left, high = -left;
            for (Body b : bodies) {
                float size = b.radius * (b.hole() ? 4.2f : b.neutron() ? 2.7f : 1.15f); // with the disc
                left = Math.min(left, b.x - size);
                right = Math.max(right, b.x + size);
                low = Math.min(low, b.y - size);
                high = Math.max(high, b.y + size);
            }
            float x = (left + right) / 2, y = (low + high) / 2;
            boolean close = zoom > 0 || options.contains("gap") || options.contains("receiver");
            if (close && !flows.isEmpty()) {
                var from = flows.get(0).from();
                var to = flows.get(0).to();
                float d = (float) Math.hypot(to.x() - from.x(), to.y() - from.y()), share = options.contains("receiver") ? 1 : (d + from.radius() - to.radius()) / 2 / d;
                x = from.x() + (to.x() - from.x()) * share;
                y = from.y() + (to.y() - from.y()) * share;
            }
            if (zoom == 0) zoom = TILE / 1.04f / Math.max(right - left, high - low);

            Rocks.view(zoom);
            boolean black = options.contains("black"), gold = options.contains("gargantua");
            if (!black) Rocks.sky(zoom);
            GL11.glTranslatef(-x, -y + away, 0);
            sunPrograms();
            if (!game && !black) {
                for (Body b : bodies) {
                    if (b.hole()) new stellarvisuals.LensBatch(shader("jump", "lens", false)).draw(b.x, b.y, b.radius, 1);
                }
                passes(bodies, look.equals("ours") ? flows : List.of(), gold, time, false);
            }
            var stream = look.equals("ours") ? new stellarvisuals.GasStream(shader("flare", "stream", true)) : null;
            float units = 1 / zoom, alpha = strength;
            if (stream != null) {
                String state = Storms.state();
                if (MEASURE > 0) {
                    long start = finished();
                    for (int i = 0; i < MEASURE; i++) for (var flow : flows) stream.draw(flow, false, time, 0.01f);
                    System.out.printf("%.3f ms for the gas at %.2f pixels per unit%n", (finished() - start) / 1e6 / MEASURE, zoom);
                }
                for (var flow : flows) stream.draw(flow, false, time, alpha);
                if (!state.equals(Storms.state())) throw new IllegalStateException("GL state changed from " + state + " to " + Storms.state());
            }
            for (Body b : bodies) {
                if (b.hole()) {
                    b.scaled(ShaderPreview::black);
                    GL11.glEnable(GL11.GL_TEXTURE_2D);
                } else { // Planet.render3d, see Suns
                    GL11.glEnable(GL11.GL_CULL_FACE);
                    GL11.glEnable(GL11.GL_TEXTURE_2D);
                    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                    Giants.smooth(b.picture);
                    if (black) GL11.glColor4f(0.1f, 0.1f, 0.1f, 1); else GL11.glColor4f(1, 1, 1, 1);
                    b.at(() -> Giants.sphere(b.radius, 0, 0, 90 + 3 * time));
                    GL11.glColor4f(1, 1, 1, 1);
                    GL11.glDisable(GL11.GL_CULL_FACE);
                }
                if (!black) b.scaled(() -> band(b.look));
            }
            if (!game && !black) {
                var surface = new stellarvisuals.StarSurface(shader("star", "surface", true));
                for (Body b : bodies) {
                    if (!b.hole() && !b.neutron()) surface.draw(b.x, b.y, b.radius, 0, 0, 90 + 3 * time, Suns.average(b.picture), 0.37f, time, units, 1);
                }
                passes(bodies, look.equals("ours") ? flows : List.of(), gold, time, true);
            }
            if (stream != null) {
                for (var flow : flows) stream.draw(flow, true, time, alpha);
            }
            GL11.glEnable(GL11.GL_BLEND);
            if (!black) strips(bodies, game, time, units);
            if (options.contains("zones")) zones(bodies);
            GL11.glColor4f(1, 1, 1, 1);
        }

        /** Circles in which the stars harm fleets. */
        static void zones(List<Body> bodies) throws Exception {
            GL20.glUseProgram(0);
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glColor4f(0.2f, 1, 0.3f, 1);
            for (Body b : bodies) {
                b.at(() -> {
                    GL11.glBegin(GL11.GL_LINE_LOOP);
                    for (int i = 0; i < 180; i++) GL11.glVertex2d(b.zone * Math.cos(i * Math.PI / 90), b.zone * Math.sin(i * Math.PI / 90));
                    GL11.glEnd();
                });
            }
            GL11.glEnable(GL11.GL_TEXTURE_2D);
        }

        /** Our effects around the stars, behind or in front of them. */
        static void passes(List<Body> bodies, List<stellarvisuals.GasStream.Flow> flows, boolean gold, float time, boolean front) throws Exception {
            for (Body b : bodies) {
                float up = b.hole() && stellarvisuals.GasStream.isMirrored("star" + bodies.indexOf(b), flows) ? -1 : 1;
                String name = b.hole() ? gold ? "gargantua" : "blackhole" : b.neutron() ? "neutron" : "corona";
                b.scaled(() -> {
                    GL11.glScalef(1, up, 1);
                    effect(shader("star", name, true), b.look, time, extent(name, front), front);
                });
            }
        }

        /** The wide, faint coronas, the event horizons, the beams of pulsars and the halos on top of everything. */
        static void strips(List<Body> bodies, boolean game, float time, float units) throws Exception {
            for (Body b : bodies) {
                Color c = b.look.tint();
                if (b.hole() || game) { // EventHorizonPlugin makes the strip three times as weak
                    b.at(() -> Flares.vanilla(b.radius + 50, b.zone, new Color(c.getRed(), c.getGreen(), c.getBlue(), b.hole() ? 8 : 25), null, 1, 0, null, time, false));
                } else if (b.neutron()) {
                    b.scaled(() -> effect(shader("star", "haze", true), b.look, time, b.zone / b.radius, false));
                } else {
                    new stellarvisuals.FlareRing(shader("flare", "flare", true)).draw(b.x, b.y, b.radius, b.zone, c, null, null, 0.37f, time, units, 1);
                }
                if (b.neutron()) b.at(() -> Pulsars.beams(b.radius, b.radius * 101, 70 - 1.5f * time, time, new Color(c.getRed(), c.getGreen(), c.getBlue(), 200)));
            }
            GL11.glEnable(GL11.GL_BLEND);
            for (Body b : bodies) b.scaled(() -> ShaderPreview.halo(b.look));
        }
    }

    /**
     * A comet in a system: comet:system:seconds:look[:option...]
     *   system = its star as in gas:, then its planets with type, radius and place: yellow-827/US_jungle-140@3507,-3174/tundra-62@-3337,5209.
     *            python tools/check_comets.py scenes prints those of the newest save
     *   look  = before (our mod without the comet), ours
     *   options = a number (pixels per unit, the game allows 0.33 to 2. Without it the whole system fits into the picture), day-40 (days before
     *             or after its closest point), closest2600, farthest15000, reach5000 (where its tails begin), to30 (direction of the closest point in
     *             degrees), seed3 (other tails), head (the comet is in the middle of the picture instead of the star), look500,200 (what is in the
     *             middle, seen from there), belt3700 (an asteroid belt of that radius), x0.5 (strength), zones (where the star harms fleets), black (only the
     *             comet and the belt)
     * COMET=file tries another shader than svfx_comet.frag.
     */
    static class Comets {
        record Planet(Path picture, Path clouds, Color cloud, Color rim, float thickness, float least, float radius, float x, float y) {}

        static Planet planet(String text) throws Exception {
            return planet(text, false);
        }

        /** @param game as it is without us. Each value comes from the first file that has it, as when the game merges them */
        static Planet planet(String text, boolean game) throws Exception {
            String[] p = text.split("@"), at = p[1].split(",");
            int cut = p[0].lastIndexOf('-');
            String type = p[0].substring(0, cut);
            Map<String, String> values = new HashMap<>();
            Map<String, Path> from = new HashMap<>();
            for (Path root : game ? List.of(core, core.resolve("../mods/Unknown Skies")) : List.of(mod, core, core.resolve("../mods/Unknown Skies"))) {
                String json = Files.readString(root.resolve("data/config/planets.json")).replaceAll("(?m)#.*$", "");
                int start = json.indexOf("\"" + type + "\"");
                if (start < 0) continue;
                json = json.substring(start);
                json = json.substring(0, java.util.regex.Pattern.compile("\\n\\s*\\}").matcher(json).results().findFirst().get().start());
                java.util.regex.Pattern.compile("\"(\\w+)\"\\s*:\\s*(\"[^\"]*\"|\\[[^\\]]*\\]|[-0-9.]+)").matcher(json).results().forEach(m -> {
                    if (values.putIfAbsent(m.group(1), m.group(2).replaceAll("[\"\\[\\]\\s]", "")) == null) from.put(m.group(1), root);
                });
            }
            if (!values.containsKey("texture")) throw new IllegalArgumentException("Unknown planet " + type);
            float thickness = Float.parseFloat(values.getOrDefault("atmosphereThickness", "0"));
            return new Planet(file(values, from, "texture"), file(values, from, "cloudTexture"), color(values.get("cloudColor")), thickness > 0 ? color(values.get("atmosphereColor")) : null, thickness,
                    Float.parseFloat(values.getOrDefault("atmosphereThicknessMin", "0")), Float.parseFloat(p[0].substring(cut + 1)), Float.parseFloat(at[0]), Float.parseFloat(at[1]));
        }

        static Path file(Map<String, String> values, Map<String, Path> from, String key) {
            String name = values.getOrDefault(key, "");
            if (name.isEmpty()) return null;
            Path own = from.get(key).resolve(name);
            return Files.exists(own) ? own : core.resolve(name);
        }

        static Color color(String text) {
            return text == null ? null : Giants.color(text.replace(',', '-'));
        }

        /** AsteroidBeltGenPlugin: two bands beside each other, and rocks. */
        static void belt(float radius, Color light) throws Exception {
            if (radius <= 0) return;
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            Rings.band(new Rings.Band("asteroids", 0, radius - 64, 0, 20), Rings.sheet("asteroids", "ours"), light, 0);
            Rings.band(new Rings.Band("asteroids", 2, radius + 64, 0, 200), Rings.sheet("asteroids", "ours"), light, 0);
            Random random = new Random(3);
            for (int i = 0; i < 90; i++) {
                double way = random.nextDouble() * 2 * Math.PI, far = radius + (random.nextDouble() - 0.5) * 256;
                float x = (float) (far * Math.cos(way)), y = (float) (far * Math.sin(way));
                Rocks.campaignRock(false, Rocks.stony(i), x, y, 4 + 12 * random.nextFloat() * random.nextFloat(), 360 * random.nextFloat(), (float) -Math.cos(way), (float) -Math.sin(way));
            }
            GL11.glColor4f(1, 1, 1, 1);
        }

        static void draw(String system, float time, String look, List<String> options) throws Exception {
            if (!List.of("before", "ours").contains(look)) throw new IllegalArgumentException("Unknown look " + look);
            String[] parts = system.split("/");
            List<Gas.Body> stars = Gas.bodies(parts[0], 0, false);
            Gas.Body star = stars.get(0);
            List<Planet> planets = new ArrayList<>();
            float edge = 0;
            for (int i = 1; i < parts.length; i++) {
                Planet p = planet(parts[i]);
                planets.add(p);
                edge = Math.max(edge, (float) Math.hypot(p.x, p.y) + p.radius);
            }
            float zoom = 0, day = 0, closest = Math.max(1.3f * star.zone, 0.4f * edge), farthest = 2 * edge, reach = 0, to = 30, seed = 0.37f, strength = 1, belt = 0;
            float[] middle = {0, 0};
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                else if (option.matches("day-?[0-9.]+")) day = Float.parseFloat(option.substring(3));
                else if (option.matches("closest[0-9.]+")) closest = Float.parseFloat(option.substring(7));
                else if (option.matches("farthest[0-9.]+")) farthest = Float.parseFloat(option.substring(8));
                else if (option.matches("reach[0-9.]+")) reach = Float.parseFloat(option.substring(5));
                else if (option.matches("to-?[0-9.]+")) to = Float.parseFloat(option.substring(2));
                else if (option.matches("seed[0-9.]+")) seed = (0.37f + 0.39f * Float.parseFloat(option.substring(4))) % 1;
                else if (option.matches("x[0-9.]+")) strength = Float.parseFloat(option.substring(1));
                else if (option.matches("belt[0-9.]+")) belt = Float.parseFloat(option.substring(4));
                else if (option.startsWith("look")) middle = new float[] {Float.parseFloat(option.substring(4).split(",")[0]), Float.parseFloat(option.split(",")[1])};
                else if (!List.of("head", "zones", "black").contains(option)) throw new IllegalArgumentException("Unknown option " + option);
            }
            if (reach == 0) reach = 2.2f * closest;
            if (zoom == 0) zoom = TILE / 2.1f / edge;
            var orbit = new stellarvisuals.Comet.Orbit(closest, farthest, (float) Math.toRadians(to), 0, reach, star.look.tint(), seed);
            double date = day + time / 10;
            if (options.contains("head")) {
                float[] at = stellarvisuals.Comet.place(orbit, date);
                middle = new float[] {middle[0] + star.x + at[0], middle[1] + star.y + at[1]};
            }

            Rocks.view(zoom);
            boolean black = options.contains("black");
            if (!black) Rocks.sky(zoom);
            GL11.glTranslatef(-middle[0], -middle[1], 0);
            sunPrograms();
            if (look.equals("ours")) { // right after the sky, everything else comes on top
                var comet = new stellarvisuals.Comet(shader("flare", "comet", true));
                String state = Storms.state();
                if (MEASURE > 0) {
                    long start = finished();
                    for (int i = 0; i < MEASURE; i++) comet.draw(orbit, star.x, star.y, date, time, 0.01f);
                    System.out.printf("%.3f ms for the comet at %.2f pixels per unit%n", (finished() - start) / 1e6 / MEASURE, zoom);
                }
                comet.draw(orbit, star.x, star.y, date, time, strength);
                if (!state.equals(Storms.state())) throw new IllegalStateException("GL state changed from " + state + " to " + Storms.state());
            }
            if (!black) Gas.passes(stars, List.of(), false, time, false);
            Color light = new Color(255, 235, 205);
            if (black) {
                belt(belt, light);
                return;
            }
            for (Gas.Body b : stars) {
                GL11.glEnable(GL11.GL_CULL_FACE);
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                Giants.smooth(b.picture());
                GL11.glColor4f(1, 1, 1, 1);
                b.at(() -> Giants.sphere(b.radius(), 0, 0, 90 + 3 * time));
                GL11.glDisable(GL11.GL_CULL_FACE);
                b.scaled(() -> band(b.look()));
            }
            for (Planet p : planets) { // CampaignPlanet.render: the light stands at 0.75 of the distance above the map
                float x = star.x - p.x, y = star.y - p.y, z = 0.75f * (float) Math.hypot(x, y);
                GL11.glPushMatrix();
                GL11.glTranslatef(p.x, p.y, 0);
                Giants.light(x, y, z, light);
                GL11.glEnable(GL11.GL_LIGHTING);
                Giants.smooth(p.picture);
                Giants.material(Color.WHITE, 1f);
                Giants.sphere(p.radius, 20, 10, 90 + 3 * time);
                Giants.dark();
                if (p.rim != null && p.thickness > 0) Giants.edge(p.rim, p.thickness, 0, p.radius, p.radius, x, y, z, light, 1, 1.5);
                GL11.glColor4f(1, 1, 1, 1);
                GL11.glPopMatrix();
            }
            belt(belt, light);
            var surface = new stellarvisuals.StarSurface(shader("star", "surface", true));
            for (Gas.Body b : stars) {
                if (!b.neutron()) surface.draw(b.x(), b.y(), b.radius(), 0, 0, 90 + 3 * time, Suns.average(b.picture()), 0.37f, time, 1 / zoom, 1);
            }
            Gas.passes(stars, List.of(), false, time, true);
            GL11.glEnable(GL11.GL_BLEND);
            Gas.strips(stars, false, time, 1 / zoom);
            if (options.contains("zones")) Gas.zones(stars);
            GL11.glColor4f(1, 1, 1, 1);
        }
    }

    /**
     * A planet with its moons and rings, and their shadows: shade:family:seconds:look[:option...]
     *   family  = its stars as in gas:, then the planet at 0,0 and its moons with type, radius, place and days for one orbit, then its rings:
     *             yellow-898@-8952,0/gas_giant-386@0,0/barren-60@700,300,36/rings=dust0@951+asteroids2@1307. python tools/check_shadows.py scenes
     *             prints those of the newest save
     *   seconds = a day has 10. film10x20 for 200 seconds in 10
     *   look    = game (without us), before (our mod without shadows), ours
     *   options = a number (pixels per unit, the game allows 0.33 to 2), look500,200 (what is in the middle), dark0.8 (how much of the light a full
     *             shadow takes away), size0.5 (the star counts as that much larger or smaller, which makes shadows softer or crisper), h0.5 (height of
     *             the light), bright (a colourful sky), seed3 (other places of the moons)
     * SHADOW=file tries another shader than svfx_shadow.frag. Build first, Shadow is in the jar.
     */
    static class Shades {
        static final String US = "../mods/Unknown Skies/";

        static int[] numbers(String star, String column) throws Exception {
            return java.util.Arrays.stream(cell("campaign/procgen/star_gen_data.csv", star, column).trim().split(" ")).mapToInt(Integer::parseInt).toArray();
        }

        /** A band of the ring, without a shader of ours. */
        static void rings(List<Rings.Band> bands, boolean game, Color light) throws Exception {
            for (Rings.Band band : bands) Rings.band(band, Rings.sheet(band.kind(), game ? "vanilla" : "ours"), light, 0);
        }

        static void draw(String family, float seconds, String look, List<String> options) throws Exception {
            boolean game = look.equals("game"), ours = look.equals("ours");
            if (!List.of("game", "before", "ours").contains(look)) throw new IllegalArgumentException("Unknown look " + look);
            float later = 0, zoom = 1, dark = stellarvisuals.Shadow.DARK, size = 1, height = 0.5f;
            float[] middle = {0, 0};
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                else if (option.matches("dark[0-9.]+")) dark = Float.parseFloat(option.substring(4));
                else if (option.matches("size[0-9.]+")) size = Float.parseFloat(option.substring(4));
                else if (option.matches("h[0-9.]+")) height = Float.parseFloat(option.substring(1));
                else if (option.matches("seed[0-9]+")) later = 37 * Integer.parseInt(option.substring(4)); // other places of the moons
                else if (option.startsWith("look")) middle = new float[] {Float.parseFloat(option.substring(4).split(",")[0]), Float.parseFloat(option.split(",")[1])};
                else if (!option.equals("bright")) throw new IllegalArgumentException("Unknown option " + option);
            }
            float time = seconds + later;
            String[] parts = family.split("/");
            List<Gas.Body> stars = Gas.bodies(parts[0], 0, game);
            List<Comets.Planet> planets = new ArrayList<>();
            List<Rings.Band> bands = new ArrayList<>();
            Random random = new Random(7);
            for (int i = 1; i < parts.length; i++) {
                if (parts[i].startsWith("rings=")) {
                    for (String part : parts[i].substring(6).split("\\+")) {
                        String[] p = part.split("@");
                        int digit = p[0].length() - 1;
                        bands.add(new Rings.Band(p[0].substring(0, digit), p[0].charAt(digit) - '0', Float.parseFloat(p[1]), 0, 360 * random.nextFloat() - 0.6f * time));
                    }
                    continue;
                }
                Comets.Planet p = Comets.planet(parts[i], game);
                String[] at = parts[i].split("@")[1].split(",");
                double way = at.length < 3 ? 0 : -2 * Math.PI * time / 10 / Float.parseFloat(at[2]), cos = Math.cos(way), sin = Math.sin(way); // clockwise
                planets.add(new Comets.Planet(p.picture(), p.clouds(), p.cloud(), p.rim(), p.thickness(), p.least(), p.radius(), (float) (p.x() * cos - p.y() * sin), (float) (p.x() * sin + p.y() * cos)));
            }
            List<stellarvisuals.Shadow.Sun> suns = new ArrayList<>();
            for (Gas.Body s : stars) suns.add(new stellarvisuals.Shadow.Sun(s.x(), s.y(), s.radius() * size * (s.hole() ? stellarvisuals.Shadow.DISC : 1), 0));
            suns = stellarvisuals.Shadow.shares(suns, 0, 0);
            List<stellarvisuals.Shadow.Body> bodies = new ArrayList<>();
            for (Comets.Planet p : planets) bodies.add(new stellarvisuals.Shadow.Body(p.x(), p.y(), p.radius()));

            Rocks.view(zoom);
            if (options.contains("bright")) Clouds.sky("background3", TILE / 2f / zoom); else Rocks.sky(zoom);
            GL11.glTranslatef(-middle[0], -middle[1], 0);
            Gas.Body sun = stars.get(0);
            for (Gas.Body s : stars) if (s.x() == suns.get(0).x() && s.y() == suns.get(0).y()) sun = s;
            int[] weak = numbers(sun.type(), "lightColorMin"), strong = numbers(sun.type(), "lightColorMax");
            Color light = new Color((weak[0] + strong[0]) / 2, (weak[1] + strong[1]) / 2, (weak[2] + strong[2]) / 2);
            var shadow = new stellarvisuals.Shadow(shader("shadow", "shadow", false));
            if (ours) shadow.keepGround();

            for (int i = 0; i < planets.size(); i++) { // CampaignPlanet.render
                Comets.Planet p = planets.get(i);
                float x = sun.x() - p.x(), y = sun.y() - p.y(), far = (float) Math.hypot(x, y), up = 0.75f * (1.5f * height - 0.5f), length = (float) Math.sqrt(1 + up * up);
                GL11.glPushMatrix();
                GL11.glTranslatef(p.x(), p.y(), 0);
                Giants.light(x, y, far * up, light);
                GL11.glEnable(GL11.GL_LIGHTING);
                Giants.smooth(p.picture());
                Giants.material(Color.WHITE, 1f);
                Giants.sphere(p.radius(), 20 + 30 * i, 10, 90 + 3 * time);
                if (p.clouds() != null && p.cloud() != null) {
                    Giants.smooth(p.clouds());
                    Giants.material(p.cloud(), p.cloud().getAlpha() / 255f);
                    Giants.sphere(p.radius(), 20 + 30 * i, 10, 200 + 4 * time);
                }
                Giants.dark();
                float wide = Math.max(p.radius() * p.thickness(), p.least());
                if (p.rim() != null) Giants.edge(p.rim(), p.thickness(), p.least(), p.radius(), p.radius(), x, y, far * up, light, 1, 1.5);
                GL11.glColor4f(1, 1, 1, 1);
                GL11.glPopMatrix();
                if (ours) {
                    String state = Storms.state();
                    float air = p.rim() != null ? p.radius() + 0.6f * wide : p.radius();
                    var casters = stellarvisuals.Shadow.onWorld(bodies.get(i), air, suns, bodies);
                    if (MEASURE > 0 && !casters.isEmpty()) {
                        long start = finished();
                        for (int k = 0; k < MEASURE; k++) {
                            shadow.keepGround();
                            shadow.drawWorld(bodies.get(i), air, new float[] {0.8f, 0.5f, 0.33f}, suns, casters, 0.001f);
                        }
                        System.out.printf("%.3f ms for the shadow on world %d with the copy of the screen%n", (finished() - start) / 1e6 / MEASURE, i);
                    }
                    shadow.drawWorld(bodies.get(i), air, new float[] {x / far / length, y / far / length, up / length}, suns,
                            stellarvisuals.Shadow.onWorld(bodies.get(i), air, suns, bodies), dark);
                    if (!state.equals(Storms.state())) throw new IllegalStateException("GL state changed from " + state + " to " + Storms.state());
                }
            }

            float reach = 0;
            for (Rings.Band band : bands) reach = Math.max(reach, band.radius() + 128);
            if (ours && reach > 0) shadow.keepSky();
            rings(bands, game, light);
            GL11.glColor4f(1, 1, 1, 1);
            if (ours && reach > 0) {
                var cast = stellarvisuals.Shadow.onRings(bodies.get(0), reach, suns, bodies);
                Runnable again = () -> {
                    try {
                        rings(bands, false, Color.WHITE);
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                };
                String state = Storms.state();
                if (MEASURE > 0) {
                    long start = finished();
                    for (int i = 0; i < MEASURE; i++) {
                        shadow.keepSky();
                        shadow.drawRings(0, 0, reach, suns, cast, 0.001f, again);
                    }
                    System.out.printf("%.3f ms for the shadows on the rings at %.2f pixels per unit%n", (finished() - start) / 1e6 / MEASURE, zoom);
                }
                shadow.drawRings(0, 0, reach, suns, cast, dark, again);
                if (!state.equals(Storms.state())) throw new IllegalStateException("GL state changed from " + state + " to " + Storms.state());
            }
            random = new Random(3);
            for (Rings.Band band : bands) { // AsteroidBeltGenPlugin
                if (!band.kind().equals("asteroids")) continue;
                for (int i = 0; i < 45; i++) {
                    double way = random.nextDouble() * 2 * Math.PI - time / 10 / band.radius() * 10, far = band.radius() + (random.nextDouble() - 0.5) * 256;
                    float x = (float) (far * Math.cos(way)), y = (float) (far * Math.sin(way)), sx = sun.x() - x, sy = sun.y() - y, away = (float) Math.hypot(sx, sy), radius = 4 + 12 * random.nextFloat() * random.nextFloat();
                    float lit = ours ? 1 - dark * stellarvisuals.Shadow.hidden(x, y, 0, suns, bodies) : 1;
                    if (game) Rocks.campaignRock(true, Rocks.stony(i), x, y, radius, 360 * random.nextFloat(), sx / away, sy / away);
                    else Rocks.rock(Rocks.stony(i), x, y, radius * number("CampaignAsteroidRenderer", "VISIBLE_RADIUS"), 360 * random.nextFloat(), sx / away, sy / away, false, new Color(lit, lit, lit), 1f);
                }
            }
            for (Gas.Body s : stars) { // far away nearly always
                if (s.hole() || Math.hypot(s.x() - middle[0], s.y() - middle[1]) > TILE / zoom + s.radius()) continue;
                GL11.glEnable(GL11.GL_CULL_FACE);
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                Giants.smooth(s.picture());
                GL11.glColor4f(1, 1, 1, 1);
                s.at(() -> Giants.sphere(s.radius(), 0, 0, 90 + 3 * time));
                GL11.glDisable(GL11.GL_CULL_FACE);
                sunPrograms();
                s.scaled(() -> band(s.look()));
            }
            Gas.strips(stars.stream().filter(s -> !s.hole()).toList(), game, time, 1 / zoom);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glColor4f(1, 1, 1, 1);
        }
    }

    /**
     * Lightning in hyperspace storms: storm:scene:seconds:look[:option...]. "strip" instead of the seconds makes one tile per moment in STRIP.
     *   scene = cloud (a flash with a bolt begins at 0 in the middle), strike (a storm strikes a moving fleet from 0 on), push (the same,
     *           but it does no damage)
     *   look  = vanilla (only the game's flash, in our clouds), game (the same in the game's clouds), ours
     *   options = a number (pixels per unit, the game allows 0.33 to 2), at3 (another place), seed3 (another flash), abyss0.5, still (nothing else
     *             flashes), black, buried0.5, glow1.2, core0.8, halo0.5 (try other values of BoltBatch)
     * Runs the classes in the jar frame by frame, so build first. Which cells storm is made up, about as many as in the game.
     */
    static class Storms implements stellarvisuals.StormBolts.Ground {
        static final List<String> STRIP = List.of("0.03", "0.06", "0.15", "0.3", "0.6", "1.0");
        static final float DT = 1f / 60f;

        /** FlickerUtilV2 with its own random numbers, so that every picture comes out the same. */
        static class Flicker {
            final Random random;
            float brightness, dir = 1f, wait, angle, max, left;
            int bursts;
            boolean stop, peak;

            Flicker(long seed, float wait) {
                random = new Random(seed);
                angle = random.nextFloat() * 360f;
                this.wait = wait;
            }

            void burst() {
                max = Math.max(brightness, Math.min(1f, 0.75f + random.nextFloat() * 0.5f));
                dir = 1f;
                left = random.nextFloat() * 0.5f;
                left = left * left + 0.05f;
                bursts++;
                peak = true;
            }

            void advance(float amount) {
                peak = false;
                if (wait > 0) {
                    wait -= amount;
                    if (wait > 0) return;
                    burst();
                }
                brightness = Math.max(0f, brightness + amount * (dir > 0 ? 25f : -5f));
                if (brightness >= max) {
                    brightness = max;
                    dir = -1;
                }
                left -= amount;
                if (left > 0) return;
                if (!stop) {
                    if (random.nextFloat() < 0.1f * bursts) stop = true; else burst();
                } else if (brightness <= 0) {
                    wait = random.nextFloat() * 4f;
                    bursts = 0;
                    stop = false;
                    angle = random.nextFloat() * 360f;
                }
            }
        }

        final String look;
        final List<String> options;
        final boolean strike;
        final int ci, cj;
        final float time;
        float zoom = 1f, abyss = 0f;
        java.util.Map<Long, Flicker> flickers;
        stellarvisuals.StormBolts bolts;
        final stellarvisuals.BoltBatch batch = new stellarvisuals.BoltBatch();
        float fleetX, fleetY;

        Storms(String scene, float time, String look, List<String> options) {
            this.time = time;
            this.look = look;
            this.options = options;
            strike = !scene.equals("cloud");
            int at = 0, wish = 0;
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                if (option.matches("at[0-9]+")) at = Integer.parseInt(option.substring(2));
                if (option.matches("seed[0-9]+")) wish = Integer.parseInt(option.substring(4));
                if (option.startsWith("abyss")) abyss = Float.parseFloat(option.substring(5));
                if (option.matches("buried[0-9.]+")) batch.buried = Float.parseFloat(option.substring(6));
                if (option.matches("glow[0-9.]+")) batch.glow = Float.parseFloat(option.substring(4));
                if (option.matches("core[0-9.]+")) batch.core = Float.parseFloat(option.substring(4));
                if (option.matches("halo[0-9.]+")) batch.halo = Float.parseFloat(option.substring(4));
            }
            ci = at * 9;
            cj = at * 5;
            // Looks for a flash that has a bolt and several strokes
            for (long seed = 0, found = -1; found < wish; seed++) {
                if (seed > 1000L * (wish + 1)) throw new IllegalArgumentException("No bolt at at" + at + ", probably no cloud there");
                run(seed, 0.05f, scene, false);
                if (bolts.isEmpty()) continue;
                int strokes = run(seed, 0.9f, scene, false);
                if (strokes >= 3 && strokes <= 5 && ++found == wish) {
                    run(seed, time, scene, !options.contains("still"));
                }
            }
        }

        /**
         * @param all whether other cells flash too
         * @return the strokes in the middle
         */
        int run(long seed, float until, String scene, boolean all) {
            flickers = new java.util.HashMap<>();
            bolts = new stellarvisuals.StormBolts();
            var ground = this;
            int reach = (int) Math.ceil(TILE / 2f / zoom / 200f) + 2, strokes = 0;
            for (int i = ci - reach; i <= ci + reach; i++) {
                for (int j = cj - reach; j <= cj + reach; j++) {
                    boolean middle = i == ci && j == cj;
                    if (middle || all && storms(i, j)) {
                        Random random = new Random(i * 71L + j * 9176L + 5);
                        flickers.put(key(i, j), new Flicker(middle ? seed : random.nextLong(), middle ? 0.6999f : random.nextFloat() * 4f));
                    }
                }
            }
            Object last = null, fleet = this;
            float timeout = scene.equals("push") ? 9f : 0f;
            for (int step = -60; step <= Math.round(until / DT); step++) {
                bolts.begin(DT);
                for (var each : flickers.entrySet()) {
                    int i = (int) (each.getKey() >> 32), j = each.getKey().intValue();
                    Flicker f = each.getValue();
                    boolean middle = i == ci && j == cj;
                    if (middle && strike) {
                        if (step < 0) continue;
                        if (f.wait > 0) { // HyperspaceTerrainPlugin.applyStormStrikes
                            f.bursts = 0;
                            f.wait = 0;
                            f.burst();
                        }
                        if (f.peak) {
                            last = new Object();
                            if (timeout <= 0f) timeout = 5f;
                        }
                    }
                    int before = f.bursts;
                    f.advance(DT * 0.7f);
                    if (middle && f.bursts > before) strokes++;
                    float[] cloud = middle(i, j);
                    bolts.cell(i, j, cloud[0], cloud[1], f.angle, f.wait, f.bursts, f.brightness, DT * 0.7f, ground);
                }
                if (strike) {
                    float seconds = step * DT;
                    fleetX = (ci + 0.5f) * 200f + 75f + 190f * seconds;
                    fleetY = (cj + 0.5f) * 200f - 85f + 60f * seconds;
                    float[] cloud = middle(ci, cj), from = stellarvisuals.StormBolts.startNear(cloud[0], cloud[1], fleetX, fleetY);
                    float[] end = stellarvisuals.StormBolts.endInside(from[0], from[1], fleetX, fleetY, 16f);
                    Flicker f = flickers.get(key(ci, cj));
                    if (bolts.struck(fleet, last, timeout)) {
                        bolts.strike(fleet, stellarvisuals.StormBolts.flash(f.angle, ci, cj), from[0], from[1], end[0], end[1]);
                    }
                    bolts.follow(fleet, end[0], end[1], 1f);
                    timeout -= DT;
                }
                bolts.finish();
            }
            return strokes;
        }

        static long key(int i, int j) {
            return (long) i << 32 | j & 0xFFFFFFFFL;
        }

        /** Middle of the cloud as the game draws it, see BaseTiledTerrain.renderSubArea. */
        static float[] middle(int i, int j) {
            Random random = new Random((long) (i + (float) j * Clouds.WIDE) * 1000000);
            random.nextFloat();
            return new float[] {(i + 0.5f) * 200f - 62.5f + 125f * random.nextFloat(), (j + 0.5f) * 200f - 62.5f + 125f * random.nextFloat()};
        }

        boolean storms(int i, int j) {
            if (!Clouds.filled(i, j)) return false;
            return i == ci && j == cj || Clouds.smooth(i / 5f, j / 5f, 9) > 0.45f && new Random(i * 5471L + j * 911L).nextFloat() < 0.28f;
        }

        float flash(int i, int j) {
            Flicker f = flickers.get(key(i, j));
            return f == null ? 0f : f.brightness;
        }

        @Override
        public boolean cloud(float x, float y) {
            return Clouds.filled((int) Math.floor(x / 200f), (int) Math.floor(y / 200f));
        }

        @Override
        public boolean storm(float x, float y) {
            return storms((int) Math.floor(x / 200f), (int) Math.floor(y / 200f));
        }

        void below() {
            bolts(() -> batch.drawBelow(bolts));
        }

        void above() throws Exception {
            bolts(() -> batch.drawAbove(bolts));
            if (strike) Clouds.fleet(fleetX, fleetY);
            Rings.repeat(clouds());
        }

        /** The same for vanilla and ours, so that they differ only in the lightning. */
        Path clouds() {
            return Clouds.sheet("hyper", look.equals("game") ? "vanilla" : "ours");
        }

        void struck() {
            bolts(() -> batch.drawStruck(bolts));
        }

        /** Also checks that nothing is left changed for the game. */
        void bolts(Runnable drawing) {
            if (!look.equals("ours")) return;
            String before = state();
            batch.begin(1f / zoom, 1f - Math.min(1f, abyss));
            drawing.run();
            batch.end();
            if (!before.equals(state())) throw new IllegalStateException("GL state changed from " + before + " to " + state());
        }

        static String state() {
            var colour = org.lwjgl.BufferUtils.createFloatBuffer(16);
            GL11.glGetFloat(GL11.GL_CURRENT_COLOR, colour);
            return GL11.glIsEnabled(GL11.GL_TEXTURE_2D) + " " + GL11.glIsEnabled(GL11.GL_BLEND) + " " + GL11.glGetInteger(GL11.GL_BLEND_SRC) + " "
                    + GL11.glGetInteger(GL11.GL_BLEND_DST) + " " + GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) + " " + GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
                    + " " + GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE) + " " + GL11.glGetInteger(GL11.GL_ATTRIB_STACK_DEPTH) + " " + colour.get(0) + " " + colour.get(3);
        }

        void draw() throws Exception {
            Rocks.view(zoom);
            float half = TILE / 2f / zoom, light = 1f - Math.min(1f, abyss);
            if (!options.contains("black")) {
                GL11.glColor4f(1f, 1f, 1f, 1f);
                Clouds.sky("hyperspace_bg_cool", half);
            }
            float x = strike ? fleetX : (ci + 0.5f) * 200f, y = strike ? fleetY : (cj + 0.5f) * 200f;
            GL11.glTranslatef(-x, -y, 0f);
            Path sheet = clouds();
            Rings.repeat(sheet);
            Clouds.hyper(x, y, half, options, look.equals("game") ? "vanilla" : "ours", sheet, 3f + time, light, this);
        }
    }

    /**
     * Exploding ships: boom:hull:seconds:look[:option...]. "strip" instead of the seconds makes one tile per moment in STRIP.
     *   hull = file name in data/hulls, for ships of mods with the folder in front ("Some Mod-1.0/some_hull"). They can't have ":" in it.
     *          "whole/" and a name from tools/assemble_ships.py (run that first) for a ship with all its sections
     *                                       look = ours, plain (ours without shaders), vanilla, today (vanilla and GraphicsLib's white glow),
     *                                       break (its wreck breaks in two)
     *   options = bright (in front of a nebula), white (the game's white screen flash), module (as one that goes up after
     *             its ship: without a flash), seed3 (another one), spin5 (turns by 5 degrees per second), a number (pixels per unit)
     * "film3" instead of the seconds makes three seconds with 30 pictures each, see tools/film.sh. MEASURE=10 in front prints the
     * time per frame for 1, 5 and 10 ships that go up together, on average over 10 tries.
     * The vanilla look follows Ship.applyDamageInner and ExplosionParticleSystem.spawnExplosion exactly. Ours comes from the
     * classes in the jar, so build first. Prints how many quads are drawn.
     * An output file that ends in .raw gets the plain pixels of these scenes, three bytes each, one picture after the other and upside
     * down, for films that are too large for a sheet.
     */
    static class Booms {
        static final List<String> STRIP = List.of("0.05", "0.2", "0.5", "1", "2", "3.5");
        static final float STRENGTH = Float.parseFloat(System.getProperty("strength", "1"));

        record Hull(Path sprite, float width, float height, stellarvisuals.ShipSize seen, float radius, String size, Color flash, Color fire) {
            boolean fighter() {
                return size.equals("FIGHTER");
            }

            float scale() {
                return switch (size) { case "CAPITAL_SHIP" -> 1.7f; case "CRUISER", "DESTROYER" -> 1.5f; default -> 1f; };
            }

            /** If it only gets the quick pop of a fighter. */
            boolean small() {
                return fighter() && seen.isSmallFighter(radius);
            }

            /** Width of our fireball. */
            float ours(boolean section) {
                return stellarvisuals.ExplosionFx.fireball(section ? seen.extent()
                        : seen.extent(com.fs.starfarer.api.combat.ShipAPI.HullSize.valueOf(size).ordinal()));
            }

            /** Width of the game's fireball. */
            float boom() {
                return (float) Math.sqrt(radius) * (fighter() ? 15f * 1.75f : 60f) * scale();
            }
        }

        /** Time per frame while some ships of this kind go up at the same moment, spread over the view. */
        static void measure(List<Part> parts, float zoom, int times) throws Exception {
            for (int count : parts.size() > 1 ? new int[]{1, 2} : new int[]{1, 5, 10}) {
                double[] moved = new double[parts.size() > 1 ? 300 : 150], drawn = new double[moved.length];
                var out = System.out;
                String used = "";
                for (int n = -3; n < times; n++) {
                    var fx = stellarvisuals.ExplosionFx.forShips(new Random(n), STRENGTH);
                    for (int i = 0; i < count; i++) {
                        float x = ((i % 5 + 0.5f) / 5 - 0.5f) * TILE / zoom, y = ((i / 5 + 0.5f) / 2 - 0.5f) * TILE / zoom;
                        explode(fx, parts, parts.size() > 1 ? 0f : x, parts.size() > 1 ? 0f : y, 0f, false);
                    }
                    for (int frame = 0; frame < moved.length; frame++) {
                        long start = System.nanoTime();
                        fx.advance(1 / 60f);
                        long middle = System.nanoTime();
                        long before = finished();
                        System.setOut(new java.io.PrintStream(java.io.OutputStream.nullOutputStream()));
                        smoke(fx, 0f, false);
                        fire(fx, true, false);
                        System.setOut(out);
                        long end = finished();
                        if (n >= 0) {
                            moved[frame] += (middle - start) / 1e6 / times;
                            drawn[frame] += (end - before) / 1e6 / times;
                        }
                    }
                    used = fx.toString();
                }
                System.out.printf("%d ships: %.3f ms to move, %.2f ms to draw, %.2f ms in the worst frame, %s%n", count,
                        java.util.Arrays.stream(moved).average().orElse(0), java.util.Arrays.stream(drawn).average().orElse(0),
                        java.util.Arrays.stream(drawn).max().orElse(0), used);
            }
        }

        /** A section of a ship. All places are in pixels from the middle of the main section, with the bow up. */
        record Part(Hull hull, float x, float y, float pictureX, float pictureY, float turn) {
        }

        /** The main section comes first. */
        static List<Part> parts(String name) throws Exception {
            if (!name.startsWith("whole/")) {
                return List.of(new Part(hull(name), 0f, 0f, 0f, 0f, 0f));
            }
            List<Part> parts = new ArrayList<>();
            for (String line : Files.readAllLines(mod.resolve("build/ships.tsv"))) {
                String[] t = line.split("\t");
                if (t[0].equals(name.substring(6))) {
                    float[] n = new float[10];
                    for (int i = 0; i < n.length; i++) n[i] = Float.parseFloat(t[i + 3]);
                    parts.add(new Part(new Hull(Path.of(t[1]), n[0], n[1], new stellarvisuals.ShipSize(n[1], n[0], n[8], n[9], numbers(t[13])), n[2], t[2], new Color(255, 165, 90), new Color(255, 125, 50)),
                            n[3], n[4], n[5], n[6], n[7]));
                }
            }
            return parts;
        }

        static stellarvisuals.ShipSize.Whole whole(List<Part> parts, float x, float y) {
            var whole = new stellarvisuals.ShipSize.Whole(x, y, (float) Math.PI / 2);
            for (Part part : parts) {
                whole.add(part.hull().seen(), x + part.x(), y + part.y(), (float) (Math.PI / 2 + Math.toRadians(part.turn())));
            }
            return whole;
        }

        /** The same as DeathWatch does. Ships with several sections and those larger than the game's are one event. */
        static void explode(stellarvisuals.ExplosionFx fx, List<Part> parts, float x, float y, float spin, boolean module) {
            var whole = whole(parts, x, y);
            float grandeur = stellarvisuals.ShipFire.grandeur(whole.extent());
            if (grandeur > 0f && !module) {
                fx.giant(whole.middleX(), whole.middleY(), 0, 0, (float) Math.toRadians(spin), whole.extent(), grandeur, whole.sections);
                return;
            }
            for (int i = parts.size() - 1; i >= 0; i--) { // the game destroys the main section last
                var s = whole.sections.get(i);
                var flash = module ? stellarvisuals.ExplosionFx.Flash.NONE : i == 0 ? stellarvisuals.ExplosionFx.Flash.OWN : stellarvisuals.ExplosionFx.Flash.SHARED;
                fx.ship(x + parts.get(i).x(), y + parts.get(i).y(), 0, 0, s.facing(), s.halfLength(), s.halfWidth(),
                        parts.get(i).hull().ours(module || i > 0), flash);
            }
        }

        static void draw(String name, float time, String look, List<String> options) throws Exception {
            List<Part> parts = parts(name);
            Hull hull = parts.get(0).hull();
            float zoom = TILE / (1.25f * hull.boom());
            boolean bright = false, white = false, module = false;
            float spin = 0f;
            int seed = name.hashCode();
            for (String option : options) {
                switch (option) {
                    case "bright" -> bright = true;
                    case "white" -> white = true;
                    case "module" -> module = true;
                    default -> {
                        if (option.startsWith("seed")) seed = option.hashCode() * 0x9E3779B9; // or they would resemble each other
                        else if (option.startsWith("spin")) spin = Float.parseFloat(option.substring(4));
                        else zoom = Float.parseFloat(option);
                    }
                }
            }
            if (MEASURE > 0) {
                Rocks.view(zoom);
                measure(parts, zoom, MEASURE);
            }
            backdrop(zoom, bright);
            float grey = 1f - Math.min(1f, Math.max(0f, time) / 0.5f) * (1f - 120f / 255f); // wrecks turn dark
            GL11.glPushMatrix();
            GL11.glRotatef(spin * Math.max(0f, time), 0f, 0f, 1f);
            for (Part part : parts) {
                Rocks.picture(part.hull().sprite(), part.pictureX(), part.pictureY(), part.hull().width(), part.hull().height(), part.turn(),
                        new Color(grey, grey, grey), 1f, false);
            }
            GL11.glPopMatrix();
            if (time < 0f) {
                return; // still alive
            }
            Random random = new Random(seed);
            switch (look) {
                case "vanilla", "today" -> {
                    for (Part part : parts) {
                        GL11.glPushMatrix();
                        GL11.glTranslatef(part.x(), part.y(), 0f);
                        vanilla(part.hull(), time, random);
                        float r = (part.hull().width() + part.hull().height()) / 4f * 1.5f;
                        if (look.equals("today")) glow(10f * r, 0.75f * (1f - time / (r / 50f)), Color.WHITE);
                        GL11.glPopMatrix();
                    }
                }
                case "ours", "plain" -> {
                    var fx = stellarvisuals.ExplosionFx.forShips(random, STRENGTH);
                    if (hull.small()) {
                        fx.fighter(0, 0, 0, 0, hull.boom());
                    } else {
                        float extent = whole(parts, 0f, 0f).extent();
                        System.out.printf("Size %.0f%s. ", extent, stellarvisuals.ShipFire.grandeur(extent) > 0f && !module ? ", a giant" : "");
                        explode(fx, parts, 0f, 0f, spin, module);
                    }
                    smoke(fx, time, look.equals("plain"));
                    fire(fx, true, look.equals("plain"));
                }
                case "break" -> {
                    var fx = stellarvisuals.ExplosionFx.forShips(random, STRENGTH);
                    fx.breakUp(0, 0, 0, 0, hull.radius() * 0.6f);
                    smoke(fx, time, false);
                    fire(fx, true, false);
                }
                default -> throw new IllegalArgumentException("Unknown look " + look);
            }
            if (white && hull.scale() > 1f) {
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GL11.glColor4f(1f, 1f, 1f, Math.max(0f, Math.min(1f, 1.15f - 0.5f * time)));
                GL11.glRectf(-TILE / zoom, -TILE / zoom, TILE / zoom, TILE / zoom);
                GL11.glEnable(GL11.GL_TEXTURE_2D);
            }
        }

        static void backdrop(float zoom, boolean bright) throws Exception {
            Rocks.view(zoom);
            float back = 2048f * Math.max(1f, TILE / zoom / 2048f);
            Rocks.picture(core.resolve("graphics/backgrounds/background" + (bright ? 3 : 4) + ".jpg"), 0, 0, back, back, 0, Color.WHITE, 1f, false);
        }

        /** Moves on in steps, like the game does, and draws smoke and the fire of ships, which lie below missiles and shots. */
        static void smoke(stellarvisuals.ExplosionFx fx, float time, boolean plain) throws Exception {
            for (float t = 0; t < time; t += 1 / 60f) {
                fx.advance(1 / 60f);
            }
            int smoke = sheet("smoke"), light = sheet("light"), large = sheet("blaze"), debris = sheet("pieces"), boil = sheet("boil");
            var batch = new stellarvisuals.FxBatch();
            batch.begin(-1e4f, -1e4f, 2e4f, 2e4f, 1f);
            batch.drawSmoke(fx.smoke, smoke);
            int puffs = batch.drawn();
            batch.drawBlaze(fx.blaze, large, boil, light, debris, plain ? 0 : shader("blaze", "blaze", false));
            batch.end();
            System.out.printf("%.2f s: %d smoke, %d fire of ships", time, puffs, batch.drawn() - puffs);
        }

        /** The rest, in the same order as ExplosionRenderer. The game draws missiles, shots and its own particles before this. */
        static void fire(stellarvisuals.ExplosionFx fx, boolean covers, boolean plain) throws Exception {
            int flames = sheet("fire"), light = sheet("light");
            var batch = new stellarvisuals.FxBatch();
            batch.begin(-1e4f, -1e4f, 2e4f, 2e4f, 1f);
            batch.drawFire(fx.fire, flames, covers, plain ? 0 : shader("fire", "fire", false));
            batch.drawLight(fx.light, light);
            batch.drawFlash(fx.blaze, light);
            batch.end();
            System.out.printf(", %d fire and light. In use: %s%n", batch.drawn(), fx);
        }

        static int sheet(String name) throws Exception {
            return Rocks.bind(mod.resolve("graphics/svfx/fx/svfx_fx_" + name + ".png"));
        }

        static void vanilla(Hull hull, float time, Random random) throws Exception {
            fireball(hull.boom(), hull.fighter() ? 1f : 2f, time, hull.fire(), random);
            float size = (float) Math.sqrt(hull.radius()) * 60f * (hull.fighter() ? 0.5f : 1f) * hull.scale();
            glow(3f * size, 1f - time / 1.5f, hull.flash());
            if (hull.size().equals("FRIGATE")) {
                glow(0.5f * size, 1f - time / 1.5f, Color.WHITE);
            }
            if (hull.scale() > 1f) { // the flare, see ShipExplosionFlareVisual
                float b = time < 0.25f ? (float) Math.sqrt(time / 0.25f) : (float) Math.pow(Math.max(0f, 1f - (time - 0.25f) / 2f), 2);
                float flare = hull.boom() * 0.47786722f * hull.scale();
                Path star = core.resolve("graphics/fx/starburst_glow1.png");
                Rocks.picture(star, 0, 0, 4f * flare, 1.6f * flare, 0, hull.flash(), b, true);
                Rocks.picture(star, 0, 0, 4f * flare, 1.6f * flare * 0.33f, 0, Color.WHITE, b, true);
            }
        }

        static void glow(float size, float alpha, Color colour) throws Exception {
            if (alpha > 0f) {
                Rocks.picture(core.resolve("graphics/fx/hit_glow.png"), 0, 0, size, size, 0, colour, alpha, true);
            }
        }

        static void fireball(float size, float life, float time, Color colour, Random random) throws Exception {
            float base = 20f + 0.12f * size;
            float count = Math.max(5f, 6f * (size * size / 4f) / (0.66f * 0.66f * base * base));
            for (int i = 0; i < count; i++) {
                int kind = (int) (random.nextDouble() * 4);
                if (kind == 3) {
                    kind = (int) (random.nextDouble() * 4);
                }
                boolean ring = kind == 3;
                float from = base * (1f + random.nextFloat()), to = from * 1.25f;
                if (ring) {
                    to = from * 3f;
                    from = to / 10f;
                }
                double direction = 360f * random.nextFloat();
                float angle = 360f * random.nextFloat();
                float distance = size / 4f * random.nextFloat();
                float speed = 10f + 0.04f * size * random.nextFloat();
                if (ring || i < 5) {
                    distance = 0f;
                }
                if (!ring) {
                    distance += speed * time;
                }
                float age = time / life, now = from + (to - from) * age;
                if (age < 1f) {
                    Rocks.picture(core.resolve("graphics/fx/explosion" + (ring ? "_ring0" : kind) + ".png"), distance * (float) Math.cos(direction),
                            distance * (float) Math.sin(direction), now, now, angle, colour, 50f / 255f * (1f - age), true);
                }
            }
        }

        private static final java.util.Map<String, Hull> HULLS = new java.util.HashMap<>();

        static Hull hull(String name) throws Exception {
            Hull hull = HULLS.get(name);
            if (hull == null) {
                hull = name.contains("/") ? modHull(name.substring(0, name.indexOf('/')), name.substring(name.indexOf('/') + 1)) : coreHull(name);
                HULLS.put(name, hull);
            }
            return hull;
        }

        /** Mods write their files in many ways, so the size comes from the picture and the colours are those of low tech ships. */
        static Hull modHull(String folder, String name) throws Exception {
            Path root = mod.resolveSibling(folder);
            String json = json(root.resolve("data/hulls/" + name + ".ship"));
            Path sprite = root.resolve(find(json, "\"spriteName\"\\s*:\\s*\"([^\"]+)\""));
            var picture = Rocks.load(sprite);
            return new Hull(sprite, picture.width(), picture.height(), seen(json, picture.height(), picture.width()), Float.parseFloat(find(json, "\"collisionRadius\"\\s*:\\s*([0-9.]+)")),
                    find(json, "\"hullSize\"\\s*:\\s*\"(\\w+)\""), new Color(255, 165, 90), new Color(255, 125, 50));
        }

        static Hull coreHull(String name) throws Exception {
            String json = json("hulls/" + name + ".ship");
            String size = find(json, "\"hullSize\":\\s*\"(\\w+)\"");
            // The hull's own style and size stand at the top level, which is indented less than those of its parts
            String style = find(json, "\\n {4}\"style\":\\s*\"(\\w+)\"");
            String styles = json("config/hull_styles.json");
            styles = styles.substring(styles.indexOf("\"" + style + "\":{"));
            float width = Float.parseFloat(find(json, "\\n {4}\"width\":\\s*([0-9.]+)")), height = Float.parseFloat(find(json, "\\n {4}\"height\":\\s*([0-9.]+)"));
            return new Hull(core.resolve(find(json, "\"spriteName\":\\s*\"([^\"]+)\"")), width, height, seen(json, height, width),
                    Float.parseFloat(find(json, "\"collisionRadius\":\\s*([0-9.]+)")),
                    size, rgb(find(styles, "\"baseCombatExplosionColor\":\\[([0-9,]+)\\]")), rgb(find(styles, "\"combatExplosionNonFlashColorOverride\":\\[([0-9,]+)\\]")));
        }

        static stellarvisuals.ShipSize seen(String json, float height, float width) {
            float[] center = numbers(find(json, "\"center\"\\s*:\\s*\\[([^\\]]*)\\]"));
            var outline = java.util.regex.Pattern.compile("\"bounds\"\\s*:\\s*\\[([^\\]]*)\\]").matcher(json);
            return new stellarvisuals.ShipSize(height, width, center[0], center[1], numbers(outline.find() ? outline.group(1) : ""));
        }

        static float[] numbers(String list) {
            String[] parts = java.util.Arrays.stream(list.split("[,\\s]+")).filter(n -> !n.isEmpty()).toArray(String[]::new);
            float[] result = new float[parts.length];
            for (int i = 0; i < parts.length; i++) result[i] = Float.parseFloat(parts[i]);
            return result;
        }

        static Color rgb(String list) {
            String[] c = list.split(",");
            return new Color(Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2]));
        }
    }

    /**
     * Blasts of torpedoes, mines and large shells next to a cruiser: blast:projectile:seconds:look[:option...], or "strip" as above.
     *   projectile = file name in data/weapons/proj     look = vanilla, ours (on top of vanilla), plain (ours without shaders)
     *   options = bright, rapid, edge (circles where the damage ends and where it is full), a number (pixels per unit)
     * The vanilla look follows DamagingExplosion.init and the hit glow in Missile.notifyDealtDamage, at its mean size.
     */
    static class Blasts {
        static final List<String> STRIP = List.of("0.03", "0.1", "0.2", "0.4", "0.6", "0.9");

        static void draw(String name, float time, String look, List<String> options) throws Exception {
            String json = json("weapons/proj/" + name + ".proj");
            String spec = json.substring(json.indexOf("\"explosionSpec\""));
            spec = spec.substring(0, spec.indexOf('}'));
            float radius = number(spec, "radius", 0f);
            Color colour = colour(spec, "explosionColor", colour(spec, "particleColor", Color.WHITE));
            float zoom = zoom(options, TILE / (4.4f * radius));
            Booms.backdrop(zoom, options.contains("bright"));
            var hull = Booms.hull("eagle");
            Rocks.picture(hull.sprite(), 0, -hull.height() / 2 - 10, hull.width(), hull.height(), 0, Color.WHITE, 1f, false);

            Random random = new Random(3);
            var fx = stellarvisuals.ExplosionFx.forBlasts(random, Booms.STRENGTH);
            fx.blast(0, 0, radius, colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f, 1f, options.contains("rapid"));
            if (!look.equals("vanilla")) {
                Booms.smoke(fx, time, false);
            }
            vanilla(json, spec, radius, colour, time, random);
            if (!look.equals("vanilla")) {
                Booms.fire(fx, false, look.equals("plain"));
            }
            if (options.contains("edge")) {
                circle(radius);
                circle(number(spec, "coreRadius", 0f));
            }
        }

        static void vanilla(String json, String spec, float radius, Color colour, float time, Random random) throws Exception {
            float seconds = number(spec, "particleDuration", 1f);
            for (int i = 0; i < number(spec, "particleCount", 0f); i++) {
                double direction = 2 * Math.PI * random.nextFloat();
                float distance = 0.75f * radius * random.nextFloat() * (1f + 3f * random.nextFloat() * time);
                float size = number(spec, "particleSizeMin", 0f) + number(spec, "particleSizeRange", 0f) * random.nextFloat();
                if (time < seconds) {
                    Rocks.picture(core.resolve("graphics/fx/hit_glow.png"), distance * (float) Math.cos(direction), distance * (float) Math.sin(direction),
                            size, size, 0, colour(spec, "particleColor", Color.WHITE), 1f - time / seconds, true);
                }
            }
            if (spec.contains("\"useDetailedExplosion\":true")) {
                Booms.fireball(number(spec, "detailedExplosionRadius", 1.25f * radius), seconds, time, colour, random);
                float width = number(spec, "detailedExplosionFlashRadius", 75f * (float) Math.sqrt(radius));
                float fade = 1f - time / number(spec, "detailedExplosionFlashDuration", 1.5f);
                Booms.glow(width, fade, colour(spec, "detailedExplosionFlashColorFringe", colour));
                Booms.glow(width / 4f, fade, colour(spec, "detailedExplosionFlashColorCore", Color.WHITE));
            } else {
                Weapons.hitParticle(3f * radius, time, colour, 1f);
                Weapons.hitParticle(0.75f * radius, time, Color.WHITE, 1f);
            }
            float wide = 2.17f * number(json, "explosionRadius", 0f);
            if (wide > 0f) {
                Weapons.hitParticle(wide, time, colour(json, "explosionColor", colour), 1f);
                Weapons.hitParticle(wide / 4f, time, Color.WHITE, 1f);
            }
        }

        static void circle(float radius) {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glColor4f(0.3f, 1f, 0.4f, 0.8f);
            GL11.glBegin(GL11.GL_LINE_LOOP);
            for (int i = 0; i < 120; i++) {
                GL11.glVertex2d(radius * Math.cos(i * Math.PI / 60), radius * Math.sin(i * Math.PI / 60));
            }
            GL11.glEnd();
            GL11.glEnable(GL11.GL_TEXTURE_2D);
        }

        static float number(String json, String key, float otherwise) {
            var m = java.util.regex.Pattern.compile("\"" + key + "\":\\s*(-?[0-9.]+)").matcher(json);
            return m.find() ? Float.parseFloat(m.group(1)) : otherwise;
        }

        static Color colour(String json, String key, Color otherwise) {
            var m = java.util.regex.Pattern.compile("\"" + key + "\":\\s*\\[([0-9,]+)\\]").matcher(json);
            return m.find() ? Booms.rgb(m.group(1)) : otherwise;
        }
    }

    /**
     * Missiles that are shot down in front of a ship: pop:missile:seconds:look[:option...]. "strip" instead of the seconds makes one tile
     * per moment in STRIP, "film2" two seconds for tools/film.sh.
     *   missile = file name of a missile or decoy flare in data/weapons/proj or data/shipsystems/proj, or "volley": 26 of them within
     *             a second     look = vanilla, ours, plain (ours without shaders)
     *   options = bright (in front of a nebula), seed3 (another one), a number (pixels per unit)
     * MEASURE=300 in front prints the time per frame of ours. The vanilla look follows ExplosionParticleSystem.spawnExplosion, only the
     * flying splinters of the missile are left out, which the game draws either way. Ours comes from the classes in the jar.
     */
    static class Pops {
        static final List<String> STRIP = List.of("0.03", "0.1", "0.25", "0.5", "0.9", "1.5");
        /** Top speeds from weapon_data.csv. */
        static final Map<String, Integer> SPEEDS = Map.of("type_1_srm", 300, "annihilator_rocket", 400, "harpoon_mrm", 300, "reaper_torp", 400,
                "atropos_torp", 400, "hydra", 300, "gazer", 150, "sabot_srm", 150, "squall_rocket", 600);
        static final String[] VOLLEY = {"type_1_srm", "type_1_srm", "flare_standard", "type_1_srm", "harpoon_mrm", "type_1_srm", "flare_standard",
                "annihilator_rocket", "annihilator_rocket", "reaper_torp", "flare_standard", "harpoon_mrm", "hydra"};

        /** @param x where it is shot down @param at when that happens @param facing in degrees, like the speed in this direction */
        record Shot(String name, float radius, Color colour, float x, float y, float facing, float speed, float at) {
            boolean flare() {
                return name.startsWith("flare");
            }
        }

        static Path file(String name) {
            Path file = core.resolve("data/weapons/proj/" + name + ".proj");
            return Files.exists(file) ? file : core.resolve("data/shipsystems/proj/" + name + ".proj");
        }

        static Shot shot(String name, float x, float y, float facing, float at) throws Exception {
            String json = json(file(name));
            return new Shot(name, Blasts.number(json, "collisionRadius", 0f), Blasts.colour(json, "destroyedExplosionColor", new Color(255, 165, 100)),
                    x, y, facing, SPEEDS.getOrDefault(name, 200), at);
        }

        static List<Shot> shots(String name, Random random) throws Exception {
            if (!name.equals("volley")) {
                return List.of(shot(name, 0f, 0f, -90f, 0f));
            }
            List<Shot> shots = new ArrayList<>();
            for (int i = 0; i < 2 * VOLLEY.length; i++) {
                shots.add(shot(VOLLEY[i % VOLLEY.length], 320f * (random.nextFloat() - 0.5f), 180f * (random.nextFloat() - 0.3f), -90f + 50f * (random.nextFloat() - 0.5f),
                        random.nextFloat()));
            }
            return shots;
        }

        static void draw(String name, float time, String look, List<String> options) throws Exception {
            boolean volley = name.equals("volley"), vanilla = look.equals("vanilla");
            float zoom = volley ? 1f : 2.5f;
            int seed = 3;
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                if (option.startsWith("seed")) seed = option.hashCode() * 0x9E3779B9;
            }
            List<Shot> shots = shots(name, new Random(seed));
            var fx = stellarvisuals.ExplosionFx.forMissiles(new Random(seed + 1), Booms.STRENGTH);
            if (MEASURE > 0) {
                Rocks.view(zoom);
                measure(shots, MEASURE);
            }
            Booms.backdrop(zoom, options.contains("bright"));
            var hull = Booms.hull("eagle");
            Rocks.picture(hull.sprite(), 0, -hull.height() / 2 - (volley ? 70 : 45), hull.width(), hull.height(), 0, Color.WHITE, 1f, false);

            if (!vanilla) {
                float before = 0f;
                for (float t = 0f; t <= time; t += 1 / 60f) {
                    fx.advance(1 / 60f);
                    explode(fx, shots, before, t);
                    before = t + 1e-6f;
                }
                Booms.smoke(fx, 0f, look.equals("plain"));
            }
            for (Shot shot : shots) {
                if (time < shot.at) {
                    float back = (time - shot.at) * shot.speed, turn = (float) Math.toRadians(shot.facing);
                    float x = shot.x + back * (float) Math.cos(turn), y = shot.y + back * (float) Math.sin(turn);
                    var body = Engines.body(shot.name);
                    if (shot.flare()) {
                        GL11.glPushMatrix();
                        GL11.glTranslatef(x, y, 0f);
                        Booms.glow(26f, 0.9f, new Color(255, 125, 25));
                        GL11.glPopMatrix();
                    } else {
                        Engines.flames(body.slots(), x, y, shot.facing, Engines.state("full"), "ours", body.kind(), 3f + time, 1f);
                    }
                    Rocks.picture(body.sprite(), x, y, body.width(), body.height(), shot.facing - 90, Color.WHITE, 1f, false);
                } else if (vanilla) {
                    GL11.glPushMatrix();
                    GL11.glTranslatef(shot.x, shot.y, 0f);
                    Booms.fireball(4f * shot.radius, 2f, time - shot.at, shot.colour, new Random(seed + shots.indexOf(shot)));
                    GL11.glPopMatrix();
                }
            }
            if (!vanilla) {
                Booms.fire(fx, true, look.equals("plain"));
            }
        }

        /** Starts those that are shot down between these two moments. */
        static void explode(stellarvisuals.ExplosionFx fx, List<Shot> shots, float from, float to) {
            for (Shot s : shots) {
                if (s.at >= from && s.at <= to) {
                    float turn = (float) Math.toRadians(s.facing), vx = s.speed * (float) Math.cos(turn), vy = s.speed * (float) Math.sin(turn);
                    float r = s.colour.getRed() / 255f, g = s.colour.getGreen() / 255f, b = s.colour.getBlue() / 255f;
                    if (s.flare()) fx.flare(s.x, s.y, vx, vy, 4f * s.radius, r, g, b);
                    else fx.missile(s.x, s.y, vx, vy, 4f * s.radius, r, g, b);
                }
            }
        }

        /** Time per frame on average over 1.5 seconds. */
        static void measure(List<Shot> shots, int times) throws Exception {
            var out = System.out;
            double moved = 0, drawn = 0;
            String used = "";
            for (int n = -5; n < times / 10; n++) {
                var fx = stellarvisuals.ExplosionFx.forMissiles(new Random(n), Booms.STRENGTH);
                float before = 0f;
                for (int frame = 0; frame < 90; frame++) {
                    long start = System.nanoTime();
                    fx.advance(1 / 60f);
                    explode(fx, shots, before, frame / 60f);
                    before = frame / 60f + 1e-6f;
                    long middle = System.nanoTime();
                    long begin = finished();
                    System.setOut(new java.io.PrintStream(java.io.OutputStream.nullOutputStream()));
                    Booms.smoke(fx, 0f, false);
                    Booms.fire(fx, true, false);
                    System.setOut(out);
                    double took = (finished() - begin) / 1e6;
                    if (n >= 0) {
                        moved += (middle - start) / 1e6 / 90 / (times / 10);
                        drawn += took / 90 / (times / 10);
                    }
                }
                used = fx.toString();
            }
            System.out.printf("%d missiles: moving %.3f ms, drawing %.3f ms per frame. Most at once: %s%n", shots.size(), moved, drawn, used);
        }
    }

    /**
     * Engine flames of a real hull or missile: engines:hull:state:look[:option...]. "strip" instead of the state makes one tile per
     * state in STRIP.
     *   hull = file name in data/hulls or data/weapons/proj     look = vanilla, ours
     *   options = bright (in front of a nebula), black, wide (the ship is small in the tile), close (only its engines), volley (five of them),
     *             a number (pixels per unit), a number with s (seconds, to see the flames move), a with a number (how visible the ship is:
     *             a0.25 is a cloaked phase ship), rgb and glow with up to four numbers (colours of a modded engine: rgb25-100-255-180,
     *             glow60-125-255-200), size with a number (of the glow, 1 is normal)
     * engines:fighters and engines:missiles are sheets with several of them in two states, the game's on the left and ours on the right
     * of each pair.
     * The vanilla look follows G.Object(float) in the game exactly. Ours comes from the classes in the jar, so build first.
     */
    static class Engines {
        static final List<String> STRIP = List.of("idle", "half", "full", "boost", "travel", "burn", "strafe", "turn", "system");

        /** @param x forward, y to the left, both from the centre of the ship */
        record Slot(float x, float y, float angle, float length, float width, boolean hidden, Color colour, Color glow, float glowSize) {}

        /** What the ship does. The last ones are what its system adds: length, width, glow, a colour and how much of it. */
        record Case(float thrust, boolean brakes, boolean boost, float turning, boolean system,
                    float moreLength, float moreWidth, float moreGlow, Color to, float share) {}

        static Case state(String name) {
            return switch (name) {
                case "off" -> new Case(-1, false, false, 0, false, 0, 0, 0, null, 0);
                case "idle" -> new Case(0, false, false, 0, false, 0, 0, 0, null, 0);
                case "half" -> new Case(0.3f, false, false, 0, false, 0, 0, 0, null, 0);
                case "most" -> new Case(0.45f, false, false, 0, false, 0, 0, 0, null, 0);
                case "full" -> new Case(1, false, false, 0, false, 0, 0, 0, null, 0);
                case "boost" -> new Case(1, false, true, 0, false, 0, 0, 0, null, 0);
                case "travel" -> new Case(1, false, false, 0, false, 3, 2, 1, Color.WHITE, 0.25f); // traveldrive.system
                case "burn" -> new Case(1, false, false, 0, false, 1.5f, 2, 1, null, 0); // burndrive.system
                case "strafe" -> new Case(0, true, false, 0, false, 0, 0, 0, null, 0);
                case "turn" -> new Case(1, false, false, 45, false, 0, 0, 0, null, 0);
                case "system" -> new Case(1, false, false, 0, true, 0, 0, 1, null, 0); // maneuveringjets.system
                case "shift" -> new Case(1, false, false, 0, true, 2, 0, 1, new Color(100, 255, 100), 0.67f);
                case "abyss" -> new Case(1, false, false, 0, false, -0.33f, 0, 0, Color.BLACK, 0.4f); // BattleCreationPluginImpl
                case "ending" -> new Case(1, false, false, 0, false, -0.3f, -0.3f, -0.3f, null, 0); // a missile shortly before it runs out
                default -> throw new IllegalArgumentException("Unknown state " + name);
            };
        }

        static List<String> tiles(String arg) {
            return switch (arg) {
                case "engines:fighters" -> sheet(List.of("idle", "full"), "talon", "broadsword", "warthog", "wasp", "thunder", "drone_terminator");
                case "engines:missiles" -> sheet(List.of("full", "abyss"), "reaper_torp", "hammer_torp", "harpoon_mrm", "type_1_srm", "squall_rocket", "type_1_mirv");
                default -> moments(arg, STRIP, null);
            };
        }

        static List<String> sheet(List<String> states, String... names) {
            List<String> tiles = new ArrayList<>();
            for (String hull : names) {
                for (String state : states) {
                    for (String look : List.of("vanilla", "ours")) {
                        tiles.add("engines:" + hull + ":" + state + ":" + look);
                    }
                }
            }
            return tiles;
        }

        static final float DT = 1 / 60f;

        static void draw(String name, String stateName, String look, List<String> options) throws Exception {
            Body body = body(name);
            Case state = state(stateName);
            boolean small = body.kind() != stellarvisuals.FlameShape.Kind.SHIP;
            float zoom = small ? 3f : options.contains("wide") ? 1f : Math.min(3f, TILE / (body.height() + 130f));
            float start = 3f, alpha = 1f;
            Color flameColour = null, glowColour = null;
            float glowSize = 1f;
            for (String option : options) {
                if (option.startsWith("rgb")) flameColour = Giants.color(option.substring(3));
                if (option.startsWith("size")) glowSize = Float.parseFloat(option.substring(4));
                if (option.startsWith("glow")) glowColour = Giants.color(option.substring(4));
                if (option.matches("a[0-9.]+")) alpha = Float.parseFloat(option.substring(1));
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                if (option.matches("[0-9.]+s")) start = Float.parseFloat(option.replace("s", ""));
            }
            if (options.contains("black")) {
                Rocks.view(zoom);
            } else {
                Booms.backdrop(zoom, options.contains("bright"));
            }
            float up = options.contains("wide") || small ? 0 : TILE / zoom / 2 - body.height() / 2 - 8;
            if (options.contains("close")) {
                up = body.height() / 2 + TILE / zoom * 0.25f;
            }
            List<Slot> slots = new ArrayList<>();
            for (Slot s : body.slots()) {
                Color colour = flameColour != null ? flameColour : s.colour();
                slots.add(new Slot(s.x(), s.y(), s.angle(), s.length(), s.width(), s.hidden(), colour,
                        glowColour != null ? glowColour : flameColour != null ? flameColour : s.glow(), s.glowSize() * glowSize));
            }
            // Heads up. The game draws missiles before their flames, but ours have to come first
            boolean flamesFirst = body.kind() == stellarvisuals.FlameShape.Kind.MISSILE && look.equals("ours");
            float x = body.centreX() - body.width() / 2, y = up + body.centreY() - body.height() / 2;
            float[][] places = options.contains("volley") ? new float[][]{{-32, -6}, {-16, 8}, {0, 0}, {16, 10}, {32, -4}} : new float[][]{{0, 0}};
            for (boolean flames : new boolean[]{flamesFirst, !flamesFirst}) {
                for (float[] at : places) {
                    if (flames) {
                        flames(slots, x + at[0], y + at[1], 90, state, look, body.kind(), start, alpha);
                    } else {
                        Rocks.picture(body.sprite(), at[0], up + at[1], body.width(), body.height(), 0, Color.WHITE, alpha, false);
                    }
                }
            }
        }

        record Body(Path sprite, float width, float height, float centreX, float centreY, stellarvisuals.FlameShape.Kind kind, List<Slot> slots) {}

        static Body body(String name) throws Exception {
            Path missile = Pops.file(name);
            if (Files.exists(missile)) {
                String json = json(missile);
                String[] size = find(json, "\"size\":\\s*\\[([0-9., ]+)").split(","), centre = find(json, "\"center\":\\s*\\[([0-9., ]+)").split(",");
                List<Slot> slots = new ArrayList<>();
                for (String part : json.substring(json.indexOf("\"engineSlots\"")).split("\"id\"")) {
                    if (part.contains("\"engineColor\"")) slots.add(slot(part, "loc", part));
                }
                return new Body(core.resolve(find(json, "\"sprite\":\\s*\"([^\"]+)")), Float.parseFloat(size[0]), Float.parseFloat(size[1]),
                        Float.parseFloat(centre[0]), Float.parseFloat(centre[1]), stellarvisuals.FlameShape.Kind.MISSILE, slots);
            }
            var hull = Booms.hull(name);
            String[] centre = find(json("hulls/" + name + ".ship"), "\\n {4}\"center\":\\s*\\[\\s*([0-9.]+,\\s*[0-9.]+)").split(",");
            return new Body(hull.sprite(), hull.width(), hull.height(), Float.parseFloat(centre[0].trim()), Float.parseFloat(centre[1].trim()),
                    hull.fighter() ? stellarvisuals.FlameShape.Kind.FIGHTER : stellarvisuals.FlameShape.Kind.SHIP, slots(name));
        }

        /** @param start seconds after which the picture is taken, because flames flicker. @param alpha how visible the ship is */
        static void flames(List<Slot> slots, float x, float y, float facing, Case state, String look, stellarvisuals.FlameShape.Kind kind, float start, float alpha) throws Exception {
            var flames = new stellarvisuals.FlameState(slots.size(), start);
            for (float t = 0; t < 1.5f; t += DT) {
                flames.advance(DT, 1.5f - t < state.thrust(), state.brakes(), state.boost(), state.system());
                for (int i = 0; i < slots.size(); i++) {
                    flames.advanceEngine(i, DT, state.thrust() < 0);
                }
            }
            var batch = new stellarvisuals.FlameBatch();
            var shape = new stellarvisuals.FlameShape();
            if (look.equals("ours")) {
                int noise = Booms.sheet("noise");
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
                batch.begin(shader("engine", "engine", false), noise, Booms.STRENGTH, kind);
            }
            float cos = (float) Math.cos(Math.toRadians(facing)), sin = (float) Math.sin(Math.toRadians(facing));
            for (int i = 0; i < slots.size(); i++) {
                Slot slot = slots.get(i);
                float level = slot.hidden() ? flames.hiddenLevel(i) : flames.level(i);
                if (level <= 0f) continue;
                float atX = x + slot.x() * cos - slot.y() * sin, atY = y + slot.x() * sin + slot.y() * cos;
                Color colour = shifted(slot.colour(), state), glow = shifted(slot.glow(), state);
                if (look.equals("ours")) {
                    shape.set(kind, slot.length(), slot.width(), slot.glowSize(), level, flames, state.moreLength(), state.moreWidth(), state.moreGlow());
                    batch.flame(shape, atX, atY, facing + slot.angle(), state.turning(), colour, glow, alpha, flames.time(), (i * 0.618f) % 1f);
                } else {
                    vanilla(slot, kind, atX, atY, facing + slot.angle(), level, state, flames, colour, glow, (flames.time() + i * 0.618f) % 1f, alpha);
                }
            }
            if (look.equals("ours")) {
                batch.end();
            }
        }

        static Color shifted(Color c, Case state) {
            if (state.to() == null) return c;
            float s = state.share();
            return new Color((int) (c.getRed() + (state.to().getRed() - c.getRed()) * s), (int) (c.getGreen() + (state.to().getGreen() - c.getGreen()) * s),
                    (int) (c.getBlue() + (state.to().getBlue() - c.getBlue()) * s), (int) (c.getAlpha() + (255 - c.getAlpha()) * s));
        }

        static void vanilla(Slot slot, stellarvisuals.FlameShape.Kind kind, float x, float y, float angle, float level, Case state,
                            stellarvisuals.FlameState flames, Color colour, Color glow, float scroll, float alpha) throws Exception {
            boolean fighter = kind == stellarvisuals.FlameShape.Kind.FIGHTER;
            float wide = Math.max((float) Math.pow(Math.min(level, 0.8f) / 0.8f, 2), 0.45f);
            float longer = (float) Math.pow(Math.max(0f, level - 0.8f) / 0.2f, 2);
            if (state.thrust() <= 0f) {
                wide = Math.max(0.09f, level - 0.8f) / 0.2f;
                longer = Math.max(0f, level - 0.8f) / 0.2f;
            }
            float spread = 90f * flames.fan();
            wide *= (spread + 90f) / 90f;
            float full = slot.length() * (1f + 0.25f * flames.boost() + state.moreLength());
            float length = full * (0.2f + 0.8f * longer);
            float plain = slot.width() * (0.1f + 0.9f * wide);
            float width = plain * (1f + state.moreWidth());
            float fanned = (1f - length / full) * spread, bend = -state.turning() * 0.15f;
            float begin = Math.min(plain / 2f, length / 4f);
            float strength = Math.min(1f, level / 0.4f), visible = alpha * strength * colour.getAlpha() / 255f;

            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL11.glPushMatrix();
            GL11.glTranslatef(x, y, 0);
            GL11.glRotatef(angle, 0, 0, 1);
            Rocks.bind(core.resolve("graphics/fx/engineglow32.png"));
            float strips = fighter ? 3 : 6;
            for (int i = 0; i < strips; i++) {
                GL11.glPushMatrix();
                GL11.glRotatef((strips - i - 1) / strips * bend, 0, 0, 1);
                if (!fighter) {
                    float side = i % 2 == 0 ? -1f : 1f;
                    GL11.glRotatef((3f - (i + 1) / 2f - 1f) / 3f * side * 2f * fanned, 0, 0, 1);
                }
                GL11.glTranslatef((strips - i - 1) * begin / (strips * 2f), 0, 0);
                GL11.glScalef(0.5f + 0.5f * (i + 1) / strips, (strips - i) / strips, 1);
                GL11.glBegin(GL11.GL_QUAD_STRIP);
                strip(colour, i * 5f * visible, scroll, 0, width);
                strip(colour, (fighter ? 255f : 100f) * visible, scroll + begin / length, begin, width);
                strip(colour, 0, scroll + level, length, width);
                GL11.glEnd();
                GL11.glPopMatrix();
                scroll += 1f / strips;
            }
            if (!fighter) {
                Rocks.bind(core.resolve("graphics/fx/engineflame32.png"));
                GL11.glRotatef((float) Math.sin(flames.time() * 4f) * 0.5f, 0, 0, 1);
                GL11.glScalef(0.9f, 1, 1);
                colour(colour, level * 50f * visible);
                Rocks.corners(0, -width / 2f, length, width / 2f, 0.01f, 0.01f, 0.99f, 0.99f);
            }
            float flash = 0.75f * (float) Math.sqrt(flames.flash());
            float size = plain * (2f + flames.boost() + 2f * state.moreGlow());
            float light = Math.min(strength, alpha * 0.75f * Math.max(Math.max(0.25f * flames.boost(), 0.5f * flames.fan()), Math.max(flash, 0.6f)));
            size *= fighter ? 0.66f : kind == stellarvisuals.FlameShape.Kind.MISSILE ? 2f : 1f;
            if (light < 0.5f) {
                size *= 0.15f + 0.85f * light / 0.5f;
            }
            float ring = slot.glowSize() * (2f * size + Math.min(size, 15f) * flames.boost() * (1f + flash));
            Path blob = core.resolve("graphics/fx/hit_glow.png");
            Rocks.picture(blob, 0, 0, ring, ring, 0, glow, light * glow.getAlpha() / 255f, true);
            Rocks.picture(blob, 0, 0, slot.glowSize() * 0.75f * size, slot.glowSize() * 0.75f * size, 0, Color.WHITE, light, true);
            GL11.glPopMatrix();
        }

        static void strip(Color colour, float alpha, float u, float x, float width) {
            colour(colour, alpha);
            GL11.glTexCoord2f(u, 0.01f);
            GL11.glVertex2f(x, -width / 2f);
            GL11.glTexCoord2f(u, 0.99f);
            GL11.glVertex2f(x, width / 2f);
        }

        static void colour(Color c, float alpha) {
            GL11.glColor4ub((byte) c.getRed(), (byte) c.getGreen(), (byte) c.getBlue(), (byte) (int) alpha);
        }

        static List<Slot> slots(String hull) throws Exception {
            String json = json("hulls/" + hull + ".ship");
            List<Slot> slots = new ArrayList<>();
            if (!json.contains("\"engineSlots\"")) {
                return slots; // a module of a station
            }
            String list = json.substring(json.indexOf("\"engineSlots\""));
            list = list.substring(0, list.indexOf("\n    ]"));
            for (String part : list.split("\\{")) {
                if (!part.contains("\"length\"")) continue;
                String style = find(part, "\"style\":\\s*\"(\\w+)\"");
                String styles = json("config/engine_styles.json");
                styles = styles.substring(styles.indexOf("\"" + style + "\":{"));
                styles = styles.substring(0, styles.indexOf('}'));
                slots.add(slot(part, "location", styles));
            }
            return slots;
        }

        static Slot slot(String json, String place, String style) {
            String[] at = find(json, "\"" + place + "\":\\s*\\[\\s*([-0-9.]+,\\s*[-0-9.]+)").split(",");
            Color colour = Blasts.colour(style, "engineColor", null);
            return new Slot(Float.parseFloat(at[0].trim()), Float.parseFloat(at[1].trim()), Blasts.number(json, "angle", 180f),
                    Blasts.number(json, "length", 0f), Blasts.number(json, "width", 0f), Blasts.number(json, "contrailSize", 0f) == 128f,
                    colour, Blasts.colour(style, "glowAlternateColor", colour), Blasts.number(style, "glowSizeMult", 1f));
        }
    }

    /**
     * Trails of fleets on the campaign map: trails:scene:look[:option...]
     *   scene = straight, fast (burn 20), turn, zigzag, stop (a moment after arriving), fleet, states (normal, sustained burn, emergency
     *           burn, reverse polarity, going dark), one (a single cruiser)     look = vanilla, ours
     *   options = nebula (in front of a brown one), bare (without the ships), a number (how far the map is zoomed out), a number with s (seconds)
     * The game's own classes make the points and draw the vanilla look. Ours comes from the classes in the jar, so build first.
     */
    static class Trails {
        static final Color LOW_TECH = new Color(200, 90, 70, 75), MIDLINE = new Color(150, 120, 100, 75), HIGH_TECH = new Color(100, 165, 255, 75);
        static final float DT = 1 / 60f;

        /** @param x where it flies in its fleet, to the right. @param y forward. @param width of the trail at the start. @param life in seconds */
        record Ship(float x, float y, float width, float life, Color colour, String sprite, float length) {}

        static Ship frigate(float x, float y) { return new Ship(x, y, 4.0f, 0.75f, HIGH_TECH, "wolf", 14); }
        static Ship destroyer(float x, float y) { return new Ship(x, y, 4.3f, 1.25f, MIDLINE, "hammerhead", 22); }
        static Ship cruiser(float x, float y) { return new Ship(x, y, 4.1f, 1.5f, MIDLINE, "eagle", 32); }
        static Ship capital(float x, float y) { return new Ship(x, y, 5.0f, 2f, LOW_TECH, "onslaught", 50); }
        static Ship coloured(Ship s, Color c) { return new Ship(s.x, s.y, s.width, s.life, c, s.sprite, s.length); }

        static void draw(String scene, String look, List<String> options) throws Exception {
            float out = 1f, speed = 200f, until = 4f;
            for (String option : options) {
                if (option.matches("[0-9.]+")) out = Float.parseFloat(option);
                if (option.matches("[0-9.]+s")) until = Float.parseFloat(option.replace("s", ""));
            }
            Rocks.view(1f / out);
            if (options.contains("nebula")) {
                GL11.glClearColor(0.30f, 0.20f, 0.13f, 1f);
                GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
            }
            float half = TILE * out / 2;
            List<Ship> ships = new ArrayList<>();
            float up = 0.75f * half;
            switch (scene) {
                case "one" -> ships.add(cruiser(0, 0));
                case "fleet" -> {
                    ships.addAll(List.of(capital(0, 0), capital(-60, -25), cruiser(55, 10), cruiser(-20, 55), cruiser(40, -60), destroyer(-60, 45), destroyer(95, -20)));
                    ships.addAll(List.of(frigate(-100, 0), frigate(25, 85), frigate(80, 50), frigate(-45, 90), destroyer(-25, -75), frigate(-95, -60), frigate(75, -90)));
                }
                case "states" -> {
                    ships.add(cruiser(-0.8f * half, 0));
                    ships.add(coloured(cruiser(-0.4f * half, 0), new Color(155, 125, 105, 165)));
                    ships.add(coloured(cruiser(0, 0), new Color(237, 135, 92, 210)));
                    ships.add(coloured(cruiser(0.4f * half, 0), new Color(180, 90, 255, 160)));
                    ships.add(coloured(cruiser(0.8f * half, 0), new Color(150, 120, 100, 30)));
                }
                default -> ships.addAll(List.of(frigate(-0.75f * half, 0), destroyer(-0.25f * half, 0), coloured(cruiser(0.25f * half, 0), HIGH_TECH), capital(0.75f * half, 0)));
            }
            if (scene.equals("fast")) speed = 400f;

            var engine = new com.fs.starfarer.campaign.fleet.ContrailEngineV2();
            var picture = new com.fs.graphics.Texture(GL11.GL_TEXTURE_2D, Rocks.bind(core.resolve("graphics/fx/contrail64b.png")));
            for (Ship ship : ships) {
                var c = new com.fs.starfarer.campaign.fleet.ContrailEngineV2.Contrail();
                c.source = ship;
                c.color = ship.colour;
                c.width = ship.width;
                c.duration = ship.life;
                c.minSegLength = 5;
                c.maxSegLength = 50;
                c.widthMultiplier = 7.5f;
                c.mode = com.fs.starfarer.combat.entities.ContrailEngine.ContrailWidthMode.WIDEN;
                c.blendMode = com.fs.starfarer.loading.specs.EngineSlot.BlendMode.GLOW;
                c.autoCleanup = true;
                c.tex = picture;
                engine.getContrails().put(ship, c);
            }
            // The whole fleet turns around its middle, which also is what the camera follows
            float x = 0, y = 0, heading = 90, push = 0;
            for (float time = 0; time < until; time += DT) {
                float left = until - time;
                boolean moves = !scene.equals("stop") || time < 3.6f;
                heading += switch (scene) {
                    case "turn" -> left < 1.2f && left > 0.4f ? 150 * DT : 0;
                    case "zigzag" -> (int) (left / 0.35f) % 2 == 0 ? 260 * DT : -260 * DT;
                    default -> 0;
                };
                float cos = (float) Math.cos(Math.toRadians(heading)), sin = (float) Math.sin(Math.toRadians(heading));
                push = moves ? Math.min(1f, push + 2 * DT) : Math.max(0f, push - 2 * DT);
                if (moves) {
                    x += cos * speed * DT;
                    y += sin * speed * DT;
                }
                for (Ship ship : ships) {
                    var at = place(ship, x, y, cos, sin, -0.45f * ship.length);
                    engine.addPoint(ship, at, new org.lwjgl.util.vector.Vector2f(-cos * speed * 0.25f, -sin * speed * 0.25f), moves ? push : 0f);
                }
                engine.advance(DT);
            }
            GL11.glTranslatef(-x, up - y, 0);
            if (scene.equals("fleet") || scene.equals("turn") || scene.equals("zigzag")) GL11.glTranslatef(0, -0.35f * half, 0);
            float cos = (float) Math.cos(Math.toRadians(heading)), sin = (float) Math.sin(Math.toRadians(heading));
            if (look.equals("vanilla")) {
                engine.render(1f);
            } else {
                int noise = Booms.sheet("noise");
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
                var batch = new stellarvisuals.TrailBatch();
                var shape = new stellarvisuals.TrailShape();
                batch.begin(shader("trail", "trail", false), noise, until);
                for (Ship ship : ships) {
                    var contrail = engine.getContrails().get(ship);
                    if (contrail != null && stellarvisuals.FleetTrails.build(shape, contrail, place(ship, x, y, cos, sin, -0.45f * ship.length), place(ship, x, y, cos, sin, 0), out)) {
                        batch.trail(shape, contrail.color, Booms.STRENGTH, (ships.indexOf(ship) * 0.618f) % 1f);
                    }
                }
                batch.end();
            }
            if (!options.contains("bare")) {
                for (Ship ship : ships) {
                    var at = place(ship, x, y, cos, sin, 0);
                    var hull = Booms.hull(ship.sprite);
                    Rocks.picture(hull.sprite(), at.x, at.y, ship.length * hull.width() / hull.height(), ship.length, heading - 90, Color.WHITE, 1f, false);
                }
            }
        }

        /** @param back how far behind the middle of the ship, negative */
        static org.lwjgl.util.vector.Vector2f place(Ship ship, float x, float y, float cos, float sin, float back) {
            float forward = ship.y + back;
            return new org.lwjgl.util.vector.Vector2f(x + ship.x * sin + forward * cos, y - ship.x * cos + forward * sin);
        }
    }

    /**
     * Shots that hit the flank of an eagle: hit:surface:weapon:seconds:look[:option...]
     *   surface = shield, armour, hull     weapon = file name in data/weapons, or "types" for one weapon of each damage type
     *   seconds = since the hit, or "strip" for one tile per moment in STRIP     look = vanilla, ours (on top of vanilla), only (ours alone), none (no hit)
     *   options = bright (in front of a nebula), a number (pixels per unit), front (a shield that ends just above the hit),
     *             red (the shield of a low tech ship)
     * beamhit:surface:weapon:seconds:look[:option...] is the same for beams, which burn since that many seconds. Another option for
     * them is sweep: the beam moves along the hull. With moves, the ship turns and speeds up from the moment of the hit.
     * muzzle:weapon:seconds:look[:option...] is a gun that fires to the right.
     * hitload:seconds:look[:option...] is a battle of 32 ships that all fire. With flood, each has four times as many guns, to fill
     * the pools. With hurt, a third of the ships is badly damaged and smokes. Prints how many quads are drawn, without that smoke.
     * The vanilla look follows setDidDamage of the shots, Misc.getHitGlowSize and the sparks in Ship.applyDamageInner, at mean sizes.
     */
    static class Weapons {
        static final List<String> STRIP = List.of("0.03", "0.1", "0.2", "0.4", "0.7", "1.1");
        static final List<String> MUZZLE_STRIP = List.of("0.02", "0.05", "0.1", "0.2", "0.4", "0.8");
        static final List<String> TYPES = List.of("arbalest", "heavymauler", "heavyblaster", "vulcan");
        /** Where the hull is hit, and which way it faces there. */
        static final float HIT_X = 60f, HIT_Y = 30f, FACES = (float) Math.toRadians(18);

        /** @param glow width of the wide part of the game's hit glow, before damage changes it */
        record Gun(float damage, float emp, String type, Color colour, float glow) {
            stellarvisuals.WeaponFx.Kind kind() {
                return switch (type) {
                    case "KINETIC" -> stellarvisuals.WeaponFx.Kind.KINETIC;
                    case "HIGH_EXPLOSIVE" -> stellarvisuals.WeaponFx.Kind.EXPLOSIVE;
                    case "FRAGMENTATION" -> stellarvisuals.WeaponFx.Kind.FRAGMENTS;
                    default -> stellarvisuals.WeaponFx.Kind.ENERGY;
                };
            }
        }

        static List<String> tiles(String arg) {
            List<String> result = new ArrayList<>();
            for (String weapon : arg.contains(":types:") ? TYPES : List.of("")) {
                for (String time : !arg.contains(":strip:") ? List.of("") : arg.startsWith("muzzle") ? MUZZLE_STRIP : STRIP) {
                    result.add(arg.replace(":types:", ":" + weapon + ":").replace(":strip:", ":" + time + ":"));
                }
            }
            return result;
        }

        static final float SHIELD = 155f, SHIELD_Y = 25f;

        static void hit(String surface, String weapon, float time, String look, List<String> options) throws Exception {
            if (isTorpedo(weapon)) {
                torpedo(surface, weapon, time, look, options);
                return;
            }
            if (surface.equals("shield")) {
                shield(weapon, time, look, options);
                return;
            }
            Gun gun = gun(weapon, look);
            float zoom = zoom(options, 1.5f);
            boolean moves = options.contains("moves");
            Booms.backdrop(zoom, options.contains("bright"));
            GL11.glTranslatef(-HIT_X - 20f, -HIT_Y, 0f);
            if (look.equals("none")) {
                ship();
                return;
            }
            Random random = new Random(weapon.hashCode());
            var fx = new stellarvisuals.WeaponFx(random, Booms.STRENGTH);
            fx.zoom(1f / zoom);
            fx.hit(spot(HIT_X, HIT_Y, 0f, moves), gun.kind(), surface.equals("hull"), gun.damage, 1f,
                    gun.colour.getRed() / 255f, gun.colour.getGreen() / 255f, gun.colour.getBlue() / 255f);
            move(fx, time);
            ship(fx, time, moves);
            if (!look.equals("vanilla")) {
                smoke(fx);
            }
            if (!look.equals("only")) {
                // Armour stops most of a weak shot. What counts for the glow is the ratio of the damage to that on the weapon's card
                boolean hull = surface.equals("hull");
                float dealt = gun.damage * (hull ? 1f : 0.6f * switch (gun.type) { case "KINETIC" -> 0.5f; case "HIGH_EXPLOSIVE" -> 2f; case "FRAGMENTATION" -> 0.25f; default -> 1f; });
                glow(gun, HIT_X, HIT_Y, glowSize(1.25f * gun.glow, gun, 0f, hull ? 0f : dealt, hull ? dealt : 0f), time);
                if (!hull) {
                    armourSparks(dealt, time, random);
                }
            }
            if (!look.equals("vanilla")) {
                light(fx);
            }
        }

        static String projectile(String weapon) throws Exception {
            return json("weapons/proj/" + find(json("weapons/" + weapon + ".wpn"), "\"projectileSpecId\":\\s*\"(\\w+)\"") + ".proj");
        }

        /** Whether it is a missile with a blast that can be seen, see HitListener.hasVisibleBlast. */
        static boolean isTorpedo(String weapon) throws Exception {
            String json = projectile(weapon);
            return json.matches("(?s).*\"specClass\":\\s*\"missile\".*") && Blasts.number(blast(json), "particleCount", 0f) > 0f;
        }

        /** The blast that belongs to the projectile itself. Flak and mines have one inside their behaviorSpec. */
        static String blast(String json) {
            int depth = 0;
            for (int i = 0; i < json.length(); i++) {
                if (json.charAt(i) == '{') {
                    depth++;
                } else if (json.charAt(i) == '}') {
                    depth--;
                } else if (depth == 1 && json.startsWith("\"explosionSpec\"", i)) {
                    return json.substring(i, json.indexOf('}', i));
                }
            }
            return "";
        }

        /** The blast as in Blasts, and what the hit itself leaves on the hull or the shield. Look blast is ours without the latter. */
        static void torpedo(String surface, String weapon, float time, String look, List<String> options) throws Exception {
            String json = projectile(weapon), id = find(json("weapons/" + weapon + ".wpn"), "\"id\":\\s*\"(\\w+)\"");
            String spec = blast(json);
            float radius = Blasts.number(spec, "radius", 0f), damage = value(id, "damage/shot"), zoom = zoom(options, 1f);
            Color colour = Blasts.colour(spec, "explosionColor", Blasts.colour(spec, "particleColor", Color.WHITE));
            boolean onShield = surface.equals("shield"), front = options.contains("front");
            float direction = (float) Math.toRadians(20), arc = (float) Math.toRadians(front ? 60 : 180), middle = direction - (front ? arc - 0.3f : 0f);
            float x = onShield ? SHIELD * (float) Math.cos(direction) : HIT_X, y = onShield ? SHIELD_Y + SHIELD * (float) Math.sin(direction) : HIT_Y;
            Booms.backdrop(zoom, options.contains("bright"));
            GL11.glTranslatef(-0.6f * x, -y, 0f);
            Random random = new Random(3);
            var fx = new stellarvisuals.WeaponFx(random, Booms.STRENGTH);
            if (onShield) {
                fx.shield("eagle", null, SHIELD, direction, damage, 1f, 125 / 255f, 125 / 255f, 1f);
            } else {
                fx.wound(spot(x, y, 0f, false), damage, 150f, 1f);
            }
            move(fx, time);
            for (int i = 0; i < fx.shields.capacity; i++) {
                fx.shields.place(i, 0f, SHIELD_Y, SHIELD, middle, arc);
            }
            ship(fx, time, false);
            if (onShield) {
                shieldBubble(new Color(125, 125, 255), middle, arc, direction, 0.5f * damage, time);
            }
            boolean hit = look.equals("ours") || look.equals("only");
            if (hit) {
                smoke(fx);
            }
            var fire = stellarvisuals.ExplosionFx.forBlasts(random, Booms.STRENGTH);
            fire.blast(0, 0, radius, colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f, 1f, false);
            GL11.glPushMatrix();
            GL11.glTranslatef(x, y, 0f);
            if (look.equals("ours") || look.equals("blast")) {
                Booms.smoke(fire, time, false);
            }
            if (!look.equals("only")) {
                Blasts.vanilla(json, spec, radius, colour, time, random);
            }
            if (look.equals("ours") || look.equals("blast")) {
                Booms.fire(fire, false, false);
            }
            GL11.glPopMatrix();
            if (hit) {
                light(fx);
            }
        }

        static void muzzle(String weapon, float time, String look, List<String> options) throws Exception {
            String json = json("weapons/" + weapon + ".wpn");
            float zoom = zoom(options, 2f);
            Booms.backdrop(zoom, options.contains("bright"));
            GL11.glTranslatef(-0.28f * TILE / zoom, 0f, 0f);
            String[] offsets = find(json, "\"turretOffsets\":\\s*\\[([^\\]]+)").split(",");
            float x = Float.parseFloat(offsets[0].trim()), y = Float.parseFloat(offsets[1].trim());
            for (String part : new String[]{"turretSprite", "turretGunSprite"}) {
                if (json.contains("\"" + part + "\":\"graphics")) {
                    Path sprite = core.resolve(find(json, "\"" + part + "\":\"([^\"]+)"));
                    Rocks.picture(sprite, 0f, 0f, -90f, Color.WHITE, 1f, false);
                }
            }
            Muzzle gun = Muzzle.of(weapon);
            Random random = new Random(weapon.hashCode());
            var fx = new stellarvisuals.WeaponFx(random, Booms.STRENGTH);
            fx.zoom(1f / zoom);
            gun.fire(fx, x, y, 0f);
            move(fx, time);
            if (!look.equals("vanilla")) {
                smoke(fx);
            }
            if (!look.equals("only")) {
                gun.dots(x, y, 0f, time, random);
            }
            if (!look.equals("vanilla")) {
                light(fx);
            }
        }

        /**
         * What the game shows at a muzzle, and what ours gets to know.
         *
         * @param pause   between two shots of a burst
         * @param average the same, but with the time it takes to load the next burst
         */
        record Muzzle(String flash, Color colour, float reach, float damage, boolean ballistic, float pause, float average) {
            static Muzzle of(String weapon) throws Exception {
                String json = json("weapons/" + weapon + ".wpn"), id = find(json, "\"id\":\\s*\"(\\w+)\"");
                String flash = json.contains("\"muzzleFlashSpec\"") ? json.substring(json.indexOf("\"muzzleFlashSpec\"")) : "";
                float delay = value(id, "burst delay"), burst = Math.max(1f, value(id, "burst size"));
                float load = value(id, "chargeup") + value(id, "chargedown");
                return new Muzzle(flash, Blasts.colour(flash, "particleColor", Color.WHITE),
                        stellarvisuals.WeaponFx.flash(Blasts.number(flash, "length", 0f), Blasts.number(flash, "particleSizeMin", 0f), Blasts.number(flash, "particleSizeRange", 0f)),
                        value(id, "damage/shot"), find(json, "\"type\":\\s*\"(\\w+)\"").equals("BALLISTIC"), stellarvisuals.WeaponFx.pause(burst, delay, load),
                        (load + (burst - 1f) * delay) / burst);
            }

            void fire(stellarvisuals.WeaponFx fx, float x, float y, float direction) {
                fx.muzzle(new stellarvisuals.WeaponFx.Spot(x, y, 0f, 0f, direction, "gun", 0f, 0f, 0f), reach, damage, pause, ballistic,
                        colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f);
            }

            /** Round dots that move as far as they started from the muzzle, see ship.oOOO.o0OO. */
            void dots(float x, float y, float towards, float time, Random random) throws Exception {
                var opaque = java.util.regex.Pattern.compile("\"particleColor\":\\s*\\[\\d+,\\d+,\\d+,(\\d+)").matcher(flash);
                float alpha = opaque.find() ? Integer.parseInt(opaque.group(1)) / 255f : 1f;
                for (int i = 0; i < Blasts.number(flash, "particleCount", 0f) && time < Blasts.number(flash, "particleDuration", 0f); i++) {
                    double direction = towards + Math.toRadians(Blasts.number(flash, "spread", 0f) * (random.nextFloat() - 0.5f));
                    float distance = Blasts.number(flash, "length", 0f) * random.nextFloat() * (1f + time);
                    float size = Blasts.number(flash, "particleSizeMin", 0f) + Blasts.number(flash, "particleSizeRange", 0f) * random.nextFloat();
                    Rocks.picture(core.resolve("graphics/fx/particlealpha32sq.png"), x + distance * (float) Math.cos(direction), y + distance * (float) Math.sin(direction),
                            size, size, 0f, colour, alpha * (1f - time / Blasts.number(flash, "particleDuration", 0f)), true);
                }
            }
        }

        static void battle(float time, String look, List<String> options) throws Exception {
            float zoom = zoom(options, 0.33f);
            Booms.backdrop(zoom, options.contains("bright"));
            Random random = new Random(3);
            var fx = new stellarvisuals.WeaponFx(random, Booms.STRENGTH);
            fx.zoom(1f / zoom);
            String[] names = {"arbalest", "heavymauler", "heavyblaster", "vulcan", "hellbore", "lightac", "gauss", "pulselaser"};
            Muzzle[] muzzles = new Muzzle[names.length];
            Gun[] guns = new Gun[names.length];
            for (int i = 0; i < names.length; i++) {
                muzzles[i] = Muzzle.of(names[i]);
                guns[i] = gun(names[i], look);
            }
            int ships = 32, each = options.contains("flood") ? 12 : 3; // four rows of eight, the upper two face down
            float[] wait = new float[ships * each];
            for (int i = 0; i < wait.length; i++) {
                wait[i] = random.nextFloat() * Math.max(0.1f, muzzles[i % names.length].average);
            }
            List<Drawing> vanilla = new ArrayList<>();
            for (float t = 0f; t < time; t += 1 / 60f) {
                fx.advance(1 / 60f);
                float ago = time - t;
                for (int i = 0; i < wait.length; i++) {
                    if ((wait[i] -= 1 / 60f) > 0f) {
                        continue;
                    }
                    Muzzle muzzle = muzzles[i % names.length];
                    Gun gun = guns[i % names.length];
                    wait[i] += Math.max(1 / 60f, muzzle.average);
                    int from = i / each, to = (from + 16) % 32, up = from < 16 ? 1 : -1;
                    float x = shipX(from) + 40f * (i % 3 - 1), y = shipY(from) + up * 60f, direction = up * (float) Math.PI / 2f;
                    muzzle.fire(fx, x, y, direction);
                    long seed = random.nextLong();
                    float side = 80f * random.nextFloat() - 40f, hitX = shipX(to) + side, front = -direction;
                    float r = gun.colour.getRed() / 255f, g = gun.colour.getGreen() / 255f, b = gun.colour.getBlue() / 255f;
                    float hitY = shipY(to) - up * (to % 3 == 0 ? SHIELD_Y + (float) Math.sqrt(SHIELD * SHIELD - side * side) : 85f);
                    if (to % 3 == 0) {
                        fx.shield(to, null, SHIELD, (float) Math.atan2(hitY - shipY(to) + up * SHIELD_Y, side), gun.damage, 1f, 125 / 255f, 125 / 255f, 1f);
                    } else {
                        fx.hit(new stellarvisuals.WeaponFx.Spot(hitX, hitY, 0f, 0f, front, to, shipX(to), shipY(to), 0f), gun.kind(), to % 3 == 1, gun.damage, 1f, r, g, b);
                    }
                    if (ago < 2f) {
                        vanilla.add(() -> {
                            muzzle.dots(x, y, direction, ago, new Random(seed));
                            float size = to % 3 == 0 ? glowSize(1.25f * gun.glow, gun, flux(gun), 0f, 0f) : glowSize(1.25f * gun.glow, gun, 0f, 0f, gun.damage);
                            if (3f * size > 100f * (ago - 0.5f)) {
                                glow(gun, hitX, hitY, size, ago);
                            }
                        });
                    }
                }
            }
            boolean hurt = options.contains("hurt");
            var damage = new stellarvisuals.HurtFx(new Random(4), Booms.STRENGTH);
            Hurts.Ship[] damaged = new Hurts.Ship[ships];
            if (hurt) {
                for (int i = 1; i < ships; i += 3) {
                    damaged[i] = new Hurts.Ship("eagle", hurtHull(i), i, false);
                }
                for (float t = 0f; t < time; t += 1 / 60f) {
                    damage.advance(1 / 60f);
                    for (int i = 1; i < ships; i += 3) {
                        damaged[i].advance(damage, shipX(i), shipY(i), i < 16 ? 90f : 270f, null);
                    }
                }
            }
            for (int i = 0; i < ships; i++) {
                GL11.glPushMatrix();
                GL11.glTranslatef(shipX(i), shipY(i), 0f);
                GL11.glRotatef(i < 16 ? 0f : 180f, 0f, 0f, 1f);
                if (hurt && i % 3 == 1) {
                    damaged[i].picture();
                } else {
                    ship();
                }
                if (i % 3 == 0) {
                    shieldBubble(new Color(125, 125, 255), 0f, (float) Math.PI, 0f, 0f, 1f);
                }
                GL11.glPopMatrix();
                for (int n = 0; i % 3 == 0 && n < fx.shields.capacity; n++) {
                    if (Integer.valueOf(i).equals(fx.shields.owner(n))) {
                        fx.shields.place(n, shipX(i), shipY(i) + (i < 16 ? SHIELD_Y : -SHIELD_Y), SHIELD, 0f, (float) Math.PI);
                    }
                }
            }
            int smoke = look.equals("vanilla") ? 0 : smoke(fx);
            if (hurt && !look.equals("vanilla")) {
                Hurts.effects(damage);
            }
            for (Drawing drawing : look.equals("only") ? List.<Drawing>of() : vanilla) {
                drawing.draw();
            }
            if (!look.equals("vanilla")) {
                System.out.printf("%.2f s: %d smoke, %d light. Most in use: %s%n", time, smoke, light(fx), fx);
            }
        }

        /** A third of the ships is damaged, in three steps. */
        static float hurtHull(int i) {
            return new float[]{0.45f, 0.20f, 0.10f}[i / 3 % 3];
        }

        static float shipX(int i) {
            return (i % 8 - 3.5f) * 390f + (i / 8 % 2 == 0 ? 0f : 60f);
        }

        static float shipY(int i) {
            return new float[]{-1050f, -500f, 500f, 1050f}[i / 8];
        }

        /** From weapon_data.csv, 0 if there is nothing. */
        static float value(String id, String column) throws Exception {
            return Float.parseFloat("0" + cell("weapons/weapon_data.csv", id, column));
        }

        static void beamHit(String surface, String weapon, float time, String look, List<String> options) throws Exception {
            String json = json("weapons/" + weapon + ".wpn");
            float damage = value(find(json, "\"id\":\\s*\"(\\w+)\""), "damage/second");
            float width = Blasts.number(json, "width", 10f), zoom = zoom(options, 1.5f);
            Color fringe = Blasts.colour(json, "fringeColor", Color.WHITE), core = Blasts.colour(json, "coreColor", Color.WHITE);
            boolean onShield = surface.equals("shield"), hull = surface.equals("hull");
            float direction = (float) Math.toRadians(20);
            float x = onShield ? SHIELD * (float) Math.cos(direction) : HIT_X, y = onShield ? SHIELD_Y + SHIELD * (float) Math.sin(direction) : HIT_Y;
            Booms.backdrop(zoom, options.contains("bright"));
            GL11.glTranslatef(-x - 20f, -y, 0f);
            Random random = new Random(weapon.hashCode());
            var fx = new stellarvisuals.WeaponFx(random, Booms.STRENGTH);
            fx.zoom(1f / zoom);
            float slide = 0f;
            boolean moves = options.contains("moves");
            for (float t = 0f; t < time; t += 1 / 60f) {
                fx.advance(1 / 60f);
                slide = options.contains("sweep") ? 60f - 90f * t : 0f; // the flank is a straight line that leans to the left
                if (!onShield) {
                    fx.beam(spot(x - 0.325f * slide, y + slide, t, moves), hull, damage, width, 1f, 1 / 60f,
                            fringe.getRed() / 255f, fringe.getGreen() / 255f, fringe.getBlue() / 255f);
                } else {
                    fx.shield("eagle", weapon, SHIELD, direction, 0.2f * damage, // as in BeamHits
                            1f, 125 / 255f, 125 / 255f, 1f);
                }
            }
            for (int i = 0; i < fx.shields.capacity; i++) {
                fx.shields.place(i, 0f, SHIELD_Y, SHIELD, direction, (float) Math.PI);
            }
            if (!onShield) {
                var end = spot(x - 0.325f * slide, y + slide, time, moves);
                x = end.x();
                y = end.y();
            }
            ship(fx, time, moves);
            if (onShield) {
                shieldBubble(new Color(125, 125, 255), direction, (float) Math.PI, direction, 100f, 0f);
            }
            if (!look.equals("vanilla")) {
                smoke(fx);
            }
            if (!look.equals("only")) {
                beam(json, x, y, width, fringe, core);
                for (int tick = 0; !onShield && !hull && tick < Math.min(time, 1f) * 10f; tick++) { // the game's sparks at each step of damage
                    if (random.nextFloat() < 0.06f * damage / 10f) {
                        armourSpark(x, y, tick / 10f, random);
                    }
                }
            }
            if (!look.equals("vanilla")) {
                light(fx);
            }
        }

        /** Like BeamWeaponRay.render, with the glow at its end. Comes from the right, a little from above. */
        static void beam(String json, float x, float y, float width, Color fringe, Color core) throws Exception {
            String kind = find(json, "\"textureType\":\\s*\"?(\\w+)");
            GL11.glPushMatrix();
            GL11.glTranslatef(x, y, 0f);
            GL11.glRotatef(8f, 0f, 0f, 1f);
            float texels = 600f / (128f * Blasts.number(json, "pixelsPerTexel", 5f));
            for (boolean inner : new boolean[]{false, true}) {
                Color c = inner ? core : fringe;
                Rocks.bind(core(kind, inner));
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GL11.glColor4f(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, 1f);
                Rocks.corners(0f, -width / 2, 600f, width / 2, 0f, 0f, texels, 1f);
            }
            float glow = Blasts.number(json, "hitGlowRadius", 0f);
            glow = glow > 0f ? glow : 3f * width;
            Booms.glow(2f * glow, 1f, fringe);
            Booms.glow(0.5f * glow, 1f, core);
            GL11.glPopMatrix();
        }

        /** The pictures the game has for each textureType. */
        static Path core(String kind, boolean inner) {
            String part = inner ? "core" : "fringe";
            return core.resolve("graphics/fx/" + switch (kind) {
                case "SMOOTH" -> "beam" + part + "b";
                case "MEDIUM" -> "beam" + part + "c";
                case "ROUGH" -> "beam" + part;
                default -> "beam_" + kind.toLowerCase(java.util.Locale.ROOT) + "_" + part;
            } + ".png");
        }

        static void shield(String weapon, float time, String look, List<String> options) throws Exception {
            Gun gun = gun(weapon, look);
            float zoom = zoom(options, 1.5f);
            float direction = (float) Math.toRadians(20), arc = (float) Math.toRadians(options.contains("front") ? 60 : 180);
            float x = SHIELD * (float) Math.cos(direction), y = SHIELD_Y + SHIELD * (float) Math.sin(direction);
            Color colour = options.contains("red") ? new Color(255, 125, 125) : new Color(125, 125, 255);
            float middle = direction - (options.contains("front") ? arc - 0.12f : 0f);
            Booms.backdrop(zoom, options.contains("bright"));
            GL11.glTranslatef(-x + 30f, -y, 0f);
            ship();
            if (look.equals("none")) {
                shieldBubble(colour, middle, arc, direction, 0f, time);
                return;
            }
            if (!look.equals("only")) {
                shieldBubble(colour, middle, arc, direction, flux(gun), time);
                glow(gun, x, y, glowSize(1.25f * gun.glow, gun, flux(gun), 0f, 0f), time);
            }
            if (!look.equals("vanilla")) {
                var fx = new stellarvisuals.WeaponFx(new Random(1), Booms.STRENGTH);
                fx.shield("eagle", null, SHIELD, direction, gun.damage, 1f, colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f);
                move(fx, time);
                for (int i = 0; i < fx.shields.capacity; i++) {
                    fx.shields.place(i, 0f, SHIELD_Y, SHIELD, middle, arc);
                }
                light(fx);
            }
        }

        /** The game's shield. It lights up within 50 units of a hit. */
        static void shieldBubble(Color colour, float middle, float half, float hit, float flux, float time) throws Exception {
            float share = Math.min(1f, Math.max(0f, flux - 20f * time) / 100f);
            Shields.vanilla(0f, SHIELD_Y, SHIELD, 5f, middle, 2f * (float) Math.toDegrees(half) - 10f, 1f, 1f, new Color(colour.getRed(), colour.getGreen(), colour.getBlue(), 75),
                    Color.WHITE, 2f + time, angle -> 0.55f + 0.45f * share * Math.max(0f, 1f - Math.abs(Shields.between(angle, hit)) * SHIELD / 50f));
        }

        /** Speed and turning speed that a small ship can gain in a second. */
        static final float FASTER = 100f, TURNS = (float) Math.toRadians(60);

        /** A place on the ship, and where both are at that moment. */
        static stellarvisuals.WeaponFx.Spot spot(float x, float y, float time, boolean moves) {
            float speed = moves ? FASTER * time : 0f, turning = moves ? TURNS * time : 0f;
            float shipY = 0.5f * speed * time, facing = 0.5f * turning * time, cos = (float) Math.cos(facing), sin = (float) Math.sin(facing);
            float fromX = x * cos - y * sin, fromY = y * cos + x * sin;
            return new stellarvisuals.WeaponFx.Spot(fromX, shipY + fromY, -turning * fromY, speed + turning * fromX, FACES + facing,
                    "eagle", 0f, shipY, facing);
        }

        /** The ship, with what sticks to it. */
        static void ship(stellarvisuals.WeaponFx fx, float time, boolean moves) throws Exception {
            var now = spot(0f, 0f, time, moves);
            GL11.glPushMatrix();
            GL11.glTranslatef(0f, now.shipY(), 0f);
            GL11.glRotatef((float) Math.toDegrees(now.facing()), 0f, 0f, 1f);
            ship();
            GL11.glPopMatrix();
            for (var spots : List.of(fx.glow, fx.soot)) {
                for (int i = 0; i < spots.pool.capacity; i++) {
                    spots.place(i, 0f, now.shipY(), now.facing(), 1f);
                }
            }
        }

        static void ship() throws Exception {
            Rocks.picture(Booms.hull("eagle").sprite(), 0f, 109f - 86f, 168f, 218f, 0f, Color.WHITE, 1f, false); // turns around a point below its middle
        }

        static void move(stellarvisuals.WeaponFx fx, float time) {
            for (float t = 0; t < time; t += 1 / 60f) {
                fx.advance(1 / 60f);
            }
        }

        static int smoke(stellarvisuals.WeaponFx fx) throws Exception {
            int smoke = Booms.sheet("smoke");
            var batch = new stellarvisuals.FxBatch();
            batch.begin(-1e4f, -1e4f, 2e4f, 2e4f, 1f);
            fx.drawSmoke(batch, smoke);
            batch.end();
            return batch.drawn();
        }

        static int light(stellarvisuals.WeaponFx fx) throws Exception {
            int light = Booms.sheet("light");
            var batch = new stellarvisuals.FxBatch();
            batch.begin(-1e4f, -1e4f, 2e4f, 2e4f, 1f);
            fx.drawLight(batch, light);
            batch.end();
            return batch.drawn();
        }

        /** The two particles every shot leaves where it hits. */
        static void glow(Gun gun, float x, float y, float size, float time) throws Exception {
            GL11.glPushMatrix();
            GL11.glTranslatef(x, y, 0f);
            hitParticle(3f * size, time, gun.colour, 0.4f);
            hitParticle(0.5f * size, time, Color.WHITE, 1f);
            GL11.glPopMatrix();
        }

        /** What a shield takes that lets all flux through. */
        static float flux(Gun gun) {
            return gun.damage * switch (gun.type) { case "KINETIC" -> 2f; case "HIGH_EXPLOSIVE" -> 0.5f; case "FRAGMENTATION" -> 0.25f; default -> 1f; };
        }

        /** Misc.getHitGlowSize, which can't run without the game. */
        static float glowSize(float size, Gun gun, float shield, float armour, float hull) {
            float bonus = 0f;
            if (gun.type.equals("KINETIC")) {
                shield *= 0.5f;
            } else if (gun.type.equals("HIGH_EXPLOSIVE")) {
                bonus = armour > 0f ? 0.1f : 0f;
                armour *= 0.5f;
            } else if (gun.type.equals("FRAGMENTATION")) {
                bonus = hull > 0f ? 0.2f * hull / (hull + armour) : 0f;
                shield *= 2f;
                armour *= 2f;
                hull *= 2f;
            }
            float dealt = shield + armour + hull;
            if (dealt < gun.damage && shield == 0f) { // shields stop EMP
                dealt = Math.min(gun.damage, dealt + gun.emp);
            }
            float least = Math.min(1f, Math.max(15f / size, 0.67f + bonus));
            return size * Math.max(least, Math.min(1.5f, dealt / gun.damage));
        }

        /** CombatEngine.addHitParticle without a duration. */
        static void hitParticle(float width, float time, Color colour, float brightness) throws Exception {
            float seconds = width < 50f ? width / 100f : width < 100f ? 0.5f : Math.min(2f, 0.5f + (width - 100f) / 100f);
            Booms.glow(width, brightness * (1f - time / seconds), colour);
        }

        static void armourSparks(float dealt, float time, Random random) throws Exception {
            for (int i = 0; i < Math.min(dealt, 100f) / 10f && time < 1f; i++) {
                armourSpark(HIT_X, HIT_Y, time, random);
            }
        }

        static void armourSpark(float atX, float atY, float time, Random random) throws Exception {
            double direction = 2 * Math.PI * random.nextFloat();
            float distance = 10f * random.nextFloat(), speed = 3f * random.nextFloat(), size = 3 + random.nextInt(3);
            float x = distance * (float) Math.cos(direction), y = distance * (float) Math.sin(direction);
            Rocks.picture(core.resolve("graphics/fx/particlealpha32sq.png"), atX + x * (1f + speed * time), atY + y * (1f + speed * time), size, size, 0,
                    new Color(255, 200, 55), 1f - time, true);
        }

        /** How much of the game's hit glow is left: GLOW=0.7 in front, or the default of our setting. */
        static float share(String look) throws Exception {
            if (look.equals("vanilla")) {
                return 1f;
            }
            String own = System.getProperty("glow", "");
            if (own.isEmpty()) {
                own = find(Files.readString(mod.resolve("data/config/LunaSettings.csv")), "svfx_hitGlowSize,[^,]*,Double,([0-9.]+)");
            }
            return Float.parseFloat(own);
        }

        static final Map<String, Gun> guns = new HashMap<>();

        static Gun gun(String name, String look) throws Exception {
            String key = name + (look.equals("vanilla") ? ":vanilla" : "");
            if (!guns.containsKey(key)) {
                guns.put(key, read(name, look));
            }
            return guns.get(key);
        }

        private static Gun read(String name, String look) throws Exception {
            String json = json("weapons/" + name + ".wpn");
            String shot = json("weapons/proj/" + find(json, "\"projectileSpecId\":\\s*\"(\\w+)\"") + ".proj");
            String id = find(json, "\"id\":\\s*\"(\\w+)\"");
            if (shot.matches("(?s).*\"specClass\":\\s*\"missile\".*")) { // HitGlow leaves missiles alone
                return new Gun(value(id, "damage/shot"), value(id, "emp"), cell("weapons/weapon_data.csv", id, "type"), Blasts.colour(shot, "explosionColor", Color.WHITE),
                        Blasts.number(shot, "explosionRadius", 0f) / 1.25f); // the factor in hit() is only for shots
            }
            float length = Blasts.number(shot, "length", 0f), width = Blasts.number(shot, "width", 0f);
            float glow = Blasts.number(shot, "hitGlowRadius", 0f);
            if (glow == 0f) {
                glow = stellarvisuals.WeaponFx.usualGlow(find(shot, "\"spawnType\":\\s*\"(\\w+)\""), length, width);
            }
            return new Gun(value(id, "damage/shot"), value(id, "emp"), cell("weapons/weapon_data.csv", id, "type"), Blasts.colour(shot, "fringeColor", Color.WHITE),
                    stellarvisuals.WeaponFx.gameGlow(glow, share(look)));
        }

    }

    /**
     * A beam weapon that fires to the right: beam:weapon:seconds:look[:option...]. It starts to fire at 0 s. "strip" instead of the seconds
     * makes one tile per moment in STRIP, "film4" four seconds for tools/film.sh.
     *   weapon = file name in data/weapons, also the beam of a warhead such as gorgon_payload, or "many" for a dozen point defence weapons
     *   look   = vanilla (the beam, the weapon's own glow picture, but not the light of GraphicsLib on the hull), ours, or before (with our
     *            effects at the target, but nothing at the muzzle)
     *   options = a number (pixels per unit), bright (in front of a nebula), onship, target (the beam hits the armour of a ship in the picture)
     * MEASURE=300 in front prints the time per frame for 60 beams. Uses BeamGlow from the jar, so build first.
     */
    static class Beams {
        static final List<String> STRIP = List.of("0.03", "0.1", "0.3", "0.7", "1.15", "1.5");
        static final float DT = 1 / 60f;
        /** @param places x and y of each barrel @param up seconds, like on, down and pause. For weapons that fire on and on, on is 0 */
        record Gun(String name, String json, float[] places, float width, float up, float on, float down, float pause, float damage, Color fringe, Color middle) {
            static final Map<String, Gun> known = new HashMap<>();

            static Gun of(String name) throws Exception {
                if (known.containsKey(name)) return known.get(name);
                String json = ShaderPreview.json("weapons/" + name + ".wpn"), id = find(json, "\"id\":\\s*\"(\\w+)\"");
                Gun gun = new Gun(name, json, Booms.numbers(find(json, "\"turretOffsets\":\\s*\\[([^\\]]+)")), Blasts.number(json, "width", 10f), Weapons.value(id, "chargeup"),
                        Weapons.value(id, "burst size"), Weapons.value(id, "chargedown"), json.contains("\"skipIdleFrameIfZeroBurstDelay\":true") ? 0f : Math.max(1.01f * DT, Weapons.value(id, "burst delay")), Weapons.value(id, "damage/second"),
                        Blasts.colour(json, "fringeColor", Color.WHITE), Blasts.colour(json, "coreColor", Color.WHITE));
                known.put(name, gun);
                return gun;
            }

            /** From 0 to 1. Weapons that fire on and on do so for two seconds, then pause for one. */
            float charge(float t) {
                float lasts = on > 0f ? on : 2f - up, waits = on > 0f ? pause : 1f;
                if (t < 0f) {
                    return 0f;
                }
                t %= up + lasts + down + waits;
                return t < up ? t / up : t < up + lasts ? 1f : Math.max(0f, down <= 0f ? 0f : 1f - (t - up - lasts) / down);
            }

            float beam(float t) {
                boolean waits = json.contains("\"beamFireOnlyOnFullCharge\":true") && t % 3f < up;
                return waits ? 0f : charge(t);
            }

            void feed(stellarvisuals.BeamGlow glow, Object owner, float x, float y, float t) {
                float bright = beam(t);
                for (int i = 0; bright > 0f && i < places.length / 2; i++) {
                    int n = glow.feed(owner, i, width, bright, places.length / 2, fringe.getRed() / 255f, fringe.getGreen() / 255f, fringe.getBlue() / 255f);
                    if (n >= 0) {
                        glow.place(n, x + places[2 * i], y + places[2 * i + 1], 0f, 1f);
                    }
                }
            }

            /** What our effects do at the target, a flank of the ship that Weapons uses. See atTarget. */
            void burn(stellarvisuals.WeaponFx fx, float t) throws Exception {
                float bright = beam(t);
                for (int i = 0; bright > 0f && i < places.length / 2; i++) {
                    fx.beam(Weapons.spot(Weapons.HIT_X, Weapons.HIT_Y - places[2 * i + 1], 0f, false), false, damage, width, bright, DT,
                            fringe.getRed() / 255f, fringe.getGreen() / 255f, fringe.getBlue() / 255f);
                }
            }

            /** The weapon with its glow. Twice, each time a little beside its place, see JitterRenderer. */
            void picture(float x, float y, float t, Random random) throws Exception {
                if (name.endsWith("_payload")) {
                    String missile = ShaderPreview.json("weapons/proj/" + name.replace("_payload", "") + ".proj");
                    float[] size = Booms.numbers(find(missile, "\"size\":\\s*\\[([^\\]]+)"));
                    Rocks.picture(core.resolve(find(missile, "\"sprite\":\\s*\"([^\"]+)")), x, y, size[0], size[1], -90f, Color.WHITE, 1f, false);
                    return;
                }
                sprite("turretSprite", x, y, Color.WHITE, 1f, false);
                if (json.contains("\"turretGlowSprite\"")) {
                    Color glow = Blasts.colour(json, "glowColor", Color.WHITE);
                    for (int i = 0; i < 2; i++) {
                        sprite("turretGlowSprite", x + 4f * random.nextFloat() - 2f, y + 4f * random.nextFloat() - 2f, glow, charge(t) * glow.getAlpha() / 255f, true);
                    }
                }
            }

            void sprite(String key, float x, float y, Color colour, float alpha, boolean additive) throws Exception {
                Path file = core.resolve(find(json, "\"" + key + "\":\\s*\"([^\"]+)"));
                if (alpha > 0f) {
                    Rocks.picture(file, x, y, -90f, colour, alpha, additive);
                }
            }

            /** See BeamWeaponRay.render. */
            void rays(float x, float y, float end, float t, boolean target) throws Exception {
                float charge = beam(t), wide = width * charge, repeat = 128f * Blasts.number(json, "pixelsPerTexel", 5f);
                for (int i = 0; charge > 0f && i < places.length / 2; i++) {
                    float fromX = x + places[2 * i], fromY = y + places[2 * i + 1], length = end - fromX;
                    for (boolean inner : new boolean[]{false, true}) {
                        Color c = inner ? middle : fringe;
                        Rocks.bind(Weapons.core(find(json, "\"textureType\":\\s*\"?(\\w+)"), inner));
                        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
                        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                        GL11.glColor4f(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, charge * charge);
                        float scroll = -t * Blasts.number(json, "textureScrollSpeed", 0f) / 128f;
                        Rocks.corners(fromX, fromY - wide / 2, fromX + length, fromY + wide / 2, scroll, 0f, scroll + length / repeat, 1f);
                    }
                    if (target) {
                        float glow = Blasts.number(json, "hitGlowRadius", 0f);
                        glow = glow > 0f ? glow : 3f * wide;
                        GL11.glPushMatrix();
                        GL11.glTranslatef(fromX + length, fromY, 0f);
                        Booms.glow(2f * glow, charge, fringe);
                        Booms.glow(0.5f * glow, charge, middle);
                        GL11.glPopMatrix();
                    }
                }
            }
        }

        /** 60 beams of a medium weapon at once. Counts the state, the drawing and the graphics card, until the frame is finished. */
        static void measure(int light, int times) throws Exception {
            var glow = new stellarvisuals.BeamGlow(100, 1f);
            var batch = new stellarvisuals.FxBatch();
            Object[] owners = new Object[60];
            java.util.Arrays.setAll(owners, i -> new Object());
            double sum = 0, worked = 0;
            for (int frame = -100; frame < times; frame++) {
                long start = finished();
                glow.advance(DT);
                for (int i = 0; i < owners.length; i++) {
                    int n = glow.feed(owners[i], 0, 20f, 1f, 1, 1f, 0.3f, 0.2f);
                    glow.place(n, 40f * (i % 10) - 200f, 40f * (i / 10) - 100f, 0f, 1f);
                }
                batch.begin(-1e4f, -1e4f, 2e4f, 2e4f, 1f);
                batch.drawLight(glow.paint(), light);
                batch.end();
                worked += frame < 0 ? 0 : System.nanoTime() - start;
                long end = finished();
                sum += frame < 0 ? 0 : end - start;
            }
            System.out.printf(java.util.Locale.ROOT, "%.3f ms per frame, %.3f of them for the processor, for %d beams%n", sum / times / 1e6, worked / times / 1e6, owners.length);
        }

        /** The ship in Weapons is hit on its right side. Here it is turned around, so that the beam from the left ends there. */
        static void atTarget(float x, Drawing drawing) throws Exception {
            GL11.glPushMatrix();
            GL11.glTranslatef(x, 0f, 0f);
            GL11.glRotatef(180f, 0f, 0f, 1f);
            GL11.glTranslatef(-Weapons.HIT_X, -Weapons.HIT_Y, 0f);
            drawing.draw();
            GL11.glPopMatrix();
        }

        /** @param later seconds until it fires for the first time */
        record Placed(Gun gun, float x, float y, float later) {
        }

        static void draw(String name, float time, String look, List<String> options) throws Exception {
            boolean many = name.equals("many"), target = options.contains("target");
            float zoom = many ? 1f : 2f;
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                else if (!option.matches("bright|onship|target|seed.*")) throw new IllegalArgumentException("Unknown option " + option);
            }
            Random random = new Random(name.hashCode() + Math.round(60 * time));
            List<Placed> guns = new ArrayList<>();
            if (many) {
                Random places = new Random(options.toString().hashCode());
                String[] names = {"pdlaser", "pdburst", "irautolance", "lrpdlaser", "guardian", "taclaser"};
                for (int i = 0; i < 12; i++) {
                    guns.add(new Placed(Gun.of(names[i % names.length]), 130f * places.nextFloat() - 100f, 18f * (i - 5.5f), 0.5f * places.nextFloat()));
                }
            } else {
                guns.add(new Placed(Gun.of(name), 0f, 0f, 0f));
            }
            var glow = new stellarvisuals.BeamGlow(100, Booms.STRENGTH);
            var fx = new stellarvisuals.WeaponFx(new Random(name.hashCode()), Booms.STRENGTH);
            fx.zoom(1f / zoom);
            float end = target ? 0.55f * TILE / zoom : 1000f;
            Booms.backdrop(zoom, options.contains("bright"));
            if (!many) {
                GL11.glTranslatef(-0.28f * TILE / zoom, 0f, 0f);
            }
            if (many || options.contains("onship")) {
                var hull = Booms.hull("eagle");
                Rocks.picture(hull.sprite(), -40f, 0f, hull.width(), hull.height(), -90f, Color.WHITE, 1f, false);
            }
            for (float t = -DT; t < time; t += DT) {
                glow.advance(DT);
                for (Placed p : guns) {
                    p.gun().feed(glow, p, p.x(), p.y(), t + DT - p.later());
                }
                if (target && !look.equals("vanilla")) {
                    fx.advance(DT);
                    guns.get(0).gun().burn(fx, t + DT);
                }
            }
            if (target) {
                atTarget(end, () -> {
                    if (look.equals("vanilla")) {
                        Weapons.ship();
                    } else {
                        Weapons.ship(fx, time, false);
                        Weapons.smoke(fx);
                    }
                });
            }
            for (Placed p : guns) {
                p.gun().picture(p.x(), p.y(), time - p.later(), random);
            }
            for (Placed p : guns) {
                p.gun().rays(p.x(), p.y(), end, time - p.later(), target);
            }
            if (target && !look.equals("vanilla")) {
                atTarget(end, () -> Weapons.light(fx));
            }
            if (look.equals("ours")) {
                int light = Booms.sheet("light");
                var batch = new stellarvisuals.FxBatch();
                batch.begin(-1e4f, -1e4f, 2e4f, 2e4f, 1f);
                batch.drawLight(glow.paint(), light);
                batch.end();
                if (MEASURE > 0) {
                    measure(light, MEASURE);
                }
            }
        }
    }

    /**
     * A ship that has lost armour, ten seconds after the last hit: hurt:hull:seconds:look[:option...], or "strip" for four moments,
     * or "film6" for six seconds with 30 pictures each, see tools/film.sh.
     * Looks: vanilla (the game's damage marks with their flicker, and its engine flames), ours, or plain (ours without the smoke).
     * Options: hull0.2 (share of its hull that is left), moves (at its usual speed, or speed80), turns, module, bright, black, white, only (without the ship), seed3 (other holes),
     * weapon, weapons or allweapons (one, three or all of its guns are knocked out: with GraphicsLib's smoke for vanilla, otherwise ours), back4.5 (they work
     * again after that many seconds), and a number for the zoom. MEASURE=600 in front prints the time per frame.
     */
    static class Hurts {
        static final List<String> STRIP = List.of("1", "3", "6", "9");
        static final float DT = 1 / 60f;

        /** One ship with holes in its armour. */
        static class Ship {
            final Engines.Body body;
            final String name;
            final float hull, cell;
            final int leftOf, below;
            final float[][] armour;
            final float[] outline;
            final stellarvisuals.HurtPlaces places;
            static final Map<String, Integer> pictures = new HashMap<>();
            static final Map<String, List<Mark>> allMarks = new HashMap<>();
            final String key;
            /** How bright each damage mark flashes at the moment, up to 255, and the seconds until it may flash again. */
            float[] flash = new float[0], wait = new float[0];
            /** Of the marks, 255 right after a hit. */
            float heat = 55f, wave = 0f;
            final Random flicker;

            /** A damage mark of the game: its glow cut to the hull, its place from the ship's centre, and how much of the armour is gone. */
            record Mark(int glow, float x, float y, float half, float gone) {}

            Ship(String name, float hull, int seed, boolean module) throws Exception {
                this.name = name;
                this.hull = hull;
                key = name + hull + "/" + seed;
                flicker = new Random(seed * 13L + 5L);
                body = Engines.body(name);
                String json = json("hulls/" + name + ".ship");
                String[] numbers = find(json, "\"bounds\":\\s*\\[([-0-9.,\\s]+)\\]").trim().split("\\s*,\\s*");
                int corners = numbers.length / 2;
                outline = new float[corners * 4];
                for (int i = 0; i < corners; i++) {
                    int next = (i + 1) % corners;
                    outline[4 * i] = Float.parseFloat(numbers[2 * i]);
                    outline[4 * i + 1] = Float.parseFloat(numbers[2 * i + 1]);
                    outline[4 * i + 2] = Float.parseFloat(numbers[2 * next]);
                    outline[4 * i + 3] = Float.parseFloat(numbers[2 * next + 1]);
                }
                cell = Math.max(15f, Math.min(30f, body.height() / 10f));
                leftOf = 4 + (int) Math.ceil(body.width() / 2 / cell);
                below = 4 + (int) Math.ceil(body.height() / 2 / cell);
                armour = new float[2 * leftOf][2 * below];
                Random random = new Random(seed * 77L + name.hashCode());
                for (float[] column : armour) {
                    for (int i = 0; i < column.length; i++) {
                        column[i] = 0.75f + 0.25f * random.nextFloat();
                    }
                }
                // Hits come in groups: a hole each, with weaker armour around it
                int holes = (int) ((1f - hull) * (4f + body.height() / 40f));
                for (int n = 0; n < holes; n++) {
                    int side = random.nextInt(corners) * 4;
                    float share = random.nextFloat(), depth = 0.45f + 0.5f * random.nextFloat();
                    float x = depth * (outline[side] + share * (outline[side + 2] - outline[side]));
                    float y = depth * (outline[side + 1] + share * (outline[side + 3] - outline[side + 1]));
                    float radius = cell * (1f + 1.2f * random.nextFloat());
                    for (int c = 0; c < armour.length; c++) {
                        for (int r = 0; r < armour[c].length; r++) {
                            float distance = (float) Math.hypot((r - below + 0.5f) * cell - x, (leftOf - c - 0.5f) * cell - y) / radius;
                            armour[c][r] = Math.min(armour[c][r], distance < 0.9f ? 0.02f : 0.02f + 0.8f * (distance - 0.9f));
                        }
                    }
                }
                places = new stellarvisuals.HurtPlaces(key, stellarvisuals.HurtFx.Size.valueOf(size()), module, outline, armour.length, armour[0].length,
                        leftOf, below, cell, seed);
            }

            String size() throws Exception {
                String size = Booms.hull(name).size();
                return size.equals("CAPITAL_SHIP") ? "CAPITAL" : size;
            }

            /** @param facing in degrees */
            void advance(stellarvisuals.HurtFx fx, float x, float y, float facing, stellarvisuals.HurtPlaces.Neighbour gun) throws Exception {
                marks();
                places.advance(DT, false, x, y, (float) Math.toRadians(facing), hull, armour, 1f, gun, fx);
            }

            /** Like renderers.damage.D and G: the marks cool down, and each flashes by itself now and then, more often with less hull. */
            void marks() throws Exception {
                if (!pictures.containsKey(key)) {
                    prepare();
                }
                List<Mark> marks = allMarks.get(key);
                if (flash.length != marks.size()) {
                    flash = new float[marks.size()];
                    wait = new float[marks.size()];
                }
                heat = Math.max(0f, heat - 20f * DT);
                wave += DT * (2f - hull);
                for (int i = 0; i < flash.length; i++) {
                    float calm = hull * marks.get(i).gone();
                    flash[i] = Math.max(0f, flash[i] - 1000f * DT);
                    if ((wait[i] -= DT) <= 0f) {
                        wait[i] = 0.175f + 0.325f * calm;
                        if (flicker.nextFloat() < 0.03f) {
                            flash[i] = 100f + 155f * flicker.nextFloat() * (1f - calm);
                        }
                    }
                }
            }

            /** With its bow up and its centre at 0, and the game's damage marks: dark ones where a cell has less than 90% of its armour. */
            void picture() throws Exception {
                if (!pictures.containsKey(key)) {
                    prepare();
                }
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, pictures.get(key));
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glColor4f(1f, 1f, 1f, 1f);
                float x = -body.centreX(), y = -body.centreY();
                Rocks.corners(x, y, x + body.width(), y + body.height(), 0, 0, 1, 1);
                List<Mark> marks = allMarks.get(key);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                for (int i = 0; i < flash.length; i++) {
                    Mark m = marks.get(i);
                    float light = Math.min(1f, (heat + flash[i]) / 255f) * (0.9f + 0.1f * (float) Math.sin(wave + i));
                    if (light > 0f) {
                        GL11.glBindTexture(GL11.GL_TEXTURE_2D, m.glow());
                        GL11.glColor4f(1f, 0.65f * light, 0.25f * light, light);
                        Rocks.corners(m.x() - m.half(), m.y() - m.half(), m.x() + m.half(), m.y() + m.half(), 0, 0, 1, 1);
                    }
                }
            }

            private void prepare() throws Exception {
                BufferedImage plain = ImageIO.read(body.sprite().toFile());
                int w = plain.getWidth(), h = plain.getHeight();
                BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                img.createGraphics().drawImage(plain, 0, 0, null);
                BufferedImage sheet = ImageIO.read(core.resolve("graphics/damage/damage_decal_sheet_base.png").toFile());
                BufferedImage glows = ImageIO.read(core.resolve("graphics/damage/damage_decal_sheet_glow.png").toFile());
                var g = img.createGraphics();
                g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                Random random = new Random(key.hashCode());
                List<Mark> marks = new ArrayList<>();
                for (int c = 2; c < armour.length - 2; c++) {
                    for (int r = 2; r < armour[c].length - 2; r++) {
                        float left = (leftOf - c - 0.5f) * cell, forward = (r - below + 0.5f) * cell;
                        float size = Math.max(40f, 1.5f * cell) * (1f + 0.5f * random.nextFloat());
                        int column = random.nextInt(2), s = (int) (size / 2);
                        // Rows from the top: holes, cracks, burns. A quarter of the cracks turns into holes, then a quarter of all into burns
                        int row = random.nextFloat() > 0.75f ? 0 : 1;
                        row = random.nextFloat() > 0.75f ? 2 : row;
                        double turn = Math.PI * 2 * random.nextFloat();
                        if (armour[c][r] >= 0.9f) {
                            continue;
                        }
                        int atX = Math.round(body.centreX() - left), atY = Math.round(h - body.centreY() - forward);
                        // The glow, only where the ship is
                        BufferedImage glow = new BufferedImage(2 * s, 2 * s, BufferedImage.TYPE_INT_ARGB);
                        var gg = glow.createGraphics();
                        gg.drawImage(plain, s - atX, s - atY, null);
                        boolean onHull = false;
                        for (int i = 0; i < 4 * s * s && !onHull; i++) {
                            onHull = glow.getRGB(i % (2 * s), i / (2 * s)) >>> 24 > 128;
                        }
                        BufferedImage turned = new BufferedImage(2 * s, 2 * s, BufferedImage.TYPE_INT_ARGB);
                        var tg = turned.createGraphics();
                        tg.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                        tg.rotate(turn, s, s);
                        tg.drawImage(glows, 0, 0, 2 * s, 2 * s, column * 48, 112 + row * 48, column * 48 + 48, 160 + row * 48, null);
                        tg.dispose();
                        gg.setComposite(java.awt.AlphaComposite.SrcIn);
                        gg.drawImage(turned, 0, 0, null);
                        gg.dispose();
                        if (onHull) {
                            marks.add(new Mark(texture(glow), atX - body.centreX(), h - body.centreY() - atY, s, 1f - armour[c][r]));
                        }
                        var old = g.getTransform();
                        g.translate(atX, atY);
                        g.rotate(turn);
                        g.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_ATOP, 1f - armour[c][r]));
                        g.drawImage(sheet, -s, -s, s, s, column * 48, 112 + row * 48, column * 48 + 48, 160 + row * 48, null);
                        g.setTransform(old);
                    }
                }
                g.dispose();
                int id = texture(img);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
                GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);
                pictures.put(key, id);
                allMarks.put(key, marks);
            }
        }

        /** A ship under way. Films ask for one moment after the other, so it goes on from the last one. */
        static class Course {
            final Ship ship;
            final stellarvisuals.HurtFx fx;
            final Random random = new Random(9);
            /** GraphicsLib's smoke, see oldSmoke. */
            final List<float[]> puffs = new ArrayList<>();
            final stellarvisuals.GunSmoke gunSmoke = new stellarvisuals.GunSmoke(new Random(4), Booms.STRENGTH);
            /** Guns that are knocked out. */
            final List<Mount> out = new ArrayList<>();
            final List<stellarvisuals.GunSmoke.Gun> guns = new ArrayList<>();
            float x = 0f, y = 0f, facing = 90f;
            int steps = 0;

            Course(Ship ship, stellarvisuals.HurtFx fx) {
                this.ship = ship;
                this.fx = fx;
            }

            /** One step, straight ahead or in a circle. @param back when the guns work again */
            void advance(float speed, float turning, float back) throws Exception {
                float time = ++steps * DT;
                facing += turning * DT;
                float cos = (float) Math.cos(Math.toRadians(facing)), sin = (float) Math.sin(Math.toRadians(facing));
                x += speed * DT * cos;
                y += speed * DT * sin;
                boolean isOut = time < back;
                fx.advance(DT);
                ship.advance(fx, x, y, facing, (toX, toY) -> isOut && isAtSmokingGun(toX, toY, cos, sin));
                gunSmoke.advance(DT);
                for (var gun : guns) {
                    gunSmoke.advance(gun, isOut, false, x, y, (float) Math.toRadians(facing), DT);
                }
                if (isOut && steps % 6 == 0) {
                    oldSmoke(this, cos, sin, time);
                }
            }

            /** See SmokeRenderer. */
            private boolean isAtSmokingGun(float toX, float toY, float cos, float sin) {
                for (Mount m : out) {
                    float near = stellarvisuals.GunSmoke.Size.valueOf(m.size()).near;
                    if (Math.hypot(x + m.forward() * cos - m.left() * sin - toX, y + m.forward() * sin + m.left() * cos - toY) < near) {
                        return true;
                    }
                }
                return false;
            }
        }

        static final Map<String, Course> courses = new HashMap<>();

        /** Where a gun can be, forward and to the left of the ship's centre. */
        record Mount(float forward, float left, float angle, String type, String size) {}

        static List<Mount> mounts(String name) throws Exception {
            List<Mount> result = new ArrayList<>();
            String json = json("hulls/" + name + ".ship");
            for (String part : json.substring(json.indexOf("\"weaponSlots\"")).split("\\{")) {
                if (!part.contains("\"mount\"") || part.contains("HIDDEN")) continue;
                String type = find(part, "\"type\":\\s*\"([A-Z_]+)");
                if (List.of("SYSTEM", "DECORATIVE", "LAUNCH_BAY", "BUILT_IN", "STATION_MODULE").contains(type)) continue;
                String[] at = find(part, "\"locations\":\\s*\\[([-0-9.,\\s]+)\\]").trim().split("\\s*,\\s*");
                result.add(new Mount(Float.parseFloat(at[0]), Float.parseFloat(at[1]), Float.parseFloat(find(part, "\"angle\":\\s*([-0-9.]+)")), type,
                        find(part, "\"size\":\\s*\"([A-Z]+)")));
            }
            return result;
        }

        /** LOW_TECH, MIDLINE or HIGH_TECH. */
        static String style(String name) throws Exception {
            String json = json("hulls/" + name + ".ship");
            return find(json.substring(json.lastIndexOf("\"style\"")), "\"style\":\\s*\"([A-Z_]+)");
        }

        static void knockOut(Course course, List<String> options) throws Exception {
            List<Mount> all = mounts(course.ship.name);
            int count = options.contains("weapon") ? 1 : options.contains("weapons") ? 3 : options.contains("allweapons") ? all.size() : 0;
            // The largest first, and rather at the sides than at the bow
            all.sort(java.util.Comparator.comparingDouble(m -> -("SML".indexOf(m.size().charAt(0)) * 100 + Math.abs(m.left()) - 0.3 * Math.abs(m.forward()))));
            for (int i = 0; i < Math.min(count, all.size()); i++) {
                Mount m = all.get(count == 3 ? i * Math.max(1, (all.size() - 1) / 3) : i);
                course.out.add(m);
                course.guns.add(new stellarvisuals.GunSmoke.Gun(course.ship.key, stellarvisuals.GunSmoke.Size.valueOf(m.size()), m.forward(), m.left(), course.ship.outline));
            }
        }

        /** So that one can judge whether a gun can still be seen. With the bow up. */
        static void guns(String name) throws Exception {
            for (Mount m : mounts(name)) {
                String kind = m.type().equals("MISSILE") ? "MISSILE" : m.type().equals("BALLISTIC") ? "BALLISTIC" : "ENERGY";
                Path file = core.resolve("graphics/weapons/" + switch (kind + m.size().charAt(0)) {
                    case "MISSILES" -> "breach_srm_rack_turret.png"; case "MISSILEM" -> "breach_srm_pod_turret.png"; case "MISSILEL" -> "cyclone_reaper_launcher_turret_base.png";
                    case "BALLISTICS" -> "flechette_turret_base.png"; case "BALLISTICM" -> "heavy_autocannon_turret_base.png"; case "BALLISTICL" -> "hellbore_cannon_turret_base.png";
                    case "ENERGYS" -> "burstpd_turret_base.png"; case "ENERGYM" -> "graviton_beam_turret_base.png"; default -> "autopulse_laser_turret_base.png"; });
                Rocks.picture(file, -m.left(), m.forward(), m.angle(), Color.WHITE, 1f, false);
            }
        }

        static void draw(String name, float time, String look, List<String> options) throws Exception {
            float hull = 0.2f, zoom = 0f, speed = 0f, turning = 0f, back = Float.MAX_VALUE;
            int seed = 1;
            for (String option : options) {
                if (option.matches("hull[0-9.]+")) hull = Float.parseFloat(option.substring(4));
                if (option.matches("speed[0-9.]+")) speed = Float.parseFloat(option.substring(5));
                if (option.matches("back[0-9.]+")) back = Float.parseFloat(option.substring(4));
                if (option.matches("seed[0-9]+")) seed = Integer.parseInt(option.substring(4));
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
            }
            String key = name + look + options;
            Course course = courses.get(key);
            if (course == null || course.steps * DT > time) {
                course = new Course(new Ship(name, hull, seed, options.contains("module")),
                        new stellarvisuals.HurtFx(new Random(seed), Booms.STRENGTH));
                courses.put(key, course);
                knockOut(course, options);
            }
            Ship ship = course.ship;
            var fx = course.fx;
            String size = ship.size();
            if (options.contains("moves")) {
                speed = switch (size) { case "FRIGATE" -> 100f; case "DESTROYER" -> 75f; case "CRUISER" -> 50f; default -> 30f; };
            }
            if (options.contains("turns")) {
                turning = switch (size) { case "FRIGATE" -> 60f; case "DESTROYER" -> 35f; case "CRUISER" -> 20f; default -> 8f; };
            }
            if (zoom == 0f) {
                zoom = Math.min(2f, TILE / (ship.body.height() + 130f));
            }
            if (MEASURE > 0) {
                Rocks.view(zoom);
                measure(name, zoom, MEASURE);
            }
            if (options.contains("black") || options.contains("white")) { // both together show how much the smoke hides
                Rocks.view(zoom);
                float shade = options.contains("white") ? 1f : 0f;
                GL11.glClearColor(shade, shade, shade, 1f);
                GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
            } else {
                Booms.backdrop(zoom, options.contains("bright"));
            }
            // The view follows the ship
            while ((course.steps + 1) * DT <= time + 1e-4f) {
                course.advance(speed, turning, back);
            }
            float x = course.x, y = course.y, facing = course.facing;
            GL11.glTranslatef(-x, -y, 0f);
            if (!options.contains("only")) {
                GL11.glPushMatrix();
                GL11.glTranslatef(x, y, 0f);
                GL11.glRotatef(facing - 90f, 0f, 0f, 1f);
                ship.picture();
                if (!course.out.isEmpty()) {
                    guns(name);
                }
                GL11.glPopMatrix();
                Engines.flames(ship.body.slots(), x, y, facing, Engines.state(speed > 0f ? "full" : "idle"), look.equals("vanilla") ? "vanilla" : "ours",
                        ship.body.kind(), 3f, 1f);
            }
            if (!look.equals("vanilla") && !look.equals("plain")) {
                for (int i = 0; i < fx.glow.pool.capacity; i++) {
                    fx.glow.place(i, x, y, (float) Math.toRadians(facing), 1f);
                }
                effects(fx);
                System.out.printf("%s %.2f s: smokes in %d places. Most in use: %s%n", name, time, ship.places.smoking(), fx);
            }
            if (look.equals("vanilla")) {
                for (float[] p : course.puffs) {
                    float age = time - p[4];
                    if (age >= 0f && age < p[5]) {
                        float wide = p[6] * (1f + 0.25f * age / p[5]), bright = age < p[9] ? age / p[9] : (p[5] - age) / (p[5] - p[9]);
                        Rocks.picture(core.resolve("graphics/fx/smoke32.png"), p[0] + p[2] * age, p[1] + p[3] * age, wide, wide, p[7] + p[8] * age,
                                new Color((int) p[10], (int) p[11], (int) p[12]), (int) (25f * bright) / 255f, false);
                    }
                }
            } else if (!look.equals("plain")) {
                gunEffects(course.gunSmoke, x, y, facing);
                if (!course.out.isEmpty()) {
                    System.out.printf("%s: %d guns out. Most in use: %s%n", name, course.out.size(), course.gunSmoke);
                }
            }
        }

        static void gunEffects(stellarvisuals.GunSmoke fx, float x, float y, float facing) throws Exception {
            for (var spots : List.of(fx.soot, fx.glow)) {
                for (int i = 0; i < spots.pool.capacity; i++) {
                    spots.place(i, x, y, (float) Math.toRadians(facing), 1f);
                }
            }
            drawGuns(fx);
        }

        static void drawGuns(stellarvisuals.GunSmoke fx) throws Exception {
            int smoke = Booms.sheet("smoke"), light = Booms.sheet("light");
            var batch = new stellarvisuals.FxBatch();
            batch.begin(-1e5f, -1e5f, 2e5f, 2e5f, 1f);
            fx.draw(batch, smoke, light);
            batch.end();
        }

        /** GraphicsLib's, a dark and a lighter puff every 0.1 s: WeaponDamageSmoke, drawn by the game's DetailedSmokeParticle. Colours are those of ShipColors. */
        static void oldSmoke(Course course, float cos, float sin, float time) throws Exception {
            Random random = course.random;
            float smokeSize = 0.8f + 0.4f * random.nextFloat();
            int[] c = switch (style(course.ship.name)) { case "LOW_TECH" -> new int[]{25, 12, 2}; case "HIGH_TECH" -> new int[]{10, 16, 25}; default -> new int[]{25, 14, 7}; };
            for (Mount m : course.out) {
                float large = smokeSize * switch (m.size()) { case "SMALL" -> 1f; case "MEDIUM" -> 1.5f; default -> 2.5f; };
                for (int kind = 0; kind < 2; kind++) {
                    double way = 2 * Math.PI * random.nextFloat();
                    float fast = 5f * (float) Math.sqrt(random.nextFloat()), jitter = kind == 0 ? 10f : 30f, lighter = kind == 0 ? 0f : 63f;
                    float[] p = {course.x + m.forward() * cos - m.left() * sin, course.y + m.forward() * sin + m.left() * cos, fast * (float) Math.cos(way), fast * (float) Math.sin(way),
                            time, kind == 0 ? 4f : 3f, (kind == 0 ? 40f : 20f) * large, 360f * random.nextFloat(), 140f * random.nextFloat() - 70f, 0.5f * random.nextFloat(), 0f, 0f, 0f};
                    for (int i = 0; i < 3; i++) {
                        p[10 + i] = Math.max(0f, c[i] + lighter + (random.nextFloat() - 0.5f) * jitter);
                    }
                    course.puffs.add(p);
                }
            }
        }

        /** Time per frame for some ships of this kind that smoke in all places, spread over the view. */
        static void measure(String name, float zoom, int times) throws Exception {
            for (int count : new int[]{1, 15, 30}) {
                var fx = new stellarvisuals.HurtFx(new Random(1), 1f);
                List<Ship> ships = new ArrayList<>();
                for (int i = 0; i < count; i++) {
                    ships.add(new Ship(name, 0.1f, i, false));
                }
                long moved = 0, drawn = 0;
                for (int n = -360; n < times; n++) {
                    long start = System.nanoTime();
                    fx.advance(DT);
                    for (int i = 0; i < count; i++) {
                        ships.get(i).places.advance(DT, false, ((i % 6 + 0.5f) / 6 - 0.5f) * TILE / zoom, ((i / 6 + 0.5f) / 5 - 0.5f) * TILE / zoom, 1f, 0.1f,
                                ships.get(i).armour, 1f, null, fx);
                    }
                    long middle = System.nanoTime();
                    if (n >= 0) {
                        long before = finished();
                        effects(fx);
                        moved += middle - start;
                        drawn += finished() - before;
                    } else if (n >= -60) {
                        effects(fx); // loads the pictures, which must not count
                    }
                }
                System.out.printf("%d x %s: %.3f ms to move, %.3f ms to draw, %s%n", count, name, moved / 1e6 / times, drawn / 1e6 / times, fx);
                measureGuns(ships, zoom, times);
            }
        }

        /** The same ships with all their guns knocked out at once. */
        static void measureGuns(List<Ship> ships, float zoom, int times) throws Exception {
            var fx = new stellarvisuals.GunSmoke(new Random(2), 1f);
            List<Mount> mounts = mounts(ships.get(0).name);
            List<stellarvisuals.GunSmoke.Gun> guns = new ArrayList<>();
            long start = System.nanoTime();
            for (Ship ship : ships) {
                for (Mount m : mounts) {
                    guns.add(new stellarvisuals.GunSmoke.Gun(ship, stellarvisuals.GunSmoke.Size.valueOf(m.size()), m.forward(), m.left(), ship.outline));
                }
            }
            long found = System.nanoTime() - start, moved = 0, drawn = 0;
            for (int n = -360; n < times; n++) {
                start = System.nanoTime();
                fx.advance(DT);
                for (int i = 0; i < guns.size(); i++) {
                    int s = i / mounts.size();
                    fx.advance(guns.get(i), true, false, ((s % 6 + 0.5f) / 6 - 0.5f) * TILE / zoom, ((s / 6 + 0.5f) / 5 - 0.5f) * TILE / zoom, 1f, DT);
                }
                long middle = System.nanoTime();
                if (n >= 0) {
                    long before = finished();
                    drawGuns(fx);
                    moved += middle - start;
                    drawn += finished() - before;
                } else if (n >= -60) {
                    drawGuns(fx);
                }
            }
            System.out.printf("   %d guns out: %.2f ms once to find the way off the hull, %.3f ms to move, %.3f ms to draw, %s%n", guns.size(), found / 1e6,
                    moved / 1e6 / times, drawn / 1e6 / times, fx);
        }

        static void effects(stellarvisuals.HurtFx fx) throws Exception {
            int smoke = Booms.sheet("smoke"), light = Booms.sheet("light");
            var batch = new stellarvisuals.FxBatch();
            batch.begin(-1e5f, -1e5f, 2e5f, 2e5f, 1f);
            fx.draw(batch, smoke, light);
            batch.end();
        }
    }

    /**
     * Shields of ships: shield:hull:seconds:look[:option...]. "film4" instead of the seconds makes the pictures of four seconds, for tools/film.sh.
     *   look    = vanilla (exactly as the game draws it, without our light at hits), ours (SHIELD=file in front of preview.sh takes another shader)
     *   options = a number (pixels per unit), bright (in front of a nebula), black, red or blue or rgb120-255-160-75 (colour of the body),
     *             ring255-200-80 (colour of the edge), arc120, open0.3 (how far it has opened), flux0.9 (of the ship), edge (looks at the edge in
     *             front), bare (no ship), plain (no shield)
     *   what happens = opens (from 0.3 s on), closes (at 1 s), struck (machine gun from 0.3 s, large shell at 2 s, two medium ones at 3.2 s),
     *             rapid (two fast guns at one place, all the time), hit-hellbore (one shot of this gun in front at 0 s), beamed (a high intensity laser from 0.3 s to 2 s), rises (flux from 65%, full after 5 s), overloads (at 1.5 s)
     * MEASURE=300 in front prints the time per frame, for this shield and for 30 small ones that cover the picture twice. TILE=1440 is about a whole screen.
     * Runs ShieldSkin from the jar step by step, so build first.
     */
    static class Shields {
        static final float DT = 1 / 60f;

        /** A shot that hits the shield, in degrees to the left of the bow. */
        record Strike(float time, float left, String weapon) {}

        static List<Strike> strikes(List<String> options) {
            List<Strike> strikes = new ArrayList<>();
            if (options.contains("struck")) {
                Random random = new Random(3);
                for (int i = 0; i < 12; i++) {
                    strikes.add(new Strike(0.3f + 0.1f * i, 42 + 10 * (random.nextFloat() - 0.5f), "lightmg"));
                }
                strikes.add(new Strike(2f, -24, "hellbore"));
                strikes.add(new Strike(3.2f, 12, "heavymauler"));
                strikes.add(new Strike(3.45f, 18, "heavymauler"));
            }
            if (options.contains("overloads")) {
                strikes.add(new Strike(1.5f, -15, "hellbore"));
            }
            for (String option : options) {
                if (option.startsWith("hit-")) strikes.add(new Strike(0f, 0f, option.substring(4)));
            }
            if (options.contains("rapid")) {
                Random random = new Random(5);
                for (int i = 0; i < 60; i++) {
                    strikes.add(new Strike(0.1f + 0.09f * i, 12 + 20 * (random.nextFloat() - 0.5f), "chaingun"));
                    strikes.add(new Strike(0.1f + 0.07f * i, -5 + 24 * (random.nextFloat() - 0.5f), "multineedler"));
                }
            }
            return strikes;
        }

        /** How the game and our plugin see a shield, step by step up to this time. */
        static stellarvisuals.ShieldSkin play(float time, float edge, float radius, float arc, boolean front, float open, float steadyFlux, List<String> options,
                                              boolean ours, stellarvisuals.WeaponFx fx, Color colour) throws Exception {
            var skin = new stellarvisuals.ShieldSkin(0.37f, edge);
            float unfolds = (float) Math.toRadians(arc) * radius / 100f / (front ? 2f : 1f), share = options.contains("opens") ? 0f : open;
            var strikes = strikes(options);
            for (float t = -2f; t < time; t += DT) { // time to come to rest
                boolean on = !(options.contains("opens") && t < 0.3f || options.contains("closes") && t > 1f || options.contains("overloads") && t > 1.5f);
                if (options.contains("opens") && on) {
                    share = Math.min(1f, share + DT / unfolds);
                }
                float flux = options.contains("rises") ? Math.min(1f, 0.65f + 0.07f * t) : options.contains("overloads") ? Math.min(1f, 0.97f + 0.02f * t) : steadyFlux;
                skin.advance(DT, on, share, unfolds, flux, ours && options.contains("overloads") && !on);
                fx.advance(DT);
                if (options.contains("beamed") && t > 0.3f && t < 2f) {
                    float angle = (float) Math.toRadians(-14), damage = 500f;
                    if (Math.floor(t / 0.1f) != Math.floor((t + DT) / 0.1f)) { // the game counts beams ten times a second
                        skin.hit(angle, radius, 0.8f * 0.5f * 0.1f * damage, true);
                    }
                    fx.shield("shield", "beam", radius, (float) Math.PI / 2 + angle, 0.2f * damage, stellarvisuals.ShieldSkin.OTHER_GLOW,
                            colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f);
                }
                for (Strike strike : strikes) {
                    if (strike.time() > t && strike.time() <= t + DT) {
                        var gun = Weapons.gun(strike.weapon(), "ours");
                        float angle = (float) Math.toRadians(strike.left());
                        skin.hit(angle, radius, flux(gun), false);
                        fx.shield("shield", null, radius, (float) Math.PI / 2 + angle, gun.damage(), stellarvisuals.ShieldSkin.OTHER_GLOW,
                                colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f);
                    }
                }
            }
            return skin;
        }

        /** For a shield that lets 0.8 flux through for each point of damage. */
        static float flux(Weapons.Gun gun) {
            return 0.8f * Weapons.flux(gun);
        }

        /** The shots on their way, and the game's glow where they hit. */
        static void shots(float time, float radius, String look, List<String> options) throws Exception {
            for (Strike strike : strikes(options)) {
                var gun = Weapons.gun(strike.weapon(), look);
                float ago = time - strike.time(), angle = (float) Math.toRadians(90 + strike.left()), cos = (float) Math.cos(angle), sin = (float) Math.sin(angle);
                if (ago < 0f && ago > -0.5f) {
                    float away = radius - 600f * ago, wide = gun.damage() > 100 ? 7 : 3;
                    Rocks.picture(core.resolve("graphics/fx/hit_glow.png"), away * cos, away * sin, 7 * wide, 2.2f * wide, 90 + strike.left(), gun.colour(), 0.9f, true);
                    Rocks.picture(core.resolve("graphics/fx/hit_glow.png"), away * cos, away * sin, 5 * wide, wide, 90 + strike.left(), Color.WHITE, 0.9f, true);
                } else if (ago >= 0f) {
                    Weapons.glow(gun, radius * cos, radius * sin, Weapons.glowSize(1.25f * gun.glow(), gun, flux(gun), 0f, 0f), ago);
                }
            }
        }

        static void draw(String name, float time, String look, List<String> options) throws Exception {
            var body = Engines.body(name);
            String json = json("hulls/" + name + ".ship");
            float radius = Float.parseFloat(find(json, "\"shieldRadius\":\\s*([0-9.]+)"));
            float[] middle = Booms.numbers(find(json, "\"shieldCenter\":\\s*\\[([^\\]]*)\\]"));
            String size = Booms.hull(name).size();
            float edge = size.equals("FIGHTER") ? 3f : size.equals("FRIGATE") ? 4f : 5f;
            float arc = arc(name), zoom = TILE / (2.25f * radius), opened = 1f, flux = 0f;
            Color inner = Hurts.style(name).equals("LOW_TECH") ? new Color(255, 125, 125, 75) : new Color(125, 125, 255, 75), ring = Color.WHITE;
            for (String option : options) {
                if (option.equals("red")) inner = new Color(255, 125, 125, 75);
                else if (option.equals("blue")) inner = new Color(125, 125, 255, 75);
                else if (option.startsWith("rgb")) inner = Giants.color(option.substring(3));
                else if (option.startsWith("ring")) ring = Giants.color(option.substring(4));
                else if (option.startsWith("arc")) arc = Float.parseFloat(option.substring(3));
                else if (option.startsWith("flux")) flux = Float.parseFloat(option.substring(4));
                else if (option.matches("open[0-9.]+")) opened = Float.parseFloat(option.substring(4));
                else if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                else if (!List.of("bright", "black", "edge", "bare", "plain", "opens", "closes", "struck", "rapid", "beamed", "rises", "overloads").contains(option) && !option.startsWith("hit-")) throw new IllegalArgumentException("Unknown option " + option);
            }
            if (options.contains("black")) {
                Rocks.view(zoom);
            } else {
                Booms.backdrop(zoom, options.contains("bright"));
            }
            // The bow is up, the middle of the shield in the middle of the picture
            if (options.contains("edge")) {
                GL11.glTranslatef(0f, -radius + 0.25f * TILE / zoom, 0f);
            }
            if (!options.contains("bare")) {
                Rocks.picture(body.sprite(), middle[1] + body.width() / 2 - body.centreX(), -middle[0] + body.height() / 2 - body.centreY(), body.width(), body.height(), 0f, Color.WHITE, 1f, false);
            }
            float up = (float) Math.PI / 2;
            if (options.contains("plain")) {
                return;
            }
            var fx = new stellarvisuals.WeaponFx(new Random(1), Booms.STRENGTH);
            var skin = play(time, edge, radius, arc, isFront(name), opened, flux, options, look.equals("ours"), fx, inner);
            if (look.equals("vanilla")) {
                if (skin.fade() > 0f) {
                    vanilla(0f, 0f, radius, edge, up, arc, skin.opened(), skin.fade(), inner, ring, time, angle -> 0.55f + 0.45f * skin.warmth((float) angle - up));
                }
            } else if (look.equals("ours")) {
                int program = shader("shield", "shield", false), noise = Booms.sheet("shield");
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
                var batch = new stellarvisuals.ShieldBatch();
                if (MEASURE > 0) {
                    for (int count : new int[]{1, 30}) {
                        double sum = 0;
                        for (int frame = -20; frame < MEASURE; frame++) {
                            long start = finished();
                            batch.begin(program, noise, 1f / zoom, Booms.STRENGTH);
                            for (int i = 0; i < count; i++) { // together they cover the picture twice, in a real battle ships keep away from each other
                                float side = TILE / zoom, wide = count == 1 ? radius : 0.12f * side;
                                batch.draw(skin, count == 1 ? 0f : ((i % 6 + 0.5f) / 6 - 0.5f) * side, count == 1 ? 0f : ((i / 6 + 0.5f) / 5 - 0.5f) * side, wide, up, arc, inner, ring, 1f);
                            }
                            batch.end();
                            long end = finished();
                            sum += frame < 0 ? 0 : (end - start) / 1e6;
                        }
                        System.out.printf(java.util.Locale.ROOT, "%s: %.2f ms per frame for %d shield%s%n", name, sum / MEASURE, count, count == 1 ? "" : "s");
                    }
                }
                batch.begin(program, noise, 1f / zoom, Booms.STRENGTH);
                batch.draw(skin, 0f, 0f, radius, up, arc, inner, ring, 1f);
                batch.end();
            } else {
                throw new IllegalArgumentException("Unknown look " + look);
            }
            if (look.equals("ours")) {
                for (int i = 0; i < fx.shields.capacity; i++) {
                    if (skin.isOn()) fx.shields.place(i, 0f, 0f, radius, up, (float) Math.toRadians(arc / 2f));
                    else fx.shields.remove(i);
                }
                Weapons.light(fx);
            }
            shots(time, radius, look, options);
        }

        static boolean isFront(String name) throws Exception {
            return cell("hulls/ship_data.csv", name, "shield type").equals("FRONT");
        }

        static float arc(String name) throws Exception {
            return Float.parseFloat(cell("hulls/ship_data.csv", name, "shield arc"));
        }

        /** The shortest way from one angle to another. */
        static float between(double from, double to) {
            return (float) Math.IEEEremainder(to - from, 2 * Math.PI);
        }

        /**
         * Exactly as combat.systems.G.render draws it.
         *
         * @param edge    width of the edge
         * @param facing  in radians
         * @param arc     of the whole shield, in degrees. The game shows 10 more
         * @param opened  share of the arc
         * @param light   how bright it is at an angle, 0.55 at rest, 1 right after a hit
         */
        static void vanilla(float x, float y, float radius, float edge, float facing, float arc, float opened, float fade, Color inner, Color ring, float time,
                            java.util.function.DoubleUnaryOperator light) throws Exception {
            float visible = (arc + 10f) * opened;
            int steps = Math.max(1, Math.min((int) (Math.toRadians(arc) * radius / 20), (int) (arc / 5))); // the same while it opens
            for (int part = 0; part < 3; part++) {
                boolean body = part < 2;
                Rocks.bind(core.resolve(body ? radius >= 128 ? "graphics/fx/shields256.png" : radius >= 64 ? "graphics/fx/shields128c.png" : "graphics/fx/shields64.png"
                        : "graphics/hud/line8x8.png"));
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, body ? GL11.GL_ONE : GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glBegin(body ? GL11.GL_TRIANGLE_FAN : GL11.GL_QUAD_STRIP);
                if (body) {
                    GL11.glColor4f(inner.getRed() / 255f, inner.getGreen() / 255f, inner.getBlue() / 255f, 0f);
                    GL11.glTexCoord2f(0.5f, 0.5f);
                    GL11.glVertex2f(x, y);
                }
                float turned = 0.3927f * time * (part == 0 ? 1f : -1f), wobble = Math.min(1f, 0.25f + 0.75f * radius / 256f);
                for (int i = 0; i <= steps; i++) {
                    float at = visible * i / steps, side = (float) Math.toRadians(at - visible / 2);
                    float bright = fade * (float) light.applyAsDouble(facing + side) * Math.min(1f, Math.min(at, visible - at) / 10f);
                    float cos = (float) Math.cos(facing + side), sin = (float) Math.sin(facing + side);
                    if (body) {
                        GL11.glColor4f(inner.getRed() / 255f, inner.getGreen() / 255f, inner.getBlue() / 255f, inner.getAlpha() / 255f * bright);
                        GL11.glTexCoord2f(0.5f + (float) Math.cos(side + turned) / 2f, 0.5f + (float) Math.sin(side + turned) / 2f);
                        GL11.glVertex2f(x + 1.07f * radius * cos, y + 1.07f * radius * sin);
                    } else {
                        float outer = radius + wobble * (float) Math.sin(10 * Math.sqrt(62.83 / radius) * time + 10 * Math.toRadians(at));
                        GL11.glColor4f(ring.getRed() / 255f, ring.getGreen() / 255f, ring.getBlue() / 255f, bright);
                        GL11.glTexCoord2f(0f, 0f);
                        GL11.glVertex2f(x + outer * cos, y + outer * sin);
                        GL11.glTexCoord2f(0f, 1f);
                        GL11.glVertex2f(x + (outer - edge) * cos, y + (outer - edge) * sin);
                    }
                }
                GL11.glEnd();
            }
        }
    }

    /**
     * Fleets that jump: jump:scene:seconds:look[:option...]
     *   scene   = transverse (4 s of winding up, then the jump out of a system), point (through a jump point), gate (2 s until it begins),
     *             arrive (in open hyperspace after a transverse jump), arrivepoint (in a system), screen (the player's whole jump with what covers
     *             the screen)
     *   seconds = since the player gave the order, or strip, or film8
     *   look    = vanilla (in our clouds), game (in the game's clouds), ours (JUMP=file in front of preview.sh tries another fragment shader)
     *   options = a number (pixels per unit; the game allows 0.33 to 2), large (a fleet of 26 ships, otherwise 5), huge (30 ships, 5 of them capital
     *             ships), bright1.5 (the setting), nebula and amber (in front of clouds), static (only what covers the screen), inward (screen into a system instead of out of one), seed3 (another rhythm), x2 (campaign sped up),
     *             from4 (films begin after 4 seconds), five (as many fleets at once)
     * MEASURE=300 in front prints the time per frame of ours. TILE=1440 is about a whole screen.
     * The vanilla look follows JumpPoint.render, CampaignFleetMemberView.renderSingle, ActionIndicator.render, GateEntityPlugin.render and
     * CampaignEngine$2.advance, with random numbers of our own. A fleet's circle and its trails are left out.
     */
    static class Jumps {
        static final float DT = 1 / 60f, WIND_UP = 4f, POINT = 75f;
        /** Keeps its copies of the screen. */
        static stellarvisuals.JumpBatch batch;

        record Member(String hull, float x, float y, Color colour) {}

        static final Color HIGH = new Color(100, 165, 255), MID = new Color(255, 145, 75), LOW = new Color(255, 125, 45);

        static List<String> tiles(String arg) {
            String[] part = arg.split(":");
            float from = 0f, fast = 1f;
            for (String option : part) {
                if (option.matches("from[0-9.]+")) from = Float.parseFloat(option.substring(4));
                if (option.matches("x[0-9.]+")) fast = Float.parseFloat(option.substring(1));
            }
            float first = from / fast;
            return moments(arg, switch (part[1]) {
                case "transverse" -> List.of("1", "2.5", "4", "4.7", "5", "5.3", "5.6", "6");
                case "gate" -> List.of("0.5", "2", "2.7", "3", "3.3", "3.6", "4", "4.4");
                case "screen" -> List.of("1.3", "1.5", "1.6", "1.7", "1.8", "1.9", "2.1", "2.4");
                default -> List.of("0.2", "0.5", "0.7", "0.9", "1.1", "1.3", "1.6", "2");
            }, i -> first + i / 30f);
        }

        static List<Member> fleet(List<String> options) {
            List<Member> fleet = new ArrayList<>();
            if (options.contains("large") || options.contains("huge")) {
                int capitals = options.contains("huge") ? 5 : 2, cruisers = options.contains("huge") ? 7 : 4, destroyers = 8, all = options.contains("huge") ? 30 : 26;
                for (int i = 0; i < all; i++) { // from the middle outwards, as on the map
                    double angle = i * 2.39996;
                    float far = 15f * (float) Math.sqrt(i) * (i < capitals + cruisers ? 1.05f : 1f);
                    String hull = i < capitals ? i % 2 == 0 ? "onslaught" : "paragon" : i < capitals + cruisers ? i % 2 == 0 ? "eagle" : "dominator"
                            : i < capitals + cruisers + destroyers ? i % 2 == 0 ? "hammerhead" : "medusa" : i % 2 == 0 ? "wolf" : "lasher";
                    fleet.add(new Member(hull, far * (float) Math.cos(angle), far * (float) Math.sin(angle), colour(hull)));
                }
                return fleet;
            }
            fleet.add(new Member("eagle", 0, 0, colour("eagle")));
            fleet.add(new Member("hammerhead", -26, -8, colour("hammerhead")));
            fleet.add(new Member("medusa", 24, -12, colour("medusa")));
            fleet.add(new Member("wolf", -10, 24, colour("wolf")));
            fleet.add(new Member("lasher", 12, 26, colour("lasher")));
            return fleet;
        }

        static Color colour(String hull) {
            return switch (hull) { case "wolf", "medusa", "paragon" -> HIGH; case "eagle", "hammerhead" -> MID; default -> LOW; };
        }

        static float circle(List<Member> fleet) {
            return Math.min(90f, 22f + 2.2f * fleet.size());
        }

        /** When each ship begins to shake, as in the game's script. The first one at 0. */
        static float[] rhythm(int ships, int seed) {
            Random random = new Random(seed);
            float[] starts = new float[ships];
            float rate = 1f;
            for (int i = 1; i < ships; i++) {
                rate *= 1.1f;
                starts[i] = starts[i - 1] + (0.05f + 0.15f * random.nextFloat()) / rate;
            }
            return starts;
        }

        static void draw(String scene, float time, String look, List<String> options) throws Exception {
            float zoom = 1f, fast = 1f, bright = 1f;
            int seed = 1;
            for (String option : options) {
                if (option.matches("[0-9.]+")) zoom = Float.parseFloat(option);
                else if (option.matches("seed[0-9]+")) seed = Integer.parseInt(option.substring(4));
                else if (option.startsWith("bright")) bright = Float.parseFloat(option.substring(6));
                else if (option.matches("x[0-9.]+")) fast = Float.parseFloat(option.substring(1));
                else if (!List.of("large", "huge", "nebula", "amber", "static", "inward", "five").contains(option) && !option.startsWith("from")) throw new IllegalArgumentException("Unknown option " + option);
            }
            time *= fast;
            List<Member> fleet = fleet(options);
            float[] starts = rhythm(fleet.size(), seed);
            float last = starts[starts.length - 1], left = last + 1f, begins = switch (scene) { case "transverse" -> WIND_UP; case "gate" -> 2f; case "screen" -> 0f; default -> 0.3f; };
            boolean arrives = scene.startsWith("arrive"), hyper = scene.equals("arrive"), whole = scene.equals("screen");
            float turn = left + 0.25f; // the player sees the new place from here on
            float dark = 0f;
            if (whole) {
                dark = time < turn ? Math.max(0f, (time - left) / 0.25f) : Math.max(0f, 1f - (time - turn) / 0.25f);
                hyper = options.contains("inward") != time >= turn;
                if (time >= turn) {
                    arrives = true;
                    begins = turn + 0.25f;
                }
            }
            if (hyper) {
                Clouds.draw("hyper", look.equals("game") ? "vanilla" : "ours", List.of(zoom + "", "at4"));
            } else if (options.contains("nebula") || options.contains("amber")) {
                Clouds.draw(options.contains("amber") ? "amber" : "nebula", look.equals("game") ? "vanilla" : "ours", List.of(zoom + "", "at1"));
            } else {
                Booms.backdrop(zoom, false);
            }
            GL11.glLoadIdentity();
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            boolean ours = look.equals("ours");
            var place = scene.equals("gate") ? stellarvisuals.JumpFx.Place.GATE : scene.endsWith("point") ? stellarvisuals.JumpFx.Place.POINT : stellarvisuals.JumpFx.Place.SPACE;
            if (place == stellarvisuals.JumpFx.Place.POINT) {
                point(time);
            } else if (place == stellarvisuals.JumpFx.Place.GATE) {
                gate(time);
            }

            float[][] places = !options.contains("five") ? new float[][] {{0, 0}} : new float[][] {{0, 0}, {-120, 50}, {250, 120}, {60, -260}, {-120, 270}};
            Object[][] keys = new Object[places.length][fleet.size()];
            for (Object[] some : keys) {
                java.util.Arrays.setAll(some, i -> new Object());
            }
            // What our plugin sees, step by step
            var fx = new stellarvisuals.JumpFx();
            float heading = 60f, circle = circle(fleet);
            float radius = stellarvisuals.JumpFx.radius(place, switch (place) { case SPACE -> reach(fleet); case POINT -> POINT; case GATE -> 120f; });
            for (float t = whole && time >= turn ? turn : 0f; t <= time + 1e-4f; t += DT) {
                fx.begin(DT);
                float want = scene.equals("transverse") && t < begins ? stellarvisuals.JumpFx.WOUND_UP * t / WIND_UP : 1f;
                boolean over = t > (arrives ? begins + last + 1f : begins + left), early = place == stellarvisuals.JumpFx.Place.GATE && t < 0.5f || !whole && arrives && t < 0.05f;
                for (int n = 0; n < places.length && !over && !early; n++) {
                    fx.opening(keys[n], place, places[n][0], places[n][1], radius, want, 1f);
                }
                for (int i = 0; i < fleet.size() && !over; i++) {
                    float since = t - begins - starts[i];
                    if (!arrives && t < begins) continue;
                    for (int n = 0; n < places.length; n++) {
                        var ship = fx.ship(keys[n][i], !arrives, since >= 0f && since < 1f, arrives ? since >= 0f : t < begins + left);
                        if (ship != null) {
                            fill(ship, fleet.get(i), heading);
                            ship.x += ship.toX = places[n][0];
                            ship.y += ship.toY = places[n][1];
                        }
                    }
                }
                fx.finish();
            }
            Path beyond = core.resolve("graphics/backgrounds/" + (hyper ? "background4" : "hyperspace_bg_cool") + ".jpg");
            float half = TILE / 2f / zoom;
            if (batch == null) {
                batch = new stellarvisuals.JumpBatch(shader("jump", "jump", false));
            }
            if (ours) {
                batch.begin(Math.min(1f, bright) * (1f - dark), Math.max(1f, bright));
                batch.drawOpenings(fx, sky(beyond));
                batch.copyBelowShips(fx);
                batch.end();
            }
            if (scene.equals("transverse")) {
                pings(time, circle);
            }
            for (int i = 0; i < fleet.size(); i++) {
                float since = time - begins - starts[i];
                boolean present = arrives ? since >= 0f : time < begins + left;
                if (present) {
                    float shake = since < 0f || since >= 1f ? 0f : arrives ? 1f - since : since;
                    for (float[] at : places) {
                        GL11.glLoadIdentity();
                        GL11.glTranslatef(at[0], at[1], 0f);
                        ship(fleet.get(i), heading, shake, new Random((long) (time * 60) * 991 + i));
                    }
                    GL11.glLoadIdentity();
                }
            }
            if (ours && MEASURE > 0) {
                var other = sky(beyond);
                long start = 0;
                for (int i = -20; i < MEASURE; i++) {
                    if (i == 0) {
                        start = finished();
                    }
                    batch.begin(1f, 1f);
                    if (whole) {
                        batch.drawScreen(0.5f, 0.5f, 0.1f, 0.4f, 0f, other, false);
                    } else {
                        batch.drawOpenings(fx, other);
                        batch.copyBelowShips(fx);
                        batch.drawShips(fx);
                    }
                    batch.end();
                }
                System.out.printf("%s: %.2f ms per frame, %d openings, %d ships%n", scene, (finished() - start) / 1e6 / MEASURE, fx.openings.size(), fx.ships.size());
            }
            if (ours) {
                batch.begin(Math.min(1f, bright) * (1f - dark), Math.max(1f, bright));
                batch.drawShips(fx);
                batch.end();
            }
            if (whole) {
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                GL11.glColor4f(0f, 0f, 0f, options.contains("static") ? 1f : dark);
                Rocks.corners(-half, -half, half, half, 0, 0, 1, 1);
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                float since = time - left, at = -1f;
                var passage = new stellarvisuals.JumpFx.Passage();
                for (float t = left - 0.1f; t <= time + 1e-4f; t += DT) {
                    at = passage.follow(true, t >= turn, t < left ? 1f : t < turn ? 1f - Math.min(1f, (t - left) / 0.25f) : Math.min(1f, (t - turn) / 0.25f), DT);
                }
                if (since >= 0f && since < 0.75f) {
                    if (ours && at >= 0f) {
                        batch.begin(1f, 1f);
                        batch.drawScreen(0.5f, 0.5f, (circle + 30f) / (2 * half), at, seed / 7f % 1f,
                                sky(core.resolve("graphics/backgrounds/" + (!options.contains("inward") ? "hyperspace_bg_cool" : time > turn + DT ? "background4" : "background3") + ".jpg")), options.contains("inward"));
                        batch.end();
                    } else if (!ours) {
                        noise(since < 0.5f ? since / 0.5f : 1f - (since - 0.5f) / 0.25f, half, new Random((long) (time * 60)));
                    }
                }
            }
            GL11.glColor4f(1f, 1f, 1f, 1f);
        }

        static void fill(stellarvisuals.JumpFx.Ship ship, Member member, float heading) throws Exception {
            var hull = Booms.hull(member.hull);
            float scale = scale(hull.size());
            ship.x = member.x;
            ship.y = member.y;
            ship.half = hull.height() * scale / 2f;
            ship.wide = hull.width() * scale / 2f;
            ship.heading = heading;
            ship.red = member.colour.getRed() / 255f;
            ship.green = member.colour.getGreen() / 255f;
            ship.blue = member.colour.getBlue() / 255f;
            ship.light = 1f;
        }

        static float scale(String size) {
            return switch (size) { case "FRIGATE" -> 0.11f; case "DESTROYER" -> 0.09f; case "CRUISER" -> 0.08f; default -> 0.07f; };
        }

        static float reach(List<Member> fleet) {
            return (float) fleet.stream().mapToDouble(m -> Math.hypot(m.x, m.y)).max().orElse(0);
        }

        static stellarvisuals.JumpBatch.Sky sky(Path picture) throws Exception {
            return new stellarvisuals.JumpBatch.Sky(Rocks.bind(picture), 1f, 1f);
        }

        /** Its picture gives way to seven shaking copies in the colour of its jump. */
        static void ship(Member member, float heading, float shake, Random random) throws Exception {
            var hull = Booms.hull(member.hull);
            float w = hull.width() * scale(hull.size()), h = hull.height() * scale(hull.size()), solid = (1f - shake) * (1f - shake);
            Rocks.picture(hull.sprite(), member.x, member.y, w, h, heading - 90, Color.WHITE, solid, false);
            for (int i = 0; i < 7 && shake > 0f; i++) {
                float range = 15f * shake;
                Rocks.picture(hull.sprite(), member.x + range * (random.nextFloat() - 0.5f), member.y + range * (random.nextFloat() - 0.5f), w, h, heading - 90,
                        member.colour, (1f - solid) * 200f / 255f, true);
            }
        }

        /** Six rings that shrink towards the fleet. */
        static void pings(float time, float circle) {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            for (int i = 0; i < 6; i++) {
                float t = time - 0.5f * i;
                if (t < 0f || t >= 1f) continue;
                float radius = circle + 100f * (1f - t) * (1f - t), alpha = Math.min(1f, Math.min(t, 1f - t) / 0.25f) * 0.7f;
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                GL11.glBegin(GL11.GL_QUAD_STRIP);
                for (int k = 0; k <= 90; k++) {
                    double a = 2 * Math.PI * k / 90;
                    GL11.glColor4f(0.35f, 0.75f, 0.85f, 0f);
                    GL11.glVertex2f((radius - 3.5f) * (float) Math.cos(a), (radius - 3.5f) * (float) Math.sin(a));
                    GL11.glColor4f(0.35f, 0.75f, 0.85f, alpha);
                    GL11.glVertex2f(radius * (float) Math.cos(a), radius * (float) Math.sin(a));
                }
                GL11.glEnd();
            }
            GL11.glEnable(GL11.GL_TEXTURE_2D);
        }

        /** One of the game's own rings with random numbers that are the same in every picture. */
        static com.fs.starfarer.campaign.JumpPoint.RingData ring(Random random, float turns, float days) throws Exception {
            var ring = new com.fs.starfarer.campaign.JumpPoint.RingData(turns);
            ring.angle = 360f * random.nextFloat();
            set(ring, "elapsedDays", 1000f * random.nextFloat());
            set(ring, "speed", (200f + 100f * random.nextFloat()) * Math.signum(random.nextFloat() - 0.5f));
            set(ring, "rotSpeed", (100f + 100f * random.nextFloat()) * Math.signum(random.nextFloat() - 0.5f));
            ring.advance(days);
            return ring;
        }

        static void set(Object object, String field, float value) throws Exception {
            var f = object.getClass().getDeclaredField(field);
            f.setAccessible(true);
            f.setFloat(object, value);
        }

        /** An open jump point. */
        static void point(float time) throws Exception {
            Random random = new Random(5);
            float days = time / 10f, size = POINT * 2f * 1.55f;
            Rocks.bind(core.resolve("graphics/backgrounds/wormhole_dest_hyper.jpg"));
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1f, 1f, 1f, 1f);
            GL11.glBegin(GL11.GL_TRIANGLE_FAN);
            for (int k = 0; k < 60; k++) {
                float x = (float) Math.cos(k * Math.PI / 30), y = (float) Math.sin(k * Math.PI / 30), r = 0.66f * POINT;
                GL11.glTexCoord2f(0.5f + x * r / 256f, 0.5f + y * r / 256f);
                GL11.glVertex2f(x * r, y * r);
            }
            GL11.glEnd();
            for (int i = 0; i < 6; i++) {
                float wide = 2.3f * size * 0.8f * (1f + 0.1f * (float) Math.sin(i * 2.1f + time));
                Rocks.picture(core.resolve("graphics/fx/wormhole_corona.png"), 0, 0, wide, wide, i * 67f + (i % 2 == 0 ? 6f : -6f) * time, Color.WHITE, 1f, true);
            }
            float step = 0.28320312f * 2.3f * size / 75f, wide = size;
            for (int i = 0; i < 25; i++) {
                var ring = ring(random, 1f, days);
                Rocks.picture(core.resolve("graphics/fx/wormhole_ring_bright" + (i % 2 == 0 ? 2 : 3) + ".png"), ring.xOff, ring.yOff, wide * ring.xScale * 0.61f, wide * ring.yScale * 0.61f,
                        ring.angle, Color.WHITE, 1f, true);
                wide -= step;
                step *= 0.995f;
            }
        }

        /** An active gate in use. */
        static void gate(float time) throws Exception {
            float used = Math.min(1f, time), scale = 192f / 256f, size = 256f * scale;
            Path folder = core.resolve("graphics/stations");
            Rocks.picture(folder.resolve("gate_starfield.png"), 1.5f, 0, size, size, 0, Color.WHITE, used, false);
            Rocks.picture(folder.resolve("gate.png"), 0, 0, 192, 192, 0, Color.WHITE, 1f, false);
            Rocks.picture(folder.resolve("gate_glow_ring_active.png"), 0, 0, size, size, 0, Color.WHITE, 0.87f, true);
            Rocks.picture(folder.resolve("gate_rays_glow.png"), 1.5f, 0, size, size, 0, Color.WHITE, used, true);
            Rocks.picture(folder.resolve("gate_glow_concentric.png"), 1.5f, 0, size, size, 0, Color.WHITE, used, true);
            Rocks.picture(folder.resolve("gate_whirl_glow.png"), 1.5f, 0, size, size, -time * 15f, Color.WHITE, used, true);
            Rocks.picture(folder.resolve("gate_whirl_glow2.png"), 1.5f, 0, size, size, -time * 20f, Color.WHITE, 0.5f * used, true);
        }

        /** The static over the whole screen. */
        static void noise(float brightness, float half, Random random) throws Exception {
            Rocks.bind(core.resolve("graphics/fx/noise.png"));
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL11.glColor4f(40 / 255f, 152 / 255f, 176 / 255f, Math.min(1f, 1.5f * brightness * (0.5f + 0.5f * random.nextFloat())));
            float u = random.nextFloat(), v = random.nextFloat(), many = TILE / 256f;
            Rocks.corners(-half, -half, half, half, u, v, u + many, v + many);
        }
    }
}
