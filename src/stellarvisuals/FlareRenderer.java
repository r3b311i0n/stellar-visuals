package stellarvisuals;

import java.util.ArrayList;
import java.util.List;

import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.terrain.FlareManager.Flare;
import com.fs.starfarer.api.impl.campaign.terrain.RangeBlockerUtil;
import com.fs.starfarer.api.impl.campaign.terrain.StarCoronaTerrainPlugin;
import org.lwjgl.util.vector.Vector2f;

/**
 * Draws solar flares and the wide, faint coronas of normal stars. Where they are, when flares come and what they do to fleets stays the game's and
 * is only read. The bright corona close to the star is drawn by StarRenderer.
 */
public class FlareRenderer extends StripRenderer {

    private static final String NAME = "Coronas and solar flares";

    // Static: the plugin makes a new renderer on every game load, but shaders only need compiling once
    private static FlareRing ring;
    private static boolean loadAttempted = false;

    /** The coronas that are ours in this frame. */
    private final List<StarCoronaTerrainPlugin> coronas = new ArrayList<>();

    FlareRenderer() {
        super(NAME, "svfx_flareStrength");
    }

    @Override
    void clear() {
        coronas.clear();
    }

    @Override
    void choose(LocationAPI location, ViewportAPI viewport) {
        for (CampaignTerrainAPI terrain : location.getTerrainCopy()) {
            // Only exactly this class: black holes, pulsars and other mods build on it and look different on purpose
            if (terrain.getPlugin() == null || terrain.getPlugin().getClass() != StarCoronaTerrainPlugin.class) {
                continue;
            }
            StarCoronaTerrainPlugin corona = (StarCoronaTerrainPlugin) terrain.getPlugin();
            SpriteAPI strip = corona.getAuroraTexture();
            // Stars of other mods have the same class
            if (strip == null || corona.getParams() == null || !(corona.getParams().relatedEntity instanceof PlanetAPI star) || !StarLooks.isNormal(star)
                    || !load()) {
                continue;
            }
            Flare flare = flare(corona);
            float reach = flare == null ? corona.getAuroraOuterRadius() : reach(corona, flare);
            if (viewport.isNearViewport(corona.getAuroraCenterLoc(), FlareRing.radius(star.getRadius(), corona.getAuroraOuterRadius(), reach))) {
                coronas.add(corona);
            }
            hide(strip);
        }
    }

    /** @return null if there is none at the moment */
    private static Flare flare(StarCoronaTerrainPlugin corona) {
        Flare flare = corona.getFlareManager() == null ? null : corona.getFlareManager().getActiveFlare();
        return flare == null || flare.fader == null || flare.arc <= 0f ? null : flare;
    }

    /** How far from the star a flare damages, from its first moment on. The same as computeRadiusWithFlare and containsPoint of the game. */
    private static float reach(StarCoronaTerrainPlugin corona, Flare flare) {
        float inner = corona.getAuroraInnerRadius();
        float reach = inner + (corona.getAuroraOuterRadius() - inner) * flare.extraLengthMult + flare.extraLengthFlat;
        RangeBlockerUtil planets = planets(corona);
        return planets == null ? reach : Math.min(reach, planets.getMaxRange());
    }

    /** @return the shadows of planets, or null if there are none. If there are any, the game also cuts off the longest flares everywhere else */
    private static RangeBlockerUtil planets(StarCoronaTerrainPlugin corona) {
        RangeBlockerUtil planets = corona.getAuroraBlocker();
        return planets != null && planets.wasEverUpdated() && planets.isAnythingShortened() ? planets : null;
    }

    @Override
    void draw(ViewportAPI viewport) {
        for (StarCoronaTerrainPlugin corona : coronas) {
            PlanetAPI star = (PlanetAPI) corona.getParams().relatedEntity;
            Flare flare = flare(corona);
            FlareRing.Flare drawn = flare == null ? null : new FlareRing.Flare(flare.direction, flare.arc, flare.fader.getBrightness(), reach(corona, flare),
                    flare.colors == null || flare.colors.isEmpty() ? star.getSpec().getCoronaColor() : flare.colors.get(0));
            RangeBlockerUtil planets = planets(corona);
            Vector2f center = corona.getAuroraCenterLoc();
            ring.draw(center.x, center.y, star.getRadius(), corona.getAuroraOuterRadius(), star.getSpec().getCoronaColor(), drawn,
                    planets == null ? null : planets::getCurrMaxAt, StarLooks.seed(star.getId()), time, viewport.getViewMult(),
                    viewport.getAlphaMult() * strength);
        }
    }

    /** Loads the shader on first use. */
    private static boolean load() {
        if (!loadAttempted) {
            loadAttempted = true;
            int program = load(NAME, "svfx_flare.vert", "svfx_flare.frag");
            ring = program == 0 ? null : new FlareRing(program);
        }
        return ring != null;
    }
}
