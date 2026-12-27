package stellarvisuals;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import javax.imageio.ImageIO;

import com.fs.graphics.Texture;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamageType;
import com.fs.starfarer.api.combat.FluxTrackerAPI;
import com.fs.starfarer.api.combat.MutableShipStatsAPI;
import com.fs.starfarer.api.combat.MutableStat;
import com.fs.starfarer.api.combat.ShieldAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.Pbuffer;
import org.lwjgl.opengl.PixelFormat;
import org.lwjgl.util.vector.Vector2f;

/**
 * Started by check_shields.py. Tests ShieldPicture with the game's own shield class, and ShieldRenderer with ships that only pretend to be some.
 * In the package of the mod, because it uses what is hidden from others.
 */
public class ShieldTest {

    private static final int SIZE = 256;
    private static final CombatEngineLayers BEFORE = CombatEngineLayers.BELOW_SHIPS_LAYER, AFTER = CombatEngineLayers.BELOW_INDICATORS_LAYER;
    private static final float DT = 1 / 60f;

    private static int good = 0, bad = 0;

    public static void main(String[] args) throws Exception {
        Path jar = Path.of(args[0]), mod = Path.of(args[1]);
        pretendSettings(mod);
        pictures(jar);

        Pbuffer buffer = new Pbuffer(SIZE, SIZE, new PixelFormat(8, 0, 0), null);
        buffer.makeCurrent();
        GL11.glViewport(0, 0, SIZE, SIZE);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glOrtho(-SIZE / 2f, SIZE / 2f, -SIZE / 2f, SIZE / 2f, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        sprites.put("svfx_fx/shield", texture(mod.resolve("graphics/svfx/fx/svfx_fx_shield.png")));

        withoutShaders();
        Field allowed = ShaderLib.class.getDeclaredField("shadersAllowed"), enabled = Class.forName("org.dark.shaders.util.GraphicsLibSettings").getDeclaredField("enableShaders");
        for (Field field : List.of(allowed, enabled)) {
            field.setAccessible(true);
            field.set(null, true);
        }
        check(FlameShader.SHIELD.program() != 0, "the shader doesn't load");
        layers();
        crashes();
        switchedOff(enabled);
        life();
        System.out.println("> " + good + " right, " + bad + " wrong");
        buffer.destroy();
    }

    private static void check(boolean fine, String fault) {
        if (fine) {
            good++;
        } else {
            bad++;
            System.out.println("> WRONG: " + fault);
        }
    }

    // ---------------------------------------------------------------- pictures

    /** Refuses what the game refuses to load for mods. */
    private static final class Strict extends URLClassLoader {
        Strict(URL jar) {
            super(new URL[]{jar}, ShieldTest.class.getClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("java.lang.reflect") || name.startsWith("java.io.File")) {
                throw new SecurityException("refused " + name);
            }
            if (name.startsWith("stellarvisuals.")) {
                Class<?> loaded = findLoadedClass(name);
                return loaded != null ? loaded : findClass(name);
            }
            return super.loadClass(name, resolve);
        }
    }

    private static void pictures(Path jar) throws Exception {
        Field theUnsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        var unsafe = (sun.misc.Unsafe) theUnsafe.get(null);
        Class<?> shieldClass = Class.forName("com.fs.starfarer.combat.systems.G");
        check(ShieldAPI.class.isAssignableFrom(shieldClass), shieldClass + " isn't the game's shield any more, look for its new name");
        List<Field> fields = new ArrayList<>();
        for (Field field : shieldClass.getDeclaredFields()) {
            if (field.getType() == Texture.class) {
                field.setAccessible(true);
                fields.add(field);
            }
        }
        check(fields.size() == 3, "a shield has " + fields.size() + " pictures instead of 3 (body, ring, edge)");
        int body = 1000;
        for (String size : List.of("64", "128c", "256")) {
            sprites.put("graphics/fx/shields" + size + ".png", body++);
        }
        var constructor = new Strict(jar.toUri().toURL()).loadClass("stellarvisuals.ShieldPicture").getDeclaredConstructor(ShieldAPI.class);
        constructor.setAccessible(true);
        Object pictures = constructor.newInstance(unsafe.allocateInstance(shieldClass));
        var isFromGame = pictures.getClass().getDeclaredMethod("isFromGame", ShieldAPI.class);
        isFromGame.setAccessible(true);
        for (int[] ids : new int[][]{{1002, 90, 91}, {1001, 90, 91}, {1000, 90, 91}, {50, 90, 91}, {0, 0, 0}}) {
            for (int turn = 0; turn < 3; turn++) { // whichever field holds the body
                Object shield = unsafe.allocateInstance(shieldClass);
                for (int i = 0; i < 3 && ids[i] > 0; i++) {
                    fields.get((i + turn) % 3).set(shield, new Texture(GL11.GL_TEXTURE_2D, ids[i]));
                }
                check(isFromGame.invoke(pictures, shield).equals(ids[0] >= 1000), "takes a shield with the pictures " + Arrays.toString(ids) + " for the wrong kind");
            }
        }
        ShieldAPI other = pretend(ShieldAPI.class, Map.of());
        check(isFromGame.invoke(pictures, other).equals(false), "takes a mod's own shield class for the game's");
        try {
            constructor.newInstance(other);
            check(false, "accepts a class without pictures");
        } catch (InvocationTargetException e) {
            check(e.getCause() instanceof IllegalStateException, "unexpected " + e.getCause());
        }
    }

    // ---------------------------------------------------------------- stand-ins

    private static final Map<String, Integer> sprites = new HashMap<>();

    /** Anything that isn't in the map throws, so that a test never passes because of a made up answer. */
    @SuppressWarnings("unchecked")
    private static <T> T pretend(Class<T> kind, Map<String, Function<Object[], Object>> answers) {
        return (T) Proxy.newProxyInstance(ShieldTest.class.getClassLoader(), new Class<?>[]{kind}, (self, method, args) -> {
            switch (method.getName()) {
                case "equals": return self == args[0];
                case "hashCode": return System.identityHashCode(self);
                case "toString": return kind.getSimpleName();
                default:
            }
            var answer = answers.get(method.getName());
            if (answer == null) {
                throw new UnsupportedOperationException(kind.getSimpleName() + "." + method.getName());
            }
            return answer.apply(args);
        });
    }

    private static void pretendSettings(Path mod) {
        Global.setSettings(pretend(SettingsAPI.class, Map.of(
                "getSprite", args -> {
                    Integer id = sprites.get(args.length == 1 ? args[0] : args[0] + "/" + args[1]);
                    return pretend(SpriteAPI.class, Map.of("getTextureId", none -> id));
                },
                "loadText", args -> {
                    try {
                        return Files.readString(mod.resolve((String) args[0]));
                    } catch (java.io.IOException e) {
                        throw new IllegalStateException(e);
                    }
                })));
    }

    /** One ship with a shield. Its values can be changed at any time. */
    private static final class Ship {
        final EnumSet<CombatEngineLayers> layers;
        CombatEngineLayers layer;
        boolean hidden = false, scriptHides = false, invisible = false, skipsShield = false, alien = false;
        boolean on = true, overloaded = false, drawingFails = false, movingFails = false;
        float open = 1f, flux = 0f;
        Vector2f at = new Vector2f(-40, 0), copy = null;
        int changes = 0;
        final ShipAPI api;

        Ship(CombatEngineLayers layer, CombatEngineLayers... active) {
            this.layer = layer;
            layers = EnumSet.of(active.length > 0 ? active[0] : layer, active);
            layers.add(CombatEngineLayers.FF_INDICATORS_LAYER);
            Map<String, Function<Object[], Object>> shield = new HashMap<>();
            shield.put("isOn", a -> on);
            shield.put("getArc", a -> {
                if (movingFails) throw new IllegalStateException("on purpose");
                return 240f;
            });
            shield.put("getActiveArc", a -> on ? 240f * open : 0f);
            shield.put("getUnfoldTime", a -> 1f);
            shield.put("getRadius", a -> 60f);
            shield.put("getFacing", a -> 90f);
            shield.put("getFluxPerPointOfDamage", a -> 0.8f);
            shield.put("getLocation", a -> new Vector2f(at));
            shield.put("isSkipRendering", a -> skipsShield);
            shield.put("getRingColor", a -> Color.WHITE);
            shield.put("getInnerColor", a -> {
                if (drawingFails) throw new IllegalStateException("on purpose");
                return new Color(125, 125, 255, 75);
            });
            ShieldAPI shieldApi = pretend(ShieldAPI.class, shield);
            MutableShipStatsAPI stats = pretend(MutableShipStatsAPI.class, Map.of("getTimeMult", a -> new MutableStat(1f), "getShieldDamageTakenMult", a -> new MutableStat(1f)));
            FluxTrackerAPI tracker = pretend(FluxTrackerAPI.class, Map.of("isOverloaded", a -> overloaded));
            Map<String, Function<Object[], Object>> hull = new HashMap<>();
            hull.put("hasTag", a -> alien && a[0].equals("omega"));
            hull.put("getSourceMod", a -> null);
            hull.put("getShipFilePath", a -> null);
            ShipHullSpecAPI spec = pretend(ShipHullSpecAPI.class, hull);
            Map<String, Function<Object[], Object>> ship = new HashMap<>();
            ship.put("getShield", a -> shieldApi);
            ship.put("getHullSpec", a -> spec);
            ship.put("getHullSize", a -> ShipAPI.HullSize.CRUISER);
            ship.put("getId", a -> "ship");
            ship.put("getLayer", a -> this.layer);
            ship.put("getActiveLayers", a -> layers);
            ship.put("getLocation", a -> at);
            ship.put("getCopyLocation", a -> copy);
            ship.put("getMutableStats", a -> stats);
            ship.put("getFluxTracker", a -> tracker);
            ship.put("getFluxLevel", a -> flux);
            ship.put("isAlive", a -> true);
            ship.put("wasRemoved", a -> false);
            ship.put("isLanding", a -> false);
            ship.put("isLiftingOff", a -> false);
            ship.put("isDoNotRender", a -> invisible);
            for (String alpha : List.of("getAlphaMult", "getExtraAlphaMult", "getExtraAlphaMult2", "getCombinedAlphaMult")) {
                ship.put(alpha, a -> 1f);
            }
            ship.put("isDoNotRenderShield", a -> hidden);
            ship.put("setDoNotRenderShield", a -> {
                hidden = (Boolean) a[0];
                changes++;
                return null;
            });
            api = pretend(ShipAPI.class, ship);
        }
    }

    private static final class Battle {
        final Ship ship;
        final ShieldRenderer renderer;
        final ViewportAPI viewport = pretend(ViewportAPI.class, Map.of("getViewMult", a -> 1f, "getAlphaMult", a -> 1f, "isNearViewport", a -> true));

        Battle(Ship ship) {
            this.ship = ship;
            Map<String, Object> data = new HashMap<>();
            CombatEngineAPI engine = pretend(CombatEngineAPI.class, Map.of("getShips", a -> List.of(ship.api), "getCustomData", a -> data));
            Global.setCombatEngine(engine);
            renderer = new ShieldRenderer(engine, 1f);
        }

        void advance(float seconds) {
            for (float t = 0f; t < seconds; t += DT) {
                renderer.advance(DT);
            }
        }

        /**
         * Draws one frame.
         *
         * @param hides whether the game's shield has to be switched off while the game draws ships
         * @return in which layers something of ours came
         */
        EnumSet<CombatEngineLayers> frame(boolean hides, String what) {
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
            EnumSet<CombatEngineLayers> found = EnumSet.noneOf(CombatEngineLayers.class);
            boolean was = ship.hidden;
            byte[] before = pixels();
            for (CombatEngineLayers layer : CombatEngineLayers.values()) {
                if (renderer.getActiveLayers().contains(layer)) {
                    renderer.render(layer, viewport);
                }
                boolean open = layer.compareTo(BEFORE) >= 0 && layer.compareTo(AFTER) < 0;
                if (!ship.drawingFails) {
                    check(ship.hidden == (was || hides && open), what + ": the game's shield is " + (ship.hidden ? "off" : "on") + " after " + layer);
                }
                byte[] now = pixels();
                if (!Arrays.equals(before, now)) {
                    found.add(layer);
                }
                before = now;
            }
            check(ship.hidden == was, what + ": the game's shield isn't put back");
            check(GL11.glGetError() == 0, what + ": GL error");
            check(GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM) == 0 && GL11.glGetInteger(GL11.GL_ATTRIB_STACK_DEPTH) == 0, what + ": leaves GL in a mess");
            return found;
        }
    }

    // ---------------------------------------------------------------- the renderer

    private static void withoutShaders() {
        Battle battle = new Battle(new Ship(CombatEngineLayers.CRUISERS_LAYER));
        battle.advance(1f);
        check(battle.frame(false, "without shaders").isEmpty() && battle.ship.changes == 0, "without shaders: does something");
    }

    private static void layers() {
        CombatEngineLayers phased = CombatEngineLayers.PHASED_SHIPS_LAYER, station = CombatEngineLayers.STATION_WEAPONS_LAYER;
        CombatEngineLayers capital = CombatEngineLayers.CAPITAL_SHIPS_LAYER;
        expect("capital ship", new Ship(capital), CombatEngineLayers.CRUISERS_LAYER);
        expect("cruiser", new Ship(CombatEngineLayers.CRUISERS_LAYER), CombatEngineLayers.DESTROYERS_LAYER);
        expect("destroyer", new Ship(CombatEngineLayers.DESTROYERS_LAYER), CombatEngineLayers.FRIGATES_LAYER);
        expect("frigate", new Ship(CombatEngineLayers.FRIGATES_LAYER), CombatEngineLayers.BELOW_PHASED_SHIPS_LAYER);
        expect("fighter", new Ship(CombatEngineLayers.FIGHTERS_LAYER), CombatEngineLayers.BELOW_INDICATORS_LAYER);
        expect("module below its ship", new Ship(CombatEngineLayers.UNDER_SHIPS_LAYER), CombatEngineLayers.ASTEROIDS_LAYER);
        expect("phased ship", new Ship(CombatEngineLayers.CRUISERS_LAYER, phased), station);
        expect("ship with modules", new Ship(capital, capital, station), CombatEngineLayers.CONTRAILS_LAYER);

        Ship ship = new Ship(CombatEngineLayers.ABOVE_SHIPS_LAYER);
        expect("ship that a script has moved up", ship, null);
        ship = new Ship(capital);
        ship.alien = true;
        expect("alien", ship, null);
        ship = new Ship(capital);
        ship.hidden = true;
        expect("shield that a script hides", ship, null);
        check(ship.changes == 0, "touches a shield that a script hides");
        ship = new Ship(capital);
        ship.invisible = true;
        expect("invisible ship", ship, null);
        ship = new Ship(capital);
        ship.skipsShield = true;
        expect("shield that isn't drawn", ship, null);
        ship = new Ship(capital);
        ship.on = false;
        expect("shield that is off", ship, null);
    }

    private static void expect(String what, Ship ship, CombatEngineLayers where) {
        Battle battle = new Battle(ship);
        battle.advance(1.2f);
        for (int i = 0; i < 2; i++) {
            EnumSet<CombatEngineLayers> found = battle.frame(where != null, what);
            check(found.equals(where == null ? EnumSet.noneOf(CombatEngineLayers.class) : EnumSet.of(where)), what + ": drawn on " + found + " instead of " + where);
        }
        check(ShieldRenderer.otherGlow(ship.api) == (where != null ? ShieldSkin.OTHER_GLOW : 1f), what + ": wrong strength of the glow at hits");
        check(battle.renderer.toString().endsWith(" 0 restored late"), what + ": " + battle.renderer);
    }

    private static void crashes() {
        Ship ship = new Ship(CombatEngineLayers.CRUISERS_LAYER);
        Battle battle = new Battle(ship);
        battle.advance(1f);
        ship.drawingFails = true;
        battle.frame(true, "crash while drawing");
        check(!ship.hidden && ship.changes == 2, "crash while drawing: the game's shield doesn't come back");
        ship.drawingFails = false;
        check(battle.frame(false, "after a crash").isEmpty() && ship.changes == 2, "goes on after a crash");
        check(ShieldRenderer.otherGlow(ship.api) == 1f, "weak glow at hits after a crash");

        ship = new Ship(CombatEngineLayers.CRUISERS_LAYER);
        battle = new Battle(ship);
        battle.advance(1f);
        ship.movingFails = true;
        battle.advance(DT);
        check(battle.frame(false, "crash while moving").isEmpty(), "goes on after a crash while moving");

        ship = new Ship(CombatEngineLayers.CRUISERS_LAYER);
        battle = new Battle(ship);
        battle.advance(1f);
        String answer = new ShieldHits(battle.renderer).modifyDamageTaken(null, ship.api, pretend(DamageAPI.class, Map.of()), new Vector2f(), true); // knows nothing
        check(answer == null && battle.frame(false, "crash at a hit").isEmpty(), "goes on after a crash at a hit");
    }

    /** The player can switch shaders off in the middle of a battle. */
    private static void switchedOff(Field enabled) throws Exception {
        Ship ship = new Ship(CombatEngineLayers.CRUISERS_LAYER);
        Battle battle = new Battle(ship);
        battle.advance(1f);
        check(!battle.frame(true, "before shaders are switched off").isEmpty(), "draws nothing before shaders are switched off");
        int changes = ship.changes;
        enabled.set(null, false);
        check(battle.frame(false, "shaders switched off").isEmpty() && ship.changes == changes, "goes on drawing after shaders are switched off");
        enabled.set(null, true);
        check(!battle.frame(true, "shaders on again").isEmpty(), "draws nothing after shaders are on again");
    }

    private static void life() {
        Ship ship = new Ship(CombatEngineLayers.CRUISERS_LAYER);
        Battle battle = new Battle(ship);
        battle.advance(1f);
        battle.frame(true, "calm");
        byte[] calm = pixels();
        battle.frame(true, "paused");
        check(Arrays.equals(calm, pixels()), "moves while the game is paused");

        DamageAPI damage = pretend(DamageAPI.class, Map.of("getDamage", a -> 500f, "isDps", a -> false, "getType", a -> DamageType.KINETIC));
        var hits = new ShieldHits(battle.renderer);
        check(hits.modifyDamageTaken(null, ship.api, damage, new Vector2f(-40, 60), true) == null, "changes the damage");
        check(hits.modifyDamageTaken(null, ship.api, damage, null, true) == null, "changes the damage");
        battle.advance(3 * DT);
        battle.frame(true, "hit");
        double light = light(pixels(), -1000, 1000), before = light(calm, -1000, 1000);
        check(light > 1.05 * before, "a hit doesn't show: " + before + " -> " + light);
        check(battle.renderer.toString().contains(", 1 hits"), "counts hits wrongly: " + battle.renderer);

        ship.copy = new Vector2f(60, 0);
        battle.frame(true, "copy");
        check(light(pixels(), 40, 80) > 0.2 * light, "no shield at the other end of a jump");
        ship.copy = null;

        ship.on = false;
        ship.overloaded = true;
        battle.advance(0.2f);
        battle.frame(true, "overload");
        check(light(pixels(), -1000, 1000) > 0, "an overload shows no pieces");
        battle.advance(0.4f);
        check(battle.frame(false, "after an overload").isEmpty(), "something is left 0.6 s after an overload");
        check(battle.renderer.toString().contains("1 overloads"), "counts overloads wrongly: " + battle.renderer);

        ship.overloaded = false;
        ship.on = true;
        battle.advance(1f);
        battle.frame(true, "on again");
        check(light(pixels(), -1000, 1000) > 0.8 * before, "doesn't come back after an overload");
        ship.on = false;
        battle.advance(0.1f);
        battle.frame(true, "off");
        check(light(pixels(), -1000, 1000) > 0, "is gone at once when switched off");
        battle.advance(0.3f);
        check(battle.frame(false, "long off").isEmpty(), "something is left 0.4 s after it was switched off");
    }

    // ---------------------------------------------------------------- pixels

    private static byte[] pixels() {
        ByteBuffer data = BufferUtils.createByteBuffer(SIZE * SIZE * 3);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
        GL11.glReadPixels(0, 0, SIZE, SIZE, GL11.GL_RGB, GL11.GL_UNSIGNED_BYTE, data);
        byte[] result = new byte[data.capacity()];
        data.get(result);
        return result;
    }

    /** @param from first and last column that counts, in units from the middle */
    private static double light(byte[] pixels, int from, int to) {
        double sum = 0;
        for (int i = 0; i < pixels.length; i++) {
            int x = i / 3 % SIZE - SIZE / 2;
            sum += x >= from && x <= to ? pixels[i] & 0xff : 0;
        }
        return sum;
    }

    private static int texture(Path file) throws Exception {
        BufferedImage image = ImageIO.read(file.toFile());
        ByteBuffer data = BufferUtils.createByteBuffer(image.getWidth() * image.getHeight() * 4);
        for (int y = image.getHeight() - 1; y >= 0; y--) {
            for (int x = 0; x < image.getWidth(); x++) {
                int p = image.getRGB(x, y);
                data.put((byte) (p >> 16)).put((byte) (p >> 8)).put((byte) p).put((byte) (p >> 24));
            }
        }
        data.flip();
        int id = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, image.getWidth(), image.getHeight(), 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, data);
        return id;
    }
}
