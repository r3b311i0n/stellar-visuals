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

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.terrain.StarCoronaTerrainPlugin;
import org.lazywizard.lazylib.JSONUtils.CommonDataJSONObject;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;
import org.lwjgl.util.vector.Vector2f;

/** Lets FlareRenderer replace the game's corona around neutron stars that only pretend to be some. Run it with check_haze.py. */
public class HazeTest {

    private static final int SIZE = 512;
    private static final float RADIUS = 50f, END = 200f, WIDTH = 512f; // a unit is a pixel

    private interface Answer {
        Object to(String method, Object[] arguments);
    }

    /** Another mod's own kind of corona. */
    private static class Other extends StarCoronaTerrainPlugin {}

    private static final Color BLUE = new Color(170, 190, 255, 60);
    private static StarCoronaTerrainPlugin corona;
    private static float width = WIDTH, alpha = 1f;
    private static boolean fails = false;
    private static int good = 0, bad = 0;

    public static void main(String[] args) throws Exception {
        PlanetSpecAPI neutron = spec("star_neutron", BLUE), yellow = spec("star_yellow", new Color(255, 255, 150, 60)), hole = spec("black_hole", new Color(255, 170, 255, 30));
        CampaignTerrainAPI terrain = pretend(CampaignTerrainAPI.class, (n, a) -> n.equals("getPlugin") ? corona : missing(n));
        LocationAPI here = pretend(LocationAPI.class, (n, a) -> switch (n) {
            case "getTerrainCopy" -> List.of(terrain);
            case "isHyperspace" -> false;
            case "getName" -> "Test";
            default -> missing(n);
        });
        Global.setSettings(pretend(SettingsAPI.class, (n, a) -> switch (n) {
            case "getAllPlanetSpecs" -> List.of(neutron, yellow, hole);
            case "loadText" -> text(Path.of(System.getProperty("mod"), (String) a[0]));
            case "getSpriteName" -> "graphics/planets/aurorae.png";
            case "getCurrentState" -> GameState.CAMPAIGN;
            case "getFloat" -> 1f;
            case "getInt" -> 1;
            case "getBoolean" -> false;
            case "getColor" -> Color.WHITE;
            default -> null;
        }));
        Global.setSector(pretend(SectorAPI.class, (n, a) -> n.equals("getCurrentLocation") ? here : missing(n)));
        ViewportAPI viewport = pretend(ViewportAPI.class, (n, a) -> switch (n) {
            case "getAlphaMult" -> {
                if (fails) throw new IllegalStateException("on purpose");
                yield alpha;
            }
            case "getViewMult" -> 1f;
            case "isNearViewport" -> Math.abs(((Vector2f) a[0]).x) < SIZE / 2f + (float) a[1];
            default -> missing(n);
        });
        CommonDataJSONObject ours = new CommonDataJSONObject("ours"), theirs = new CommonDataJSONObject("theirs");
        theirs.put("enableShaders", true);
        lunalib.backend.ui.settings.LunaSettingsLoader.INSTANCE.setHasLoaded(true);
        lunalib.backend.ui.settings.LunaSettingsLoader.setSettings(new HashMap<>(Map.of("stellar_visuals", ours, "shaderLib", theirs)));
        ours.put("svfx_flareStrength", 1.0);
        ours.put("svfx_starsEnabled", true);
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

        FlareRenderer renderer = new FlareRenderer();
        corona = corona(new StarCoronaTerrainPlugin(), star("a", neutron, 0), 0f);
        check(corona.getAuroraOuterRadius() == END, "the game's corona ends at " + corona.getAuroraOuterRadius());
        float[] light = frame(renderer, viewport, true, "a neutron star");
        // As the harm: strongest at the surface, then evenly down to nothing where the corona ends
        for (int r = (int) RADIUS + 5; r < END; r += 10) {
            float harm = (END - r) / (END - RADIUS), here_ = light[r] / light[(int) RADIUS + 2];
            check(Math.abs(here_ - harm) < 0.12f, "at " + r + " the haze has " + here_ + " of its light, the harm " + harm);
        }
        check(light[(int) RADIUS + 2] > 20, "the haze is hard to see: " + light[(int) RADIUS + 2] + " of 255");
        check(light[(int) RADIUS - 3] == 0, "the haze covers the star");
        for (int r = (int) END + 2; r < SIZE / 2; r++) {
            check(light[r] == 0, "there is light beyond the corona, at " + r);
        }
        ours.put("svfx_starsEnabled", false);
        frame(renderer, viewport, true, "animated stars switched off");
        ours.put("svfx_starsEnabled", true);
        ours.remove("svfx_flareStrength");
        frame(renderer, viewport, true, "a missing setting");
        ours.put("svfx_flareStrength", 0.3);
        check(frame(renderer, viewport, true, "the weakest setting")[(int) RADIUS + 2] > 6, "the weakest haze can't be seen");

        // Whenever there is no haze, the game's rays have to be there
        ours.put("svfx_flareStrength", 0.2);
        frame(renderer, viewport, false, "a weaker setting");
        ours.put("svfx_flareStrength", 1.0);
        allowed.set(null, false);
        frame(renderer, viewport, false, "no shaders");
        allowed.set(null, true);
        corona = corona(new StarCoronaTerrainPlugin(), star("b", neutron, 0), 0.5f);
        frame(renderer, viewport, false, "a neutron star with flares");
        corona = corona(new StarCoronaTerrainPlugin(), star("c", spec("star_neutron", new Color(90, 200, 90, 60)), 0), 0f);
        frame(renderer, viewport, false, "a neutron star with the look of another mod");
        corona = corona(new Other(), star("d", neutron, 0), 0f);
        frame(renderer, viewport, false, "another mod's kind of corona");

        // Nothing changes for all others: normal stars get their own corona, which reaches in to the star's edge, black holes and unknown stars keep the game's
        corona = corona(new StarCoronaTerrainPlugin(), star("f", yellow, 0), 0f);
        float[] rays = frame(renderer, viewport, true, "a yellow star");
        check(rays[(int) RADIUS + 2] < light[(int) RADIUS + 2] / 2, "a yellow star has the haze of a neutron star");
        corona = corona(new StarCoronaTerrainPlugin(), star("g", hole, 0), 0f);
        frame(renderer, viewport, false, "a black hole");
        corona = corona(new StarCoronaTerrainPlugin(), star("h", spec("star_of_a_mod", BLUE), 0), 0f);
        frame(renderer, viewport, false, "a star of another mod");

        corona = corona(new StarCoronaTerrainPlugin(), star("e", neutron, 0), 0f);
        fails = true;
        renderer.render(CampaignEngineLayers.TERRAIN_1, viewport);
        renderer.render(CampaignEngineLayers.TERRAIN_7, viewport);
        check(width == WIDTH, "after an error the game's rays stay hidden");
        fails = false;
        frame(renderer, viewport, false, "the time after an error");
        frame(new FlareRenderer(), viewport, true, "a game that is loaded again");
        buffer.destroy();
        System.out.println("> " + good + " right, " + bad + " wrong");
    }

    /** One frame. @return the average light at each distance from the middle, 0 to 255 */
    private static float[] frame(FlareRenderer renderer, ViewportAPI viewport, boolean replaced, String when) {
        GL11.glClearColor(0, 0, 0, 1);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        renderer.advance(0.016f);
        renderer.render(CampaignEngineLayers.TERRAIN_1, viewport);
        check((width == WIDTH) != replaced, "the game's rays are " + (replaced ? "not " : "") + "hidden with " + when);
        renderer.render(CampaignEngineLayers.TERRAIN_7, viewport);
        renderer.render(CampaignEngineLayers.TERRAIN_7A, viewport);
        check(width == WIDTH, "the game's rays aren't put back with " + when);
        check(GL11.glGetError() == 0 && GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) == 0, "OpenGL is left changed with " + when);
        ByteBuffer pixels = BufferUtils.createByteBuffer(SIZE * SIZE * 3);
        GL11.glReadPixels(0, 0, SIZE, SIZE, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, pixels);
        float[] light = new float[SIZE];
        int[] count = new int[SIZE];
        for (int i = 0; i < SIZE * SIZE; i++) {
            int r = (int) Math.hypot(i % SIZE + 0.5 - SIZE / 2.0, i / SIZE + 0.5 - SIZE / 2.0);
            light[r] += pixels.get(3 * i + 2) & 255;
            count[r]++;
        }
        float all = 0;
        for (int r = 0; r < SIZE; r++) {
            all += light[r];
            light[r] /= Math.max(1, count[r]);
        }
        check((all > 0) == replaced, (replaced ? "no haze" : "a haze over the game's rays") + " with " + when);
        return light;
    }

    private static StarCoronaTerrainPlugin corona(StarCoronaTerrainPlugin plugin, PlanetAPI star, float flares) throws Exception {
        width = WIDTH;
        set(plugin, "params", new StarCoronaTerrainPlugin.CoronaParams(END, END / 2, star, 3, flares, 3));
        set(plugin, "texture", pretend(SpriteAPI.class, (n, a) -> switch (n) {
            case "getWidth" -> width;
            case "setWidth" -> {
                width = (float) a[0];
                yield null;
            }
            default -> missing(n);
        }));
        return plugin;
    }

    private static void set(Object plugin, String name, Object value) throws Exception {
        Field field = StarCoronaTerrainPlugin.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(plugin, value);
    }

    private static PlanetAPI star(String id, PlanetSpecAPI spec, float x) {
        Vector2f place = new Vector2f(x, 0);
        return pretend(PlanetAPI.class, (n, a) -> switch (n) {
            case "getId" -> id;
            case "getSpec" -> spec;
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
        return type.cast(Proxy.newProxyInstance(HazeTest.class.getClassLoader(), new Class<?>[] {type}, (proxy, method, arguments) -> switch (method.getName()) {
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
