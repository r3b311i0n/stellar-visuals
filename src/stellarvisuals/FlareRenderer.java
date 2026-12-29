package stellarvisuals;

import com.fs.starfarer.api.campaign.CampaignEngineLayers;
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
 * Draws solar flares and the wide, faint coronas of normal stars, and a smooth haze in place of the rays that the game draws around neutron stars.
 * Where they are, when flares come and what they do to fleets stays the game's and is only read. The bright corona close to the star is drawn by
 * StarRenderer.
 */
public class FlareRenderer extends StripRenderer<StarCoronaTerrainPlugin> {

    private static final String NAME = "Coronas and solar flares";

    private static final LazyShader<FlareRing> RING = new LazyShader<>(() -> load(NAME, "svfx_flare.vert", "svfx_flare.frag"), FlareRing::new);
    private static final LazyShader<StarShader> HAZE = new LazyShader<>(() -> load("Neutron stars", "svfx_star.vert", "svfx_haze.frag"), StarShader::new);

    private boolean drawn = true;

    FlareRenderer() {
        super(NAME, "svfx_flareStrength");
    }

    /**
     * While the player speeds up the campaign, this comes several times per frame. The gas streams at its usual speed then, or it would flicker close up.
     * How old a flare is comes from the game and does speed up.
     */
    @Override
    public void advance(float amount) {
        if (drawn) {
            super.advance(amount);
            drawn = false;
        }
    }

    @Override
    public void render(CampaignEngineLayers layer, ViewportAPI viewport) {
        drawn = true;
        super.render(layer, viewport);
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
        if (StarLooks.isNeutron(star)) {
            Vector2f middle = corona.getAuroraCenterLoc();
            HAZE.get().draw(middle.x, middle.y, star.getRadius(), corona.getAuroraOuterRadius() / star.getRadius(), false, star.getSpec().getCoronaColor(),
                    0f, 0, viewport.getAlphaMult() * strength);
            return;
        }
        Flare flare = active(corona.getFlareManager());
        FlareRing.Flare gas = flare == null ? null : new FlareRing.Flare(flare.direction, flare.arc, flare.fader.getBrightness(),
                flare.fader.isFadingOut(), reach(corona, flare), flare.colors == null || flare.colors.isEmpty() ? star.getSpec().getCoronaColor() : flare.colors.get(0));
        RangeBlockerUtil planets = planets(corona);
        Vector2f center = corona.getAuroraCenterLoc();
        RING.get().draw(center.x, center.y, star.getRadius(), corona.getAuroraOuterRadius(), star.getSpec().getCoronaColor(), gas,
                planets == null ? null : planets::getCurrMaxAt, StarLooks.seed(star.getId()), time, viewport.getViewMult(),
                viewport.getAlphaMult() * strength);
    }
}
