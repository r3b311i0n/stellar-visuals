package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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
import org.lazywizard.lazylib.MathUtils;
import org.lwjgl.util.vector.Vector2f;

/**
 * Tells JumpFx which fleets jump. All jumps, those of other mods too, run through the same script of the game (CampaignEngine.doHyperspaceTransition).
 * It waits until ships have stopped shaking and hides them itself, so this only reads: never call setJitter, endJitter or setExtraAlphaMult.
 */
final class JumpWatch {

    /** Units outside the view. */
    private static final float NEAR = 500f;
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
        /**
         * The highest level of the transverse jump so far. The ability stays at 1 for only 0.01 s. If no frame falls into that time, the game
         * lets the level sink to 0 for a second and jumps only then, and the opening has to wait for the ships.
         */
        float wound;
        /** Where the fleet was in the last frame. */
        final Vector2f last = new Vector2f();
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
                float light = FleetShips.seen(fleet, 1f);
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
        boolean shaking = false, missing = false;
        float reach = 0f;
        for (FleetMemberViewAPI view : fleet.getViews()) {
            if (view instanceof CampaignFleetMemberView ship && !view.getMember().isFighterWing()) {
                missing |= !(ship.getExtraAlphaMult() > 0f);
                shaking |= view.isJittering();
                reach = Math.max(reach, MathUtils.getDistance(ship.getAbsoluteLocation(), fleet.getLocation()));
            }
        }
        Jump jump = jumps.get(fleet);
        if (jump == null) {
            jump = new Jump(here && (shaking || missing));
            jumps.put(fleet, jump);
            // The game draws a layer in the order in which things came to the place. Fleets that were there before LunaLib's renderer would
            // already be in our copy without ships. This only puts the fleet last in that order, which isn't saved. Jumping does the same
            location.renderingLayersUpdated(fleet);
        } else if (here && !jump.arrives && MathUtils.getDistance(fleet.getLocation(), jump.last) > LEAP) {
            jump = new Jump(true); // it jumps within one system, and there may be no frame without ships in between
            jumps.put(fleet, jump);
        }
        jump.seen = true;
        jump.last.set(fleet.getLocation());
        jump.wound = Math.max(jump.wound, level);
        if (jump.place == null) {
            if (jumping && !jump.arrives && !shaking) {
                return; // it still flies to the jump point
            }
            choose(jump, level > 0f ? null : jump.arrives ? to : nearest(fleet));
        }

        Vector2f middle = jump.entity == null ? fleet.getLocation() : jump.entity.getLocation();
        if (jump.entity == null) {
            float wanted = JumpFx.radius(JumpFx.Place.SPACE, reach);
            jump.radius = jump.radius == 0f ? wanted : jump.radius + (wanted - jump.radius) * Math.min(1f, 3f * seconds);
        }
        fx.opening(jump, jump.place, middle.x, middle.y, jump.radius, jumping ? 1f : JumpFx.WOUND_UP * jump.wound, light);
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
        float far = MathUtils.getDistance(at, middle), part = far > PULL ? PULL / far : 1f;
        s.toX = at.x + part * (middle.x - at.x);
        s.toY = at.y + part * (middle.y - at.y);
    }

    private static void choose(Jump jump, SectorEntityToken at) {
        if (at instanceof JumpPointAPI) {
            jump.place = JumpFx.Place.POINT;
        } else if (at != null && at.hasTag(Tags.GATE)) {
            jump.place = JumpFx.Place.GATE;
        } else {
            jump.place = JumpFx.Place.SPACE;
            return;
        }
        jump.entity = at;
        jump.radius = JumpFx.radius(jump.place, at.getRadius());
    }

    /** The jump point or gate the fleet is at. The game lets ships leave from half of its radius plus that of the fleet on. */
    private SectorEntityToken nearest(CampaignFleetAPI fleet) {
        SectorEntityToken best = null;
        float room = 50f;
        List<SectorEntityToken> ways = new ArrayList<>(location.getJumpPoints());
        ways.addAll(location.getEntitiesWithTag(Tags.GATE));
        for (SectorEntityToken way : ways) {
            float off = MathUtils.getDistance(fleet.getLocation(), way.getLocation()) - 0.5f * way.getRadius() - fleet.getRadius();
            if (off < room) {
                room = off;
                best = way;
            }
        }
        return best;
    }

    void clear() {
        fx.clear();
        jumps.clear();
        location = null;
    }
}
