package stellarvisuals;

import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.EveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.loading.WeaponSlotAPI;
import org.apache.log4j.Logger;
import org.dark.graphics.plugins.WeaponDamageSmoke;

/**
 * Finds the guns that are knocked out, and moves and draws their smoke in place of GraphicsLib's. It only ever reads from ships.
 * If it fails, GraphicsLib's smoke comes back.
 */
final class GunSmokeRenderer extends BaseCombatLayeredRenderingPlugin {

    private static final Logger LOG = Global.getLogger(GunSmokeRenderer.class);

    /** The same as for smoke from the hull, see SmokeRenderer. */
    private static final CombatEngineLayers LAYER = CombatEngineLayers.CONTRAILS_LAYER;
    /** Seconds between two looks at all guns. */
    private static final float PAUSE = 0.1f;
    /** New guns per look. Each takes up to 0.2 ms to find the way off the hull, and a whole broadside can go out at once. */
    private static final int NEW = 4;

    private final CombatEngineAPI engine;
    private final GunSmoke fx;
    private final FxBatch batch = new FxBatch();
    private final int smokeTexture = SmokeRenderer.texture("smoke");
    private final int lightTexture = SmokeRenderer.texture("light");

    private final Map<WeaponAPI, GunSmoke.Gun> guns = new IdentityHashMap<>();
    private float untilLook = 0f;
    private int smoked = 0, most = 0;
    private boolean broken = false;
    /** If GraphicsLib ever drops this class, that fails here, before anything of ours is in the battle. Static, it would take SmokeRenderer along. */
    private final Class<? extends EveryFrameCombatPlugin> old = WeaponDamageSmoke.class;
    /** GraphicsLib's, while ours takes its place. It is made anew for each battle. */
    private EveryFrameCombatPlugin replaced;

    GunSmokeRenderer(CombatEngineAPI engine, GunSmoke fx) {
        this.engine = engine;
        this.fx = fx;
        BattleLog.add(engine, () -> "Knocked out guns: " + smoked + " smoked, at most " + most + " at once, GraphicsLib's smoke "
                + (broken ? "is back" : engine.hasPluginOfClass(old) ? "is still there" : "replaced") + ", most particles at once: " + fx);
    }

    /** Call it once this one draws. */
    void replaceOld() {
        replaced = engine.getPluginOfClass(old);
        if (replaced != null) {
            engine.removePlugin(replaced);
        }
    }

    /**
     * Scripts of some alien weapons switch off guns that have no damage. Guns that are out for good, for example of ships in a
     * very bad state, don't smoke with GraphicsLib either.
     */
    static boolean isOut(WeaponAPI weapon) {
        return weapon.isDisabled() && !weapon.isForceDisabled() && !weapon.isPermanentlyDisabled();
    }

    /** Those scripts also switch off guns that are knocked out already. Such a gun stays marked until it is repaired. */
    private static boolean isStillOut(WeaponAPI weapon, GunSmoke.Gun gun) {
        return isOut(weapon) || gun.isOut() && weapon.isForceDisabled() && !weapon.isPermanentlyDisabled()
                && weapon.getCurrHealth() < weapon.getMaxHealth(); // it is repaired when this is full
    }

    /** Fighters are smaller than the smoke of a single gun. */
    private static boolean canSmoke(ShipAPI ship) {
        return ship.isAlive() && !ship.isPiece() && !ship.isFighter() && !ship.isShuttlePod() && HitListener.isMetal(ship);
    }

    @Override
    public EnumSet<CombatEngineLayers> getActiveLayers() {
        return EnumSet.of(LAYER);
    }

    @Override
    public float getRenderRadius() {
        return 1e7f; // always on screen
    }

    // Not called while the game is paused.
    @Override
    public void advance(float amount) {
        if (broken) {
            return;
        }
        try {
            fx.advance(amount);
            untilLook -= amount;
            if (untilLook <= 0f) {
                untilLook = PAUSE;
                look();
            }
            for (Iterator<Map.Entry<WeaponAPI, GunSmoke.Gun>> i = guns.entrySet().iterator(); i.hasNext(); ) {
                Map.Entry<WeaponAPI, GunSmoke.Gun> entry = i.next();
                WeaponAPI weapon = entry.getKey();
                ShipAPI ship = weapon.getShip();
                if (ship == null || !canSmoke(ship) || ship.wasRemoved()) { // smoke in the air drifts on by itself
                    i.remove();
                    continue;
                }
                fx.advance(entry.getValue(), isStillOut(weapon, entry.getValue()), SmokeRenderer.isHidden(ship), ship.getLocation().x, ship.getLocation().y,
                        (float) Math.toRadians(ship.getFacing()), amount);
                if (entry.getValue().isOver()) {
                    i.remove();
                }
            }
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    private void look() {
        int found = 0;
        for (ShipAPI ship : engine.getShips()) {
            if (!canSmoke(ship)) {
                continue;
            }
            for (WeaponAPI weapon : ship.getAllWeapons()) {
                if (!isOut(weapon) || guns.containsKey(weapon) || weapon.isDecorative()) {
                    continue;
                }
                WeaponSlotAPI slot = weapon.getSlot();
                if (slot == null || slot.isHidden() || slot.isDecorative() || slot.isSystemSlot()) {
                    continue;
                }
                GunSmoke.Size size = switch (weapon.getSize()) {
                    case SMALL -> GunSmoke.Size.SMALL;
                    case MEDIUM -> GunSmoke.Size.MEDIUM;
                    case LARGE -> GunSmoke.Size.LARGE;
                };
                guns.put(weapon, new GunSmoke.Gun(ship, size, slot.getLocation().x, slot.getLocation().y, SmokeRenderer.outline(ship)));
                smoked++;
                most = Math.max(most, guns.size());
                if (++found == NEW) {
                    return;
                }
            }
        }
    }

    // Also called while the game is paused.
    @Override
    public void render(CombatEngineLayers layer, ViewportAPI viewport) {
        if (broken) {
            return;
        }
        try {
            HitListener.follow(fx.soot);
            HitListener.follow(fx.glow);
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
            return;
        }
        batch.begin(viewport.getLLX(), viewport.getLLY(), viewport.getVisibleWidth(), viewport.getVisibleHeight(), viewport.getAlphaMult());
        try {
            batch.drawSmoke(fx.soot.pool, smokeTexture);
            batch.drawLight(fx.glow.pool, lightTexture);
            batch.drawSmoke(fx.smoke, smokeTexture);
        } finally {
            batch.end();
        }
    }

    private void giveUp(Throwable e) {
        broken = true;
        guns.clear();
        if (replaced != null) {
            engine.addPlugin(replaced);
        }
        LOG.error("Knocked out guns have GraphicsLib's smoke for the rest of this battle", e);
    }
}
