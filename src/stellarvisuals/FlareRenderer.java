package stellarvisuals;

import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.terrain.FlareManager.Flare;
import com.fs.starfarer.api.impl.campaign.terrain.RangeBlockerUtil;
import com.fs.starfarer.api.impl.campaign.terrain.StarCoronaAkaMainyuTerrainPlugin;
import com.fs.starfarer.api.impl.campaign.terrain.StarCoronaTerrainPlugin;
import com.fs.starfarer.api.util.Misc;
import org.lwjgl.util.vector.Vector2f;

/**
 * Draws solar flares and the wide, faint coronas of normal stars, a smooth haze in place of the rays that the game draws around neutron stars, and
 * the ion storms of hot gas giants like Aka Mainyu.
 * Where they are, when flares come and what they do to fleets stays the game's and is only read. The bright corona close to the star is drawn by
 * StarRenderer.
 */
public class FlareRenderer extends StripRenderer<StarCoronaTerrainPlugin> {

    private static final String NAME = "Coronas and solar flares";

    private static final LazyShader<FlareRing> RING = new LazyShader<>(() -> load(NAME, "svfx_flare.vert", "svfx_flare.frag"), FlareRing::new);
    private static final LazyShader<StarShader> HAZE = new LazyShader<>(() -> load("Neutron stars", "svfx_star.vert", "svfx_haze.frag"), StarShader::new);
    private static final LazyShader<FlareRing> ION = new LazyShader<>(() -> load("Ion storms", "svfx_flare.vert", "svfx_ion.frag"), FlareRing::new);
    private static final LazyShader<FlareRing> TAIL = new LazyShader<>(() -> load("Tails of ion storms", "svfx_flare.vert", "svfx_tail.frag"), FlareRing::new);

    FlareRenderer() {
        super(NAME, "svfx_flareStrength");
    }

    @Override
    void choose(LocationAPI location, ViewportAPI viewport) {
        for (CampaignTerrainAPI terrain : location.getTerrainCopy()) {
            if (terrain.getPlugin() != null && terrain.getPlugin().getClass() == StarCoronaAkaMainyuTerrainPlugin.class) {
                chooseStorm((StarCoronaAkaMainyuTerrainPlugin) terrain.getPlugin(), viewport);
                continue;
            }
            // Only exactly this class: black holes, pulsars and other mods build on it and look different on purpose
            if (terrain.getPlugin() == null || terrain.getPlugin().getClass() != StarCoronaTerrainPlugin.class) {
                continue;
            }
            StarCoronaTerrainPlugin corona = (StarCoronaTerrainPlugin) terrain.getPlugin();
            SpriteAPI strip = corona.getAuroraTexture();
            if (strip == null || corona.getParams() == null || !(corona.getParams().relatedEntity instanceof PlanetAPI star)) {
                continue;
            }
            if (StarLooks.isNeutron(star)) {
                // The game's have no flares. Ours couldn't show any, and they harm fleets
                if (corona.getParams().flareProbability <= 0f && HAZE.get() != null) {
                    replace(corona, strip, viewport.isNearViewport(corona.getAuroraCenterLoc(), corona.getAuroraOuterRadius()));
                }
                continue;
            }
            // Stars of other mods have the same class
            if (!StarLooks.isNormal(star) || RING.get() == null) {
                continue;
            }
            Flare flare = active(corona.getFlareManager());
            float reach = flare == null ? corona.getAuroraOuterRadius() : reach(corona, flare);
            replace(corona, strip, viewport.isNearViewport(corona.getAuroraCenterLoc(),
                    FlareRing.radius(star.getRadius(), corona.getAuroraOuterRadius(), reach)));
        }
    }

    /** The storm of a planet, blown out towards its star. The game's have no flares, ours couldn't show any. */
    private void chooseStorm(StarCoronaAkaMainyuTerrainPlugin storm, ViewportAPI viewport) {
        SpriteAPI strip = storm.getAuroraTexture();
        if (strip == null || storm.getParams() == null || !(storm.getParams().relatedEntity instanceof PlanetAPI planet) || storm.getParams().flareProbability > 0f
                || planet.getLightSource() == null || planet.getSpec().getAtmosphereColor() == null || ION.get() == null) {
            return;
        }
        float end = storm.getAuroraOuterRadius();
        replace(storm, strip, viewport.isNearViewport(storm.getAuroraCenterLoc(), FlareRing.stormRadius(planet.getRadius(), end)));
    }

    /** How far from the star a flare shows. It damages as far as computeRadiusWithFlare of the game says, from its first moment on. */
    private static float reach(StarCoronaTerrainPlugin corona, Flare flare) {
        float inner = corona.getAuroraInnerRadius(), outer = corona.getAuroraOuterRadius();
        return FlareRing.shown(outer, inner + (outer - inner) * flare.extraLengthMult + flare.extraLengthFlat);
    }

    /** @return the shadows of planets, or null if there are none */
    private static RangeBlockerUtil planets(StarCoronaTerrainPlugin corona) {
        RangeBlockerUtil planets = corona.getAuroraBlocker();
        return planets != null && planets.wasEverUpdated() && planets.isAnythingShortened() ? planets : null;
    }

    @Override
    void draw(StarCoronaTerrainPlugin corona, ViewportAPI viewport) {
        PlanetAPI star = (PlanetAPI) corona.getParams().relatedEntity;
        RangeBlockerUtil planets = planets(corona);
        FlareRing.Shadows shadows = planets == null ? null : planets::getCurrMaxAt;
        if (corona instanceof StarCoronaAkaMainyuTerrainPlugin) {
            SectorEntityToken light = star.getLightSource();
            if (light != null) {
                Vector2f middle = corona.getAuroraCenterLoc();
                float direction = Misc.getAngleInDegrees(star.getLocation(), light.getLocation()), seed = StarLooks.seed(star.getId()), alpha = viewport.getAlphaMult() * strength;
                if (TAIL.get() != null) { // it does no harm, so the storm is fine without it
                    TAIL.get().drawTail(middle.x, middle.y, star.getRadius(), corona.getAuroraOuterRadius(), star.getSpec().getAtmosphereColor(), direction, seed, time, alpha);
                }
                ION.get().drawStorm(middle.x, middle.y, star.getRadius(), corona.getAuroraOuterRadius(), star.getSpec().getAtmosphereColor(), direction,
                        StarCoronaAkaMainyuTerrainPlugin.ARC, shadows, seed, time, viewport.getViewMult(), alpha);
            }
            return;
        }
        if (StarLooks.isNeutron(star)) {
            Vector2f middle = corona.getAuroraCenterLoc();
            HAZE.get().draw(middle.x, middle.y, star.getRadius(), corona.getAuroraOuterRadius() / star.getRadius(), false, false, star.getSpec().getCoronaColor(),
                    0f, 0, viewport.getAlphaMult() * strength);
            return;
        }
        Flare flare = active(corona.getFlareManager());
        FlareRing.Flare gas = flare == null ? null : new FlareRing.Flare(flare.direction, flare.arc, flare.fader.getBrightness(),
                flare.fader.isFadingOut(), reach(corona, flare), flare.colors == null || flare.colors.isEmpty() ? star.getSpec().getCoronaColor() : flare.colors.get(0));
        Vector2f center = corona.getAuroraCenterLoc();
        RING.get().draw(center.x, center.y, star.getRadius(), corona.getAuroraOuterRadius(), star.getSpec().getCoronaColor(), gas,
                shadows, StarLooks.seed(star.getId()), time, viewport.getViewMult(),
                viewport.getAlphaMult() * strength);
    }
}
