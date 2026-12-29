package stellarvisuals;

import java.awt.Color;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import org.lazywizard.lazylib.JSONUtils.CommonDataJSONObject;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;
import org.lwjgl.util.vector.Vector2f;

/** Lets StarRenderer bend a sky of random dots around stars that only pretend to be some. Run it with check_holes.py, which also names the folder of the mod. */
public class HoleTest {

    private static final int SIZE = 512;
    private static final float RADIUS = 10f; // a unit is a pixel, so the bending ends 120 pixels from the middle
    private static final CampaignEngineLayers SKY = CampaignEngineLayers.TERRAIN_1;

    private interface Answer {
        Object to(String method, Object[] arguments);
    }

    private static final Map<String, Object> options = new HashMap<>();
    private static List<PlanetAPI> planets = List.of();
    private static boolean hyperspace = false;
    private static float alpha = 1f;
    private static int good = 0, bad = 0;

    public static void main(String[] args) throws Exception {
        PlanetSpecAPI hole = spec("black_hole", new Color(255, 170, 255, 30)), yellow = spec("star_yellow", new Color(255, 255, 150, 60));
        LocationAPI here = pretend(LocationAPI.class, (n, a) -> switch (n) {
            case "getPlanets" -> planets;
            case "isHyperspace" -> hyperspace;
            default -> missing(n);
        });
        Global.setSettings(pretend(SettingsAPI.class, (n, a) -> switch (n) {
            case "getAllPlanetSpecs" -> List.of(hole, yellow);
            case "loadText" -> text(Path.of(System.getProperty("mod"), (String) a[0]));
            case "getCurrentState" -> GameState.CAMPAIGN;
            default -> null;
        }));
        Global.setSector(pretend(SectorAPI.class, (n, a) -> switch (n) {
            case "getCurrentLocation" -> here;
            case "getStarSystems" -> List.of();
            case "getSeedString" -> "MN-1";
            default -> missing(n);
        }));
        ViewportAPI viewport = pretend(ViewportAPI.class, (n, a) -> switch (n) {
            case "getAlphaMult" -> alpha;
            case "isNearViewport" -> Math.abs(((Vector2f) a[0]).x) < SIZE / 2f + (float) a[1] && Math.abs(((Vector2f) a[0]).y) < SIZE / 2f + (float) a[1];
            default -> missing(n);
        });
        // What the player has set, and that shaders are allowed
        CommonDataJSONObject ours = new CommonDataJSONObject("ours"), theirs = new CommonDataJSONObject("theirs");
        theirs.put("enableShaders", true);
        lunalib.backend.ui.settings.LunaSettingsLoader.INSTANCE.setHasLoaded(true);
        lunalib.backend.ui.settings.LunaSettingsLoader.setSettings(new HashMap<>(Map.of("stellar_visuals", ours, "shaderLib", theirs)));
        ours.put("svfx_blackHoleStyle", "Mixed");
        Field allowed = org.dark.shaders.util.ShaderLib.class.getDeclaredField("shadersAllowed");
        allowed.setAccessible(true);
        Field wanted = org.dark.shaders.util.GraphicsLibSettings.class.getDeclaredField("enableShaders");
        wanted.setAccessible(true);
        wanted.set(null, true);

        Pbuffer buffer = new Pbuffer(SIZE, SIZE, new PixelFormat(8, 0, 0), null);
        buffer.makeCurrent();
        allowed.set(null, true);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        GL11.glOrtho(-SIZE / 2f, SIZE / 2f, -SIZE / 2f, SIZE / 2f, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);

        StarRenderer renderer = new StarRenderer();
        check(renderer.getActiveLayers().contains(SKY), "it isn't called while only the sky is there");
        PlanetAPI middle = star("a", hole, 0, 0), side = star("b", hole, 150, 0);

        planets = List.of(middle);
        ours.put("svfx_starsEnabled", true);
        ours.put("svfx_lensing", true);
        float[] reach = draw(renderer, viewport, 0, 0);
        check(reach[0] > 1000, "a black hole doesn't bend the sky, " + reach[0] + " pixels changed");
        check(reach[1] > 60 && reach[1] <= 121, "the sky changes up to " + reach[1] + " pixels from the hole instead of 120");
        planets = List.of(middle, side);
        check(draw(renderer, viewport, 0, 0)[1] > 200, "the second hole doesn't bend the sky");
        planets = List.of(star("c", hole, 5000, 0));
        none(renderer, viewport, "a hole far outside of the view");
        planets = List.of(star("d", yellow, 0, 0));
        none(renderer, viewport, "a yellow star");
        planets = List.of(star("e", spec("black_hole", new Color(90, 200, 90, 255)), 0, 0));
        none(renderer, viewport, "a black hole with the look of another mod");
        planets = List.of(middle);
        alpha = 0f;
        none(renderer, viewport, "a map that isn't there yet");
        alpha = 1f;
        hyperspace = true;
        none(renderer, viewport, "a hole in hyperspace");
        hyperspace = false;
        ours.put("svfx_lensing", false);
        none(renderer, viewport, "the setting switched off");
        ours.put("svfx_lensing", true);
        ours.put("svfx_starsEnabled", false);
        none(renderer, viewport, "animated stars switched off");
        ours.put("svfx_starsEnabled", true);
        allowed.set(null, false);
        none(renderer, viewport, "no shaders");
        allowed.set(null, true);
        ours.remove("svfx_lensing");
        check(draw(renderer, viewport, 0, 0)[0] > 1000, "a missing setting doesn't count as on");

        // An error must not reach the game, and ends only this effect
        planets = List.of(pretend(PlanetAPI.class, (n, a) -> n.equals("getSpec") ? hole : n.equals("isStar") ? (Object) true : n.equals("getId") ? "f" : missing(n)));
        none(renderer, viewport, "a star that throws errors");
        planets = List.of(middle);
        none(renderer, viewport, "the time after an error");
        check(draw(new StarRenderer(), viewport, 0, 0)[0] > 1000, "after loading a game again it is still off");
        buffer.destroy();
        System.out.println("> " + good + " right, " + bad + " wrong");
    }

    private static void none(StarRenderer renderer, ViewportAPI viewport, String when) {
        float changed = draw(renderer, viewport, 0, 0)[0];
        check(changed == 0, changed + " pixels of the sky change with " + when);
    }

    /** @return how many pixels change, and how far from this place */
    private static float[] draw(StarRenderer renderer, ViewportAPI viewport, float x, float y) {
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        Random random = new Random(4);
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = -SIZE / 2; i < SIZE / 2; i += 8) {
            for (int k = -SIZE / 2; k < SIZE / 2; k += 8) {
                GL11.glColor3f(random.nextFloat(), random.nextFloat(), random.nextFloat());
                GL11.glVertex2f(i, k);
                GL11.glVertex2f(i + 8, k);
                GL11.glVertex2f(i + 8, k + 8);
                GL11.glVertex2f(i, k + 8);
            }
        }
        GL11.glEnd();
        byte[] before = pixels();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glColor4f(0.25f, 0.5f, 0.75f, 1f);
        int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        renderer.render(SKY, viewport);
        check(GL11.glGetError() == 0, "OpenGL reports an error");
        check(GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) == 0 && GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) == texture && !GL11.glIsEnabled(GL11.GL_BLEND)
                && GL11.glGetInteger(GL11.GL_BLEND_DST) == GL11.GL_ONE, "it leaves OpenGL changed");
        byte[] after = pixels();
        float count = 0, far = 0;
        for (int i = 0; i < SIZE * SIZE; i++) {
            if (before[3 * i] != after[3 * i] || before[3 * i + 1] != after[3 * i + 1] || before[3 * i + 2] != after[3 * i + 2]) {
                count++;
                far = Math.max(far, (float) Math.hypot(i % SIZE + 0.5f - SIZE / 2f - x, i / SIZE + 0.5f - SIZE / 2f - y));
            }
        }
        return new float[] {count, far};
    }

    private static byte[] pixels() {
        ByteBuffer pixels = BufferUtils.createByteBuffer(SIZE * SIZE * 3);
        GL11.glReadPixels(0, 0, SIZE, SIZE, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, pixels);
        byte[] all = new byte[SIZE * SIZE * 3];
        pixels.get(all);
        return all;
    }

    private static PlanetAPI star(String id, PlanetSpecAPI spec, float x, float y) {
        Vector2f place = new Vector2f(x, y);
        return pretend(PlanetAPI.class, (n, a) -> switch (n) {
            case "getId" -> id;
            case "getSpec" -> spec;
            case "isStar" -> true;
            case "getLocation" -> place;
            case "getRadius" -> RADIUS;
            default -> missing(n);
        });
    }

    private static PlanetSpecAPI spec(String type, Color corona) {
        return pretend(PlanetSpecAPI.class, (n, a) -> switch (n) {
            case "getPlanetType" -> type;
            case "getCoronaColor" -> corona;
            case "getPlanetColor", "getAtmosphereColor" -> Color.WHITE;
            case "getTexture", "getCloudTexture", "getCoronaTexture", "getGlowTexture" -> "graphics/" + n + ".png";
            default -> missing(n);
        });
    }

    private static String text(Path file) {
        try {
            return Files.readString(file);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void check(boolean right, String otherwise) {
        if (right) {
            good++;
        } else {
            bad++;
            System.out.println("> WRONG: " + otherwise);
        }
    }

    private static <T> T pretend(Class<T> type, Answer answer) {
        return type.cast(Proxy.newProxyInstance(HoleTest.class.getClassLoader(), new Class<?>[] {type}, (proxy, method, arguments) -> switch (method.getName()) {
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == arguments[0];
            case "toString" -> type.getSimpleName();
            default -> answer.to(method.getName(), arguments);
        }));
    }

    private static Object missing(String method) {
        throw new IllegalStateException("The test doesn't know " + method);
    }
}
