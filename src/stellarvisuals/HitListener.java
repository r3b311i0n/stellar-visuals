package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.BoundsAPI;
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
    /** How deep in the hull the middle of the largest wounds is. */
    private static final float MIDDLE = 40f;
    /** Hits further inside the hull than this get no help from its outline. */
    private static final float NEAR_EDGE = 25f;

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
     * @param beam   null if it is a projectile
     * @param blast  whether it is a torpedo, which ends in a blast that BlastWatch draws. Smaller ones count as shells
     * @param flight which way it came
     * @param damage of a beam per second
     */
    private record Shot(BeamAPI beam, boolean blast, Vector2f flight, Vector2f point, WeaponFx.Kind kind, float damage, float brightness, Color colour) {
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
        if (point == null || ship.isHulk() || damage.getBaseDamage() < TINY || !engine.getViewport().isNearViewport(point, 100f)) {
            return null;
        }
        BeamAPI beam = null;
        boolean blast = false;
        Color colour;
        Vector2f flight;
        if (param instanceof BeamAPI ray) {
            if (isAlien(ray.getWeapon() == null ? null : ray.getWeapon().getSpec(), ray.getSource())) {
                return null;
            }
            beam = ray;
            colour = ray.getFringeColor();
            flight = Vector2f.sub(ray.getTo(), ray.getFrom(), null);
        } else if (param instanceof DamagingProjectileAPI projectile && projectile.getExplosionSpecIfExplosion() == null
                && !isAlien(projectile)) {
            blast = projectile instanceof MissileAPI missile && hasVisibleBlast(missile)
                    && missile.getSpec().getExplosionSpec().getRadius() > BlastWatch.SMALL;
            colour = colour(projectile);
            flight = new Vector2f(projectile.getVelocity());
        } else {
            return null; // scripts, lightning, and blasts, which reach only ships that weren't hit themselves
        }
        if (colour == null || colour.getAlpha() == 0) {
            return null; // an invisible shot, a script draws something of its own
        }
        WeaponFx.Kind kind = switch (damage.getType()) {
            case KINETIC -> WeaponFx.Kind.KINETIC;
            case HIGH_EXPLOSIVE -> WeaponFx.Kind.EXPLOSIVE;
            case FRAGMENTATION -> WeaponFx.Kind.FRAGMENTS;
            default -> WeaponFx.Kind.ENERGY;
        };
        return new Shot(beam, blast, flight, new Vector2f(point), kind, beam != null ? damage.getBaseDamage() : damage.getDamage(),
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
        DamagingExplosionSpec blast = missile.getSpec() == null ? null : missile.getSpec().getExplosionSpec();
        return blast != null && blast.isShowGraphic();
    }

    /** Omega, Threat and Dweller weapons keep their own look. */
    static boolean isAlien(DamagingProjectileAPI projectile) {
        WeaponAPI weapon = projectile.getWeapon();
        return isAlien(weapon != null ? weapon.getSpec() : projectile instanceof MissileAPI missile ? missile.getWeaponSpec() : null,
                projectile.getSource());
    }

    /** @param source counts if there is no weapon. Scripts can create shots without either */
    private static boolean isAlien(WeaponSpecAPI spec, ShipAPI source) {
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
        if (!onlyShield && !isMetal(ship)) {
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
        WeaponFx.Spot spot = spot(ship, shot.point.x, shot.point.y, shot.flight);
        if (shot.blast) {
            spot = spot(ship, shot.point, wayOut(ship, spot));
            fx.wound(spot, result.getTotalDamageToArmor() + result.getDamageToHull(), room(ship, spot), shot.brightness);
            return;
        }
        Color colour = shot.colour;
        fx.hit(spot, shot.kind, hull, shot.damage, shot.brightness,
                colour.getRed() / 255f, colour.getGreen() / 255f, colour.getBlue() / 255f);
    }

    /** Dwellers have no hull that could glow or burn. The game leaves out its own debris and explosions for such ships. */
    static boolean isMetal(ShipAPI ship) {
        return ship.isSpawnDebris() && !ship.isNoDamagedExplosions();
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

    /** @param flight which way the shot came */
    static WeaponFx.Spot spot(ShipAPI ship, float x, float y, Vector2f flight) {
        float fromX = x - ship.getLocation().x, fromY = y - ship.getLocation().y;
        Vector2f away = outward(ship, fromX, fromY, flight);
        // Half of the sparks' direction comes from the hull, the other half from how the shot bounces off it
        float speed = flight.length();
        if (speed > 0f) {
            float into = (flight.x * away.x + flight.y * away.y) / speed;
            away.set(away.x + 0.5f * (flight.x / speed - 2f * into * away.x), away.y + 0.5f * (flight.y / speed - 2f * into * away.y));
        }
        return spot(ship, new Vector2f(x, y), (float) Math.atan2(away.y, away.x));
    }

    /**
     * Any place on a ship, with the speed at which it moves there. A turning ship swings its bow around. The game moves modules
     * along with their ship, but says that they stand still.
     */
    static WeaponFx.Spot spot(ShipAPI ship, Vector2f point, float direction) {
        ShipAPI moving = ship.isStationModule() && ship.getParentStation() != null ? ship.getParentStation() : ship;
        Vector2f centre = ship.getLocation(), axis = moving.getLocation(), velocity = moving.getVelocity();
        float turning = (float) Math.toRadians(moving.getAngularVelocity());
        return new WeaponFx.Spot(point.x, point.y, velocity.x - turning * (point.y - axis.y),
                velocity.y + turning * (point.x - axis.x), direction, ship, centre.x, centre.y, (float) Math.toRadians(ship.getFacing()));
    }

    /**
     * Which way the nearest piece of the hull's outline faces. The outline is only read in the ship's own coordinates: the
     * game moves the other copy around for its own purposes.
     *
     * @param x from the centre of the ship
     */
    private static Vector2f outward(ShipAPI ship, float x, float y, Vector2f flight) {
        double facing = Math.toRadians(ship.getFacing());
        float cos = (float) Math.cos(facing), sin = (float) Math.sin(facing);
        float shipX = x * cos + y * sin, shipY = y * cos - x * sin;
        Vector2f result = new Vector2f(x, y);
        float nearest = NEAR_EDGE * NEAR_EDGE;
        if (ship.getExactBounds() != null) {
            for (BoundsAPI.SegmentAPI side : ship.getExactBounds().getOrigSegments()) {
                float alongX = side.getP2().x - side.getP1().x, alongY = side.getP2().y - side.getP1().y;
                float length2 = alongX * alongX + alongY * alongY;
                if (length2 <= 0f) {
                    continue;
                }
                float toX = shipX - side.getP1().x, toY = shipY - side.getP1().y;
                float share = Math.max(0f, Math.min(1f, (toX * alongX + toY * alongY) / length2));
                float offX = toX - share * alongX, offY = toY - share * alongY;
                if (offX * offX + offY * offY < nearest) {
                    nearest = offX * offX + offY * offY;
                    result.set(-alongY * cos - alongX * sin, alongX * cos - alongY * sin);
                }
            }
        }
        // It faces the shot, whichever way round the outline goes
        if (result.x * flight.x + result.y * flight.y > 0f) {
            result.negate();
        }
        if (result.lengthSquared() > 0f) {
            result.normalise();
        }
        return result;
    }

    /**
     * Which way the hull faces at a wound, taken from all sides that meet there. Torpedoes often hit exactly on a corner.
     * There a single side can lead past the hull, and so can the way the shot would bounce.
     *
     * @return in radians
     */
    private static float wayOut(ShipAPI ship, WeaponFx.Spot spot) {
        BoundsAPI outline = ship.getExactBounds();
        if (outline == null) {
            return spot.direction();
        }
        float fromX = spot.x() - spot.shipX(), fromY = spot.y() - spot.shipY(), cos = (float) Math.cos(spot.facing()), sin = (float) Math.sin(spot.facing());
        float x = fromX * cos + fromY * sin, y = fromY * cos - fromX * sin;
        float nearest = NEAR_EDGE, area = 0f, outX = 0f, outY = 0f;
        for (BoundsAPI.SegmentAPI side : outline.getOrigSegments()) {
            nearest = Math.min(nearest, distance(side, x, y));
            area += side.getP1().x * side.getP2().y - side.getP2().x * side.getP1().y;
        }
        for (BoundsAPI.SegmentAPI side : outline.getOrigSegments()) {
            float alongX = side.getP2().x - side.getP1().x, alongY = side.getP2().y - side.getP1().y;
            float length = (float) Math.sqrt(alongX * alongX + alongY * alongY);
            if (length > 0f && distance(side, x, y) < nearest + 0.5f) {
                outX += alongY / length;
                outY -= alongX / length;
            }
        }
        if (outX * outX + outY * outY < 1e-6f) {
            return spot.direction();
        }
        // The outline of one ship goes round clockwise, that of another the other way
        return spot.facing() + (float) (area < 0f ? Math.atan2(-outY, -outX) : Math.atan2(outY, outX));
    }

    private static float distance(BoundsAPI.SegmentAPI side, float x, float y) {
        float alongX = side.getP2().x - side.getP1().x, alongY = side.getP2().y - side.getP1().y;
        float toX = x - side.getP1().x, toY = y - side.getP1().y, length2 = alongX * alongX + alongY * alongY;
        float share = length2 <= 0f ? 0f : Math.max(0f, Math.min(1f, (toX * alongX + toY * alongY) / length2));
        return (float) Math.hypot(toX - share * alongX, toY - share * alongY);
    }

    /** How much hull there is at a wound: how deep it is there, or how wide if that is less. A slim bow has little of both. */
    private static float room(ShipAPI ship, WeaponFx.Spot spot) {
        BoundsAPI outline = ship.getExactBounds();
        if (outline == null) {
            return ship.getCollisionRadius();
        }
        float x = spot.x() - spot.shipX(), y = spot.y() - spot.shipY(), cos = (float) Math.cos(spot.facing()), sin = (float) Math.sin(spot.facing());
        float inward = spot.direction() - spot.facing() + (float) Math.PI, intoX = (float) Math.cos(inward), intoY = (float) Math.sin(inward);
        float shipX = x * cos + y * sin, shipY = y * cos - x * sin;
        float deep = hullAlong(outline, shipX, shipY, intoX, intoY);
        if (deep <= 0f) {
            return 0f; // it only touched a corner, or the outline is somewhere else
        }
        float middle = Math.min(0.5f * deep, MIDDLE);
        shipX += middle * intoX;
        shipY += middle * intoY;
        return Math.min(deep, hullAlong(outline, shipX, shipY, -intoY, intoX) + hullAlong(outline, shipX, shipY, intoY, -intoX));
    }

    /**
     * @param x in the ship's own coordinates, like the direction
     * @return from there to where the hull ends in this direction, or how thick the hull is that begins there. 0 if there is none
     */
    private static float hullAlong(BoundsAPI outline, float x, float y, float dirX, float dirY) {
        float first = Float.MAX_VALUE, second = Float.MAX_VALUE;
        int crossed = 0;
        for (BoundsAPI.SegmentAPI side : outline.getOrigSegments()) {
            float alongX = side.getP2().x - side.getP1().x, alongY = side.getP2().y - side.getP1().y;
            float toX = side.getP1().x - x, toY = side.getP1().y - y, across = dirX * alongY - dirY * alongX;
            float share = across == 0f ? -1f : (toX * dirY - toY * dirX) / across, distance = across == 0f ? 0f : (toX * alongY - toY * alongX) / across;
            if (share < 0f || share >= 1f || distance <= 1f) { // the side that was hit doesn't count
                continue;
            }
            crossed++;
            if (distance < first) {
                second = first;
                first = distance;
            } else if (distance < second) {
                second = distance;
            }
        }
        return crossed == 0 ? 0f : crossed % 2 == 1 ? first : second - first;
    }

    /** Moves glowing metal and dark spots to where their ships are now. Call it before anything is drawn. */
    void followShips() {
        try {
            HitGlow.shrinkBeams(engine.getBeams());
            follow(fx.glow);
            follow(fx.soot);
        } catch (RuntimeException | LinkageError e) {
            giveUp(e);
        }
    }

    static void follow(HullSpots spots) {
        for (int n = 0; n < spots.pool.alive(); n++) {
            int i = spots.pool.oldest(n);
            if (!(spots.ship(i) instanceof ShipAPI ship)) {
                continue;
            }
            if (ship.wasRemoved()) {
                spots.remove(i);
            } else if (ship.isPiece()) { // since it broke, its centre is somewhere else
                spots.release(i, ship.getVelocity().x, ship.getVelocity().y);
            } else {
                spots.place(i, ship.getLocation().x, ship.getLocation().y, (float) Math.toRadians(ship.getFacing()), alpha(ship));
            }
        }
    }

    /**
     * How visible a ship is, from 0 to 1. The game's own getCombinedAlphaMult() is that of its last drawing. For ships that jump
     * this is the copy at the other end, for those outside the view an old one.
     */
    static float alpha(ShipAPI ship) {
        if (ship.isLanding() || ship.isLiftingOff()) { // only the last drawing knows how far a fighter has faded
            return Math.min(1f, ship.getCombinedAlphaMult());
        }
        return Math.min(1f, ship.getAlphaMult() * ship.getExtraAlphaMult() * ship.getExtraAlphaMult2());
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

    private void giveUp(Throwable e) {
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
