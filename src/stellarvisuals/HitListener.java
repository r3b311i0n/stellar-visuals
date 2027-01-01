package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamageAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShieldAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.listeners.ApplyDamageResultAPI;
import com.fs.starfarer.api.combat.listeners.DamageListener;
import com.fs.starfarer.api.combat.listeners.DamageTakenModifier;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import com.fs.starfarer.api.loading.MissileSpecAPI;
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
    /** Missiles whose blast has a smaller radius than this count as shells. */
    private static final float SMALL_BLAST = 60f;
    /** Most effects per ship and frame. */
    private static final int MOST = 4;

    private final CombatEngineAPI engine;
    private final WeaponFx fx;
    private final BeamHits beams;
    private final List<Hit> open = new ArrayList<>();
    private final Map<ShipAPI, Integer> shown = new IdentityHashMap<>();
    private int onShield = 0, onArmour = 0, onHull = 0, unclear = 0;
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

    /**
     * @param beam   null if it is a projectile. For a beam only the damage counts, BeamHits looks up the rest
     * @param damage of a beam per second
     * @param blast  whether it is a torpedo, which ends in a large blast that the game draws
     * @param flight which way it came
     */
    private record Shot(BeamAPI beam, float damage, boolean blast, Vector2f flight, Vector2f point, WeaponFx.Kind kind, float brightness, Color colour) {
        Shot(BeamAPI beam, float damage) {
            this(beam, damage, false, null, null, null, 1f, null);
        }
    }

    HitListener(CombatEngineAPI engine, WeaponFx fx) {
        this.engine = engine;
        this.fx = fx;
        this.beams = new BeamHits(fx);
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
        if (point == null || Hull.isWreck(ship) || damage.getBaseDamage() < TINY || !engine.getViewport().isNearViewport(point, 100f)) {
            return null;
        }
        if (param instanceof BeamAPI beam) {
            WeaponAPI weapon = beam.getWeapon();
            boolean skip = Aliens.isAlien(weapon == null ? null : weapon.getSpec(), beam.getSource()) || HitGlow.isInvisible(beam.getFringeColor());
            return skip ? null : new Shot(beam, damage.getBaseDamage());
        }
        if (!(param instanceof DamagingProjectileAPI projectile) || projectile.getExplosionSpecIfExplosion() != null || Aliens.isAlien(projectile)) {
            return null; // scripts, lightning, and blasts, which reach only ships that weren't hit themselves
        }
        Color colour = colour(projectile);
        if (HitGlow.isInvisible(colour)) {
            return null;
        }
        boolean blast = projectile instanceof MissileAPI missile && hasVisibleBlast(missile)
                && missile.getSpec().getExplosionSpec().getRadius() > SMALL_BLAST;
        WeaponFx.Kind kind = switch (damage.getType()) {
            case KINETIC -> WeaponFx.Kind.KINETIC;
            case HIGH_EXPLOSIVE -> WeaponFx.Kind.EXPLOSIVE;
            case FRAGMENTATION -> WeaponFx.Kind.FRAGMENTS;
            default -> WeaponFx.Kind.ENERGY;
        };
        return new Shot(null, damage.getDamage(), blast, new Vector2f(projectile.getVelocity()), new Vector2f(point), kind,
                Math.min(1f, damage.getMultiplier()), colour);
    }

    private static Color colour(DamagingProjectileAPI projectile) {
        if (projectile instanceof MissileAPI missile) {
            MissileSpecAPI spec = missile.getSpec();
            if (spec == null) {
                return null;
            }
            if (hasVisibleBlast(missile)) {
                return spec.getExplosionSpec().getExplosionColor();
            }
            // The blast of simple bombs can't be seen, but the game shows a glow. Without that too, a script draws something
            boolean silent = spec.getExplosionSpec() != null && (!spec.isUseHitGlowWhenDealingDamage() || spec.getExplosionRadius() < TINY);
            return silent ? null : spec.getExplosionColor();
        }
        return projectile.getProjectileSpec() == null ? null : projectile.getProjectileSpec().getFringeColor();
    }

    private static boolean hasVisibleBlast(MissileAPI missile) {
        DamagingExplosionSpec blast = missile.getSpec().getExplosionSpec();
        return blast != null && blast.isShowGraphic();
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
                if (last.shot != null) {
                    show(ship, last.shot, result);
                }
            }
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    private void show(ShipAPI ship, Shot shot, ApplyDamageResultAPI result) {
        boolean onlyShield = result.getDamageToShields() > 0f, hull = result.getDamageToHull() > 0f;
        if (!onlyShield && !Hull.isMetal(ship)) {
            return;
        }
        if (shot.beam != null) {
            beams.touch(shot.beam, ship, onlyShield, hull, shot.damage);
            return;
        }
        if (shown.merge(ship, 1, Integer::sum) > MOST && !shot.blast) {
            return;
        }
        if (onlyShield) {
            onShield++;
            glow(fx, ship, null, shot.point.x, shot.point.y, shot.damage, shot.brightness);
            return;
        }
        if (hull) {
            onHull++;
        } else {
            onArmour++;
        }
        WeaponFx.Spot spot = Hull.spot(ship, shot.point, shot.flight);
        if (shot.blast) {
            spot = Hull.spot(ship, shot.point, Hull.wayOut(ship, spot));
            fx.wound(spot, result.getTotalDamageToArmor() + result.getDamageToHull(), Hull.room(ship, spot), shot.brightness);
            return;
        }
        Color colour = shot.colour;
        fx.hit(spot, shot.kind, hull, shot.damage, shot.brightness,
                colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f);
    }

    /** @param beam null for a shot */
    static void glow(WeaponFx fx, ShipAPI ship, BeamAPI beam, float x, float y, float damage, float brightness) {
        ShieldAPI shield = ship.getShield();
        if (shield == null || shield.isSkipRendering()) {
            return;
        }
        Vector2f centre = shield.getLocation();
        Color colour = shield.getInnerColor();
        fx.shield(shield, beam, shield.getRadius(), (float) Math.atan2(y - centre.y, x - centre.x), damage, brightness * ShieldRenderer.otherGlow(ship),
                colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f);
    }

    /** Moves glowing metal and dark spots to where their ships are now. Call it before anything is drawn. */
    void followShips() {
        try {
            Hull.follow(fx.glow);
            Hull.follow(fx.soot);
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    /** Moves the glow on shields to where they are now, and looks where beams end. Call it after the beams were drawn. */
    void followShields() {
        ShieldArcs arcs = fx.shields;
        try {
            beams.look();
            for (int i = 0; i < arcs.capacity; i++) {
                if (arcs.owner(i) instanceof ShieldAPI shield) {
                    if (shield.isOn()) {
                        Vector2f at = shield.getLocation();
                        arcs.place(i, at.x, at.y, shield.getRadius(), (float) Math.toRadians(shield.getFacing()),
                                (float) Math.toRadians(shield.getActiveArc() / 2f));
                    } else {
                        arcs.remove(i);
                    }
                }
            }
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    /** Once per frame. No hit lasts longer than that. */
    void advance(float amount) {
        open.clear();
        shown.clear();
        try {
            beams.advance(amount);
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    void giveUp(Throwable e) {
        broken = true;
        open.clear();
        beams.clear();
        for (int i = 0; i < fx.shields.capacity; i++) {
            fx.shields.remove(i); // nobody moves them any more
        }
        fx.glow.clear();
        fx.soot.clear();
        HitGlow.resize(1f);
        LOG.error("The rest of this battle has only the game's own hit effects", e);
    }

    /** For the log. */
    @Override
    public String toString() {
        return "Hits: " + onShield + " on shields, " + onArmour + " on armour, " + onHull + " on hull, " + beams + ", " + unclear + " unclear";
    }
}
