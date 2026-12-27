package stellarvisuals;

import java.awt.Color;
import java.util.HashMap;
import java.util.Map;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI.JumpDestination;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.characters.AbilityPlugin;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.fleet.FleetMemberViewAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.ids.Abilities;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.campaign.fleet.CampaignFleet;
import com.fs.starfarer.campaign.fleet.CampaignFleetMemberView;
import org.lwjgl.util.vector.Vector2f;

/**
 * Tells JumpFx which fleets jump. All jumps, those of other mods too, run through the same script of the game (CampaignEngine.doHyperspaceTransition).
 * It waits until ships have stopped shaking and hides them itself, so this only reads: never call setJitter, endJitter or setExtraAlphaMult.
 */
final class JumpWatch {

    /** Units outside the view. */
    private static final float NEAR = 500f;
    /** Radius of an opening in open space. The largest is as large as a jump point. */
    private static final float SMALLEST = 45f, LARGEST = 150f;
    /** Radius of our part of a jump point and of a gate, in theirs. */
    private static final float POINT = 0.93f, GATE = 0.6f;
    /** Ships are drawn in from no farther than this. Jump points at stars are huge. */
    private static final float PULL = 120f;
    /** No fleet flies as far as this between two frames. */
    private static final float LEAP = 100f;

    final JumpFx fx = new JumpFx();
    private final Map<CampaignFleetAPI, Jump> jumps = new HashMap<>();
    private LocationAPI location;

    /** One end of the jump of a fleet. */
    private static final class Jump {
        final boolean arrives;
        /** Null while the fleet still flies to the jump point. */
        JumpFx.Place place;
        /** The jump point or gate, null in open space. */
        SectorEntityToken entity;
        float radius;
        /** Where the fleet was in the last frame. */
        float x, y;
        boolean seen;

        Jump(boolean arrives) {
            this.arrives = arrives;
        }
    }

    /** @param seconds since the last call, 0 while paused */
    void read(LocationAPI now, ViewportAPI view, float seconds) {
        if (now != location) {
            clear();
            location = now;
        }
        jumps.values().forEach(jump -> jump.seen = false);
        fx.begin(seconds);
        for (CampaignFleetAPI fleet : now.getFleets()) {
            boolean jumping = fleet.isInHyperspaceTransition();
            float level = jumping ? 0f : windUp(fleet);
            if (jumping || level > 0f) {
                float light = fleet.isHidden() ? 0f : fleet.getSensorFaderBrightness() * fleet.getSensorContactFaderBrightness();
                if (light > 0f && view.isNearViewport(fleet.getLocation(), NEAR)) { // never show where an unseen fleet is
                    follow(fleet, jumping, level, light, seconds);
                }
            }
        }
        fx.finish();
        jumps.values().removeIf(jump -> !jump.seen);
    }

    /** From 0 to 1 while a transverse jump winds up. */
    private static float windUp(CampaignFleetAPI fleet) {
        AbilityPlugin ability = fleet.getAbility(Abilities.TRANSVERSE_JUMP);
        return ability != null && ability.isInProgress() ? ability.getLevel() : 0f;
    }

    private void follow(CampaignFleetAPI fleet, boolean jumping, float level, float light, float seconds) {
        JumpDestination aim = jumping ? ((CampaignFleet) fleet).getJumpDestination() : null;
        SectorEntityToken to = aim == null ? null : aim.getDestination();
        boolean here = to != null && to.getContainingLocation() == location;
        int present = 0, all = 0;
        boolean shaking = false;
        float reach = 0f;
        for (FleetMemberViewAPI view : fleet.getViews()) {
            if (view instanceof CampaignFleetMemberView ship && !view.getMember().isFighterWing()) {
                all++;
                present += ship.getExtraAlphaMult() > 0f ? 1 : 0;
                shaking |= view.isJittering();
                Vector2f at = ship.getAbsoluteLocation();
                reach = Math.max(reach, (float) Math.hypot(at.x - fleet.getLocation().x, at.y - fleet.getLocation().y));
            }
        }
        Jump jump = jumps.get(fleet);
        if (jump == null) {
            jump = new Jump(here && (shaking || present < all));
            jumps.put(fleet, jump);
        } else if (here && !jump.arrives && Math.hypot(fleet.getLocation().x - jump.x, fleet.getLocation().y - jump.y) > LEAP) {
            jump = new Jump(true); // it jumps within one system, and there may be no frame without ships in between
            jumps.put(fleet, jump);
        }
        jump.seen = true;
        jump.x = fleet.getLocation().x;
        jump.y = fleet.getLocation().y;
        if (jump.place == null) {
            if (jumping && !jump.arrives && !shaking) {
                return; // it still flies to the jump point
            }
            choose(jump, level > 0f ? null : jump.arrives ? to : nearest(fleet));
        }

        Vector2f middle = jump.entity == null ? fleet.getLocation() : jump.entity.getLocation();
        if (jump.entity == null) {
            float wanted = Math.max(SMALLEST, Math.min(LARGEST, (reach + 25f) / 0.8f));
            jump.radius = jump.radius == 0f ? wanted : jump.radius + (wanted - jump.radius) * Math.min(1f, 3f * seconds);
        }
        fx.opening(jump, jump.place, middle.x, middle.y, jump.radius, jumping ? 1f : JumpFx.WOUND_UP * level, light);
        if (jumping) {
            for (FleetMemberViewAPI view : fleet.getViews()) {
                if (view instanceof CampaignFleetMemberView ship && !view.getMember().isFighterWing()) {
                    JumpFx.Ship s = fx.ship(view, !jump.arrives, view.isJittering(), ship.getExtraAlphaMult() > 0f);
                    if (s != null) {
                        fill(s, fleet, ship, middle, light);
                    }
                }
            }
        }
    }

    private static void fill(JumpFx.Ship s, CampaignFleetAPI fleet, CampaignFleetMemberView view, Vector2f middle, float light) {
        Vector2f at = view.getAbsoluteLocation();
        if (s.half == 0f) {
            ShipHullSpecAPI hull = ((FleetMemberViewAPI) view).getMember().getHullSpec();
            SpriteAPI sprite = Global.getSettings().getSprite(hull.getSpriteName());
            s.half = Math.max(1f, 0.5f * sprite.getHeight() * view.getScaleMult());
            s.wide = Math.max(1f, 0.5f * sprite.getWidth() * view.getScaleMult());
            Color colour = hull.getHyperspaceJitterColor();
            s.red = colour.getRed() / 255f;
            s.green = colour.getGreen() / 255f;
            s.blue = colour.getBlue() / 255f;
        }
        s.x = at.x;
        s.y = at.y;
        s.heading = fleet.getFacing();
        s.light = light;
        float far = (float) Math.hypot(middle.x - at.x, middle.y - at.y), part = far > PULL ? PULL / far : 1f;
        s.toX = at.x + part * (middle.x - at.x);
        s.toY = at.y + part * (middle.y - at.y);
    }

    private static void choose(Jump jump, SectorEntityToken at) {
        if (at instanceof JumpPointAPI) {
            jump.place = JumpFx.Place.POINT;
            jump.radius = POINT * at.getRadius();
        } else if (at != null && at.hasTag(Tags.GATE)) {
            jump.place = JumpFx.Place.GATE;
            jump.radius = GATE * at.getRadius();
        } else {
            jump.place = JumpFx.Place.SPACE;
            return;
        }
        jump.entity = at;
    }

    /** The jump point or gate the fleet is at. The game lets ships leave from half of its radius plus that of the fleet on. */
    private SectorEntityToken nearest(CampaignFleetAPI fleet) {
        SectorEntityToken best = null;
        float room = 50f;
        for (SectorEntityToken point : location.getJumpPoints()) {
            float off = off(fleet, point);
            if (off < room) {
                room = off;
                best = point;
            }
        }
        for (SectorEntityToken gate : location.getEntitiesWithTag(Tags.GATE)) {
            float off = off(fleet, gate);
            if (off < room) {
                room = off;
                best = gate;
            }
        }
        return best;
    }

    private static float off(CampaignFleetAPI fleet, SectorEntityToken at) {
        return (float) Math.hypot(fleet.getLocation().x - at.getLocation().x, fleet.getLocation().y - at.getLocation().y) - 0.5f * at.getRadius() - fleet.getRadius();
    }

    void clear() {
        fx.clear();
        jumps.clear();
        location = null;
    }
}
