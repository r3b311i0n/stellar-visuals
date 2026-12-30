package stellarvisuals;

import java.awt.Color;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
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

import com.fs.graphics.Texture;
import com.fs.graphics.util.GLListManager;
import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.CustomCampaignEntityAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.campaign.CampaignEngine;
import com.fs.starfarer.campaign.RingBand;
import com.fs.starfarer.combat.CombatViewport;
import org.lazywizard.lazylib.JSONUtils.CommonDataJSONObject;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;
import org.lwjgl.util.vector.Vector2f;
import stellarvisuals.Shadow.Body;
import stellarvisuals.Shadow.Sun;

/**
 * Checks the rule for shadows with many families, then lets ShadowRenderer darken the game's own rings, around planets that only pretend to be
 * some. Run it with check_shadows.py, which writes the families.
 */
public class ShadowTest {

    private static final int SIZE = 512;
    private static final float UNITS = 4f; // per pixel
    /** Other places and angles for the moons of each family of the save. */
    private static final int COPIES = 12;

    private static final Map<String, PlanetSpecAPI> specs = new HashMap<>();
    private static List<PlanetAPI> planets = List.of();
    private static List<RingBand> bands = List.of();
    private static boolean hyperspace = false;
    private static StarSystemAPI here;
    private static CombatViewport viewport;
    private static CommonDataJSONObject ours;
    private static int good = 0, bad = 0;

    public static void main(String[] args) throws Exception {
        int families = rules(Files.readAllLines(Path.of(System.getenv("FAMILIES"))));
        String light = drawing();
        System.out.println("> " + families + " families, at most " + Math.round(100 * worst) + " of 100 off from the exact shadow, " + light + good + " right, " + bad + " wrong");
    }

    // ---------------------------------------------------------------- the rule

    private static int rules(List<String> lines) {
        Random random = new Random(5);
        int count = 0;
        for (String line : lines) {
            String[] parts = line.split("\t");
            List<Sun> stars = new ArrayList<>();
            List<Body> worlds = new ArrayList<>();
            for (String part : parts) {
                String[] p = part.split(" ");
                if (p[0].equals("sun")) {
                    stars.add(new Sun(Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3]), 0));
                } else {
                    worlds.add(new Body(Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3])));
                }
            }
            for (int copy = 0; copy < COPIES; copy++) {
                List<Body> bodies = new ArrayList<>(worlds);
                for (int i = 1; copy > 0 && i < bodies.size(); i++) {
                    double way = 2 * Math.PI * random.nextDouble(), far = Math.hypot(bodies.get(i).x(), bodies.get(i).y());
                    bodies.set(i, new Body((float) (far * Math.cos(way)), (float) (far * Math.sin(way)), bodies.get(i).radius()));
                }
                family(stars, bodies, random, line);
                count++;
            }
        }
        return count;
    }

    private static void family(List<Sun> stars, List<Body> bodies, Random random, String line) {
        List<Sun> suns = Shadow.shares(stars, 0, 0);
        double shares = 0;
        for (Sun s : suns) {
            shares += s.share();
        }
        check(!suns.isEmpty() && shares > 0.85 && shares < 1.001, "stars give " + shares + " of the light: " + line);
        Body host = bodies.get(0);
        for (Sun s : suns) { // behind the planet, away from this star
            List<Sun> one = List.of(new Sun(s.x(), s.y(), s.radius(), 1));
            List<Body> alone = List.of(host);
            double far = Math.hypot(s.x(), s.y()), ax = -s.x() / far, ay = -s.y() / far;
            double core = s.radius() <= host.radius() ? 1e9 : far * host.radius() / (s.radius() - host.radius());
            for (double away : new double[] {1.05 * host.radius(), 2.5 * host.radius(), 4 * host.radius(), 0.5 * core, 0.95 * core, 2 * core}) {
                if (away < 1.01 * host.radius() || away > 1e6) {
                    continue;
                }
                check(away > core || Shadow.hidden((float) (ax * away), (float) (ay * away), 0, one, alone) > 0.98, "light in the core of the shadow, " + away + " behind it: " + line);
                check(Shadow.hidden((float) (-ax * away), (float) (-ay * away), 0, one, alone) == 0, "a shadow towards the star: " + line);
                for (int i = -20; i <= 20; i++) { // across the shadow and beyond
                    double beside = i / 10.0 * (host.radius() + away * s.radius() / far), x = ax * away - ay * beside, y = ay * away + ax * beside;
                    double is = Shadow.hidden((float) x, (float) y, 0, one, alone), wanted = covered(s.radius() / Math.hypot(s.x() - x, s.y() - y), host.radius() / Math.hypot(x, y),
                            Math.abs(Math.atan2(-x * (s.y() - y) + y * (s.x() - x), -x * (s.x() - x) - y * (s.y() - y))));
                    worst = Math.max(worst, Math.abs(is - wanted));
                    check(Math.abs(is - wanted) < 0.17, "a shadow takes " + is + " of the light instead of " + wanted + ", " + away + " behind and " + beside + " beside: " + line);
                }
            }
            if (core < 1e6) {
                double away = 2 * core, b = host.radius() / away, a = s.radius() / (far + away);
                float left = Shadow.hidden((float) (ax * away), (float) (ay * away), 0, one, alone);
                check(Math.abs(left - b * b / (a * a)) < 0.02, "beyond its core the shadow takes " + left + " instead of " + b * b / (a * a) + ": " + line);
            }
        }
        // The few bodies that the shader gets must do for all of them
        float reach = 2.5f * host.radius();
        List<Body> onRings = Shadow.onRings(host, reach, suns, bodies);
        check(onRings.size() <= Shadow.BODIES && onRings.get(0) == host, "a planet casts no shadow on its own rings: " + line);
        for (int i = 0; i < 12; i++) {
            double way = 2 * Math.PI * random.nextDouble(), away = host.radius() * (1.05 + 1.45 * random.nextDouble());
            float x = (float) (away * Math.cos(way)), y = (float) (away * Math.sin(way));
            float all = Shadow.hidden(x, y, 0, suns, bodies), some = Shadow.hidden(x, y, 0, suns, onRings);
            check(all >= 0 && all <= 1.0001 && Math.abs(all - some) < 0.002, "a shadow on the rings is missing, " + some + " instead of " + all + ": " + line);
        }
        for (int i = 1; i < bodies.size(); i++) {
            Body moon = bodies.get(i);
            List<Body> onMoon = Shadow.onWorld(moon, 1.3f * moon.radius(), suns, bodies), others = new ArrayList<>(bodies);
            others.remove(moon);
            check(!onMoon.contains(moon), "a moon darkens itself: " + line);
            for (int k = 0; k < 4; k++) {
                double way = 2 * Math.PI * random.nextDouble(), far = random.nextDouble();
                float x = (float) (moon.x() + moon.radius() * far * Math.cos(way)), y = (float) (moon.y() + moon.radius() * far * Math.sin(way)), z = (float) (moon.radius() * Math.sqrt(1 - far * far));
                check(Math.abs(Shadow.hidden(x, y, z, suns, others) - Shadow.hidden(x, y, z, suns, onMoon)) < 0.002, "a shadow on a moon is missing: " + line);
            }
            // On its way around the planet nothing may jump. The fastest moons need about ten days, a frame has 1/600 of a day
            double way = Math.atan2(-suns.get(0).y(), -suns.get(0).x()) - 0.9, far = Math.hypot(moon.x(), moon.y());
            float last = Float.NaN;
            for (int k = 0; k < 1800; k += 9) {
                for (int frame = 0; frame < 2; frame++) {
                    double at = way + 0.001 * (k + frame);
                    float dark = Shadow.hidden((float) (far * Math.cos(at)), (float) (far * Math.sin(at)), 0, suns, List.of(host));
                    check(frame == 0 || Math.abs(dark - last) < 0.12, "a moon's light jumps from " + last + " to " + dark + " within a frame: " + line);
                    last = dark;
                }
            }
        }
    }

    /** The largest difference between the rule and the share of the star that is really covered. The rule has a simpler soft edge, whose look the user approved. */
    private static double worst = 0;

    /** Which part of the star's disc a body covers. @param star and body: sine of how large they look. @param apart angle between their middles */
    private static double covered(double star, double body, double apart) {
        double a = Math.asin(Math.min(1, star)), b = Math.asin(Math.min(1, body));
        if (apart >= a + b) {
            return 0;
        }
        if (apart <= Math.abs(a - b)) {
            return Math.min(1, b * b / (a * a));
        }
        double both = a * a * Math.acos((apart * apart + a * a - b * b) / (2 * apart * a)) + b * b * Math.acos((apart * apart + b * b - a * a) / (2 * apart * b))
                - 0.5 * Math.sqrt((a + b - apart) * (apart + a - b) * (apart - a + b) * (apart + a + b));
        return both / (Math.PI * a * a);
    }

    // ---------------------------------------------------------------- drawing

    private static String drawing() throws Exception {
        for (String type : List.of("star_yellow", "black_hole", "nebula_center_old", "gas_giant", "barren", "jungle")) {
            specs.put(type, spec(type));
        }
        here = pretend(StarSystemAPI.class, (n, a) -> switch (n) {
            case "getPlanets" -> planets;
            case "getAllEntities" -> {
                List<SectorEntityToken> all = new ArrayList<>(planets);
                all.addAll(bands);
                yield all;
            }
            case "getName" -> "Test";
            case "isHyperspace" -> hyperspace;
            default -> missing(n);
        });
        Global.setSettings(pretend(SettingsAPI.class, (n, a) -> switch (n) {
            case "getAllPlanetSpecs" -> List.copyOf(specs.values());
            case "loadText" -> Files.readString(Path.of(System.getProperty("mod"), (String) a[0]));
            case "getCurrentState" -> GameState.CAMPAIGN;
            default -> null;
        }));
        Global.setSector(pretend(SectorAPI.class, (n, a) -> n.equals("getCurrentLocation") ? here : missing(n)));
        ours = new CommonDataJSONObject("ours");
        CommonDataJSONObject theirs = new CommonDataJSONObject("theirs");
        theirs.put("enableShaders", true);
        lunalib.backend.ui.settings.LunaSettingsLoader.INSTANCE.setHasLoaded(true);
        lunalib.backend.ui.settings.LunaSettingsLoader.setSettings(new HashMap<>(Map.of("stellar_visuals", ours, "shaderLib", theirs)));
        Field allowed = field(org.dark.shaders.util.ShaderLib.class, "shadersAllowed");
        field(org.dark.shaders.util.GraphicsLibSettings.class, "enableShaders").set(null, true);

        // The game's rings ask its engine what is in view
        viewport = new CombatViewport(-UNITS * SIZE / 2, -UNITS * SIZE / 2, UNITS * SIZE, UNITS * SIZE);
        viewport.setAlphaMult(1f);
        Object engine = make(CampaignEngine.class);
        for (Field field : CampaignEngine.class.getDeclaredFields()) {
            field.setAccessible(true);
            if (field.getType() == CampaignEngine.class) {
                field.set(null, engine);
            } else if (field.getType() == CombatViewport.class) {
                field.set(engine, viewport);
            }
        }

        Pbuffer buffer = new Pbuffer(SIZE, SIZE, new PixelFormat(8, 0, 0), null);
        buffer.makeCurrent();
        allowed.set(null, true);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glLoadIdentity();
        GL11.glOrtho(-UNITS * SIZE / 2, UNITS * SIZE / 2, -UNITS * SIZE / 2, UNITS * SIZE / 2, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        Texture full = texture(255), half = texture(128);

        PlanetAPI sun = planet("star_yellow", -9000, -2500, 800, null, null), host = planet("gas_giant", 60, 40, 220, sun, sun);
        PlanetAPI inside = planet("barren", 420, 150, 50, host, sun), outside = planet("barren", -420, -60, 50, host, sun);
        planets = List.of(sun, host, inside, outside);
        List<Body> bodies = new ArrayList<>();
        for (PlanetAPI p : planets.subList(1, 4)) {
            bodies.add(new Body(p.getLocation().x, p.getLocation().y, p.getRadius()));
        }
        List<Sun> suns = List.of(new Sun(-9000, -2500, 800, 1));

        // One opaque band: everywhere the light that Java works out
        bands = List.of(ring(host, 700, full, Color.WHITE));
        ShadowRenderer shadows = new ShadowRenderer(new RingLight());
        check(shadows.getActiveLayers().equals(java.util.Set.of(CampaignEngineLayers.TERRAIN_3, CampaignEngineLayers.TERRAIN_4)), "it is on other layers");
        String saved = saved(bands.get(0));
        float[] most = compare(shadows, suns, bodies, 1f, Shadow.DARK);
        check(most[0] < 3.5f, "the shader is off from Java by " + most[0] + " of 255 on a ring");
        check(most[1] > 1000, "hardly any shadow on the ring, " + most[1] + " pixels");
        check(saved(bands.get(0)).equals(saved), "the ring saves something else: " + saved + " -> " + saved(bands.get(0)));

        // Three of them on top of each other, half transparent, over a bright sky
        bands = List.of(ring(host, 700, half, Color.WHITE), ring(host, 700, half, Color.WHITE), ring(host, 700, half, Color.WHITE));
        float left = 1 - 128 / 255f;
        float[] bright = compare(shadows, suns, bodies, 1 - left * left * left, Shadow.DARK);
        check(bright[0] < 6f, "where bands overlap, the light is off by " + bright[0] + " of 255");

        // The settings
        ours.put("svfx_shadowStrength", 0.4);
        check(compare(shadows, suns, bodies, 1 - left * left * left, 0.4f)[0] < 6f, "the setting isn't followed");
        ours.put("svfx_shadowStrength", 0.0);
        none(shadows, "a strength of 0");
        ours.put("svfx_shadowStrength", 1.0);
        bands = List.of(ring(host, 700, full, Color.WHITE));
        check(compare(shadows, suns, bodies, 1f, 1f)[0] < 3.5f, "a strength of 1 isn't black");
        ours.remove("svfx_shadowStrength");
        // Without our asteroids, those of the game would stay lit in the shadow
        ours.put("svfx_asteroidsCampaign", false);
        none(shadows, "the game's own asteroids");
        planets = List.of(sun, host, inside, outside);
        List<RingBand> ringed = bands;
        bands = List.of();
        byte[][] moonsLit = frame(shadows, true);
        bands = ringed;
        check(largest(moonsLit[2], moonsLit[1], (x, y) -> true) == 0 && shadows.lightLeft(700, 240) == 1f, "moons or asteroids are dark although our asteroids are off");
        ours.put("svfx_asteroidsCampaign", true);
        check(largest(frame(shadows, false)) > 100, "no shadows after our asteroids are on again");
        ShadowRenderer others = new ShadowRenderer(new RingLight());
        check(largest(frame(others, false)) > 100, "no shadows before the asteroids fail");
        new CampaignAsteroidRenderer(new RingLight(), others).render(CampaignEngineLayers.TERRAIN_4, viewport); // the pretended system has none
        none(others, "asteroids that failed");
        ours.remove("svfx_asteroidsCampaign");
        allowed.set(null, false);
        none(shadows, "no shaders");
        allowed.set(null, true);
        hyperspace = true;
        none(shadows, "hyperspace");
        check(shadows.lightLeft(700, 240) == 1f, "asteroids are still dark in hyperspace");
        hyperspace = false;
        planets = List.of(sun, planet("gas_giant", 60, 40, 220, sun, null));
        bands = List.of(ring(planets.get(1), 700, full, Color.WHITE));
        none(shadows, "light from everywhere");
        PlanetAPI nebula = planet("nebula_center_old", -9000, 0, 0, null, null);
        planets = List.of(nebula, planet("gas_giant", 60, 40, 220, nebula, nebula));
        bands = List.of(ring(planets.get(1), 700, full, Color.WHITE));
        none(shadows, "a nebula");

        // Rings around stars keep their light, also where they cross those of a planet
        planets = List.of(sun, host, inside, outside);
        RingBand belt = ring(sun, 9900, half, new Color(90, 160, 255));
        bands = List.of(belt);
        none(shadows, "a belt around the star");
        bands = List.of(belt, ring(host, 700, full, Color.WHITE));
        byte[][] both = frame(shadows, false);
        check(largest(both[0], both[1], (x, y) -> {
            double r = Math.hypot(x - 60, y - 40);
            return r < 560 || r > 840;
        }) <= 2, "a belt around the star changes beside the rings of a planet");
        check(largest(both[0], both[1], (x, y) -> true) > 100, "no shadow where a belt crosses the rings");

        warmth(host, sun, full, half);
        rocks(shadows, host, sun, suns, bodies, full);
        String moons = worlds(shadows, sun, host, suns);

        // A black hole counts with its disc, and a far companion hardly matters
        PlanetAPI hole = planet("black_hole", -9000, -2500, 320, null, null), hosted = planet("gas_giant", 60, 40, 220, hole, hole);
        planets = List.of(hole, hosted);
        bands = List.of(ring(hosted, 700, full, Color.WHITE));
        check(compare(shadows, suns, List.of(bodies.get(0)), 1f, Shadow.DARK)[0] < 3.5f, "the light of a black hole doesn't come from its disc");

        // An error must not reach the game, and ends only the shadows
        planets = List.of(sun, host, inside, outside);
        bands = List.of(ring(host, 700, full, Color.WHITE));
        check(largest(frame(shadows, false)) > 100, "no shadows before the error");
        List<PlanetAPI> fine = planets;
        planets = List.of(sun, host, pretend(PlanetAPI.class, (n, a) -> missing(n)));
        none(shadows, "a planet that throws errors");
        planets = fine;
        none(shadows, "the time after an error");
        check(shadows.lightLeft(700, 240) == 1f, "asteroids are still dark after an error");
        check(largest(frame(new ShadowRenderer(new RingLight()), false)) > 100, "after loading a game again there are still no shadows");
        buffer.destroy();
        return String.format("%.0f pixels of a ring in shadow, at most %.1f of 255 off, %s", most[1], most[0], moons);
    }

    /** Compares each pixel of the rings with Java. @param cover how opaque they are together. @return the largest difference, and how many pixels are dark */
    private static float[] compare(ShadowRenderer shadows, List<Sun> suns, List<Body> bodies, float cover, float strength) throws Exception {
        byte[][] pictures = frame(shadows, false);
        float most = 0, dark = 0;
        Body host = bodies.get(0);
        for (int i = 0; i < SIZE * SIZE; i++) {
            float x = (i % SIZE + 0.5f - SIZE / 2f) * UNITS, y = (i / SIZE + 0.5f - SIZE / 2f) * UNITS;
            double r = Math.hypot(x - host.x(), y - host.y());
            for (int c = 0; c < 3; c++) {
                float sky = pictures[2][3 * i + c] & 255, lit = pictures[0][3 * i + c] & 255, now = pictures[1][3 * i + c] & 255;
                if (r > 600 && r < 800) { // well inside the band
                    float hidden = strength * Shadow.hidden(x, y, 0, suns, bodies);
                    float wanted = lit - hidden * (lit - sky * (1 - cover));
                    most = Math.max(most, Math.abs(now - wanted));
                    dark += c == 0 && hidden > 0.5f * strength ? 1 : 0;
                } else if (r < 560 || r > 840) {
                    most = Math.max(most, Math.abs(now - lit) <= 1 ? 0 : 255); // the sky beside the band
                }
            }
        }
        return new float[] {most, dark};
    }

    /** Rings around a Gargantua have to stay warm, although they are drawn a second time in the frame in which the game forgets their tint. */
    private static void warmth(PlanetAPI host, PlanetAPI sun, Texture full, Texture half) throws Exception {
        RingBand belt = ring(sun, 9900, half, Color.WHITE);
        bands = List.of(belt, ring(host, 700, full, Color.WHITE));
        RingLight light = new RingLight();
        ShadowRenderer shadows = new ShadowRenderer(light);
        List<byte[]> frames = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            int gargantua = i;
            warm = () -> light.warm(here, gargantua == 0 ? List.of() : List.of(sun)); // the first frame is cold
            frames.add(frame(shadows, false)[0]);
            check(!GLListManager.suspend, "the game's cache stays off");
            check(belt.getLightColor().equals(Color.WHITE), "the belt keeps the warm light, which would be saved");
        }
        warm = null;
        // Beside the planet's rings, on the belt, which passes the middle of the picture at x = 900 or so
        double[] redness = new double[4];
        for (int i = 0; i < 4; i++) {
            double red = 0, blue = 0;
            for (int k = 0; k < SIZE * SIZE; k++) {
                float x = (k % SIZE + 0.5f - SIZE / 2f) * UNITS, y = (k / SIZE + 0.5f - SIZE / 2f) * UNITS;
                if (Math.abs(Math.hypot(x + 9000, y + 2500) - 9900) < 100 && Math.hypot(x - 60, y - 40) > 850) {
                    red += frames.get(i)[3 * k] & 255;
                    blue += frames.get(i)[3 * k + 2] & 255;
                }
            }
            redness[i] = red / blue;
        }
        check(redness[1] > 1.1 * redness[0], "the belt isn't warm at once: " + Arrays.toString(redness));
        check(Math.abs(redness[2] - redness[1]) < 0.02 && Math.abs(redness[3] - redness[1]) < 0.02, "the belt loses its warm tint again: " + Arrays.toString(redness));
    }

    /** Asteroids get the light of the rings around them, and hidden caches exactly the same. */
    private static void rocks(ShadowRenderer shadows, PlanetAPI host, PlanetAPI sun, List<Sun> suns, List<Body> bodies, Texture full) throws Exception {
        bands = List.of(ring(host, 700, full, Color.WHITE));
        frame(shadows, false);
        CampaignAsteroidRenderer renderer = new CampaignAsteroidRenderer(new RingLight(), shadows);
        Method light = CampaignAsteroidRenderer.class.getDeclaredMethod("light", SectorEntityToken.class);
        light.setAccessible(true);
        Random random = new Random(2);
        int dark = 0;
        for (int i = 0; i < 400; i++) {
            double way = 2 * Math.PI * random.nextDouble(), far = 560 + 300 * random.nextDouble();
            float x = (float) (60 + far * Math.cos(way)), y = (float) (40 + far * Math.sin(way));
            Object rock = light.invoke(renderer, thing(SectorEntityToken.class, x, y, host, sun)), cache = light.invoke(renderer, thing(CustomCampaignEntityAPI.class, x, y, sun, sun));
            check(rock.equals(cache), "a hidden cache has other light than an asteroid at the same place: " + rock + ", " + cache);
            Field colour = field(rock.getClass(), "colour");
            float wanted = 255 * (1 - Shadow.DARK * Shadow.hidden(x, y, 0, suns, bodies)), found = ((Color) colour.get(rock)).getRed();
            check(Math.abs(found - wanted) < 1.5f, "an asteroid has " + found + " of 255 instead of " + wanted);
            dark += found < 100 ? 1 : 0;
        }
        check(dark > 20, "only " + dark + " of 400 asteroids are in the shadow");
        check(shadows.lightLeft(5000, 1500) == 1f, "asteroids far behind the planet are dark, where belts of the star have no shadow");
    }

    /** Moons behind their planet lose the light of the star, those in front keep it. */
    private static String worlds(ShadowRenderer shadows, PlanetAPI sun, PlanetAPI host, List<Sun> suns) throws Exception {
        bands = List.of();
        byte[][] pictures = frame(shadows, true);
        double[] ratios = new double[3];
        for (int m = 1; m < 4; m++) {
            Vector2f at = planets.get(m).getLocation();
            double before = 0, after = 0;
            for (int i = 0; i < SIZE * SIZE; i++) {
                if (Math.hypot((i % SIZE + 0.5 - SIZE / 2.0) * UNITS - at.x, (i / SIZE + 0.5 - SIZE / 2.0) * UNITS - at.y) < planets.get(m).getRadius()) {
                    before += pictures[2][3 * i] & 255;
                    after += pictures[1][3 * i] & 255;
                }
            }
            ratios[m - 1] = after / before;
        }
        check(ratios[1] < 1 - 0.3 * Shadow.DARK, "a moon behind its planet keeps " + ratios[1] + " of its light");
        check(ratios[2] == 1, "a moon in front of its planet changes to " + ratios[2]);
        check(ratios[0] > 0.97 && ratios[0] < 1, "the shadow of a moon on its planet should be a sliver, but leaves " + ratios[0]);
        check(largest(pictures[2], pictures[1], (x, y) -> {
            for (PlanetAPI p : planets) {
                if (Math.hypot(x - p.getLocation().x, y - p.getLocation().y) < p.getRadius() + 10) {
                    return false;
                }
            }
            return true;
        }) == 0, "the sky beside the moons changes");
        return String.format("a white moon keeps %.2f of its light, its planet %.3f, ", ratios[1], ratios[0]) + air(shadows, sun, host);
    }

    /** Air fades into what is behind it. In 0.26.0 before its release, a dark circle showed before nebulas instead. */
    private static String air(ShadowRenderer shadows, PlanetAPI sun, PlanetAPI host) throws Exception {
        List<PlanetAPI> usual = planets;
        PlanetAPI moon = planet("jungle", 420, 150, 50, host, sun), other = planet("barren", 481, 160, 25, host, sun); // so close that it covers a part of the air
        planets = List.of(sun, host, usual.get(2), usual.get(3), other);
        byte[] airless = frame(shadows, true)[1];
        planets = List.of(sun, host, moon, usual.get(3), other);
        byte[][] pictures = frame(shadows, true);
        float outer = moon.getRadius() * 1.6f;
        double before = 0, after = 0, worst = 0;
        int covered = 0;
        for (int i = 0; i < SIZE * SIZE; i++) {
            double x = (i % SIZE + 0.5 - SIZE / 2.0) * UNITS, y = (i / SIZE + 0.5 - SIZE / 2.0) * UNITS;
            double away = Math.hypot(x - moon.getLocation().x, y - moon.getLocation().y), beside = Math.hypot(x - other.getLocation().x, y - other.getLocation().y);
            if (away < moon.getRadius() + 2 * UNITS || away > outer + 2 * UNITS) {
                continue;
            }
            for (int c = 0; c < 3; c++) {
                int back = ground[3 * i + c] & 255, bright = pictures[2][3 * i + c] & 255, dark = pictures[1][3 * i + c] & 255;
                if (beside < other.getRadius() + 2 * UNITS) {
                    if (beside < other.getRadius() - 2 * UNITS && away < outer) {
                        covered++;
                        worst = Math.max(worst, Math.abs(dark - (airless[3 * i + c] & 255))); // the background must not show through it
                    }
                    continue;
                }
                worst = Math.max(worst, Math.max(Math.min(back, bright) - dark, dark - Math.max(back, bright)));
                before += Math.abs(bright - back);
                after += Math.abs(dark - back);
            }
        }
        planets = usual;
        check(worst <= 2, "beside a moon in the shadow, the sky changes by " + worst + " of 255");
        check(covered > 20, "no other moon covers the air");
        check(before > 1000 && after < 0.75 * before && after > 0.2 * before, "the air of a moon in the shadow keeps " + after / before + " of its light");
        return String.format("its air %.2f, ", after / before);
    }

    /** What was on the screen right before the planets. */
    private static byte[] ground;

    private static Runnable warm;

    /** @param discs draws the planets as white discs. @return the screen before the shadows on the rings, after them, and before the rings */
    private static byte[][] frame(ShadowRenderer shadows, boolean discs) throws Exception {
        ShadowRenderer.Before before = new ShadowRenderer.Before(shadows);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        Random random = new Random(4);
        GL11.glBegin(GL11.GL_QUADS);
        for (int i = -SIZE / 2; i < SIZE / 2; i += 8) {
            for (int k = -SIZE / 2; k < SIZE / 2; k += 8) {
                GL11.glColor3f(random.nextFloat(), random.nextFloat(), random.nextFloat());
                GL11.glVertex2f(UNITS * i, UNITS * k);
                GL11.glVertex2f(UNITS * (i + 8), UNITS * k);
                GL11.glVertex2f(UNITS * (i + 8), UNITS * (k + 8));
                GL11.glVertex2f(UNITS * i, UNITS * (k + 8));
            }
        }
        GL11.glEnd();
        ground = pixels();
        call(before, CampaignEngineLayers.TERRAIN_2);
        if (discs) {
            for (PlanetAPI p : planets) {
                float thickness = p.getSpec().getAtmosphereThickness();
                if (thickness > 0f) { // see-through, as in the game
                    GL11.glEnable(GL11.GL_BLEND);
                    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                    GL11.glColor4f(0.4f, 0.7f, 1f, 0.6f);
                    GL11.glBegin(GL11.GL_TRIANGLE_FAN);
                    for (int i = 0; i < 64; i++) {
                        double far = p.getRadius() * (1 + 0.6 * thickness);
                        GL11.glVertex2d(p.getLocation().x + far * Math.cos(i * Math.PI / 32), p.getLocation().y + far * Math.sin(i * Math.PI / 32));
                    }
                    GL11.glEnd();
                    GL11.glDisable(GL11.GL_BLEND);
                }
                GL11.glColor3f(1, 1, 1);
                GL11.glBegin(GL11.GL_TRIANGLE_FAN);
                for (int i = 0; i < 64; i++) {
                    GL11.glVertex2d(p.getLocation().x + p.getRadius() * Math.cos(i * Math.PI / 32), p.getLocation().y + p.getRadius() * Math.sin(i * Math.PI / 32));
                }
                GL11.glEnd();
            }
        }
        byte[] sky = pixels();
        call(shadows, CampaignEngineLayers.TERRAIN_3);
        // Something that another renderer of ours adds on this layer. It must not get lost
        GL11.glDisable(GL11.GL_BLEND);
        if (!discs) {
            GL11.glColor3f(0.2f, 1f, 0.3f);
            GL11.glRectf(600, 100, 760, 160);
            sky = pixels();
        }
        call(before, CampaignEngineLayers.TERRAIN_3);
        RingLight light = (RingLight) field(ShadowRenderer.class, "ringLight").get(shadows);
        light.restore();
        if (warm != null) {
            warm.run();
        }
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        for (RingBand ring : bands) {
            ring.render(CampaignEngineLayers.RINGS, viewport);
        }
        GL11.glPopAttrib();
        byte[] lit = pixels();
        light.restore();
        call(shadows, CampaignEngineLayers.TERRAIN_4);
        byte[] after = pixels();
        light.restore();
        GLListManager.nextFrame();
        return new byte[][] {lit, after, sky};
    }

    private static void call(lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin renderer, CampaignEngineLayers layer) {
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glColor4f(0.25f, 0.5f, 0.75f, 1f);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, 0);
        renderer.render(layer, viewport);
        check(GL11.glGetError() == 0, "OpenGL reports an error on " + layer);
        check(GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) == 0 && !GL11.glIsEnabled(GL11.GL_BLEND) && !GL11.glIsEnabled(GL11.GL_TEXTURE_2D)
                && GL11.glGetInteger(GL11.GL_BLEND_DST) == GL11.GL_ONE && GL11.glGetInteger(GL11.GL_MODELVIEW_STACK_DEPTH) == 1
                && GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) == 0 && GL11.glGetInteger(GL11.GL_ATTRIB_STACK_DEPTH) == 0, "it leaves OpenGL changed on " + layer);
    }

    private static void none(ShadowRenderer shadows, String when) throws Exception {
        check(largest(frame(shadows, false)) == 0, "a shadow with " + when);
    }

    private static int largest(byte[][] pictures) {
        return largest(pictures[0], pictures[1], (x, y) -> true);
    }

    private interface Where {
        boolean counts(double x, double y);
    }

    private static int largest(byte[] a, byte[] b, Where where) {
        int most = 0;
        for (int i = 0; i < a.length; i++) {
            int k = i / 3;
            if (where.counts((k % SIZE + 0.5 - SIZE / 2.0) * UNITS, (k / SIZE + 0.5 - SIZE / 2.0) * UNITS)) {
                most = Math.max(most, Math.abs((a[i] & 255) - (b[i] & 255)));
            }
        }
        return most;
    }

    private static byte[] pixels() {
        ByteBuffer pixels = BufferUtils.createByteBuffer(SIZE * SIZE * 3);
        GL11.glReadPixels(0, 0, SIZE, SIZE, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, pixels);
        byte[] all = new byte[SIZE * SIZE * 3];
        pixels.get(all);
        return all;
    }

    // ---------------------------------------------------------------- the game's side

    /** A picture in one colour. */
    private static Texture texture(int alpha) {
        int id = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        ByteBuffer white = BufferUtils.createByteBuffer(4 * 4 * 4);
        for (int i = 0; i < 16; i++) {
            white.put((byte) 220).put((byte) 220).put((byte) 220).put((byte) alpha);
        }
        white.flip();
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, 4, 4, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, white);
        Texture texture = new Texture(GL11.GL_TEXTURE_2D, id);
        texture.setWidth(1024);
        texture.setHeight(1024);
        texture.setTextureWidth(1024);
        texture.setTextureHeight(1024);
        return texture;
    }

    /** The game's own class, as it is after loading a save. */
    private static RingBand ring(PlanetAPI around, float radius, Texture texture, Color light) throws Exception {
        RingBand ring = (RingBand) make(RingBand.class);
        for (Object[] value : new Object[][] {{"loc", around.getLocation()}, {"texture", texture}, {"color", Color.WHITE}, {"bandWidthInTexture", 256f}, {"bandWidthInEngine", 256f},
                {"middleRadius", radius}, {"spiralFactor", 2f}, {"orbitDays", 100f}, {"category", "misc"}, {"key", "rings_dust0"}, {"focus", around}, {"lightColor", light}, {"lightSource", around}}) {
            field(RingBand.class, (String) value[0]).set(ring, value[1]);
        }
        return ring;
    }

    /** All values that the game would write about it. */
    private static String saved(RingBand ring) throws Exception {
        StringBuilder text = new StringBuilder();
        for (Class<?> type = RingBand.class; type != Object.class; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                field.setAccessible(true);
                if (!java.lang.reflect.Modifier.isStatic(field.getModifiers()) && !field.getName().equals("token")) {
                    text.append(field.getName()).append('=').append(field.get(ring)).append(' ');
                }
            }
        }
        return text.toString();
    }

    private static Object make(Class<?> type) throws Exception {
        return ((sun.misc.Unsafe) field(sun.misc.Unsafe.class, "theUnsafe").get(null)).allocateInstance(type); // constructors need a running game
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        for (Class<?> type = owner; type != null; type = type.getSuperclass()) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException e) {
                // look in the class above
            }
        }
        throw new NoSuchFieldException(owner + "." + name);
    }

    /** An asteroid, or something that poses as one. */
    private static <T extends SectorEntityToken> T thing(Class<T> type, float x, float y, SectorEntityToken around, SectorEntityToken light) {
        Vector2f place = new Vector2f(x, y);
        return pretend(type, (n, a) -> switch (n) {
            case "getLocation" -> place;
            case "getOrbitFocus" -> around;
            case "getContainingLocation" -> here;
            case "getLightSource" -> light;
            case "getLightColor" -> Color.WHITE;
            default -> missing(n);
        });
    }

    private static PlanetAPI planet(String type, float x, float y, float radius, PlanetAPI around, PlanetAPI light) {
        Vector2f place = new Vector2f(x, y);
        boolean star = type.matches("(star_|black_hole|nebula).*");
        return pretend(PlanetAPI.class, (n, a) -> switch (n) {
            case "getId" -> type + x;
            case "getSpec" -> specs.get(type);
            case "isStar" -> star;
            case "getLocation" -> place;
            case "getRadius" -> radius;
            case "getOrbitFocus" -> around;
            case "getLightSource" -> light;
            case "getContainingLocation" -> here;
            case "hasTag" -> false;
            default -> missing(n);
        });
    }

    private static PlanetSpecAPI spec(String type) {
        return pretend(PlanetSpecAPI.class, (n, a) -> switch (n) {
            case "getPlanetType" -> type;
            case "isNebulaCenter" -> type.startsWith("nebula");
            case "getAtmosphereThickness" -> type.equals("jungle") ? 1f : 0f;
            case "getAtmosphereThicknessMin" -> 0f;
            default -> missing(n);
        });
    }

    private static void check(boolean right, String otherwise) {
        if (right) {
            good++;
        } else if (++bad <= 20) {
            System.out.println("> WRONG: " + otherwise);
        }
    }

    private static <T> T pretend(Class<T> type, Answer answer) {
        return type.cast(Proxy.newProxyInstance(ShadowTest.class.getClassLoader(), new Class<?>[] {type}, (proxy, method, arguments) -> switch (method.getName()) {
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == arguments[0];
            case "toString" -> type.getSimpleName();
            default -> answer.to(method.getName(), arguments);
        }));
    }

    private interface Answer {
        Object to(String method, Object[] arguments) throws Exception;
    }

    private static Object missing(String method) {
        throw new IllegalStateException("The test doesn't know " + method);
    }
}
