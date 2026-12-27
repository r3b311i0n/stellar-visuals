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
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.campaign.CampaignPlanet;
import com.fs.starfarer.combat.entities.terrain.Planet;
import com.fs.starfarer.loading.SpecStore;
import com.fs.starfarer.loading.specs.PlanetSpec;
import com.fs.starfarer.settings.StarfarerSettings;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

/**
 * Started by check_saves.py. Rebuilds the stars and planets of a save without the game, paints them with StarPainter, GiantPainter and CityPainter,
 * and compares what the game's own code would save about them. In the package of the mod, because it uses what is hidden from others.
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
        Map<String, PlanetSpec> starCopies = paint(stars, systems, planets), giantCopies = paint(giants, systems, planets);
        int cities = 0;
        for (CampaignPlanet planet : planets.values()) { // more than ever get lights in the game
            if (!planet.isStar() && !planet.isGasGiant()) {
                PlanetSpec copy = CityPainter.dress(planet, cities++ % 5 == 0 ? null : "graphics/svfx/cities/svfx_city_01.png", new Color(255, 230, 200));
                check(planet.getGraphics().getSpec() == copy && planet.getSpec() != copy, "city lights not only on the copy: " + planet.getId());
            }
        }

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
