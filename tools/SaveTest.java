package stellarvisuals;

import java.awt.Color;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.graphics.util.Fader;
import com.fs.starfarer.campaign.CampaignPlanet;
import com.fs.starfarer.campaign.StarSystem;
import com.fs.starfarer.combat.entities.terrain.Planet;
import com.fs.starfarer.loading.SpecStore;
import com.fs.starfarer.loading.specs.PlanetSpec;
import com.fs.starfarer.settings.StarfarerSettings;
import org.json.JSONObject;
import org.lazywizard.lazylib.JSONUtils.CommonDataJSONObject;
import org.lwjgl.util.vector.Vector2f;

/**
 * Started by check_saves.py. Rebuilds the stars and planets of a save without the game, paints them with StarPainter, GiantPainter and CityPainter,
 * and compares what the game's own code would save about them. Also lets TidalRenderer turn two of them for one orbit. In the package of the mod, because it uses what is hidden from others.
 */
public class SaveTest {

    private static int good = 0, bad = 0;

    public static void main(String[] args) throws Exception {
        Path folder = Path.of(args[0]), mod = Path.of(args[1]);
        Map<String, PlanetSpec> types = loadTypes(folder);
        Map<String, String> typesBefore = new HashMap<>();
        for (var type : types.entrySet()) {
            typesBefore.put(type.getKey(), values(type.getValue()));
        }
        Map<String, CampaignPlanet> planets = new TreeMap<>();
        Map<String, List<PlanetAPI>> systems = new TreeMap<>();
        for (String line : Files.readAllLines(folder.resolve("planets.txt"))) {
            String[] parts = line.split("\t");
            CampaignPlanet planet = rebuild(parts[0], parts[1], parts[2]);
            planets.put(parts[1], planet);
            systems.computeIfAbsent(parts[1].replaceAll("(:.*|_[bc])$", ""), id -> new ArrayList<>()).add(planet);
        }
        Map<String, String> before = new HashMap<>();
        for (var planet : planets.entrySet()) {
            before.put(planet.getKey(), saved(planet.getValue()));
            check(!before.get(planet.getKey()).contains("svfx"), "the save already has something of ours: " + planet.getKey());
        }

        for (String picture : StarPainter.pictures()) {
            check(Files.exists(mod.resolve(picture)), "missing " + picture);
        }
        StarPainter stars = new StarPainter();
        GiantPainter giants = new GiantPainter();
        field(GiantPainter.class, "storms").set(giants, storms(planets));
        field(GiantPainter.class, "locked").set(giants, true);
        Map<String, PlanetSpec> starCopies = paint(stars, systems, planets), giantCopies = paint(giants, systems, planets);
        int cities = 0;
        for (CampaignPlanet planet : planets.values()) { // more than ever get lights in the game
            if (!planet.isStar() && !planet.isGasGiant()) {
                PlanetSpec copy = CityPainter.dress(planet, cities++ % 5 == 0 ? null : "graphics/svfx/cities/svfx_city_01.png", new Color(255, 230, 200));
                check(planet.getGraphics().getSpec() == copy && planet.getSpec() != copy, "city lights not only on the copy: " + planet.getId());
            }
        }

        turnWorlds(mod, planets);

        for (var planet : planets.entrySet()) {
            String after = saved(planet.getValue());
            check(after.equals(before.get(planet.getKey())), "the save changes for " + planet.getKey() + ": " + before.get(planet.getKey()) + " -> " + after);
            check(!after.contains("svfx"), "something of ours in the save: " + planet.getKey());
        }
        for (var type : types.entrySet()) {
            check(typesBefore.get(type.getKey()).equals(values(type.getValue())), "the type itself has changed: " + type.getKey());
        }
        // Would it notice? This is the mistake that must never happen
        CampaignPlanet wrong = planets.values().iterator().next();
        wrong.getSpec().setTexture("graphics/svfx/wrong.jpg");
        check(saved(wrong).contains("svfx/wrong.jpg"), "this test doesn't notice a changed planet");

        say("painted " + starCopies.size() + " stars " + pictures(starCopies, "svfx_star_"));
        say("painted " + giantCopies.size() + " giants " + pictures(giantCopies, "svfx_giant_"));
        say("city lights on " + cities + " planets");
        check(!starCopies.isEmpty() && !giantCopies.isEmpty() && cities > 0, "nothing was painted");
        giveUp(stars, starCopies, systems, planets);
        giveUp(giants, giantCopies, systems, planets);
        say(good + " checks fine, " + bad + " wrong");
    }

    /** After an error every planet has to be drawn with its own values again. */
    private static void giveUp(Object painter, Map<String, PlanetSpec> painted, Map<String, List<PlanetAPI>> systems, Map<String, CampaignPlanet> planets) throws Exception {
        List<String> ids = List.copyOf(painted.keySet());
        List<StarSystemAPI> all = new ArrayList<>();
        for (List<PlanetAPI> system : systems.values()) {
            all.add((StarSystemAPI) Proxy.newProxyInstance(SaveTest.class.getClassLoader(), new Class<?>[] {StarSystemAPI.class},
                    (self, method, values) -> method.getName().equals("getPlanets") ? system : null));
        }
        Global.setSector((SectorAPI) Proxy.newProxyInstance(SaveTest.class.getClassLoader(), new Class<?>[] {SectorAPI.class},
                (self, method, values) -> method.getName().equals("getStarSystems") ? all : null));
        Method fail = painter.getClass().getDeclaredMethod("fail", Throwable.class);
        fail.setAccessible(true);
        fail.invoke(painter, new IllegalStateException("on purpose, for the test"));
        for (String id : ids) {
            check(planets.get(id).getGraphics().getSpec() == planets.get(id).getSpec(), "still has our look after an error: " + id);
        }
    }

    /** Paints all systems, twice, and once more after the game has replaced a copy. */
    @SuppressWarnings("unchecked")
    private static Map<String, PlanetSpec> paint(Object painter, Map<String, List<PlanetAPI>> systems, Map<String, CampaignPlanet> planets) throws Exception {
        Method paint = painter.getClass().getDeclaredMethod("paint", LocationAPI.class);
        paint.setAccessible(true);
        Map<String, PlanetSpec> painted = (Map<String, PlanetSpec>) field(painter.getClass(), "painted").get(painter);
        for (List<PlanetAPI> system : systems.values()) {
            LocationAPI location = (LocationAPI) Proxy.newProxyInstance(SaveTest.class.getClassLoader(), new Class<?>[] {LocationAPI.class},
                    (self, method, values) -> method.getName().equals("getPlanets") ? system : null);
            paint.invoke(painter, location);
            Map<String, String> looks = new TreeMap<>();
            for (PlanetAPI planet : system) {
                if (painted.containsKey(planet.getId())) {
                    looks.put(planet.getId(), look(painted.get(planet.getId())));
                }
            }
            Map<String, PlanetSpec> copies = new HashMap<>(painted);
            paint.invoke(painter, location);
            check(copies.equals(painted), "painted again without a reason");
            if (looks.isEmpty()) {
                continue;
            }
            CampaignPlanet changed = planets.get(looks.keySet().iterator().next());
            changed.applySpecChanges();
            check(changed.getGraphics().getSpec() != painted.get(changed.getId()), "the game no longer replaces the copy: " + changed.getId());
            Collections.shuffle(system); // the look must not depend on the order
            paint.invoke(painter, location);
            for (var look : looks.entrySet()) {
                PlanetSpec copy = painted.get(look.getKey());
                check(look(copy).equals(look.getValue()), "another look after a change: " + look.getKey());
                check(planets.get(look.getKey()).getGraphics().getSpec() == copy, "the copy is not in use: " + look.getKey());
            }
        }
        return painted;
    }

    private static String look(PlanetSpec spec) {
        return spec.getTexture() + " " + spec.getTilt() + " " + spec.getPlanetColor() + " " + spec.getCloudTexture() + " " + spec.getCloudColor();
    }

    // ---------------------------------------------------------------- tidal lock

    private static boolean heatShows = false;

    /** TidalRenderer may turn planets only while they are drawn. The angles are saved, so they have to be the same as before right after. */
    private static void turnWorlds(Path mod, Map<String, CampaignPlanet> planets) throws Exception {
        CampaignPlanet locked = planets.get("duzahk1"), slow = planets.get("eventide");
        if (locked == null || slow == null) {
            say("Aka Mainyu or Eventide isn't in this save, their turning is not tested");
            return;
        }
        List<PlanetAPI> all = new ArrayList<>(planets.values());
        LocationAPI location = (LocationAPI) Proxy.newProxyInstance(SaveTest.class.getClassLoader(), new Class<?>[] {LocationAPI.class},
                (self, method, values) -> switch (method.getName()) {
                    case "getPlanets" -> all;
                    case "isHyperspace" -> false;
                    default -> null;
                });
        Global.setSector((SectorAPI) Proxy.newProxyInstance(SaveTest.class.getClassLoader(), new Class<?>[] {SectorAPI.class},
                (self, method, values) -> method.getName().equals("getCurrentLocation") ? location : null));
        CommonDataJSONObject settings = new CommonDataJSONObject("ours"); // what the player has set
        settings.put("svfx_tidalLock", true);
        lunalib.backend.ui.settings.LunaSettingsLoader.INSTANCE.setHasLoaded(true);
        lunalib.backend.ui.settings.LunaSettingsLoader.setSettings(new HashMap<>(Map.of("stellar_visuals", settings)));
        // The light of the game: it stands at the star, and its height swings with a Fader of the system
        Vector2f star = new Vector2f();
        SectorEntityToken light = (SectorEntityToken) Proxy.newProxyInstance(SaveTest.class.getClassLoader(), new Class<?>[] {SectorEntityToken.class},
                (self, method, values) -> switch (method.getName()) {
                    case "getLocation" -> star;
                    case "hasTag" -> false;
                    default -> null;
                });
        var unsafe = (sun.misc.Unsafe) field(sun.misc.Unsafe.class, "theUnsafe").get(null);
        Object system = unsafe.allocateInstance(StarSystem.class);
        Fader height = new Fader(1f, 10f, 10f, true, true);
        field(StarSystem.class, "lightHeight").set(system, height);
        for (CampaignPlanet planet : List.of(locked, slow)) {
            field(CampaignPlanet.class, "loc").set(planet, new Vector2f(1550f, 0f));
            field(CampaignPlanet.class, "containingLocation").set(planet, system);
            field(CampaignPlanet.class, "lightSource").set(planet, light);
        }

        TidalRenderer tides = new TidalRenderer();
        tides.heat = visible -> heatShows = visible;
        List<double[]> daySides = new ArrayList<>();
        float cloudsBefore = Float.NaN, slowBefore = Float.NaN;
        for (int i = 0; i <= 48; i++) { // one orbit, half a day apart
            locked.getGraphics().advance(5f); // the game goes on turning it
            slow.getGraphics().advance(5f);
            tides.advance(5f);
            double around = Math.toRadians(180 - 7.5 * i), up = 0.75 * (1.5 * Math.abs(1 - i / 20.0 % 2) - 0.5), length = Math.sqrt(1 + up * up);
            locked.getLocation().set((float) -Math.cos(around) * 1550f, (float) -Math.sin(around) * 1550f);
            field(Fader.class, "currBrightness").set(height, (float) Math.abs(1 - i / 20.0 % 2));
            Map<String, String> before = angles(planets);
            float[] own = {slow.getGraphics().getTilt(), slow.getGraphics().getPitch(), slow.getGraphics().getAngle(), slow.getGraphics().getCloudAngle()};

            tides.render(CampaignEngineLayers.TERRAIN_2, null);
            Map<String, String> during = angles(planets);
            check(heatShows, "Aka Mainyu has no heat at step " + i);
            during.keySet().removeIf(id -> during.get(id).equals(before.get(id)));
            check(during.containsKey("duzahk1"), "Aka Mainyu isn't turned at step " + i);
            check(i == 0 || during.containsKey("eventide"), "the clouds of Eventide are the game's at step " + i);
            during.keySet().removeAll(List.of("duzahk1", "eventide"));
            check(during.isEmpty(), "turns other planets: " + during.keySet());
            Planet globe = locked.getGraphics(), other = slow.getGraphics();
            daySides.add(onGlobe(globe, Math.cos(around) / length, Math.sin(around) / length, up / length));
            float clouds = globe.getCloudAngle() - globe.getAngle();
            check(i == 0 || near(clouds - cloudsBefore, 25f), "the wind on Aka Mainyu moved the clouds by " + (clouds - cloudsBefore));
            check(i == 0 ? near(other.getCloudAngle(), own[3]) : near(other.getCloudAngle() - slowBefore, 20f), "the clouds of Eventide jump at step " + i);
            check(other.getTilt() == own[0] && other.getPitch() == own[1] && other.getAngle() == own[2], "Eventide itself is turned");
            cloudsBefore = clouds;
            slowBefore = other.getCloudAngle();

            if (i % 2 == 0) { // the other times the end of a frame is missing, then the next one has to begin with putting them back
                tides.render(CampaignEngineLayers.TERRAIN_3, null);
            } else {
                Method putBack = TidalRenderer.class.getDeclaredMethod("putBack");
                putBack.setAccessible(true);
                tides.render(CampaignEngineLayers.TERRAIN_2, null);
                putBack.invoke(tides);
            }
            check(angles(planets).equals(before), "the game's own angles are not back at step " + i);
            check(!heatShows, "the heat still shows where the planet spins, at step " + i);
        }
        checkHeat(mod, locked, daySides.get(0));
        double wander = 0;
        for (double[] one : daySides) {
            for (double[] two : daySides) {
                wander = Math.max(wander, Math.toDegrees(Math.acos(Math.min(1, one[0] * two[0] + one[1] * two[1] + one[2] * two[2]))));
            }
        }
        check(wander < 6, "the day side of Aka Mainyu moves"); // 3 to each side
        say(String.format(java.util.Locale.ROOT, "Aka Mainyu turned once around its star, its day side stayed within %.1f degrees", wander / 2));

        // Left alone if another mod has changed it, and without a star
        Map<String, String> before = angles(planets);
        float spin = locked.getSpec().getRotation();
        locked.getSpec().setRotation(-1f);
        check(!turns(tides, planets, before, "duzahk1"), "turns a planet that another mod has changed");
        locked.getSpec().setRotation(spin);
        String surface = locked.getSpec().getTexture();
        locked.getSpec().setTexture("graphics/another_mod/gas08.png");
        check(!GiantLooks.isOurs(locked) && !turns(tides, planets, before, "duzahk1"), "turns a planet with the surface of another mod, which has no hot side");
        locked.getSpec().setTexture("graphics/kaleidoscope/planets/gas08.png");
        check(GiantLooks.isOurs(locked) && turns(tides, planets, before, "duzahk1"), "Kaleidoscope's picture keeps it from getting a hot side");
        locked.getSpec().setTexture(surface);
        field(CampaignPlanet.class, "lightSource").set(locked, null);
        check(!turns(tides, planets, before, "duzahk1"), "turns a planet without a star");
        field(CampaignPlanet.class, "lightSource").set(locked, light);
        settings.put("svfx_tidalLock", false);
        check(!turns(tides, planets, before, "duzahk1") && !turns(tides, planets, before, "eventide"), "goes on although the setting is off");
        settings.put("svfx_tidalLock", true);
        check(turns(tides, planets, before, "duzahk1"), "doesn't begin again");

        // An error in the middle, after some planets are turned already
        all.add((PlanetAPI) Proxy.newProxyInstance(SaveTest.class.getClassLoader(), new Class<?>[] {PlanetAPI.class}, (self, method, values) -> {
            throw new IllegalStateException("on purpose, for the test");
        }));
        check(!turns(tides, planets, before, "duzahk1"), "an error leaves planets turned");
        all.remove(all.size() - 1);
        check(!turns(tides, planets, before, "duzahk1"), "goes on after an error");
    }

    /** The hot side has to face the star, and only our copy may have it. @param daySide the place of the globe that faces the star */
    private static void checkHeat(Path mod, CampaignPlanet planet, double[] daySide) throws Exception {
        PlanetSpec drawn = planet.getGraphics().getSpec();
        check(drawn.getGlowTexture().equals(TidalLock.HEAT) && !drawn.isUseReverseLightForGlow(), "Aka Mainyu has no hot side: " + drawn.getGlowTexture());
        check(!planet.getSpec().getGlowTexture().contains("svfx") && planet.getSpec().isUseReverseLightForGlow(), "the heat is in the planet's own values");
        var picture = javax.imageio.ImageIO.read(mod.resolve(TidalLock.HEAT).toFile());
        int w = picture.getWidth(), h = picture.getHeight();
        double[] middle = new double[3];
        double all = 0, night = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) { // org.lwjgl.util.glu.Sphere, after the 90 degrees by which the game turns it
                double around = 2 * Math.PI * (x + 0.5) / w, down = Math.PI * (y + 0.5) / h, ring = Math.sin(down);
                double[] place = {-Math.sin(around) * ring, Math.cos(down), -Math.cos(around) * ring};
                double red = (picture.getRGB(x, y) >> 16 & 255) * ring;
                all += red;
                for (int i = 0; i < 3; i++) {
                    middle[i] += red * place[i];
                }
                if (place[0] * daySide[0] + place[1] * daySide[1] + place[2] * daySide[2] < 0) {
                    night += red;
                }
            }
        }
        double length = Math.sqrt(middle[0] * middle[0] + middle[1] * middle[1] + middle[2] * middle[2]);
        double off = Math.toDegrees(Math.acos((middle[0] * daySide[0] + middle[1] * daySide[1] + middle[2] * daySide[2]) / length));
        check(off < 15, "the hot side is " + off + " degrees beside the star");
        check(night / all < 0.1, "the night side has " + night / all + " of the red");
        say(String.format(java.util.Locale.ROOT, "the middle of the heat is %.1f degrees from the place below the star, %.1f of 100 parts are on the night side", off, 100 * night / all));
    }

    /** One frame. @return whether the planet was turned in it. Afterwards everything has to be as before */
    private static boolean turns(TidalRenderer tides, Map<String, CampaignPlanet> planets, Map<String, String> before, String id) {
        tides.render(CampaignEngineLayers.TERRAIN_2, null);
        boolean turned = !angles(planets).get(id).equals(before.get(id));
        check(!id.equals("duzahk1") || heatShows == turned, "heat on a planet that isn't turned to its star, or none on one that is");
        tides.render(CampaignEngineLayers.TERRAIN_3, null);
        check(angles(planets).equals(before) && !heatShows, "the game's own angles are not back, or the heat still shows");
        return turned;
    }

    private static Map<String, String> angles(Map<String, CampaignPlanet> planets) {
        Map<String, String> angles = new HashMap<>();
        planets.forEach((id, planet) -> {
            Planet globe = planet.getGraphics();
            angles.put(id, globe.getTilt() + " " + globe.getPitch() + " " + globe.getAngle() + " " + globe.getCloudAngle());
        });
        return angles;
    }

    /** Which place of the globe a direction hits, with the turns of Planet.render3d: tilt around z, pitch around x, angle around y. */
    private static double[] onGlobe(Planet globe, double x, double y, double z) {
        double a = Math.toRadians(-globe.getTilt()), b = Math.toRadians(-globe.getPitch()), c = Math.toRadians(-globe.getAngle());
        double x1 = x * Math.cos(a) - y * Math.sin(a), y1 = x * Math.sin(a) + y * Math.cos(a);
        double y2 = y1 * Math.cos(b) - z * Math.sin(b), z2 = y1 * Math.sin(b) + z * Math.cos(b);
        return new double[] {x1 * Math.cos(c) + z2 * Math.sin(c), y2, -x1 * Math.sin(c) + z2 * Math.cos(c)};
    }

    private static boolean near(float angle, float goal) {
        return Math.abs(Math.IEEEremainder(angle - goal, 360)) < 0.05;
    }

    /** Two of the generated gas giants, so that this look is tested as well. The game chooses others. */
    private static Set<String> storms(Map<String, CampaignPlanet> planets) {
        Set<String> storms = new HashSet<>();
        for (CampaignPlanet planet : planets.values()) {
            if (storms.size() < 2 && planet.getId().contains(":planet_") && planet.getSpec().getPlanetType().equals("gas_giant")) {
                storms.add(planet.getId());
            }
        }
        return storms;
    }

    private static Map<String, Integer> pictures(Map<String, PlanetSpec> copies, String prefix) {
        Map<String, Integer> counts = new TreeMap<>();
        copies.values().forEach(copy -> counts.merge(copy.getTexture().replaceAll(".*/|" + prefix + "|\\.\\w+$", ""), 1, Integer::sum));
        return counts;
    }

    // ---------------------------------------------------------------- the game's side

    private static Map<String, PlanetSpec> loadTypes(Path folder) throws Exception {
        JSONObject settings = new JSONObject(Files.readString(folder.resolve("settings.json")));
        for (Field field : StarfarerSettings.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == JSONObject.class) {
                field.setAccessible(true);
                if (field.get(null) == null) {
                    field.set(null, settings);
                }
            }
        }
        Method store = null; // its name isn't valid in Java
        for (Method method : SpecStore.class.getDeclaredMethods()) {
            if (Modifier.isPublic(method.getModifiers()) && Arrays.equals(method.getParameterTypes(), new Class<?>[] {Class.class, String.class, Object.class})) {
                store = method;
            }
        }
        JSONObject json = new JSONObject(Files.readString(folder.resolve("types.json")));
        Map<String, PlanetSpec> types = new HashMap<>();
        for (Iterator<?> names = json.keys(); names.hasNext();) {
            String name = (String) names.next();
            PlanetSpec type = new PlanetSpec(name, json.getJSONObject(name));
            store.invoke(null, PlanetSpec.class, name, type);
            types.put(name, type);
        }
        field(StarLooks.class, "typeDefaults").set(null, new HashMap<String, PlanetSpecAPI>(types));
        return types;
    }

    /** As CampaignPlanet.readResolve does when a save is loaded. */
    private static CampaignPlanet rebuild(String type, String id, String ownValues) throws Exception {
        var unsafe = (sun.misc.Unsafe) field(sun.misc.Unsafe.class, "theUnsafe").get(null);
        CampaignPlanet planet = (CampaignPlanet) unsafe.allocateInstance(CampaignPlanet.class); // its constructor needs a running game
        Constructor<Planet> graphics = Planet.class.getDeclaredConstructor(String.class, float.class, float.class, Vector2f.class);
        field(CampaignPlanet.class, "type").set(planet, type);
        field(CampaignPlanet.class, "id").set(planet, id);
        field(CampaignPlanet.class, "graphics").set(planet, graphics.newInstance(type, 300f, 0f, new Vector2f()));
        if (!ownValues.equals("{}")) {
            var values = new PlanetSpec.PlanetSpecDiff();
            field(PlanetSpec.PlanetSpecDiff.class, "j").set(values, ownValues);
            Method read = PlanetSpec.PlanetSpecDiff.class.getDeclaredMethod("readResolve");
            read.setAccessible(true);
            PlanetSpec.updateFromDiff(planet.getSpec(), (PlanetSpec.PlanetSpecDiff) read.invoke(values));
            planet.getGraphics().setSpec(planet.getSpec());
        }
        check(planet.getId().equals(id), "wrong ID " + id);
        return planet;
    }

    /** What the game's own code writes about a planet: every value that differs from its type. */
    private static String saved(CampaignPlanet planet) throws Exception {
        PlanetSpec own = (PlanetSpec) field(CampaignPlanet.class, "spec").get(planet);
        if (own == null) {
            return "nothing";
        }
        var values = PlanetSpec.createDiff((String) field(CampaignPlanet.class, "type").get(planet), own);
        if (values.data == null || values.data.isEmpty()) {
            return "nothing";
        }
        Method write = PlanetSpec.PlanetSpecDiff.class.getDeclaredMethod("writeReplace");
        write.setAccessible(true);
        write.invoke(values);
        return String.valueOf(field(PlanetSpec.PlanetSpecDiff.class, "j").get(values));
    }

    private static String values(PlanetSpec spec) throws Exception {
        Map<String, String> values = new TreeMap<>();
        for (Field field : PlanetSpec.class.getFields()) {
            values.put(field.getName(), String.valueOf(field.get(spec)));
        }
        return values.toString();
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

    private static void check(boolean right, String fault) {
        if (right) {
            good++;
        } else if (bad++ < 20) {
            say("WRONG: " + fault);
        }
    }

    private static void say(String line) {
        System.out.println("> " + line);
    }
}
