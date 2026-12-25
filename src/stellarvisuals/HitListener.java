package stellarvisuals;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageListener;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

/**
 * Notices hits on ships and what they hit, and has WeaponFx show them. It only looks: the damage is never changed.
 *
 * The game calls modifyDamageTaken, which knows the place, then deals the damage, then calls reportDamageApplied, which
 * knows whether shield, armour or hull took it. In between there can be more hits with calls of their own, for example when
 * a ship dies and its modules with it. So the first call puts a note on a pile, and the second takes the topmost one. Hits
 * without damage skip the first call. When it isn't certain which note a report belongs to, all are thrown away: better a
 * missing effect than one in the wrong place.
 */
final class HitListener implements DamageTakenModifier, DamageListener {

    private static final Logger LOG = Global.getLogger(HitListener.class);

    /** Not worth a spark. */
    private static final float TINY = 5f;
    /** Most effects per ship and frame. */
    private static final int MOST = 4;

    private final CombatEngineAPI engine;
    private final WeaponFx fx;
    private final List<Hit> open = new ArrayList<>();
    private final Map<ShipAPI, Integer> shown = new IdentityHashMap<>();
    private int onArmour = 0, unclear = 0;
    private boolean broken = false;

    /** A note about a hit that isn't over yet. */
    private static final class Hit {
        final ShipAPI ship;
        /** What to draw, or null for nothing. */
        final Shot shot;
        /** Whether a report without damage came that may have been the one for this hit. */
        boolean unsure = false;

        Hit(ShipAPI ship, Shot shot) {
            this.ship = ship;
            this.shot = shot;
        }
    }

    private record Shot(float x, float y, float damage, float brightness) {
    }

    HitListener(CombatEngineAPI engine, WeaponFx fx) {
        this.engine = engine;
        this.fx = fx;
    }

    @Override
    public String modifyDamageTaken(Object param, CombatEntityAPI target, DamageAPI damage, Vector2f point, boolean shieldHit) {
        if (!broken && target instanceof ShipAPI ship) {
            try {
                open.add(new Hit(ship, shot(param, ship, damage, point)));
            } catch (RuntimeException | LinkageError e) {
                giveUp(e);
            }
        }
        return null; // anything else would mean that we changed the damage
    }

    /** @return null if there is nothing to draw */
    private Shot shot(Object param, ShipAPI ship, DamageAPI damage, Vector2f point) {
        if (!(param instanceof DamagingProjectileAPI projectile) || point == null || ship.isHulk() || damage.getDamage() < TINY
                || hasBlast(projectile) || isAlien(projectile) || !engine.getViewport().isNearViewport(point, 100f)) {
            return null;
        }
        return new Shot(point.x, point.y, damage.getDamage(), Math.min(1f, damage.getMultiplier()));
    }

    /** Blasts are shown by BlastWatch or the game, and missiles that end in one don't need a second effect. */
    private static boolean hasBlast(DamagingProjectileAPI projectile) {
        return projectile.getExplosionSpecIfExplosion() != null
                || projectile instanceof MissileAPI missile && missile.getSpec() != null && missile.getSpec().getExplosionSpec() != null;
    }

    /** Omega, Threat and Dweller weapons keep their own look. */
    static boolean isAlien(DamagingProjectileAPI projectile) {
        WeaponAPI weapon = projectile.getWeapon();
        WeaponSpecAPI spec = weapon != null ? weapon.getSpec()
                : projectile instanceof MissileAPI missile ? missile.getWeaponSpec() : null;
        ShipAPI source = projectile.getSource();
        for (String tag : BlastWatch.ALIEN) {
            if (spec != null ? spec.hasTag(tag) : source != null && source.getHullSpec().hasTag(tag)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void reportDamageApplied(Object source, CombatEntityAPI target, ApplyDamageResultAPI result) {
        if (open.isEmpty() || !(target instanceof ShipAPI ship)) {
            return;
        }
        try {
            Hit last = open.get(open.size() - 1);
            if (result.getDamageToShields() + result.getTotalDamageToArmor() + result.getDamageToHull() <= 0f) {
                last.unsure |= last.ship == ship;
            } else if (last.unsure || last.ship != ship) {
                unclear++;
                open.clear();
            } else {
                open.remove(open.size() - 1);
                if (last.shot != null && shown.merge(ship, 1, Integer::sum) <= MOST) {
                    show(ship, last.shot, result);
                }
            }
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    private void show(ShipAPI ship, Shot shot, ApplyDamageResultAPI result) {
        if (result.getDamageToShields() > 0f) {
            return;
        }
        onArmour++;
        fx.armour(spot(ship, shot.x, shot.y), shot.damage, shot.brightness);
    }

    private static WeaponFx.Spot spot(ShipAPI ship, float x, float y) {
        Vector2f centre = ship.getLocation(), velocity = ship.getVelocity();
        float fromX = x - centre.x, fromY = y - centre.y;
        float turning = (float) Math.toRadians(ship.getAngularVelocity());
        return new WeaponFx.Spot(x, y, velocity.x - turning * fromY, velocity.y + turning * fromX,
                (float) Math.atan2(fromY, fromX));
    }

    /** Once per frame. No hit lasts longer than that. */
    void advance() {
        open.clear();
        shown.clear();
    }

    private void giveUp(Throwable e) {
        broken = true;
        open.clear();
        LOG.error("The rest of this battle has only the game's own hit effects", e);
    }

    /** For the log. */
    @Override
    public String toString() {
        return "Hits: " + onArmour + " on armour, " + unclear + " unclear";
    }
}
