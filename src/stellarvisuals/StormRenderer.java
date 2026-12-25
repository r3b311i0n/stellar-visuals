package stellarvisuals;

import java.util.EnumSet;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.impl.campaign.terrain.HyperspaceTerrainPlugin;
import com.fs.starfarer.api.util.Misc;
import lunalib.lunaSettings.LunaSettings;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;

/** Draws lightning in the storms of hyperspace, see StormBolts for the rules. The storms and their flashes stay the game's, StormWatch only reads them. */
public class StormRenderer implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(StormRenderer.class);

    /** Between the game's flash and the upper clouds, above those clouds, above the fleets. */
    private static final CampaignEngineLayers BELOW = CampaignEngineLayers.TERRAIN_6B;
    private static final CampaignEngineLayers ABOVE = CampaignEngineLayers.TERRAIN_7A;
    private static final CampaignEngineLayers STRUCK = CampaignEngineLayers.TERRAIN_8;

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BELOW, ABOVE, STRUCK);
    private final StormWatch watch = new StormWatch();
    private final BoltBatch batch = new BoltBatch();
    /** Seconds since the last frame. */
    private float seconds = 0f;
    /** How bright the clouds are, times the setting. 0 if there is nothing to draw in this frame. */
    private float light = 0f;
    private boolean broken = false, logged = false;

    @Override
    public boolean isExpired() {
        return false;
    }

    @Override
    public void advance(float amount) {
        seconds += amount; // more than once per frame in fast-forward, never while paused
    }

    @Override
    public EnumSet<CampaignEngineLayers> getActiveLayers() {
        return layers;
    }

    @Override
    public void render(CampaignEngineLayers layer, ViewportAPI viewport) {
        try {
            if (layer == BELOW) {
                light = 0f;
                light = read(viewport);
                seconds = 0f;
            }
            if (light > 0f) {
                draw(layer, viewport);
            }
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            light = 0f;
            watch.clear();
            LOG.error("Hyperspace storms have only the game's own flashes until a game is loaded again", e);
        }
    }

    /** @return how bright the bolts are, 0 if there are none */
    private float read(ViewportAPI viewport) {
        if (broken) {
            return 0f;
        }
        LocationAPI location = Global.getSector().getCurrentLocation();
        // The setting is read every frame so changes in the settings menu show immediately.
        Double setting = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, "svfx_stormBolts");
        float strength = setting == null ? 1f : setting.floatValue();
        HyperspaceTerrainPlugin storms = strength > 0f && location != null && location.isHyperspace() ? Misc.getHyperspaceTerrainPlugin() : null;
        if (storms == null) {
            watch.clear();
            return 0f;
        }
        watch.read(storms, location, viewport, seconds);
        if (watch.bolts.isEmpty()) {
            return 0f;
        }
        if (!logged) {
            logged = true;
            LOG.info("First lightning of a hyperspace storm drawn");
        }
        // The clouds get dark in the abyss, depending on where the player is
        float depth = Global.getSector().getPlayerFleet() == null ? 0f : storms.getAbyssalDepth(Global.getSector().getPlayerFleet());
        return strength * viewport.getAlphaMult() * Math.max(0f, 1f - depth);
    }

    private void draw(CampaignEngineLayers layer, ViewportAPI viewport) {
        batch.begin(viewport.getViewMult(), light);
        try {
            if (layer == BELOW) {
                batch.drawBelow(watch.bolts);
            } else if (layer == ABOVE) {
                batch.drawAbove(watch.bolts);
            } else if (layer == STRUCK) {
                batch.drawStruck(watch.bolts);
            }
        } finally {
            batch.end();
        }
    }
}
