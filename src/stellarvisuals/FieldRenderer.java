package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.terrain.FlareManager.Flare;
import com.fs.starfarer.api.impl.campaign.terrain.MagneticFieldTerrainPlugin;
import com.fs.starfarer.api.impl.campaign.terrain.MagneticFieldTerrainPlugin.MagneticFieldParams;
import org.lwjgl.util.vector.Vector2f;

/** Draws the magnetic fields of planets and stars. Where they are, their colours and their storms stay the game's and are only read. */
public class FieldRenderer extends StripRenderer<MagneticFieldTerrainPlugin> {

    private static final String NAME = "Magnetic fields";

    private static final LazyShader<FieldRing> RING = new LazyShader<>(() -> load(NAME, "svfx_field.vert", "svfx_field.frag"), FieldRing::new);

    /** A field that begins farther out than so many radii of its planet has no loops, but is a belt. */
    private static final float FAR = 3f;
    /** Fleets push the lines aside with full strength from this speed on, in units per second. */
    private static final float FAST = 150f;

    FieldRenderer() {
        super(NAME, "svfx_fieldStrength");
    }

    @Override
    void choose(LocationAPI location, ViewportAPI viewport) {
        for (MagneticFieldTerrainPlugin field : fields(location)) {
            SpriteAPI strip = field.getAuroraTexture();
            if (strip != null && RING.get() != null) {
                float end = Math.max(field.getAuroraOuterRadius(), field.getAuroraInnerRadius() + 10f);
                replace(field, strip, viewport.isNearViewport(field.getAuroraCenterLoc(), end));
            }
        }
    }

    /** @return all fields there that are the game's own kind and have a body in the middle */
    static List<MagneticFieldTerrainPlugin> fields(LocationAPI location) {
        List<MagneticFieldTerrainPlugin> fields = new ArrayList<>();
        for (CampaignTerrainAPI terrain : location.getTerrainCopy()) {
            // Only exactly this class: others that build on it look different on purpose
            if (terrain.getPlugin() != null && terrain.getPlugin().getClass() == MagneticFieldTerrainPlugin.class) {
                MagneticFieldTerrainPlugin field = (MagneticFieldTerrainPlugin) terrain.getPlugin();
                MagneticFieldParams params = field.getParams();
                if (params != null && params.relatedEntity != null && params.baseColor != null) {
                    fields.add(field);
                }
            }
        }
        return fields;
    }

    @Override
    void draw(MagneticFieldTerrainPlugin field, ViewportAPI viewport) {
        SectorEntityToken body = field.getParams().relatedEntity;
        Vector2f center = field.getAuroraCenterLoc();
        // A few fields lie around a planet like the belts around stars, far away from it
        boolean near = body instanceof PlanetAPI world && !world.isStar() && field.getAuroraInnerRadius() < FAR * world.getRadius();
        PlanetAPI planet = near ? (PlanetAPI) body : null;
        List<FieldRing.Wake> wakes = wakes(body.getContainingLocation(), center, field.getAuroraOuterRadius());
        RING.get().draw(center.x, center.y, body.getRadius(), field.getAuroraInnerRadius(), field.getAuroraOuterRadius(), field.getParams().baseColor,
                PolarRenderer.colors(field), storm(field), wakes, near ? PlanetAxis.of(planet) : null, near ? PlanetAxis.sun(planet) : null,
                near && GiantLooks.isIce(planet), StarLooks.seed(body.getId()), time, viewport.getViewMult(), viewport.getAlphaMult() * strength);
    }

    /** Only from what the player sees at this moment. Nothing is remembered, or it would show where a fleet has gone into hiding. */
    private static List<FieldRing.Wake> wakes(LocationAPI location, Vector2f center, float outer) {
        List<FieldRing.Wake> wakes = new ArrayList<>();
        if (location == null) {
            return wakes;
        }
        for (CampaignFleetAPI fleet : location.getFleets()) {
            Vector2f at = fleet.getLocation(), velocity = fleet.getVelocity();
            if (Math.hypot(at.x - center.x, at.y - center.y) > outer + 200f) {
                continue;
            }
            float shown = FleetShips.seen(fleet, 1f) * Math.min(1f, (float) Math.hypot(velocity.x, velocity.y) / FAST);
            if (shown > 0.01f) {
                wakes.add(new FieldRing.Wake(at.x, at.y, Math.min(1f, shown)));
            }
        }
        wakes.sort(Comparator.comparingDouble(wake -> -wake.shown()));
        return wakes;
    }

    /** @return null if there is none at the moment */
    static FieldRing.Storm storm(MagneticFieldTerrainPlugin field) {
        Flare flare = active(field.getFlareManager());
        List<Color> colors = flare == null ? null : flare.colors;
        return colors == null || colors.isEmpty() ? null : new FieldRing.Storm(flare.direction, flare.arc, flare.fader.getBrightness(), flare.fader.isFadingOut(), colors);
    }
}
