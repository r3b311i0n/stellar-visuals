package stellarvisuals;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.fleet.FleetMemberViewAPI;
import com.fs.starfarer.campaign.fleet.CampaignFleetMemberView;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

/**
 * How much of a fleet the player sees, which of its ships lightning strikes, and where that is on the map. The API only knows the place of the whole fleet, so this uses the
 * game's own class for a ship on the map. If that has changed, lines end near the middle of the fleet.
 */
final class FleetShips {

    private static final Logger LOG = Global.getLogger(FleetShips.class);

    private final Map<CampaignFleetAPI, FleetMemberViewAPI> struck = new HashMap<>();
    private final Vector2f place = new Vector2f();
    private float radius;
    private boolean unknown = false;

    /**
     * How much of a fleet the player sees, by the same rule as CampaignFleet.render: nothing if it is hidden or not detected. Whatever we draw
     * at a fleet has to ask in every frame and multiply its light by this, or it shows where an unseen fleet is.
     *
     * @param shown how much of the map shows, or 1 if that is added later
     */
    static float seen(CampaignFleetAPI fleet, float shown) {
        return fleet.isHidden() ? 0f : shown * fleet.getSensorFaderBrightness() * fleet.getSensorContactFaderBrightness();
    }

    /** Chooses one of the ships on the side of the storm. The game doesn't tell which one was damaged. */
    void choose(CampaignFleetAPI fleet, float stormX, float stormY, long seed) {
        struck.remove(fleet);
        record Ship(FleetMemberViewAPI view, float far) {
        }
        List<Ship> ships = new ArrayList<>();
        for (FleetMemberViewAPI view : fleet.getViews()) {
            if (!view.getMember().isFighterWing() && locate(view)) {
                ships.add(new Ship(view, (float) Math.hypot(place.x - stormX, place.y - stormY)));
            }
        }
        if (!ships.isEmpty()) {
            ships.sort(Comparator.comparingDouble(Ship::far));
            struck.put(fleet, ships.get(new Random(seed).nextInt((ships.size() + 1) / 2)).view);
        }
    }

    /** @return where the line to the chosen ship ends, null if that ship is gone */
    float[] end(CampaignFleetAPI fleet, float fromX, float fromY) {
        FleetMemberViewAPI view = struck.get(fleet);
        if (view == null) {
            return StormBolts.endInside(fromX, fromY, fleet.getLocation().x, fleet.getLocation().y, 0.5f * fleet.getRadius());
        }
        return fleet.getViews().contains(view) && locate(view) ? StormBolts.endInside(fromX, fromY, place.x, place.y, radius) : null;
    }

    private boolean locate(FleetMemberViewAPI view) {
        if (unknown) {
            return false;
        }
        try {
            if (view instanceof CampaignFleetMemberView ship) {
                place.set(ship.getAbsoluteLocation());
                radius = view.getMember().getHullSpec().getCollisionRadius() * ship.getScaleMult();
                return true;
            }
        } catch (LinkageError e) {
            unknown = true;
            LOG.warn("Lightning strikes the middle of a fleet, because the game's class for ships on the map has changed", e);
        }
        return false;
    }

    /** Call in every frame, or fleets that are gone would stay in memory. */
    void forgetWithoutLine(StormBolts bolts) {
        struck.keySet().removeIf(fleet -> bolts.startOf(fleet) == null);
    }

    void clear() {
        struck.clear();
    }
}
