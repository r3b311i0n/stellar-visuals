package stellarvisuals;

import java.awt.Color;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.CampaignClockAPI;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.OrbitAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.terrain.StarCoronaTerrainPlugin;
import org.lazywizard.lazylib.JSONUtils.CommonDataJSONObject;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;
import org.lwjgl.util.vector.Vector2f;

/** Asks CometRenderer about many systems, and lets it draw around stars that only pretend to be some. Run it with check_comets.py, which writes them. */
public class CometTest {

    private static final int SIZE = 512;
    private static final float UNITS = 16f; // per pixel
    private static final CampaignEngineLayers LAYER = CampaignEngineLayers.TERRAIN_1;
    private static final double DAY = 86400000.0;
    /** The chance that means 1 in 15 systems. */
    private static final float RARE = 6.7f;

    private interface Answer {
        Object to(String method, Object[] arguments);
    }

    private static final Map<String, PlanetSpecAPI> types = new HashMap<>();
    private static StarSystemAPI here;
    private static CampaignFleetAPI fleet;
    private static long now = -55000000000000L; // about as in a new game
    private static float alpha = 1f, lookX = 0, lookY = 0;
    private static int good = 0, bad = 0;

    public static void main(String[] args) throws Exception {
        CampaignClockAPI clock = pretend(CampaignClockAPI.class, (n, a) -> n.equals("getTimestamp") ? (Object) now : missing(n));
        List<String> lines = Files.readAllLines(Path.of(System.getenv("SYSTEMS")));
        for (String line : lines) {
            for (String body : Arrays.asList(line.split("\t")).subList(1, line.split("\t").length)) {
                type(body.split(" ")[0]);
            }
        }
        for (String more : List.of("star_yellow", "star_browndwarf", "star_neutron", "black_hole", "star_blue_giant", "gas_giant")) {
            type(more);
        }
        List<PlanetSpecAPI> defaults = new ArrayList<>(types.values());
        Global.setSettings(pretend(SettingsAPI.class, (n, a) -> switch (n) {
            case "getAllPlanetSpecs" -> defaults;
            case "loadText" -> text(Path.of(System.getProperty("mod"), (String) a[0]));
            case "getCurrentState" -> GameState.CAMPAIGN;
            default -> null;
        }));
        Global.setSector(pretend(SectorAPI.class, (n, a) -> switch (n) {
            case "getCurrentLocation" -> here;
            case "getClock" -> clock;
            case "getPlayerFleet" -> fleet;
            default -> missing(n);
        }));
        String shares = systems(lines);
        rules();
        clock();
        drawing();
        System.out.println("> " + shares + good + " right, " + bad + " wrong");
    }

    /** How many show a comet with several settings, and whether each one keeps away from coronas and moves smoothly. */
    private static String systems(List<String> lines) {
        Random random = new Random(3);
        Map<String, List<StarSystemAPI>> all = new java.util.TreeMap<>();
        for (String line : lines) {
            String[] parts = line.split("\t");
            List<PlanetAPI> bodies = new ArrayList<>();
            Map<PlanetAPI, Float> zones = new HashMap<>();
            for (int i = 1; i < parts.length; i++) {
                String[] p = parts[i].split(" ");
                PlanetAPI body = body(p[5], type(p[0]), Float.parseFloat(p[2]), Float.parseFloat(p[3]), Float.parseFloat(p[1]), null, 0);
                bodies.add(body);
                if (body.isStar()) {
                    zones.put(body, Float.parseFloat(p[4]));
                }
            }
            all.computeIfAbsent(parts[0], n -> new ArrayList<>()).add(system(bodies, zones, false));
        }
        double[] days = new double[60];
        for (int i = 0; i < days.length; i++) {
            days[i] = -636000 + 40000 * random.nextDouble();
        }
        StringBuilder text = new StringBuilder();
        for (String name : List.of("save", "made up")) {
            List<StarSystemAPI> systems = all.get(name);
            double suitable = 0;
            for (StarSystemAPI system : systems) {
                suitable += CometRenderer.find(system, 100f) == null ? 0 : 1;
            }
            suitable /= systems.size();
            text.append(String.format("%s: %d systems, %.1f of 100 can have a comet, with the setting", name, systems.size(), 100 * suitable));
            for (float chance : new float[] {RARE, 20f, 50f, 100f}) {
                double seen = 0;
                for (StarSystemAPI system : systems) {
                    CometRenderer.Found comet = CometRenderer.find(system, chance);
                    check(java.util.Objects.equals(comet == null ? null : comet.orbit(), again(system, chance)), "a system changes its comet");
                    if (comet != null) {
                        for (double day : days) {
                            seen += Comet.place(comet.orbit(), day)[2] >= Comet.SEEN ? 1.0 / days.length : 0;
                        }
                        if (random.nextInt(name.equals("save") ? 1 : 25) == 0) {
                            orbit(system, comet, random, chance);
                        }
                    }
                }
                double share = 100 * seen / systems.size(), wanted = 100 * suitable * Math.min(1, chance / 100 / CometRenderer.SUITABLE);
                text.append(String.format(" %.1f: %.1f", chance, share));
                // A single sector has few comets, so chance decides more there
                check(Math.abs(share - wanted) < (name.equals("save") ? 5 : 0.06 * wanted + 0.3), name + ": " + share + " of 100 systems show a comet instead of " + wanted);
                if (chance == RARE && !name.equals("save")) {
                    check(share > 100 / 17.0 && share < 100 / 13.5, "1 in " + 100 / share + " systems shows a comet instead of 1 in 15");
                }
            }
            text.append(", ");
        }
        text.append(String.format("period %.0f to %.0f days, ", shortest, longest));
        return text.toString();
    }

    private static double shortest = Double.MAX_VALUE, longest = 0;

    private static Comet.Orbit again(StarSystemAPI system, float chance) {
        CometRenderer.Found comet = CometRenderer.find(system, chance);
        return comet == null ? null : comet.orbit();
    }

    private static void orbit(StarSystemAPI system, CometRenderer.Found comet, Random random, float chance) {
        Comet.Orbit orbit = comet.orbit();
        if (chance == RARE) {
            shortest = Math.min(shortest, orbit.days());
            longest = Math.max(longest, orbit.days());
        }
        Vector2f middle = comet.middle().getLocation();
        for (int i = 0; i < 12; i++) {
            // The closest point and what is just before and after it, or anywhere
            double day = i < 6 ? (Math.rint(-600000 / orbit.days()) - orbit.begin()) * orbit.days() + (i - 3) * 4 : -600000 + orbit.days() * random.nextDouble();
            double[] at = orbit.at(day);
            float[] place = Comet.place(orbit, day);
            double distance = Math.hypot(at[0], at[1]);
            check(distance > 0.999 * orbit.closest() && distance < 1.001 * orbit.farthest(), "it leaves its orbit: " + orbit);
            // A frame has 1/600 of a day
            double[] next = orbit.at(day + 1 / 600.0);
            check(Math.hypot(next[0] - at[0], next[1] - at[1]) < 0.6 && Math.abs(orbit.active(Math.hypot(next[0], next[1])) - place[2]) < 0.001, "it jumps: " + orbit);
            check(Math.abs((next[0] - at[0]) * 60 - at[2]) < 0.05 && Math.abs((next[1] - at[1]) * 60 - at[3]) < 0.05, "its speed doesn't fit its way: " + orbit);
            check(at[0] * at[3] - at[1] * at[2] < 0, "it goes around the other way than planets: " + orbit);
            if (place[2] <= 0f) {
                continue;
            }
            Comet.Dust dust = Comet.dust(orbit, day, at);
            double least = distance - 170, most = 0; // the haze around the head
            for (int row = 0; row < dust.at().length; row++) {
                for (float[] grain : dust.at()[row]) {
                    if (dust.lost()[row] > 0f) {
                        least = Math.min(least, Math.hypot(at[0] + grain[0], at[1] + grain[1]));
                    }
                    most = Math.max(most, Math.hypot(grain[0], grain[1]));
                }
            }
            check(most < orbit.size(), "its dust is " + most + " long, but it counts as gone from the screen after " + orbit.size());
            for (PlanetAPI star : system.getPlanets()) {
                if (star.isStar()) {
                    float zone = zone(system, star);
                    check(least > zone + Vector2f.sub(star.getLocation(), middle, null).length(), "it comes " + least + " close to a star that harms fleets up to " + zone);
                }
            }
        }
    }

    private static float zone(StarSystemAPI system, PlanetAPI star) {
        float zone = star.getRadius();
        for (CampaignTerrainAPI terrain : system.getTerrainCopy()) {
            StarCoronaTerrainPlugin corona = (StarCoronaTerrainPlugin) terrain.getPlugin();
            zone = corona.getParams().relatedEntity == star ? corona.getAuroraOuterRadius() : zone;
        }
        return zone;
    }

    /** Which systems never have one, and that moving planets change nothing. */
    private static void rules() {
        PlanetAPI yellow = body("a", type("star_yellow"), 0, 0, 800, null, 0);
        check(CometRenderer.find(simple(yellow), 100f) != null, "a yellow star has no comet although all should");
        check(CometRenderer.find(simple(yellow), 0f) == null, "a comet although the chance is 0");
        for (String type : List.of("star_browndwarf", "star_neutron", "black_hole")) {
            check(CometRenderer.find(simple(body("a", type(type), 0, 0, 200, null, 0)), 100f) == null, "a comet around " + type);
        }
        check(CometRenderer.find(simple(body("a", spec("star_yellow", new Color(1, 2, 3)), 0, 0, 800, null, 0)), 100f) == null, "a comet around a star that another mod has changed");
        check(CometRenderer.find(simple(body("a", spec("star_of_a_mod", Color.WHITE), 0, 0, 800, null, 0)), 100f) == null, "a comet around a star of another mod");
        check(CometRenderer.find(simple(), 100f) == null, "a comet without a star");
        for (String tag : List.of(Tags.SYSTEM_ABYSSAL, Tags.THEME_HIDDEN)) {
            tags = Set.of(tag);
            check(CometRenderer.find(simple(yellow), 100f) == null, "a comet in a system with the tag " + tag);
        }
        tags = Set.of();
        PlanetAPI far = body("b", type("star_yellow"), 9000, 0, 800, null, 0), close = body("b", type("star_yellow"), 1200, 0, 800, null, 0);
        check(CometRenderer.find(simple(yellow, far), 100f) == null, "a comet around two stars that are far apart");
        CometRenderer.Found both = CometRenderer.find(simple(yellow, close), 100f);
        check(both != null && both.orbit().closest() > 1.29f * 2800, "a comet comes too close to the second star");
        List<Comet.Orbit> orbits = new ArrayList<>();
        for (int turn = 0; turn < 2; turn++) { // a planet and its moon, half an orbit later
            PlanetAPI planet = body("p", type("gas_giant"), turn == 0 ? 9000 : -9000, 0, 300, yellow, 9000);
            PlanetAPI moon = body("m", type("gas_giant"), turn == 0 ? 10000 : -8000, 0, 60, planet, 1000);
            orbits.add(CometRenderer.find(simple(yellow, planet, moon), 100f).orbit());
        }
        check(orbits.get(0).equals(orbits.get(1)), "the comet changes when planets move");
    }

    /** Whether the game still counts the time as Comet does. */
    private static void clock() {
        var clock = new com.fs.starfarer.campaign.CampaignClock();
        long before = clock.getTimestamp();
        for (int i = 0; i < 600; i++) {
            clock.advance(1 / 60f);
        }
        check(Math.abs((clock.getTimestamp() - before) / DAY - 1) < 0.01, "10 seconds are " + (clock.getTimestamp() - before) / DAY + " days instead of 1");
    }

    private static void drawing() throws Exception {
        ViewportAPI viewport = pretend(ViewportAPI.class, (n, a) -> switch (n) {
            case "getAlphaMult" -> alpha;
            case "isNearViewport" -> Math.abs(((Vector2f) a[0]).x - lookX) < UNITS * SIZE / 2f + (float) a[1] && Math.abs(((Vector2f) a[0]).y - lookY) < UNITS * SIZE / 2f + (float) a[1];
            default -> missing(n);
        });
        CommonDataJSONObject ours = new CommonDataJSONObject("ours"), theirs = new CommonDataJSONObject("theirs");
        theirs.put("enableShaders", true);
        lunalib.backend.ui.settings.LunaSettingsLoader.INSTANCE.setHasLoaded(true);
        lunalib.backend.ui.settings.LunaSettingsLoader.setSettings(new HashMap<>(Map.of("stellar_visuals", ours, "shaderLib", theirs)));
        Field allowed = org.dark.shaders.util.ShaderLib.class.getDeclaredField("shadersAllowed"), wanted = org.dark.shaders.util.GraphicsLibSettings.class.getDeclaredField("enableShaders");
        allowed.setAccessible(true);
        wanted.setAccessible(true);
        wanted.set(null, true);
        Pbuffer buffer = new Pbuffer(SIZE, SIZE, new PixelFormat(8, 0, 0), null);
        buffer.makeCurrent();
        allowed.set(null, true);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);

        PlanetAPI yellow = body("a", type("star_yellow"), 0, 0, 800, null, 0);
        here = simple(yellow, body("p", type("gas_giant"), 0, 5700, 300, null, 0));
        ours.put("svfx_cometChance", 100.0);
        CometRenderer renderer = new CometRenderer();
        check(renderer.getActiveLayers().equals(Set.of(LAYER)), "it is on other layers than the one right above the sky");
        byte[] comet = draw(renderer, viewport);
        float light = light(comet);
        check(light > 20000, "no comet is drawn, light " + light);
        float[] at = Comet.place(CometRenderer.find(here, 100f).orbit(), now / DAY);
        double[] head = brightest(comet);
        check(Math.hypot(head[0] - at[0], head[1] - at[1]) < 200, "its head isn't where it should be");
        int brightest = 0;
        for (byte b : comet) {
            brightest = Math.max(brightest, b & 255);
        }
        check(brightest < 175, "it is brighter than a part of the background may be: " + brightest);
        check(Arrays.equals(comet, draw(new CometRenderer(), viewport)), "it looks different after loading");

        // When the noise begins again after 5780 seconds, and while the campaign is sped up
        CometRenderer later = new CometRenderer();
        draw(later, viewport);
        later.advance((float) StarShader.TIME_PERIOD);
        int jump = largest(comet, draw(later, viewport));
        check(jump <= 2, "it jumps by " + jump + " of 255 when the time begins again");
        CometRenderer once = new CometRenderer(), often = new CometRenderer();
        draw(once, viewport);
        draw(often, viewport);
        once.advance(2f);
        for (int k = 0; k < 3; k++) {
            often.advance(2f);
        }
        byte[] moved = draw(once, viewport);
        check(Arrays.equals(moved, draw(often, viewport)), "its gas gets faster while the campaign is sped up");
        check(!Arrays.equals(moved, comet), "its gas doesn't move");

        ours.put("svfx_cometChance", 0.0);
        check(light(draw(renderer, viewport)) == 0, "a comet with a chance of 0");
        ours.remove("svfx_cometChance");
        check(light(draw(renderer, viewport)) == 0, "a comet without a setting, although they are off by default");
        ours.put("svfx_cometChance", 100.0);
        check(light(draw(renderer, viewport)) == light, "it doesn't come back with the setting");
        allowed.set(null, false);
        check(light(draw(renderer, viewport)) == 0, "a comet without shaders");
        check(!renderer.summon().done(), "the command works without shaders");
        allowed.set(null, true);
        alpha = 0f;
        check(light(draw(renderer, viewport)) == 0, "a comet on a map that isn't there yet");
        alpha = 1f;
        lookX = 40000;
        check(light(draw(renderer, viewport)) == 0, "a comet far away from the view");
        lookX = 0;
        hyperspace = true;
        check(light(draw(renderer, viewport)) == 0, "a comet in hyperspace");
        fleet = fleet(3000, 0);
        check(!renderer.summon().done(), "the command works in hyperspace");
        hyperspace = false;
        command(ours, renderer, viewport, comet);

        // An error must not reach the game, and ends only comets
        StarSystemAPI fine = here;
        here = simple(pretend(PlanetAPI.class, (n, a) -> n.equals("isStar") ? (Object) true : missing(n)));
        check(light(draw(renderer, viewport)) == 0, "a comet around a star that throws errors");
        here = fine;
        check(light(draw(renderer, viewport)) == 0, "comets come back in the middle of a game after an error");
        check(!renderer.summon().done(), "the command doesn't tell about the error");
        check(light(draw(new CometRenderer(), viewport)) == light, "after loading a game again there is still no comet");
        buffer.destroy();
    }

    /** svfx_comet: beside the fleet, never in a corona, around any star, and gone again with off. */
    private static void command(CommonDataJSONObject ours, CometRenderer renderer, ViewportAPI viewport, byte[] natural) throws Exception {
        StarSystemAPI before = here;
        ours.put("svfx_cometChance", 0.0); // it has to work then too
        check(!renderer.dismiss().done(), "it takes away a comet that isn't there");
        for (String type : List.of("star_yellow", "star_browndwarf", "star_neutron", "black_hole", "star_blue_giant")) {
            for (float[] place : new float[][] {{3000, 500}, {-900, 100}, {0, -6000}, {15000, 9000}, {0, 0}}) {
                here = simple(body("s", type(type), 0, 0, 500, null, 0));
                fleet = fleet(place[0], place[1]);
                float near = Math.min(1, 7000 / Math.max(1, (float) Math.hypot(place[0], place[1])));
                lookX = near * place[0];
                lookY = near * place[1];
                CometRenderer.Answer answer = renderer.summon();
                check(answer.done(), "no comet around " + type + ": " + answer.text());
                byte[] picture = draw(renderer, viewport);
                check(light(picture) > 20000, "the command shows no comet around " + type + " for a fleet at " + place[0] + ", " + place[1]);
                double[] middle = brightest(picture);
                double far = Math.hypot(middle[0], middle[1]), away = Math.hypot(middle[0] - place[0], middle[1] - place[1]), distance = Math.hypot(place[0], place[1]);
                check(far > 1300, "the command puts a comet into the corona, " + far + " from the star");
                check(distance < 1600 || distance > 7000 || away < 450, "the comet is " + away + " units from the fleet: " + answer.text());
            }
        }
        lookY = 0;
        // Two stars far apart: around the closer one
        here = simple(body("s", type("star_yellow"), -9000, 0, 800, null, 0), body("t", type("star_yellow"), 9000, 0, 800, null, 0));
        fleet = fleet(9000, 3000);
        lookX = 9000;
        check(renderer.summon().done() && light(draw(renderer, viewport)) > 20000, "no comet around the second star");
        lookX = 0;
        here = simple(body("n", type("nebula_center_old"), 0, 0, 0, null, 0));
        check(!renderer.summon().done(), "a comet in a nebula without a star");
        here = simple();
        check(!renderer.summon().done(), "a comet in empty space");

        here = before;
        fleet = fleet(3000, 500);
        check(renderer.summon().done() && light(draw(renderer, viewport)) > 20000, "the command doesn't work a second time");
        now += 3 * (long) DAY; // it has to move on by itself
        double[] moved = brightest(draw(renderer, viewport));
        check(Math.hypot(moved[0] - 2800, moved[1] - 700) > 300, "the comet stands still");
        now -= 3 * (long) DAY;
        ours.put("svfx_cometChance", 100.0);
        check(renderer.dismiss().done() && Arrays.equals(natural, draw(renderer, viewport)), "off doesn't bring back what was there before");
    }

    /** Where the head is: the brightest place. */
    private static double[] brightest(byte[] picture) {
        double most = 0, x = 0, y = 0;
        for (int i = 0; i < SIZE * SIZE; i++) {
            double light = (picture[3 * i] & 255) + (picture[3 * i + 1] & 255) + (picture[3 * i + 2] & 255);
            if (light > most) {
                most = light;
                x = (i % SIZE + 0.5 - SIZE / 2.0) * UNITS;
                y = (i / SIZE + 0.5 - SIZE / 2.0) * UNITS;
            }
        }
        return new double[] {x + lookX, y + lookY};
    }

    private static float light(byte[] picture) {
        float sum = 0;
        for (byte b : picture) {
            sum += b & 255;
        }
        return sum;
    }

    private static int largest(byte[] a, byte[] b) {
        int most = 0;
        for (int i = 0; i < a.length; i++) {
            most = Math.max(most, Math.abs((a[i] & 255) - (b[i] & 255)));
        }
        return most;
    }

    /** One frame on black. */
    private static byte[] draw(CometRenderer renderer, ViewportAPI viewport) {
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        GL11.glOrtho(lookX - UNITS * SIZE / 2f, lookX + UNITS * SIZE / 2f, lookY - UNITS * SIZE / 2f, lookY + UNITS * SIZE / 2f, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glClearColor(0, 0, 0, 1);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        renderer.render(LAYER, viewport);
        check(GL11.glGetError() == 0 && GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) == 0 && !GL11.glIsEnabled(GL11.GL_BLEND) && GL11.glGetInteger(GL11.GL_BLEND_DST) == GL11.GL_ONE
                && GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH) == 1, "it leaves OpenGL changed");
        ByteBuffer pixels = BufferUtils.createByteBuffer(SIZE * SIZE * 3);
        GL11.glReadPixels(0, 0, SIZE, SIZE, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, pixels);
        byte[] all = new byte[SIZE * SIZE * 3];
        pixels.get(all);
        return all;
    }

    private static Set<String> tags = Set.of();
    private static boolean hyperspace = false;

    /** Every star harms fleets up to 1000 units from its edge. */
    private static StarSystemAPI simple(PlanetAPI... bodies) {
        Map<PlanetAPI, Float> zones = new HashMap<>();
        for (PlanetAPI body : bodies) {
            if (body.isStar() && good + bad > 0) {
                try {
                    zones.put(body, body.getRadius() + 1000);
                } catch (IllegalStateException e) {
                    continue; // the one that throws errors
                }
            }
        }
        return system(List.of(bodies), zones, true);
    }

    private static StarSystemAPI system(List<PlanetAPI> bodies, Map<PlanetAPI, Float> zones, boolean tagged) {
        Vector2f middle = new Vector2f();
        SectorEntityToken center = pretend(SectorEntityToken.class, (n, a) -> n.equals("getLocation") ? middle : missing(n));
        List<CampaignTerrainAPI> coronas = new ArrayList<>();
        zones.forEach((star, zone) -> {
            StarCoronaTerrainPlugin corona = new StarCoronaTerrainPlugin();
            try {
                Field params = StarCoronaTerrainPlugin.class.getDeclaredField("params");
                params.setAccessible(true);
                params.set(corona, new StarCoronaTerrainPlugin.CoronaParams(zone, zone / 2, star, 3, 0, 3));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            coronas.add(pretend(CampaignTerrainAPI.class, (n, a) -> n.equals("getPlugin") ? corona : missing(n)));
        });
        return pretend(StarSystemAPI.class, (n, a) -> switch (n) {
            case "getPlanets" -> bodies;
            case "getTerrainCopy" -> coronas;
            case "getCenter" -> center;
            case "getName" -> "Test";
            case "hasTag" -> tagged && tags.contains((String) a[0]);
            case "isHyperspace" -> tagged && hyperspace;
            default -> missing(n);
        });
    }

    private static CampaignFleetAPI fleet(float x, float y) {
        Vector2f place = new Vector2f(x, y);
        return pretend(CampaignFleetAPI.class, (n, a) -> switch (n) {
            case "getLocation" -> place;
            case "getContainingLocation" -> here;
            default -> missing(n);
        });
    }

    /** @param around what it orbits, or null if it stands still */
    private static PlanetAPI body(String id, PlanetSpecAPI spec, float x, float y, float radius, SectorEntityToken around, float way) {
        Vector2f place = new Vector2f(x, y);
        OrbitAPI orbit = around == null ? null : pretend(OrbitAPI.class, (n, a) -> missing(n));
        boolean star = spec.getPlanetType().matches("(star_|black_hole|nebula).*");
        return pretend(PlanetAPI.class, (n, a) -> switch (n) {
            case "getId" -> id;
            case "getSpec" -> spec;
            case "isStar" -> star;
            case "getLocation" -> place;
            case "getRadius" -> radius;
            case "getOrbit" -> orbit;
            case "getOrbitFocus" -> around;
            case "getCircularOrbitRadius" -> way;
            default -> missing(n);
        });
    }

    private static PlanetSpecAPI type(String type) {
        return types.computeIfAbsent(type, t -> spec(t, new Color(255, 235, 200)));
    }

    private static PlanetSpecAPI spec(String type, Color corona) {
        return pretend(PlanetSpecAPI.class, (n, a) -> switch (n) {
            case "getPlanetType" -> type;
            case "isNebulaCenter" -> type.startsWith("nebula");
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
        } else if (++bad <= 20) {
            System.out.println("> WRONG: " + otherwise);
        }
    }

    private static <T> T pretend(Class<T> type, Answer answer) {
        return type.cast(Proxy.newProxyInstance(CometTest.class.getClassLoader(), new Class<?>[] {type}, (proxy, method, arguments) -> switch (method.getName()) {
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
