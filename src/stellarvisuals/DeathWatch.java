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
import com.fs.starfarer.api.graphics.SpriteAPI;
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
    /** Longer than any fighter of the game. */
    private static final float LARGE_FIGHTER = 75f;
    /** Seconds after which the wreck of a fighter has stopped burning. The game removes it after 10. */
    private static final float BURNT_OUT = 6f;

    private final CombatEngineAPI engine;
    private final ExplosionFx fx;
    /** Ships in the middle of a deadly hit. More than one, because the modules of a ship die within the hit that kills it. */
    private final Map<ShipAPI, Death> pending = new IdentityHashMap<>();
    /** Ships of which a section has gone up with all of its light in this frame. */
    private final Set<ShipAPI> flashed = Collections.newSetFromMap(new IdentityHashMap<>());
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
        /** If it is a section of a larger ship. */
        final ShipAPI parent;
        /** Not null if the ship with all of its sections is larger than the game's own ships. */
        final Giant giant;
        /** With all of its light. A wreck has little left to burn, and sections that go up together would add up to white. */
        boolean bright;
        /** A quick pop is enough for it. */
        final boolean small;
        final float scale;
        final Vector2f location, velocity;
        final float facing, halfLength, halfWidth;
        /** Of the ship, or of what is left of it. */
        final float length;
        /** Width of the fireball. */
        final float size;

        Death(ShipAPI ship, boolean gone) {
            this.gone = gone;
            wreck = ship.isHulk();
            parent = ship.getParentStation();
            scale = ship.getExplosionScale();
            // The pieces of a wreck share one shield, which stays with the first of them
            location = new Vector2f(wreck || ship.isStationModule() ? ship.getLocation() : ship.getShieldCenterEvenIfNoShield());
            velocity = new Vector2f(ship.getExplosionVelocityOverride() != null
                    ? ship.getExplosionVelocityOverride() : ship.getVelocity());
            facing = (float) Math.toRadians(ship.getFacing());
            // They also keep the picture of the whole ship
            halfLength = wreck ? 0.7f * ship.getCollisionRadius() : ship.getSpriteAPI().getHeight() / 2f;
            halfWidth = wreck ? 0.7f * ship.getCollisionRadius() : ship.getSpriteAPI().getWidth() / 2f;
            small = isSmall(ship);
            // For their length, ships of the game have a radius 0.7 times as large
            length = wreck ? 1.4f * ship.getCollisionRadius() : lengthOf(ship);
            size = small ? pop(ship) : ExplosionFx.fireball(length) * scale * (wreck ? 0.7f : 1f);
            giant = wreck || parent != null || small ? null : Giant.of(ship);
        }
    }

    /**
     * A ship that is larger than those of the game, together with the sections it still has. The game destroys them all within
     * the same hit, and they are part of one explosion.
     *
     * @param middle of the whole ship
     */
    record Giant(Vector2f middle, float length, float width, float grandeur, List<GiantFx.Section> sections) {

        /** @return null if it isn't that large */
        static Giant of(ShipAPI ship) {
            List<GiantFx.Section> sections = new ArrayList<>();
            float[] box = {Float.MAX_VALUE, -Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE};
            add(ship, ship, box, sections);
            if (ship.getChildModulesCopy() != null) {
                for (ShipAPI module : ship.getChildModulesCopy()) {
                    if (module.isAlive() && module.getStationSlot() != null && !hasOwnExplosion(module)) {
                        add(module, ship, box, sections);
                    }
                }
            }
            float length = box[1] - box[0], width = box[3] - box[2], grandeur = GiantFx.grandeur(Math.max(length, width));
            if (grandeur <= 0f) {
                return null;
            }
            float facing = (float) Math.toRadians(ship.getFacing()), cos = (float) Math.cos(facing), sin = (float) Math.sin(facing);
            float ahead = 0.5f * (box[0] + box[1]), aside = 0.5f * (box[2] + box[3]);
            Vector2f middle = new Vector2f(ship.getLocation().x + ahead * cos - aside * sin, ship.getLocation().y + ahead * sin + aside * cos);
            return new Giant(middle, length, width, grandeur, sections);
        }

        /** @param box how far the ship reaches back, ahead, to the right and to the left */
        private static void add(ShipAPI part, ShipAPI ship, float[] box, List<GiantFx.Section> sections) {
            SpriteAPI picture = part.getSpriteAPI();
            float halfLength = 0.5f * picture.getHeight(), halfWidth = 0.5f * picture.getWidth();
            Vector2f at = part.getLocation();
            sections.add(new GiantFx.Section(at.x, at.y, (float) Math.toRadians(part.getFacing()), halfLength, halfWidth,
                    ExplosionFx.fireball(lengthOf(part)) * part.getExplosionScale()));

            float facing = (float) Math.toRadians(ship.getFacing()), cos = (float) Math.cos(facing), sin = (float) Math.sin(facing);
            float turn = (float) Math.toRadians(part.getFacing()) - facing, turnCos = (float) Math.cos(turn), turnSin = (float) Math.sin(turn);
            float dx = at.x - ship.getLocation().x, dy = at.y - ship.getLocation().y;
            // The middle of the picture is rarely the middle of the ship
            float along = halfLength - picture.getCenterY(), across = picture.getCenterX() - halfWidth;
            float ahead = dx * cos + dy * sin + along * turnCos - across * turnSin, aside = dy * cos - dx * sin + along * turnSin + across * turnCos;
            float reachAhead = Math.abs(halfLength * turnCos) + Math.abs(halfWidth * turnSin);
            float reachAside = Math.abs(halfLength * turnSin) + Math.abs(halfWidth * turnCos);
            box[0] = Math.min(box[0], ahead - reachAhead);
            box[1] = Math.max(box[1], ahead + reachAhead);
            box[2] = Math.min(box[2], aside - reachAside);
            box[3] = Math.max(box[3], aside + reachAside);
        }
    }

    DeathWatch(CombatEngineAPI engine, ExplosionFx fx) {
        this.engine = engine;
        this.fx = fx;
    }

    /** Fighters are, except for those of some mods that are as large as frigates. Their pictures can have wide empty margins. */
    private static boolean isSmall(ShipAPI ship) {
        return ship.isFighter() && Math.min(visibleLength(ship), 2f * ship.getCollisionRadius()) < LARGE_FIGHTER;
    }

    /** Width of the game's own fireball for a fighter, see ExplosionParticleSystem.getExplosionSizeForCollidable. */
    private static float pop(ShipAPI fighter) {
        return (float) Math.sqrt(fighter.getCollisionRadius()) * fighter.getExplosionScale() * 15f * 1.75f;
    }

    /** Size decides, the class only sets a minimum. Not for sections, whose class often has nothing to do with their size. */
    private static float lengthOf(ShipAPI ship) {
        return ship.getParentStation() != null ? visibleLength(ship) : ExplosionFx.length(visibleLength(ship), ship.getHullSize().ordinal());
    }

    /** Of its outline or its picture, whichever is longer: some pictures are empty. At least 20. */
    private static float visibleLength(ShipAPI ship) {
        float left = 0f, right = 0f, bottom = 0f, top = 0f;
        if (ship.getExactBounds() != null) {
            for (BoundsAPI.SegmentAPI side : ship.getExactBounds().getOrigSegments()) {
                left = Math.min(left, side.getP1().x);
                right = Math.max(right, side.getP1().x);
                bottom = Math.min(bottom, side.getP1().y);
                top = Math.max(top, side.getP1().y);
            }
        }
        return Math.max(20f, Math.max(Math.max(right - left, top - bottom),
                Math.max(ship.getSpriteAPI().getWidth(), ship.getSpriteAPI().getHeight())));
    }

    /**
     * The game destroys all sections of a ship within the hit that kills the ship. A section that breaks off also takes the armour
     * plates in front of it along. Of those that go up together only one may have all of its light.
     */
    private boolean isBright(Death death) {
        if (death.wreck || death.parent == null) {
            return !death.wreck;
        }
        if (death.parent.isHulk()) {
            return false;
        }
        for (Death other : pending.values()) {
            if (other.parent == death.parent) {
                return false; // that one pulls this one with it, and explodes last
            }
        }
        return flashed.add(death.parent);
    }

    @Override
    public boolean notifyAboutToTakeHullDamage(Object param, ShipAPI ship, Vector2f point, float damageAmount) {
        if (!broken && canBeDeadly(ship, damageAmount) && !hasOwnExplosion(ship) && !pending.containsKey(ship)) {
            try {
                pending.put(ship, new Death(ship, !engine.isEntityInPlay(ship)));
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
            explode(ship, death);
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    private void explode(ShipAPI ship, Death death) {
        Death whole = death.parent == null ? null : pending.get(death.parent);
        if (whole != null && whole.giant != null) {
            return; // part of that explosion
        }
        death.bright = isBright(death);
        if (!death.small) {
            Shockwave.add(death, fx.strength()); // reaches much further than the fire
        }
        Vector2f at = death.location, drift = death.velocity;
        Giant giant = death.giant;
        if (giant != null) {
            // Also outside the view. It lasts so long that the view can get there
            fx.giant(giant.middle.x, giant.middle.y, drift.x, drift.y, death.facing, giant.length, giant.width, giant.grandeur, giant.sections);
            return;
        }
        if (!engine.getViewport().isNearViewport(at, death.size * 1.2f)) {
            return; // even the edge of the light is outside
        }
        if (death.small) {
            fx.fighter(at.x, at.y, drift.x, drift.y, death.size);
        } else {
            fx.ship(at.x, at.y, drift.x, drift.y, death.facing, death.halfLength, death.halfWidth,
                    death.size, death.bright);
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
