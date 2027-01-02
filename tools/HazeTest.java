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
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.terrain.StarCoronaAkaMainyuTerrainPlugin;
import com.fs.starfarer.api.impl.campaign.terrain.StarCoronaTerrainPlugin;
import org.lazywizard.lazylib.JSONUtils.CommonDataJSONObject;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;
import org.lwjgl.util.vector.Vector2f;

/** Lets FlareRenderer replace the game's corona around neutron stars and the ion storms of planets that only pretend to be some. Run it with check_haze.py. */
public class HazeTest {

    private static final int SIZE = 512;
    private static final float RADIUS = 50f, END = 200f, WIDTH = 512f; // a unit is a pixel

    private interface Answer {
        Object to(String method, Object[] arguments);
    }

    /** Another mod's own kind of corona. */
    private static class Other extends StarCoronaTerrainPlugin {}
    private static class OtherStorm extends StarCoronaAkaMainyuTerrainPlugin {}

    private static final Color BLUE = new Color(170, 190, 255, 60);
    private static StarCoronaTerrainPlugin corona;
    private static float width = WIDTH, alpha = 1f;
    private static boolean fails = false;
    private static int good = 0, bad = 0;
    private static final Vector2f SUN = new Vector2f(-3000, 5196); // at 120 degrees
    private static boolean lit = true;
    /** The largest distance beyond the edge of the screen from which something was still drawn. */
    private static float farthest = 0f;
    /** The last frame. */
    private static ByteBuffer pixels;

    public static void main(String[] args) throws Exception {
        PlanetSpecAPI neutron = spec("star_neutron", BLUE), yellow = spec("star_yellow", new Color(255, 255, 150, 60)), hole = spec("black_hole", new Color(255, 170, 255, 30)),
                vic = spec("star_yellow_supergiant", new Color(255, 241, 110, 100)), scy = spec("SCY_companionStar", new Color(255, 125, 200, 60));
        CampaignTerrainAPI terrain = pretend(CampaignTerrainAPI.class, (n, a) -> n.equals("getPlugin") ? corona : missing(n));
        LocationAPI here = pretend(LocationAPI.class, (n, a) -> switch (n) {
            case "getTerrainCopy" -> List.of(terrain);
            case "isHyperspace" -> false;
            case "getName" -> "Test";
            default -> missing(n);
        });
        Global.setSettings(pretend(SettingsAPI.class, (n, a) -> switch (n) {
            case "getAllPlanetSpecs" -> List.of(neutron, yellow, hole, vic, scy);
            case "loadText" -> text(Path.of(System.getProperty("mod"), (String) a[0]));
            case "getSpriteName" -> "graphics/planets/aurorae.png";
            case "getCurrentState" -> GameState.CAMPAIGN;
            case "getFloat" -> 1f;
            case "getInt" -> 1;
            case "getBoolean" -> false;
            case "getColor" -> Color.WHITE;
            case "getAngleInDegreesFast" -> {
                Vector2f from = a.length > 1 ? (Vector2f) a[0] : new Vector2f(), to = (Vector2f) a[a.length - 1];
                yield (float) Math.toDegrees(Math.atan2(to.y - from.y, to.x - from.x));
            }
            default -> null;
        }));
        Global.setSector(pretend(SectorAPI.class, (n, a) -> n.equals("getCurrentLocation") ? here : missing(n)));
        ViewportAPI viewport = pretend(ViewportAPI.class, (n, a) -> switch (n) {
            case "getAlphaMult" -> {
                if (fails) throw new IllegalStateException("on purpose");
                yield alpha;
            }
            case "getViewMult" -> 1f;
            case "isNearViewport" -> (farthest = Math.max(farthest, (float) a[1])) > 0 && Math.abs(((Vector2f) a[0]).x) < SIZE / 2f + (float) a[1];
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

        // Two stars of other mods get ours too, but only while a mod defines their type
        var types = StarLooks.class.getDeclaredField("typeDefaults");
        types.setAccessible(true);
        for (PlanetSpecAPI modded : List.of(vic, scy)) {
            String type = modded.getPlanetType();
            corona = corona(new StarCoronaTerrainPlugin(), star(type, modded, 0), 0f);
            frame(renderer, viewport, true, "the star " + type + " of another mod");
            ((java.util.Map<?, ?>) types.get(null)).remove(type);
            frame(renderer, viewport, false, "the star " + type + " without its mod");
        }

        storms(renderer, viewport, ours, allowed);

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

    /** Ion storms harm fleets within 50 degrees of the direction to the star, most at the planet and evenly less until the end. */
    private static void storms(FlareRenderer renderer, ViewportAPI viewport, CommonDataJSONObject ours, Field allowed) throws Exception {
        PlanetSpecAPI giant = spec("gas_giant", BLUE);
        corona = corona(new StarCoronaAkaMainyuTerrainPlugin(), star("i", giant, 0), 0f);
        double[] near = new double[4], sum = new double[2], count = new double[2];
        double beside = 0, out = 0, behind = 0;
        farthest = 0f;
        for (int i = 0; i < 40; i++) { // the gas moves, so look at it for some minutes
            for (int k = 0; k < 7; k++) {
                renderer.render(CampaignEngineLayers.TERRAIN_7A, viewport);
                renderer.advance(1f);
            }
            frame(renderer, viewport, true, "an ion storm");
            for (int p = 0; p < SIZE * SIZE; p++) {
                double x = p % SIZE + 0.5 - SIZE / 2.0, y = p / SIZE + 0.5 - SIZE / 2.0, r = Math.hypot(x, y);
                double away = Math.abs(Math.IEEEremainder(Math.toDegrees(Math.atan2(y, x)) - 120, 360));
                int light = (pixels.get(3 * p) & 255) + (pixels.get(3 * p + 1) & 255) + (pixels.get(3 * p + 2) & 255);
                if (away < 50 && r >= RADIUS && r < END) {
                    near[(int) (4 * (r - RADIUS) / (END - RADIUS))] += light / r;
                }
                out += away < 90 && r > END + 0.4 * (END - RADIUS) + 2 ? light : 0;
                // The tail behind the planet does no harm. It has to be there, but far weaker than the zone that does
                int part = away < 50 && r >= RADIUS && r < END ? 0 : away >= 66 && r >= RADIUS && r < END ? 1 : -1;
                if (part >= 0) {
                    sum[part] += light;
                    count[part]++;
                }
                beside += away >= 66 && r * Math.sin(Math.toRadians(away)) > 2.6 * RADIUS + 1 ? light : 0;
                behind += away > 170 && r > 1.8 * RADIUS ? light : 0;
            }
        }
        check(beside == 0, "the tail is too wide");
        double weak = sum[1] / count[1] / (sum[0] / count[0]);
        check(weak > 0.03 && weak < 0.25, "the tail has " + weak + " of the light of the storm");
        check(behind > 0, "there is no tail behind the planet");
        check(farthest >= RADIUS + 3 * (END - RADIUS), "the tail vanishes together with the planet at the edge of the screen: " + farthest);
        check(out == 0, "the storm reaches too far");
        for (int i = 0; i < 3; i++) {
            check(near[i] > near[i + 1] && near[i + 1] > 0, "the storm is not weaker farther out: " + java.util.Arrays.toString(near));
        }
        // The animation begins again after twice StarShader.TIME_PERIOD. Nobody may see that, but a tenth of a second changes a little
        byte[][] around = new byte[3][SIZE * SIZE * 3];
        double[] moments = {2 * StarShader.TIME_PERIOD - 0.1, 2 * StarShader.TIME_PERIOD, 2 * StarShader.TIME_PERIOD + 0.1};
        for (int i = 0; i < 3; i++) {
            renderer.time = moments[i];
            frame(renderer, viewport, true, "an ion storm that begins again");
            pixels.get(0, around[i]);
        }
        double usual = 0, jump = 0;
        for (int i = 0; i < around[0].length; i++) {
            jump += Math.abs((around[0][i] & 255) - (around[1][i] & 255));
            usual += Math.abs((around[1][i] & 255) - (around[2][i] & 255));
        }
        check(usual > 0 && jump < 1.5 * usual, "the storm jumps when its animation begins again: " + jump + " instead of " + usual);
        ours.put("svfx_flareStrength", 0.2);
        frame(renderer, viewport, false, "an ion storm and a weaker setting");
        ours.put("svfx_flareStrength", 1.0);
        allowed.set(null, false);
        frame(renderer, viewport, false, "an ion storm and no shaders");
        allowed.set(null, true);
        lit = false;
        frame(renderer, viewport, false, "an ion storm without a star");
        lit = true;
        corona = corona(new StarCoronaAkaMainyuTerrainPlugin(), star("j", giant, 0), 0.5f);
        frame(renderer, viewport, false, "an ion storm with flares");
        corona = corona(new OtherStorm(), star("k", giant, 0), 0f);
        frame(renderer, viewport, false, "another mod's kind of ion storm");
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
        pixels = BufferUtils.createByteBuffer(SIZE * SIZE * 3);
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
            case "getLightSource" -> lit ? pretend(SectorEntityToken.class, (m, b) -> m.equals("getLocation") ? SUN : missing(m)) : null;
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
