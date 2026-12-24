package stellarvisuals;

import java.util.IdentityHashMap;
import java.util.Map;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageListener;
import com.fs.starfarer.api.combat.listeners.HullDamageAboutToBeTakenListener;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

/**
 * Notices when a ship is about to die, keeps the game from drawing its explosion, and starts ours instead.
 *
 * The game draws nothing if a ship's explosion scale is 0.005 or less, but still plays the sound and marks the place on the
 * map if it is above 0. So the scale is low between the two calls below, which happen within one and the same hit, and
 * nobody else ever sees that value.
 */
final class DeathWatch implements HullDamageAboutToBeTakenListener, DamageListener {

    private static final Logger LOG = Global.getLogger(DeathWatch.class);

    private static final float SILENT = 0.005f;
    private static final float HIDDEN = 0.004f;

    private final CombatEngineAPI engine;
    private final ExplosionFx fx;
    /** Ships in the middle of a deadly hit. More than one, because the modules of a ship die within the hit that kills it. */
    private final Map<ShipAPI, Death> pending = new IdentityHashMap<>();
    private int confirmed = 0, cancelled = 0, late = 0;
    private boolean broken = false;

    /** The ship as it was before it died. A wreck that breaks in two has another size right away. */
    private static final class Death {
        final float scale;
        final Vector2f location, velocity;
        final float facing, halfLength, halfWidth;
        /** Width of the fireball the game would draw. */
        final float size;

        Death(ShipAPI ship) {
            scale = ship.getExplosionScale();
            location = new Vector2f(ship.isStationModule() ? ship.getLocation() : ship.getShieldCenterEvenIfNoShield());
            velocity = new Vector2f(ship.getExplosionVelocityOverride() != null
                    ? ship.getExplosionVelocityOverride() : ship.getVelocity());
            facing = (float) Math.toRadians(ship.getFacing());
            halfLength = ship.getSpriteAPI().getHeight() / 2f;
            halfWidth = ship.getSpriteAPI().getWidth() / 2f;
            size = fireball(ship);
        }
    }

    DeathWatch(CombatEngineAPI engine, ExplosionFx fx) {
        this.engine = engine;
        this.fx = fx;
    }

    /** Same as in the game, see ExplosionParticleSystem.getExplosionSizeForCollidable. */
    private static float fireball(ShipAPI ship) {
        float size = (float) Math.sqrt(ship.getCollisionRadius()) * ship.getExplosionScale();
        size *= switch (ship.getHullSize()) {
            case FIGHTER -> 15f * 1.75f;
            case DESTROYER, CRUISER -> 60f * 1.5f;
            case CAPITAL_SHIP -> 60f * 1.7f;
            default -> 60f;
        };
        return ship.isStation() ? size * 1.5f : size;
    }

    @Override
    public boolean notifyAboutToTakeHullDamage(Object param, ShipAPI ship, Vector2f point, float damageAmount) {
        // The game also calls this for hits on wrecks, which have no hit points left
        if (!broken && !ship.isHulk() && ship.getHitpoints() > 0f && damageAmount >= ship.getHitpoints()
                && !hasOwnExplosion(ship) && !pending.containsKey(ship)) {
            try {
                pending.put(ship, new Death(ship));
                ship.setExplosionScale(HIDDEN);
            } catch (RuntimeException e) {
                giveUp(e);
            }
        }
        return false; // true would save the ship
    }

    /** Some ships are meant to vanish without one, and scripts give others a special one. */
    private static boolean hasOwnExplosion(ShipAPI ship) {
        return ship.getExplosionScale() <= SILENT || ship.getExplosionFlashColorOverride() != null;
    }

    @Override
    public void reportDamageApplied(Object source, CombatEntityAPI target, ApplyDamageResultAPI result) {
        if (pending.isEmpty() || !(target instanceof ShipAPI ship)) {
            return;
        }
        Death death = pending.remove(ship);
        if (death == null) {
            return;
        }
        ship.setExplosionScale(death.scale);
        if (!ship.isHulk()) {
            cancelled++; // something saved the ship
            return;
        }
        confirmed++;
        try {
            explode(ship, death);
        } catch (RuntimeException e) {
            giveUp(e);
        }
    }

    private void explode(ShipAPI ship, Death death) {
        if (!engine.getViewport().isNearViewport(death.location, death.size * 0.6f)) {
            return;
        }
        Vector2f at = death.location, drift = death.velocity;
        if (ship.isFighter()) {
            fx.fighter(at.x, at.y, drift.x, drift.y, death.size);
        } else {
            fx.ship(at.x, at.y, drift.x, drift.y, death.facing, death.halfLength, death.halfWidth, death.size);
        }
    }

    void advance() {
        if (!pending.isEmpty()) {
            late += pending.size(); // should never happen
            restoreAll();
        }
    }

    private void restoreAll() {
        for (Map.Entry<ShipAPI, Death> entry : pending.entrySet()) {
            entry.getKey().setExplosionScale(entry.getValue().scale);
        }
        pending.clear();
    }

    private void giveUp(RuntimeException e) {
        broken = true;
        restoreAll();
        LOG.error("The rest of this battle has the game's own explosions", e);
    }

    /** For the log. */
    @Override
    public String toString() {
        return confirmed + " ships exploded, " + cancelled + " were saved at the last moment, " + late + " restored late";
    }
}
