package stellarvisuals;

import java.util.List;

import com.fs.starfarer.api.combat.BoundsAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import org.lwjgl.util.vector.Vector2f;

/**
 * What our effects ask about a ship in battle: how visible it is, whether it is made of metal, which guns are knocked out, how a
 * place on it moves, and which way its outline faces there. Only reads. HullSpots keeps marks in their place on a hull, but must not know the game.
 */
final class Hull {

    /** How deep in the hull the middle of the largest wounds is. */
    private static final float MIDDLE = 40f;
    /** Hits further inside the hull than this get no help from its outline. */
    private static final float NEAR_EDGE = 25f;
    /** Ships that are less visible than this get no new smoke. */
    private static final float VISIBLE = 0.9f;

    private Hull() {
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

    /** Fog of war is no reason: the game draws ships in it too. */
    static boolean isHidden(ShipAPI ship) {
        return ship.isPhased() || ship.isDoNotRender() || ship.isDoNotRenderSprite() || alpha(ship) < VISIBLE;
    }

    /** Dwellers have no hull that could glow or burn. The game leaves out its own debris and explosions for such ships. */
    static boolean isMetal(ShipAPI ship) {
        return ship.isSpawnDebris() && !ship.isNoDamagedExplosions();
    }

    /**
     * Some mods mark living armour plates as wrecks, so that computer ships don't aim at them (Knights of Ludd, and Scy Nation through
     * MagicLib). A real wreck has no hit points left or belongs to nobody (owner 100).
     */
    static boolean isWreck(ShipAPI ship) {
        return ship.isHulk() && !(ship.isStationModule() && ship.getHitpoints() > 0f && ship.getOwner() != 100);
    }

    /** @param flight which way the shot came */
    static WeaponFx.Spot spot(ShipAPI ship, Vector2f point, Vector2f flight) {
        float fromX = point.x - ship.getLocation().x, fromY = point.y - ship.getLocation().y;
        Vector2f away = outward(ship, fromX, fromY, flight);
        // Half of the sparks' direction comes from the hull, the other half from how the shot bounces off it
        float speed = flight.length();
        if (speed > 0f) {
            float into = (flight.x * away.x + flight.y * away.y) / speed;
            away.set(away.x + 0.5f * (flight.x / speed - 2f * into * away.x), away.y + 0.5f * (flight.y / speed - 2f * into * away.y));
        }
        return spot(ship, point, (float) Math.atan2(away.y, away.x));
    }

    /**
     * Any place on a ship, with the speed at which it moves there. A turning ship swings its bow around. The game moves modules
     * along with their ship, but says that they stand still. One that has broken off has no slot any more and moves by itself.
     */
    static WeaponFx.Spot spot(ShipAPI ship, Vector2f point, float direction) {
        ShipAPI moving = ship.getStationSlot() != null && ship.getParentStation() != null ? ship.getParentStation() : ship;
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
    static float wayOut(ShipAPI ship, WeaponFx.Spot spot) {
        BoundsAPI outline = ship.getExactBounds();
        if (outline == null) {
            return spot.direction();
        }
        float x = spot.forward(), y = spot.left();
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
    static float room(ShipAPI ship, WeaponFx.Spot spot) {
        BoundsAPI outline = ship.getExactBounds();
        if (outline == null) {
            return ship.getCollisionRadius();
        }
        float inward = spot.direction() - spot.facing() + (float) Math.PI, intoX = (float) Math.cos(inward), intoY = (float) Math.sin(inward);
        float shipX = spot.forward(), shipY = spot.left();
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
            if (across == 0f) {
                continue; // it runs alongside
            }
            float share = (toX * dirY - toY * dirX) / across, distance = (toX * alongY - toY * alongX) / across;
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

    /** @return x and y of both ends of each side, forward and to the left of the ship's centre. Nothing if it has no outline */
    static float[] outline(ShipAPI ship) {
        BoundsAPI bounds = ship.getExactBounds();
        List<BoundsAPI.SegmentAPI> sides = bounds == null ? List.of() : bounds.getOrigSegments();
        float[] outline = new float[4 * sides.size()];
        int n = 0;
        for (BoundsAPI.SegmentAPI side : sides) {
            outline[n++] = side.getP1().x;
            outline[n++] = side.getP1().y;
            outline[n++] = side.getP2().x;
            outline[n++] = side.getP2().y;
        }
        return outline;
    }

    /**
     * Scripts of some alien weapons switch off guns that have no damage. Guns that are out for good, for example of ships in a
     * very bad state, don't smoke with GraphicsLib either.
     */
    static boolean isOut(WeaponAPI weapon) {
        return weapon.isDisabled() && !weapon.isForceDisabled() && !weapon.isPermanentlyDisabled();
    }

    /** Moves the marks to where their ships are now. Call it before they are drawn. */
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
}
