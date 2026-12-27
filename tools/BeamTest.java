package stellarvisuals;

import java.awt.Color;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.BeamEffectPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.impl.combat.TachyonLanceEffect;
import com.fs.starfarer.api.loading.BeamWeaponSpecAPI;
import org.lwjgl.util.vector.Vector2f;

/**
 * Started by check_beams.py. Tests BeamWatch and BeamGlow with ships, weapons and beams that only pretend to be some.
 * In the package of the mod, because it uses what is hidden from others.
 */
public class BeamTest {

    private static final float DT = 1 / 60f;

    private static int good = 0, bad = 0;

    private static final List<BeamAPI> beams = new ArrayList<>();
    private static final List<Ship> gone = new ArrayList<>();
    private static BeamWatch watch;
    private static boolean engineBreaks;

    public static void main(String[] args) {
        rules();
        course();
        bursts();
        barrels();
        places();
        ends();
        faults();
        System.out.println("> " + good + " right, " + bad + " wrong");
    }

    /** Which beams get light. */
    private static void rules() {
        wanted(gun(), true, "a normal beam");
        Gun g = gun();
        g.effect = new TachyonLanceEffect();
        wanted(g, true, "a beam with a script of the game");
        g = gun();
        g.effect = pretend(BeamEffectPlugin.class, Map.of());
        wanted(g, false, "a beam with a script of a mod");
        g = gun();
        g.plugin = (amount, engine, weapon) -> { };
        wanted(g, false, "a weapon with a script of a mod");
        g = gun();
        g.decorative = true;
        wanted(g, false, "a lamp");
        g = gun();
        g.damage = 1f;
        wanted(g, false, "an aiming laser");
        g = gun();
        g.width = 6f;
        wanted(g, false, "the aiming laser of the Dragonfire");
        g = gun();
        g.width = 8f;
        wanted(g, true, "the thin beams of the Paladin");
        g = gun();
        g.colour = new Color(255, 0, 0, 0);
        wanted(g, false, "a transparent beam");
        g = gun();
        g.colour = new Color(0, 0, 0);
        wanted(g, false, "a black beam");
        g = gun();
        g.darkCore = true;
        wanted(g, false, "a beam with a dark core");
        g = gun();
        g.colour = null;
        wanted(g, false, "a beam without a colour");
        for (String tag : BlastWatch.ALIEN) {
            g = gun();
            g.tag = tag;
            wanted(g, false, "a weapon of " + tag);
        }
        g = gun();
        g.ship.noFlash = true;
        wanted(g, false, "a ship without muzzle flashes");
        g = gun();
        g.ship.piece = true;
        wanted(g, false, "a piece of a wreck");
        g = gun();
        g.ship.alpha = 0f;
        wanted(g, false, "an invisible ship");

        start();
        beams.add(pretend(BeamAPI.class, Map.of("getWeapon", () -> null, "getBrightness", () -> 1f)));
        frames(10);
        check(watch.look().alive() == 0 && isHealthy(), "a beam of a script, without a weapon");
    }

    private static void wanted(Gun g, boolean wanted, String what) {
        start();
        g.fire(1f);
        frames(10);
        check(watch.look().alive() > 0 == wanted && isHealthy(), what + (wanted ? " has no light" : " has light"));
    }

    /** It rises, flares up, stays, and cools down. */
    private static void course() {
        start();
        Gun g = gun();
        g.fire(1f);
        frames(2); // the first only finds the beam
        float early = light(), first = 0f;
        for (int i = 0; i < 10; i++) {
            frame();
            first = Math.max(first, light());
        }
        frames(60);
        float steady = light();
        check(early > 0f && early < 0.6f * steady, "a beam that starts at full strength has its whole light at once: " + early + " of " + steady);
        check(first > 1.3f * steady, "the first moment isn't brighter: " + first + ", then " + steady);
        frames(1);
        check(Math.abs(light() / steady - 1f) < 0.1f, "a steady beam flickers");
        float half = 0.5f;
        g.brightness = half;
        frames(30);
        check(light() < 0.45f * steady, "a weak beam has too much light: " + light() + " of " + steady);
        g.brightness = 1f;
        frames(30);
        g.cease();
        frame();
        check(light() < steady && light() > 0.2f * steady, "the light doesn't fade slowly: " + light() + " of " + steady);
        for (int p = 0; p < watch.look().alive(); p++) {
            check(watch.look().x[p] < g.muzzle(0).x + 5f, "light hangs in space without its beam");
        }
        frames(60);
        check(watch.look().alive() == 0, "the light never ends");

        // While the game is paused, nothing advances
        start();
        g = gun();
        g.fire(1f);
        frames(30);
        float before = light();
        for (int i = 0; i < 100; i++) {
            watch.look();
        }
        check(light() == before, "the light changes while the game is paused");
    }

    /** Each burst makes new beams. */
    private static void bursts() {
        start();
        Gun g = gun();
        float least = Float.MAX_VALUE;
        for (int burst = 0; burst < 10; burst++) {
            g.fire(1f);
            frames(12);
            g.cease();
            for (int i = 0; i < 6; i++) {
                frame();
                least = burst > 0 ? Math.min(least, light()) : least;
            }
        }
        check(least > 0f, "the lens goes dark between bursts");
        check(watch.toString().startsWith("1 "), "every burst counts as another light: " + watch);
    }

    private static void barrels() {
        start();
        Gun one = gun();
        one.fire(1f);
        frames(60);
        float single = light();
        start();
        Gun five = gun();
        five.barrels = 5;
        five.fire(1f);
        frames(60);
        check(watch.toString().startsWith("5 "), "five barrels: " + watch);
        check(light() > 1.5f * single && light() < 3f * single, "five barrels have " + light() / single + " times the light of one");

        // More than there is room for
        start();
        for (int i = 0; i < 40; i++) {
            Gun g = gun();
            g.barrels = 5;
            g.fire(1f);
        }
        frames(30);
        check(isHealthy() && watch.look().alive() > 0, "too many beams");
    }

    /** It stays at its barrel. */
    private static void places() {
        start();
        Gun g = gun();
        g.fire(1f);
        frames(20);
        for (int i = 0; i < 20; i++) {
            g.ship.location.x += 7f;
            g.angle += 2f;
            frame();
            near(g.muzzle(0), "a moving ship");
        }
        g.cease();
        for (int i = 0; i < 6; i++) {
            g.ship.location.x += 7f;
            g.angle += 2f;
            frame();
            near(g.muzzle(0), "a moving ship after the beam");
        }

        // The beam of a warhead swings although the weapon doesn't turn
        start();
        g = gun();
        g.swing = 30f;
        g.fire(1f);
        frames(20);
        check(Math.abs(watch.look().angle[0] - 30f) < 0.1f, "the light doesn't follow a beam that swings: " + watch.look().angle[0]);
        g.cease();
        frame();
        check(Math.abs(watch.look().angle[0] - 30f) < 0.1f, "the light turns back when a beam that swings ends: " + watch.look().angle[0]);
    }

    private static void near(Vector2f muzzle, String what) {
        FxPool light = watch.look();
        boolean near = light.alive() > 0;
        for (int p = 0; p < light.alive(); p++) {
            near &= Math.hypot(light.x[p] - muzzle.x, light.y[p] - muzzle.y) < 2.5f * 20f;
        }
        check(near, what + ": the light isn't at the muzzle");
    }

    private static void ends() {
        // A ship that is gone, and the drone that carries a warhead
        start();
        Gun g = gun();
        g.fire(1f);
        frames(20);
        Vector2f last = new Vector2f(g.muzzle(0));
        g.cease();
        gone.add(g.ship);
        g.ship.location.set(9999f, 9999f);
        frame();
        near(last, "a ship that is gone");
        frames(60);
        check(watch.look().alive() == 0 && isHealthy(), "the light of a ship that is gone never ends");

        // A ship that fades out must not be given away
        start();
        g = gun();
        g.fire(1f);
        frames(20);
        float before = light();
        g.ship.alpha = 0.3f;
        frame();
        check(light() < 0.4f * before, "the light doesn't fade with its ship");
        g.cease();
        g.ship.alpha = 0f;
        frame();
        check(watch.look().alive() == 0, "light at an invisible ship");
    }

    private static void faults() {
        start();
        Gun g = gun();
        g.fire(1f);
        frames(20);
        engineBreaks = true;
        frame();
        engineBreaks = false;
        check(watch.look().alive() == 0, "light is left behind after a fault");
        frames(20);
        check(watch.look().alive() == 0, "it goes on after a fault");
    }

    // ---------------------------------------------------------------- what the game does

    private static void start() {
        beams.clear();
        gone.clear();
        engineBreaks = false;
        CombatEngineAPI engine = type(CombatEngineAPI.class, (name, args) -> switch (name) {
            case "getBeams" -> {
                if (engineBreaks) throw new IllegalStateException("on purpose");
                yield beams;
            }
            case "isEntityInPlay" -> gone.stream().noneMatch(ship -> ship.api == args[0]);
            default -> missing(name);
        });
        watch = new BeamWatch(engine, 1f);
    }

    /** The game first moves everything, then draws. */
    private static void frame() {
        watch.advance(DT);
        watch.look();
    }

    private static void frames(int number) {
        for (int i = 0; i < number; i++) {
            frame();
        }
    }

    /** A fault inside BeamWatch would only show in the log. */
    private static boolean isHealthy() {
        try {
            var broken = BeamWatch.class.getDeclaredField("broken");
            broken.setAccessible(true);
            return !broken.getBoolean(watch);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** All light together. */
    private static float light() {
        FxPool light = watch.look();
        float sum = 0f;
        for (int p = 0; p < light.alive(); p++) {
            sum += light.alpha[p] * light.size[p] * light.size[p] * light.stretch[p];
        }
        return sum;
    }

    private static Gun gun() {
        return new Gun(new Ship());
    }

    private static final class Ship {
        final Vector2f location = new Vector2f(500f, 300f);
        float alpha = 1f;
        boolean piece, noFlash;
        final ShipHullSpecAPI hull = type(ShipHullSpecAPI.class, (name, args) -> name.equals("hasTag") ? false : missing(name));
        final ShipAPI api = pretend(ShipAPI.class, Map.of("getAlphaMult", () -> alpha, "getExtraAlphaMult", () -> 1f, "getExtraAlphaMult2", () -> 1f,
                "isLanding", () -> false, "isLiftingOff", () -> false, "isPiece", () -> piece, "isNoMuzzleFlash", () -> noFlash, "getHullSpec", () -> hull));
    }

    private static final class Gun {
        Ship ship;
        float damage = 200f, width = 20f, angle = 0f, swing = 0f, brightness = 1f;
        int barrels = 1;
        boolean decorative, darkCore;
        Color colour = new Color(25, 75, 155);
        String tag;
        BeamEffectPlugin effect;
        com.fs.starfarer.api.combat.EveryFrameWeaponEffectPlugin plugin;
        List<BeamAPI> firing = new ArrayList<>();
        final BeamWeaponSpecAPI spec = type(BeamWeaponSpecAPI.class, (name, args) -> switch (name) {
            case "getDamagePerSecond" -> damage;
            case "isDarkCore" -> darkCore;
            case "getEffectClassName" -> effect == null ? null : effect.getClass().getName();
            case "hasTag" -> args[0].equals(tag);
            default -> missing(name);
        });
        final WeaponAPI api = type(WeaponAPI.class, (name, args) -> switch (name) {
            case "getShip" -> ship.api;
            case "getSpec" -> spec;
            case "isDecorative" -> decorative;
            case "getEffectPlugin" -> plugin;
            case "getCurrAngle" -> angle;
            case "getBeams" -> new ArrayList<>(firing);
            case "getFirePoint" -> muzzle((int) args[0]);
            default -> missing(name);
        });

        Gun(Ship ship) {
            this.ship = ship;
        }

        Vector2f muzzle(int barrel) {
            double turned = Math.toRadians(angle);
            float x = 15f, y = 8f * barrel;
            return new Vector2f(ship.location.x + x * (float) Math.cos(turned) - y * (float) Math.sin(turned), ship.location.y + x * (float) Math.sin(turned) + y * (float) Math.cos(turned));
        }

        void fire(float bright) {
            brightness = bright;
            firing = new ArrayList<>();
            for (int i = 0; i < barrels; i++) {
                int barrel = i;
                firing.add(pretend(BeamAPI.class, Map.of("getWeapon", () -> api, "getBrightness", () -> brightness, "getWidth", () -> width, "getFringeColor", () -> colour,
                        "getFrom", () -> muzzle(barrel), "getTo", () -> {
                            double way = Math.toRadians(angle + swing);
                            return new Vector2f(muzzle(barrel).x + 400f * (float) Math.cos(way), muzzle(barrel).y + 400f * (float) Math.sin(way));
                        })));
            }
            beams.addAll(firing);
        }

        void cease() {
            beams.removeAll(firing);
            firing = new ArrayList<>();
        }
    }

    // ---------------------------------------------------------------- pretending

    private static void check(boolean fine, String fault) {
        if (fine) {
            good++;
        } else {
            bad++;
            System.out.println("> WRONG: " + fault);
        }
    }

    private interface Answer {
        Object to(String method, Object[] args);
    }

    private static <T> T type(Class<T> type, Answer answer) {
        return type.cast(Proxy.newProxyInstance(BeamTest.class.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> switch (method.getName()) {
            case "equals" -> proxy == args[0];
            case "hashCode" -> System.identityHashCode(proxy);
            case "toString" -> type.getSimpleName();
            default -> answer.to(method.getName(), args);
        }));
    }

    /** Knows only these methods. Any other call is a fault, so that nothing is used that this test doesn't know about. */
    private static <T> T pretend(Class<T> type, Map<String, java.util.function.Supplier<Object>> answers) {
        return type(type, (name, args) -> answers.containsKey(name) ? answers.get(name).get() : missing(name));
    }

    private static Object missing(String method) {
        throw new IllegalStateException("The test doesn't know " + method);
    }
}
