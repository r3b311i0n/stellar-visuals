package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.fleet.FleetMemberViewAPI;
import com.fs.starfarer.campaign.fleet.CampaignFleet;
import com.fs.starfarer.campaign.fleet.CampaignFleetMemberView;
import com.fs.starfarer.campaign.fleet.CampaignFleetView;
import com.fs.starfarer.campaign.fleet.ContrailEngineV2.Contrail;
import com.fs.starfarer.campaign.fleet.ContrailEngineV2.ContrailPoint;
import org.lwjgl.util.vector.Vector2f;

/**
 * Reads the trails of fleets and hides them while ours are drawn. The API doesn't cover them, so this is the only class that
 * uses the game's own ones. All they contain is stored in saves. Only the colour of a trail is ever changed, and it is put
 * back within the same frame.
 */
public final class FleetTrails {

    /** One shared object, so that a colour the game sets in between is never overwritten. */
    private static final Color HIDDEN = new Color(0, 0, 0, 0);

    /** The game doesn't draw fleets that are further outside the view than this. */
    private static final float MARGIN = 450f;

    /** What the game adds to the ID of a ship to name its trail. */
    private static final String SUFFIX = "_1_0";

    /**
     * Seconds without a new point after which the start of a trail lets go of its ship, and how long that takes. A slow ship adds
     * points rarely, so there it is this many times the time between the last two, up to a limit.
     */
    private static final float ATTACHED = 0.1f, INTERVALS = 1.5f, LONGEST = 0.4f, DETACHING = 0.15f;
    /** A ship can't be further from the start of its trail than this, unless it has jumped. */
    private static final float JUMP = 60f;
    /** The trail starts this far from the engines towards the middle of the ship. */
    private static final float UNDER_SHIP = 0.3f;
    /** When the game takes several steps per frame, the distance of the engines is measured a little wrong. This averages it. */
    private static final float SMOOTH = 0.35f;

    /** A trail whose ship was seen. It can outlive that ship. */
    private static final class Known {
        /** Omega, Threat and Dweller ships keep the game's trail. */
        final boolean alien;
        final float seed;
        /** The point the ship added last, and its engines as seen from its middle at that moment. */
        Vector2f lastPoint;
        final Vector2f engines = new Vector2f();

        Known(FleetMemberViewAPI view, Object source) { // not the game's own class: its hull spec has another name on other systems
            ShipHullSpecAPI hull = view.getMember().getHullSpec();
            alien = BlastWatch.ALIEN.stream().anyMatch(hull::hasTag);
            seed = (source.hashCode() & 0xffff) / 65536f;
        }
    }

    /** @param ship null if it is gone */
    private record Hidden(Contrail trail, Color colour, Known known, CampaignFleetMemberView ship, float alpha) {
    }

    private final Map<Contrail, Known> known = new WeakHashMap<>();
    private final List<Hidden> hidden = new ArrayList<>();
    private final Map<String, CampaignFleetMemberView> ships = new HashMap<>();
    private final TrailShape shape = new TrailShape();

    /** Hides all trails we can draw. Always follow with {@link #restore()}. */
    void hide(LocationAPI location, ViewportAPI viewport) {
        for (CampaignFleetAPI each : location.getFleets()) {
            // The game draws nothing in these cases, so neither may we: that would show fleets the player hasn't identified
            if (!(each instanceof CampaignFleet fleet) || fleet.isHidden() || !viewport.isNearViewport(fleet.getLocation(), MARGIN)) {
                continue;
            }
            float alpha = viewport.getAlphaMult() * fleet.getSensorFaderBrightness() * fleet.getSensorContactFaderBrightness();
            CampaignFleetView view = fleet.getFleetView();
            if (alpha <= 0f || view == null) {
                continue;
            }
            ships.clear();
            for (CampaignFleetMemberView ship : view.getViews()) {
                ships.put(ship.getMember().getId() + SUFFIX, ship);
            }
            for (Contrail trail : view.getContrails().getContrails().values()) {
                CampaignFleetMemberView ship = trail.source instanceof String name ? ships.get(name) : null;
                Known state = known.get(trail);
                if (state == null && ship != null) {
                    state = new Known(ship, trail.source);
                    known.put(trail, state);
                }
                if (state != null && !state.alien && trail.color != null && trail.color != HIDDEN) {
                    hidden.add(new Hidden(trail, trail.color, state, ship, alpha));
                    trail.color = HIDDEN;
                }
            }
        }
        ships.clear();
    }

    /** Gives all trails their own colour back. */
    void restore() {
        for (Hidden h : hidden) {
            if (h.trail.color == HIDDEN) {
                h.trail.color = h.colour;
            }
        }
        hidden.clear();
    }

    boolean isEmpty() {
        return hidden.isEmpty();
    }

    /** Draws ours in place of all that are hidden. */
    void draw(TrailBatch batch, float unitsPerPixel, float strength) {
        for (Hidden h : hidden) {
            Vector2f middle = null, engines = null;
            if (h.ship != null && !h.ship.isJittering() && h.trail.lastPoint != null) {
                middle = h.ship.getAbsoluteLocation();
                if (h.known.lastPoint != h.trail.lastPoint) {
                    float share = h.known.lastPoint == null ? 1f : SMOOTH;
                    h.known.lastPoint = h.trail.lastPoint;
                    h.known.engines.x += (h.trail.lastPoint.x - middle.x - h.known.engines.x) * share;
                    h.known.engines.y += (h.trail.lastPoint.y - middle.y - h.known.engines.y) * share;
                }
                engines = Vector2f.add(middle, h.known.engines, null);
            }
            if (build(shape, h.trail, engines, middle, unitsPerPixel)) {
                batch.trail(shape, h.colour, h.alpha * strength, h.known.seed);
            }
        }
    }

    /**
     * Also for the preview.
     *
     * @param engines of the ship, now. The points only reach to where it was a moment ago. null if it is gone
     * @param middle  of the ship
     * @return whether there is something to draw
     */
    public static boolean build(TrailShape shape, Contrail trail, Vector2f engines, Vector2f middle, float unitsPerPixel) {
        shape.begin(unitsPerPixel);
        ContrailPoint newest = null;
        float interval = 0f;
        for (ContrailPoint p : trail.points) {
            // Where a trail folds the game fades it out, because its own ribbon would look broken there
            float light = newest == null ? 0f : p.fadeOut ? p.origMax : p.maxBrightness;
            interval = newest == null ? 0f : newest.elapsed - p.elapsed;
            newest = p;
            if (p.duration > 0.01f) { // it is 0 for ships that go dark
                shape.add(p.point.x, p.point.y, p.maxWidth, p.elapsed / p.duration, light, p.texCoord);
            }
        }
        if (newest != null && engines != null && !newest.fadeOut && newest.maxBrightness > 0f && newest.duration > 0.01f) {
            float gap = Vector2f.sub(engines, newest.point, null).length();
            float holds = Math.max(ATTACHED, Math.min(LONGEST, INTERVALS * interval));
            float attached = Math.min(1f, (holds + DETACHING - newest.elapsed) / DETACHING);
            if (attached > 0f && gap < JUMP) {
                float light = newest.maxBrightness * attached, along = newest.texCoord + gap / 256f;
                shape.add(engines.x, engines.y, newest.maxWidth, 0f, light, along);
                shape.add(engines.x + (middle.x - engines.x) * UNDER_SHIP, engines.y + (middle.y - engines.y) * UNDER_SHIP,
                        newest.maxWidth, 0f, light, along);
            }
        }
        return shape.finish();
    }
}
