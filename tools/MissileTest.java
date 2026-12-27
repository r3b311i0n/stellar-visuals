package stellarvisuals;

import java.awt.Color;
import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.loading.MissileSpecAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import org.lwjgl.util.vector.Vector2f;

/**
 * Started by check_missiles.py. Tests MissileWatch with the game's own class for kinds of missiles, and missiles that only pretend to be some.
 * In the package of the mod, because it uses what is hidden from others.
 */
public class MissileTest {

    private static final Color ORANGE = new Color(255, 165, 100), GREEN = new Color(150, 255, 150);
    private static final float RADIUS = 60f;

    private static int good = 0, bad = 0;

    private static boolean inView, viewBreaks;
    private static ExplosionFx fx;
    private static MissileWatch watch;
    /** What the game has drawn since the last start(). */
    private static int puffs, glows;

    public static void main(String[] args) throws Exception {
        Missile m = start(kind("MISSILE", ORANGE), 100f);
        hit(m, 40f);
        result(m, "a harmless hit", 0, 0, 0, 0);
        hit(m, 60f);
        result(m, "a deadly hit", 1, 0, 0, 0);
        hit(m, 10f);
        result(m, "another hit on a missile that is gone already", 1, 0, 0, 0);
        hit(m, 0f);
        result(m, "a hit without damage on a missile that is gone already", 1, 0, 1, 0); // the game doesn't announce it, so its puff can't be hidden

        m = start(kind("MISSILE", ORANGE), 0f);
        m.hitpoints = 50f;
        hit(m, 0f);
        result(m, "a hit without damage", 0, 0, 0, 0);

        for (String type : List.of("FLARE", "FLARE_SEEKER", "FLARE_JAMMER")) {
            m = start(kind(type, ORANGE), 10f);
            hit(m, 10f);
            result(m, "a decoy flare, " + type, 0, 1, 0, 0);
        }
        m = start(kind("MOTE", ORANGE), 10f);
        hit(m, 10f);
        result(m, "a mote", 0, 0, 1, 0);

        // Another listener deals damage in the middle of a hit
        Missile first = start(kind("MISSILE", ORANGE), 100f), second = new Missile(first.spec, 100f), third = new Missile(first.spec, 100f);
        hit(first, 100f, () -> hit(second, 100f, () -> hit(third, 30f)));
        result(first, "hits inside each other on one kind of missile", 2, 0, 0, 0);
        Missile other = new Missile(kind("MISSILE", GREEN), 100f);
        hit(third, 70f, () -> hit(other, 100f));
        result(third, "hits inside each other on two kinds", 4, 0, 0, 0);
        result(other, "the second kind", 4, 0, 0, 0);
        Missile again = new Missile(first.spec, 100f);
        hit(again, 60f, () -> hit(again, 60f));
        result(again, "the same missile inside its own hit", 5, 0, 0, 0);

        // Reports that never come. They can't, but the game's values have to survive it
        m = start(kind("MISSILE", ORANGE), 100f);
        watch.modifyDamageTaken(null, new Missile(m.spec, 100f).api, null, null, false);
        hit(m, 100f);
        check(m.spec.getExplosionRadius() == 0f, "the values are back although the first hit may still go on");
        watch.advance();
        result(m, "a hit after one without a report, one frame later", 1, 0, 0, 0);
        watch.modifyDamageTaken(null, m.api, null, null, false);
        check(m.spec.getExplosionRadius() == 0f, "the test doesn't change anything");
        watch.advance();
        result(m, "a missing report, one frame later", 1, 0, 0, 0);
        check(watch.toString().contains(" 2 restored late"), "the log doesn't count late ones: " + watch);

        m = start(kind("MISSILE", ORANGE), 100f);
        m.weaponTag = "omega";
        hit(m, 100f);
        result(m, "an Omega weapon", 0, 0, 1, 0);
        m = start(kind("MISSILE", ORANGE), 100f);
        m.shipTag = "threat";
        hit(m, 100f);
        result(m, "a Threat ship without a weapon", 0, 0, 1, 0);
        MissileSpecAPI glowing = kind("MISSILE", ORANGE);
        glowing.setUseHitGlowWhenDestroyed(true);
        m = start(glowing, 100f);
        hit(m, 100f);
        result(m, "a missile that glows instead", 0, 0, 0, 1);
        m = start(kind("MISSILE", new Color(0, 0, 0)), 100f);
        hit(m, 100f);
        result(m, "a black puff", 0, 0, 1, 0);
        m.hitpoints = 100f;
        m.own = GREEN;
        hit(m, 100f);
        result(m, "a colour of its own instead of black", 1, 0, 1, 0);

        m = start(kind("MISSILE", GREEN), 100f);
        hit(m, 100f);
        int p = fx.fire.oldest(0);
        check(fx.fire.green[p] > 1.5f * fx.fire.red[p], "a green missile doesn't burn green");
        check(fx.fire.driftX[p] > 0f && fx.fire.driftX[p] < 100f, "the fire doesn't drift along");

        m = start(kind("MISSILE", ORANGE), 100f);
        inView = false;
        hit(m, 100f);
        check(fx.fire.alive() == 0 && fx.light.alive() == 0, "something is drawn outside the view");

        // Something breaks: the game gets its values back, and its puff from then on
        m = start(kind("MISSILE", ORANGE), 100f);
        viewBreaks = true;
        hit(m, 100f);
        viewBreaks = false;
        Missile next = new Missile(m.spec, 100f);
        hit(next, 100f);
        result(next, "a missile after a fault", 1, 0, 1, 0);

        System.out.println("> " + good + " right, " + bad + " wrong");
    }

    private static void check(boolean fine, String fault) {
        if (fine) {
            good++;
        } else {
            bad++;
            System.out.println("> WRONG: " + fault);
        }
    }

    /** @param missiles so many effects of ours since start(), counted for the log @param gamePuffs so many of the game */
    private static void result(Missile m, String what, int missiles, int flares, int gamePuffs, int gameGlows) {
        check(watch.toString().startsWith(missiles + " missiles and " + flares + " decoy flares"), what + ": " + watch);
        check(puffs == gamePuffs && glows == gameGlows, what + ": the game draws " + puffs + " puffs and " + glows + " glows");
        check(m.spec.getExplosionRadius() == RADIUS && m.spec.isUseHitGlowWhenDestroyed() == m.glowed, what + ": the game's values are not back");
        if (gamePuffs == 0) {
            check(fx.fire.alive() == 3 * missiles, what + ": " + fx.fire.alive() + " puffs of fire");
            check(flares == 0 || fx.smoke.alive() == 3, what + ": no puff of gas");
        }
    }

    // ---------------------------------------------------------------- what the game does

    /** The same order as in Missile.applyDamage, which check_missiles.py compares with the game. */
    private static void hit(Missile m, float damage, Runnable... inside) {
        if (damage > 0f) {
            check(watch.modifyDamageTaken(null, m.api, null, new Vector2f(), false) == null, "the damage counts as changed");
        }
        for (Runnable run : inside) {
            run.run();
        }
        m.hitpoints = Math.max(0f, m.hitpoints - damage);
        if (m.hitpoints <= 0f) {
            if (!m.spec.isUseHitGlowWhenDestroyed()) {
                puffs++;
            } else if (m.spec.getExplosionRadius() * 0.5f > 0f) {
                glows++;
            }
        }
        watch.reportDamageApplied(null, m.api, null);
    }

    private static Missile start(MissileSpecAPI spec, float hitpoints) {
        inView = true;
        viewBreaks = false;
        puffs = glows = 0;
        ViewportAPI view = pretend(ViewportAPI.class, Map.of("isNearViewport", () -> {
            if (viewBreaks) {
                throw new IllegalStateException("on purpose");
            }
            return inView;
        }));
        fx = ExplosionFx.forMissiles(new Random(1), 1f);
        watch = new MissileWatch(pretend(CombatEngineAPI.class, Map.of("getViewport", () -> view)), fx);
        return new Missile(spec, hitpoints);
    }

    private static MissileSpecAPI kind(String type, Color colour) throws Exception {
        for (Constructor<?> c : Class.forName("com.fs.starfarer.loading.specs.h").getConstructors()) {
            Class<?>[] wanted = c.getParameterTypes();
            Object[] values = new Object[wanted.length];
            for (int i = 0; i < wanted.length; i++) {
                if (wanted[i].isEnum()) {
                    for (Object constant : wanted[i].getEnumConstants()) {
                        if (((Enum<?>) constant).name().equals(type)) values[i] = constant;
                    }
                } else if (wanted[i] == float.class) {
                    values[i] = RADIUS;
                } else if (wanted[i] == Color.class) {
                    values[i] = ORANGE;
                }
            }
            MissileSpecAPI spec = (MissileSpecAPI) c.newInstance(values);
            spec.setExplosionRadius(RADIUS);
            spec.setDestroyedExplosionColor(colour);
            spec.setUseHitGlowWhenDestroyed(false); // as the game does when it loads one that says nothing about it
            if (!type.equals(spec.getTypeString())) {
                throw new IllegalStateException("The game's class for kinds of missiles has changed: " + spec.getTypeString());
            }
            return spec;
        }
        throw new IllegalStateException("No constructor");
    }

    private static final class Missile {
        final MissileSpecAPI spec;
        final boolean glowed;
        final MissileAPI api;
        float hitpoints;
        String weaponTag, shipTag;
        Color own;

        Missile(MissileSpecAPI spec, float hitpoints) {
            this.spec = spec;
            this.hitpoints = hitpoints;
            glowed = spec.isUseHitGlowWhenDestroyed();
            api = pretend(MissileAPI.class, Map.of("getSpec", () -> spec, "getHitpoints", () -> this.hitpoints, "getLocation", () -> new Vector2f(10f, 20f),
                    "getVelocity", () -> new Vector2f(300f, 0f), "getCollisionRadius", () -> 16f, "isFlare", () -> String.valueOf(spec.getTypeString()).startsWith("FLARE"),
                    "getDestroyedExplosionColorOverride", () -> own,
                    "getWeaponSpec", () -> weaponTag == null ? null : tagged(WeaponSpecAPI.class, weaponTag),
                    "getSource", () -> {
                        ShipHullSpecAPI hull = tagged(ShipHullSpecAPI.class, shipTag);
                        return pretend(ShipAPI.class, Map.of("getHullSpec", () -> hull));
                    }));
        }
    }

    private static <T> T tagged(Class<T> type, String tag) {
        return type.cast(Proxy.newProxyInstance(MissileTest.class.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> method.getName().equals("hasTag") ? args[0].equals(tag) : missing(method.getName())));
    }

    /** Knows only these methods. Any other call is a fault, so that nothing is used that this test doesn't know about. */
    private static <T> T pretend(Class<T> type, Map<String, java.util.function.Supplier<Object>> answers) {
        List<String> harmless = new ArrayList<>(List.of("getWeapon"));
        return type.cast(Proxy.newProxyInstance(MissileTest.class.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            var answer = answers.get(method.getName());
            if (answer != null) return answer.get();
            if (harmless.contains(method.getName())) return null;
            return missing(method.getName());
        }));
    }

    private static Object missing(String method) {
        throw new IllegalStateException("The test doesn't know " + method);
    }
}
