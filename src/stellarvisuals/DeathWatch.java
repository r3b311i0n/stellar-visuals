package stellarvisuals;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BoundsAPI;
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
 * If the explosion scale of a dying ship is 0.005 or less, the game draws nothing, but still plays the sound and marks the
 * place on the map if it is above 0. For small wrecks it always draws a fireball, but at such a scale that is a speck under
 * ours. So the scale is low between the two calls below, which happen within one and the same hit, and nobody else ever
 * sees that value.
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
    /** Those that appeared in the last frame. */
    private final List<ShipAPI> newPieces = new ArrayList<>();
    private final Queue<FighterWreck> fighterWrecks = new ArrayDeque<>();
    private float time = 0f;
    private int confirmed = 0, cancelled = 0, late = 0;
    private boolean broken = false;

    private record FighterWreck(ShipAPI ship, float burntOutAt) {
    }

    /** The ship as it was before it died. A wreck that breaks in two has another size right away. */
    static final class Death {
        final boolean wreck;
        /** Already destroyed. The game removes such ships only when all hits of a frame are done, so more can follow. */
        final boolean gone;
        /** With all of its light. A wreck has little left to burn, and modules that die with their ship would add up to white. */
        final boolean bright;
        /** With the line across. The game has it for the same ships. */
        final boolean flare;
        final ShipAPI.HullSize hullSize;
        final float scale;
        final Vector2f location, velocity;
        final float facing, halfLength, halfWidth;
        /** Width of the fireball, as the game would draw it. Smaller for wrecks, and if the ship's radius is far too large. */
        final float size;

        /** @param withShip it is a module, and its ship dies at the same moment */
        Death(ShipAPI ship, boolean gone, boolean withShip) {
            this.gone = gone;
            wreck = ship.isHulk();
            bright = !wreck && !withShip;
            hullSize = ship.getHullSize();
            flare = bright && !ship.isStationModule() && hullSize.ordinal() >= ShipAPI.HullSize.DESTROYER.ordinal();
            scale = ship.getExplosionScale();
            // The pieces of a wreck share one shield, which stays with the first of them
            location = new Vector2f(wreck || ship.isStationModule() ? ship.getLocation() : ship.getShieldCenterEvenIfNoShield());
            velocity = new Vector2f(ship.getExplosionVelocityOverride() != null
                    ? ship.getExplosionVelocityOverride() : ship.getVelocity());
            facing = (float) Math.toRadians(ship.getFacing());
            // They also keep the picture of the whole ship
            halfLength = wreck ? 0.7f * ship.getCollisionRadius() : ship.getSpriteAPI().getHeight() / 2f;
            halfWidth = wreck ? 0.7f * ship.getCollisionRadius() : ship.getSpriteAPI().getWidth() / 2f;
            size = wreck ? 0.7f * fireball(ship) : ExplosionFx.limited(fireball(ship), length(ship));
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

    /** Of what can be seen of it. The outline is too short for mechs, whose limbs are weapons, and some pictures are empty. */
    private static float length(ShipAPI ship) {
        float left = 0f, right = 0f, bottom = 0f, top = 0f;
        if (ship.getExactBounds() != null) {
            for (BoundsAPI.SegmentAPI side : ship.getExactBounds().getOrigSegments()) {
                left = Math.min(left, side.getP1().x);
                right = Math.max(right, side.getP1().x);
                bottom = Math.min(bottom, side.getP1().y);
                top = Math.max(top, side.getP1().y);
            }
        }
        return Math.max(Math.max(right - left, top - bottom), Math.max(ship.getSpriteAPI().getWidth(), ship.getSpriteAPI().getHeight()));
    }

    /** The game destroys the modules of a ship while it is dealing with the hit that kills the ship itself. */
    private boolean diesWithShip(ShipAPI ship) {
        ShipAPI parent = ship.getParentStation();
        // Ships with an explosion of their own are never pending
        return parent != null && (pending.containsKey(parent) || parent.isHulk() || parent.getHitpoints() <= 0f);
    }

    @Override
    public boolean notifyAboutToTakeHullDamage(Object param, ShipAPI ship, Vector2f point, float damageAmount) {
        if (!broken && canBeDeadly(ship, damageAmount) && !hasOwnExplosion(ship) && !pending.containsKey(ship)) {
            try {
                pending.put(ship, new Death(ship, !engine.isEntityInPlay(ship), diesWithShip(ship)));
                ship.setExplosionScale(HIDDEN);
            } catch (RuntimeException | LinkageError e) {
                giveUp(e);
            }
        }
        return false; // true would save the ship
    }

    /**
     * The game also calls this for each hit on a wreck. How much a wreck can take is only known afterwards. Some scripts set
     * the hitpoints to 0 themselves and then finish the ship with a small hit.
     */
    private static boolean canBeDeadly(ShipAPI ship, float damageAmount) {
        return ship.isHulk() ? ship.getCollisionRadius() <= SMALL_WRECK : damageAmount >= ship.getHitpoints();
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
            if (remains || death.gone) {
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
        if (!ship.isFighter()) {
            Shockwave.add(death, fx.strength()); // reaches much further than the fire
        }
        if (!engine.getViewport().isNearViewport(death.location, death.size * 1.2f)) {
            return; // even the edge of the light is outside
        }
        Vector2f at = death.location, drift = death.velocity;
        if (ship.isFighter()) {
            fx.fighter(at.x, at.y, drift.x, drift.y, death.size);
        } else {
            fx.ship(at.x, at.y, drift.x, drift.y, death.facing, death.halfLength, death.halfWidth,
                    death.size, death.bright, death.flare);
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
            // GraphicsLib takes note of a ship one frame after it has appeared, or two if a script broke the wreck
            for (ShipAPI piece : newPieces) {
                ShipDestructionEffects.suppressEffects(piece, true, true);
            }
            newPieces.clear();
            for (ShipAPI ship : engine.getShips()) {
                if (ship.isPiece() && pieces.add(ship)) {
                    newPieces.add(ship);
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
        Vector2f at = piece.getLocation();
        ShipAPI rest = null;
        float nearest = Float.MAX_VALUE;
        for (ShipAPI ship : engine.getShips()) {
            // All pieces of a ship have the same ID, also this one. It broke off from the one beside it
            if (ship != piece && ship.isPiece() && ship.getId().equals(piece.getParentPieceId())) {
                float distance = Vector2f.sub(ship.getLocation(), at, null).lengthSquared();
                if (distance < nearest) {
                    nearest = distance;
                    rest = ship;
                }
            }
        }
        if (rest == null || hasOwnExplosion(rest)) {
            return;
        }
        // The break is closer to the smaller half
        float radius = piece.getCollisionRadius(), otherRadius = rest.getCollisionRadius();
        float share = radius / (radius + otherRadius);
        Vector2f there = new Vector2f(at.x + share * (rest.getLocation().x - at.x), at.y + share * (rest.getLocation().y - at.y));
        float smaller = Math.min(radius, otherRadius);
        if (engine.getViewport().isNearViewport(there, smaller * 2f)) {
            fx.breakUp(there.x, there.y, piece.getVelocity().x, piece.getVelocity().y, smaller);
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
