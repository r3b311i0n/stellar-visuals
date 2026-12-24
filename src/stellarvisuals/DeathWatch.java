package stellarvisuals;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageListener;
import com.fs.starfarer.api.combat.listeners.HullDamageAboutToBeTakenListener;
import org.apache.log4j.Logger;
import org.dark.graphics.plugins.ShipDestructionEffects;
import org.lwjgl.util.vector.Vector2f;

/**
 * Notices when a ship is about to die, keeps the game from drawing its explosion, and starts ours instead.
 *
 * The game draws nothing if a ship's explosion scale is 0.005 or less, but still plays the sound and marks the place on the
 * map if it is above 0. So the scale is low between the two calls below, which happen within one and the same hit, and
 * nobody else ever sees that value.
 *
 * GraphicsLib adds its own effects one frame later. Suppressed for that frame, the white glow, ripple and light are gone,
 * but the wreck still burns. Shockwave brings back ripple and light.
 */
final class DeathWatch implements HullDamageAboutToBeTakenListener, DamageListener {

    private static final Logger LOG = Global.getLogger(DeathWatch.class);

    private static final float SILENT = 0.005f;
    private static final float HIDDEN = 0.004f;

    /** Wrecks with a larger radius break in two when they are shot, smaller ones blow up. */
    private static final float SMALL_WRECK = 75f;
    /** Seconds after which the wreck of a fighter has stopped burning. The game removes it after 10. */
    private static final float BURNT_OUT = 6f;

    private final CombatEngineAPI engine;
    private final ExplosionFx fx;
    /** Ships in the middle of a deadly hit. More than one, because the modules of a ship die within the hit that kills it. */
    private final Map<ShipAPI, Death> pending = new IdentityHashMap<>();
    private final Set<ShipAPI> pieces = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Queue<FighterWreck> fighterWrecks = new ArrayDeque<>();
    private float time = 0f;
    private int confirmed = 0, cancelled = 0, late = 0;
    private boolean broken = false;

    private record FighterWreck(ShipAPI ship, float burntOutAt) {
    }

    /** The ship as it was before it died. A wreck that breaks in two has another size right away. */
    static final class Death {
        final boolean wreck;
        final ShipAPI.HullSize hullSize;
        final float scale;
        final Vector2f location, velocity;
        final float facing, halfLength, halfWidth;
        /** Width of the fireball the game would draw. */
        final float size;

        Death(ShipAPI ship) {
            wreck = ship.isHulk();
            hullSize = ship.getHullSize();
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
        if (!broken && canBeDeadly(ship, damageAmount) && !hasOwnExplosion(ship) && !pending.containsKey(ship)) {
            try {
                pending.put(ship, new Death(ship));
                ship.setExplosionScale(HIDDEN);
            } catch (RuntimeException | LinkageError e) {
                giveUp(e);
            }
        }
        return false; // true would save the ship
    }

    /** The game also calls this for each hit on a wreck. How much a wreck can take is only known afterwards. */
    private static boolean canBeDeadly(ShipAPI ship, float damageAmount) {
        return ship.isHulk() ? ship.getCollisionRadius() <= SMALL_WRECK
                : ship.getHitpoints() > 0f && damageAmount >= ship.getHitpoints();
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
        boolean remains = engine.isEntityInPlay(ship);
        if (death.wreck) {
            if (remains) {
                return;
            }
        } else if (ship.isHulk()) {
            confirmed++;
        } else {
            cancelled++; // something saved the ship
            return;
        }
        try {
            ShipDestructionEffects.suppressEffects(ship, true, remains); // for one frame, or for good if it is gone
            if (remains && ship.isFighter()) {
                fighterWrecks.add(new FighterWreck(ship, time + BURNT_OUT));
            }
            explode(ship, death);
        } catch (RuntimeException | LinkageError e) {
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
            // A wreck has little left to burn
            fx.ship(at.x, at.y, drift.x, drift.y, death.facing, death.halfLength, death.halfWidth,
                    death.wreck ? 0.7f * death.size : death.size);
            Shockwave.add(death);
        }
    }

    /** Has to run before GraphicsLib's part of the frame, so call it from a layered plugin. */
    void advance(float amount) {
        time += amount;
        if (!pending.isEmpty()) {
            late += pending.size(); // should never happen
            restoreAll();
        }
        if (broken) {
            return;
        }
        try {
            for (ShipAPI ship : engine.getShips()) {
                if (ship.isPiece() && pieces.add(ship)) {
                    breakOff(ship);
                }
            }
            // GraphicsLib would add a white flash when the game removes them
            while (!fighterWrecks.isEmpty() && fighterWrecks.peek().burntOutAt < time) {
                ShipDestructionEffects.suppressEffects(fighterWrecks.remove().ship, true, false);
            }
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    /** A wreck has just broken in two, and this is the new half. GraphicsLib would show another ship explosion. */
    private void breakOff(ShipAPI piece) {
        ShipDestructionEffects.suppressEffects(piece, true, true);
        ShipAPI rest = null;
        for (ShipAPI ship : engine.getShips()) {
            if (ship.getId().equals(piece.getParentPieceId())) {
                rest = ship;
            }
        }
        if (rest == null || hasOwnExplosion(rest)) {
            return;
        }
        Vector2f between = Vector2f.add(piece.getLocation(), rest.getLocation(), null);
        between.scale(0.5f);
        float radius = Math.min(piece.getCollisionRadius(), rest.getCollisionRadius());
        if (engine.getViewport().isNearViewport(between, radius * 2f)) {
            fx.breakUp(between.x, between.y, piece.getVelocity().x, piece.getVelocity().y, radius);
        }
    }

    private void restoreAll() {
        for (Map.Entry<ShipAPI, Death> entry : pending.entrySet()) {
            entry.getKey().setExplosionScale(entry.getValue().scale);
        }
        pending.clear();
    }

    private void giveUp(Throwable e) {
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
