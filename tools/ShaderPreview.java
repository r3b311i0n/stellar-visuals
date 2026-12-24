import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;

/**
 * Compiles the star shaders and draws them off-screen, without starting the game. Run through tools/preview.sh.
 * Arguments: output.png, then one per tile: effect:star:time[:zoom]
 *   effect = corona, neutron, blackhole, gargantua     star = yellow, white, blue, orange, red, brown, neutron, blackhole     zoom = visible half-width in star radii
 * The disc and halo only approximate how the game draws a star; the effects themselves are the real shaders.
 */
public class ShaderPreview {
    static final int TILE = 480;

    record Star(String surface, Color tint, Color atmosphere) {}

    static Star star(Path mod, Path core, String name) throws Exception {
        String type = switch (name) {
            case "blue", "orange", "red" -> "star_" + name + "_giant";
            case "brown" -> "star_browndwarf";
            case "blackhole" -> "black_hole";
            default -> "star_" + name;
        };
        String surface = name.equals("blackhole") ? null : name.equals("neutron") ? "white" : name;
        return new Star(surface, colour(mod, core, type, "starCoronaColor"), colour(mod, core, type, "atmosphereColor"));
    }

    /** A colour from planets.json: ours if we override it, otherwise vanilla's. */
    static Color colour(Path mod, Path core, String type, String key) throws Exception {
        for (Path root : List.of(mod, core)) {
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
        List<String> tiles = new ArrayList<>(List.of(args).subList(1, args.length));
        int cols = Math.min(4, tiles.size());
        int rows = (tiles.size() + cols - 1) / cols;
        Path mod = Path.of(System.getProperty("mod"));
        Path core = Path.of(System.getProperty("core"));

        Pbuffer buffer = new Pbuffer(TILE, TILE, new PixelFormat(8, 0, 0), null);
        buffer.makeCurrent();
        System.out.println("GL " + GL11.glGetString(GL11.GL_VERSION) + " / " + GL11.glGetString(GL11.GL_RENDERER));

        String vert = Files.readString(mod.resolve("data/shaders/svfx_star.vert"));
        String common = Files.readString(mod.resolve("data/shaders/svfx_common.frag"));
        int disc = program(vert, """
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
        int band = program(vert, """
                #version 120
                varying vec2 pos;
                uniform vec4 colour;
                void main() {
                    float h = length(pos) - 1.0;
                    gl_FragColor = vec4(colour.rgb, colour.a * 0.82 * (h < 0.0 ? exp(h / 0.040) : exp(-h / 0.025)));
                }""", "band");
        int halo = texture(core.resolve("graphics/fx/star_halo.png"));

        BufferedImage sheet = new BufferedImage(cols * TILE, rows * TILE, BufferedImage.TYPE_INT_RGB);
        for (int i = 0; i < tiles.size(); i++) {
            String[] t = tiles.get(i).split(":");
            Star star = star(mod, core, t[1]);
            float time = Float.parseFloat(t[2]);
            float zoom = t.length > 3 ? Float.parseFloat(t[3]) : 3.2f;
            int effect = program(vert, common + "\n" + Files.readString(mod.resolve("data/shaders/svfx_" + t[0] + ".frag")), t[0]);
            float back = extent(mod, t[0], false);
            float front = extent(mod, t[0], true);

            GL11.glViewport(0, 0, TILE, TILE);
            GL11.glClearColor(0.012f, 0.014f, 0.024f, 1f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
            GL11.glMatrixMode(GL11.GL_PROJECTION);
            GL11.glLoadIdentity();
            GL11.glOrtho(-zoom, zoom, -zoom, zoom, -1, 1);
            GL11.glMatrixMode(GL11.GL_MODELVIEW);
            GL11.glLoadIdentity();
            GL11.glEnable(GL11.GL_BLEND);

            // The game's own static halo
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, halo);
            Color c = star.tint();
            GL11.glColor4ub((byte) c.getRed(), (byte) c.getGreen(), (byte) c.getBlue(), (byte) c.getAlpha());
            quad(5.12f, 0f, 1f);

            effect(effect, star, time, back, false);
            if (star.surface() != null) {
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture(mod.resolve("graphics/svfx/stars/svfx_star_" + star.surface() + ".jpg")));
                GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ZERO);
                GL20.glUseProgram(disc);
                GL20.glUniform1f(GL20.glGetUniformLocation(disc, "time"), time);
                quad(1f, -1f, 1f);
                GL20.glUseProgram(0);
            } else {
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ZERO);
                GL11.glColor4f(0f, 0f, 0f, 1f);
                GL11.glBegin(GL11.GL_TRIANGLE_FAN);
                for (int n = 0; n < 90; n++) {
                    GL11.glVertex2d(Math.cos(n * Math.PI / 45), Math.sin(n * Math.PI / 45));
                }
                GL11.glEnd();
            }
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            GL20.glUseProgram(band);
            Color a = star.atmosphere();
            GL20.glUniform4f(GL20.glGetUniformLocation(band, "colour"),
                    a.getRed() / 255f, a.getGreen() / 255f, a.getBlue() / 255f, a.getAlpha() / 255f);
            quad(1.4f, -1.4f, 1.4f);
            effect(effect, star, time, front, true);

            int err = GL11.glGetError();
            if (err != 0) throw new IllegalStateException("GL error " + err + " in " + tiles.get(i));
            read(sheet, (i % cols) * TILE, (i / cols) * TILE);
        }
        ImageIO.write(sheet, "png", new File(args[0]));
        System.out.println("Wrote " + args[0]);
        buffer.destroy();
    }

    /** Reads the extent constants from StarRenderer, so preview and game can't drift apart. */
    static float extent(Path mod, String effect, boolean front) throws Exception {
        String name = switch (effect) {
            case "corona" -> front ? "RIM_EXTENT" : "CORONA_EXTENT";
            case "neutron" -> "NEUTRON_EXTENT";
            case "blackhole", "gargantua" -> "BLACK_HOLE_EXTENT";
            default -> throw new IllegalArgumentException("Unknown effect " + effect);
        };
        String src = Files.readString(mod.resolve("src/stellarvisuals/StarRenderer.java"));
        var m = java.util.regex.Pattern.compile(name + " = ([0-9.]+)f").matcher(src);
        if (!m.find()) throw new IllegalStateException(name + " not found in StarRenderer.java");
        return Float.parseFloat(m.group(1));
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
        BufferedImage img = ImageIO.read(file.toFile());
        int w = img.getWidth(), h = img.getHeight();
        int[] argb = img.getRGB(0, 0, w, h, null, 0, w);
        ByteBuffer data = BufferUtils.createByteBuffer(w * h * 4);
        for (int y = h - 1; y >= 0; y--) {
            for (int x = 0; x < w; x++) {
                int p = argb[y * w + x];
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
        for (int y = 0; y < TILE; y++) {
            for (int x = 0; x < TILE; x++) {
                int i = (y * TILE + x) * 4;
                sheet.setRGB(left + x, top + TILE - 1 - y,
                        (px.get(i) & 255) << 16 | (px.get(i + 1) & 255) << 8 | (px.get(i + 2) & 255));
            }
        }
    }
}
