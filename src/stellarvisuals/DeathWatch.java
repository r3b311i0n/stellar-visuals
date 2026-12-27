package stellarvisuals;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.WeakHashMap;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BoundsAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageListener;
import com.fs.starfarer.api.combat.listeners.HullDamageAboutToBeTakenListener;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.util.Misc;
import org.apache.log4j.Logger;
import org.dark.graphics.plugins.ShipDestructionEffects;
import org.lazywizard.lazylib.MathUtils;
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
    /**
     * What a ship keeps of its size when it has lost its sections. The core of a station only goes up after all of its armed
     * sections are gone, and would never get the explosion of a station otherwise.
     */
    private static final float REMAINS = 0.7f;
    /** Seconds after which the wreck of a fighter has stopped burning. The game removes it after 10. */
    private static final float BURNT_OUT = 6f;

    private final CombatEngineAPI engine;
    private final ExplosionFx fx;
    /** Ships in the middle of a deadly hit. More than one, because the modules of a ship die within the hit that kills it. */
    private final Map<ShipAPI, Death> pending = new IdentityHashMap<>();
    /** Ships of which a section has gone up with all of its light in this frame. */
    private final Set<ShipAPI> flashed = Collections.newSetFromMap(new IdentityHashMap<>());
    /** How large ships with sections were when they were complete. */
    private final Map<ShipAPI, ShipSize.Whole> complete = new WeakHashMap<>();
    /** Those that were looked at for that. Weak, or every fighter that was shot down would stay in memory until the battle ends. */
    private final Set<ShipAPI> known = Collections.newSetFromMap(new WeakHashMap<>());
    private final Set<ShipAPI> pieces = Collections.newSetFromMap(new WeakHashMap<>());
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
        /** If it is a section of a larger ship. */
        final ShipAPI parent;
        /** Not null if the ship with all of its sections is larger than the game's own ships. */
        final Giant giant;
        /** A quick pop is enough for it. */
        final boolean small;
        final float scale;
        final Vector2f location, velocity;
        final float facing, halfLength, halfWidth;
        /** How fast it turns, in radians per second. Nothing stops a wreck. */
        final float spin;
        /** Size of the ship, or of what is left of it, see ShipSize. */
        final float extent;
        /** Width of the fireball. */
        final float size;

        /** @param before the ship with all of its sections, null if it never had any */
        Death(ShipAPI ship, boolean gone, ShipSize.Whole before) {
            this.gone = gone;
            wreck = Hull.isWreck(ship);
            parent = ship.getParentStation();
            scale = ship.getExplosionScale();
            // The pieces of a wreck share one shield, which stays with the first of them
            location = new Vector2f(wreck || ship.isStationModule() ? ship.getLocation() : ship.getShieldCenterEvenIfNoShield());
            velocity = velocity(ship, location);
            facing = (float) Math.toRadians(ship.getFacing());
            spin = (float) Math.toRadians(ship.getAngularVelocity());
            // They also keep the picture of the whole ship. For ships of the game the radius is 0.7 times as large as their size
            ShipSize seen = measure(ship);
            halfLength = wreck ? 0.7f * ship.getCollisionRadius() : seen.length / 2f;
            halfWidth = wreck ? 0.7f * ship.getCollisionRadius() : seen.width / 2f;
            small = ship.isFighter() && seen.isSmallFighter(ship.getCollisionRadius());
            extent = wreck ? 1.4f * ship.getCollisionRadius() : extent(ship, seen);
            size = small ? pop(ship) : ExplosionFx.fireball(extent) * scale * (wreck ? 0.7f : 1f);
            giant = wreck || parent != null || small ? null : Giant.of(ship, before);
        }

        private static Vector2f velocity(ShipAPI ship, Vector2f at) {
            if (ship.getExplosionVelocityOverride() != null) {
                return new Vector2f(ship.getExplosionVelocityOverride());
            }
            if (ship.isStationModule()) { // the game says that it stands still, and its fire would stay behind a moving ship
                WeaponFx.Spot spot = Hull.spot(ship, at, 0f);
                return new Vector2f(spot.driftX(), spot.driftY());
            }
            return new Vector2f(ship.getVelocity());
        }
    }

    /**
     * A ship that is larger than those of the game, together with the sections it still has. The game destroys them all within
     * the same hit, and they are part of one explosion.
     *
     * @param middle of the whole ship
     * @param ships  the ship and those sections
     */
    record Giant(Vector2f middle, float length, float width, float extent, float grandeur, List<ShipFire.Section> sections, Set<ShipAPI> ships) {

        /** @return null if it isn't that large */
        static Giant of(ShipAPI ship, ShipSize.Whole before) {
            Set<ShipAPI> ships = Collections.newSetFromMap(new IdentityHashMap<>());
            ShipSize.Whole now = whole(ship, ships);
            float length = now.length(), width = now.width(), extent = now.extent(), grandeur = ShipFire.grandeur(extent);
            if (before != null) {
                length = Math.max(length, REMAINS * before.length());
                width = Math.max(width, REMAINS * before.width());
                extent = Math.max(extent, REMAINS * before.extent());
                grandeur = Math.max(grandeur, REMAINS * ShipFire.grandeur(before.extent()));
            }
            return grandeur <= 0f ? null
                    : new Giant(new Vector2f(now.middleX(), now.middleY()), length, width, extent, grandeur, now.sections, ships);
        }

        /** @param ships gets the ship and all sections that are still there */
        static ShipSize.Whole whole(ShipAPI ship, Set<ShipAPI> ships) {
            ShipSize.Whole whole = new ShipSize.Whole(ship.getLocation().x, ship.getLocation().y, (float) Math.toRadians(ship.getFacing()));
            ships.add(ship);
            add(whole, ship); // first
            if (ship.getChildModulesCopy() != null) {
                for (ShipAPI module : ship.getChildModulesCopy()) {
                    boolean alive = module.isAlive() || module.isHulk() && !Hull.isWreck(module);
                    if (alive && module.getStationSlot() != null && !hasOwnExplosion(module) && ships.add(module)) {
                        add(whole, module);
                    }
                }
            }
            return whole;
        }

        private static void add(ShipSize.Whole whole, ShipAPI part) {
            whole.add(measure(part), part.getLocation().x, part.getLocation().y, (float) Math.toRadians(part.getFacing()));
        }
    }

    DeathWatch(CombatEngineAPI engine, ExplosionFx fx) {
        this.engine = engine;
        this.fx = fx;
    }

    /** Width of the game's own fireball for a fighter, see ExplosionParticleSystem.getExplosionSizeForCollidable. */
    private static float pop(ShipAPI fighter) {
        return (float) Math.sqrt(fighter.getCollisionRadius()) * fighter.getExplosionScale() * 15f * 1.75f;
    }

    /** Size decides, the class only sets a minimum. Not for sections, whose class often has nothing to do with their size. */
    private static float extent(ShipAPI ship, ShipSize seen) {
        return ship.getParentStation() != null ? seen.extent() : seen.extent(ship.getHullSize().ordinal());
    }

    private static ShipSize measure(ShipAPI ship) {
        float[] outline = {};
        if (ship.getExactBounds() != null) {
            List<? extends BoundsAPI.SegmentAPI> sides = ship.getExactBounds().getOrigSegments();
            outline = new float[2 * sides.size()];
            for (int i = 0; i < sides.size(); i++) {
                outline[2 * i] = sides.get(i).getP1().x;
                outline[2 * i + 1] = sides.get(i).getP1().y;
            }
        }
        SpriteAPI picture = ship.getSpriteAPI();
        return new ShipSize(picture.getHeight(), picture.getWidth(), picture.getCenterX(), picture.getCenterY(), outline);
    }

    /**
     * The game destroys all sections of a ship within the hit that kills the ship. A section that breaks off also takes the armour
     * plates in front of it along. Of those that go up together only one may have all of its light, or it would add up to white.
     * So ask once per death.
     */
    private ExplosionFx.Flash flash(Death death) {
        if (death.wreck) {
            return ExplosionFx.Flash.NONE; // little left to burn
        }
        if (death.parent == null) {
            return ExplosionFx.Flash.OWN;
        }
        if (death.parent.isHulk()) { // only pending if it dies in this very hit
            return pending.containsKey(death.parent) ? ExplosionFx.Flash.SHARED : ExplosionFx.Flash.NONE;
        }
        for (Death other : pending.values()) {
            if (other.parent == death.parent) {
                return ExplosionFx.Flash.SHARED; // that one pulls this one with it, and explodes last
            }
        }
        return flashed.add(death.parent) ? ExplosionFx.Flash.OWN : ExplosionFx.Flash.SHARED;
    }

    @Override
    public boolean notifyAboutToTakeHullDamage(Object param, ShipAPI ship, Vector2f point, float damageAmount) {
        if (!broken && canBeDeadly(ship, damageAmount) && !hasOwnExplosion(ship) && !pending.containsKey(ship)) {
            try {
                pending.put(ship, new Death(ship, !engine.isEntityInPlay(ship), complete.get(ship)));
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
        return Hull.isWreck(ship) ? ship.getCollisionRadius() <= SMALL_WRECK : damageAmount >= ship.getHitpoints();
    }

    /** Some ships are meant to vanish without one, and scripts give others a special one. The Dwellers aren't ships at all. */
    private static boolean hasOwnExplosion(ShipAPI ship) {
        return ship.getExplosionScale() <= SILENT || ship.getExplosionFlashColorOverride() != null || "DWELLER".equals(ship.getHullStyleId());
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
            if (remains && death.parent != null) {
                death.velocity.set(Death.velocity(ship, death.location)); // it may have broken off its ship in this very hit
            }
            explode(ship, death);
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    private void explode(ShipAPI ship, Death death) {
        Death whole = death.parent == null ? null : pending.get(death.parent);
        if (whole != null && whole.giant != null && whole.giant.ships.contains(ship)) {
            return; // part of that explosion. The section whose loss brought a station down isn't, but the game reports it first,
                    // so its fire lies below the great one
        }
        ExplosionFx.Flash flash = flash(death);
        if (!death.small) {
            Shockwave.add(death, flash == ExplosionFx.Flash.OWN, fx.strength()); // reaches much further than the fire
        }
        Vector2f at = death.location, drift = death.velocity;
        Giant giant = death.giant;
        if (giant != null) {
            // Also outside the view. It lasts so long that the view can get there
            fx.giant(giant.middle.x, giant.middle.y, drift.x, drift.y, death.spin, giant.extent, giant.grandeur, giant.sections);
            return;
        }
        if (!engine.getViewport().isNearViewport(at, death.size * 1.2f)) {
            return; // even the edge of the light is outside
        }
        if (death.small) {
            fx.fighter(at.x, at.y, drift.x, drift.y, death.size);
        } else {
            fx.ship(at.x, at.y, drift.x, drift.y, death.facing, death.halfLength, death.halfWidth, death.size, flash);
        }
    }

    /** Has to run before GraphicsLib's part of the frame, so call it from a layered plugin. */
    void advance(float amount) {
        time += amount;
        flashed.clear();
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
                // Some ships of mods have sections without saying so
                if (known.add(ship) || ship.isShipWithModules() && !complete.containsKey(ship)) {
                    if (ship.isAlive() && ship.getChildModulesCopy() != null && !ship.getChildModulesCopy().isEmpty()) {
                        complete.put(ship, Giant.whole(ship, Collections.newSetFromMap(new IdentityHashMap<>())));
                    }
                }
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
                float distance = MathUtils.getDistanceSquared(ship.getLocation(), at);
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
        Vector2f there = Misc.interpolateVector(at, rest.getLocation(), share);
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

    void giveUp(Throwable e) {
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
