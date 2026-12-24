package stellarvisuals;

import java.util.EnumSet;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import lunalib.lunaSettings.LunaSettings;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;

/** Draws the trails of fleets on the campaign map instead of the game. FleetTrails reads and hides the game's own. */
public class CampaignTrailRenderer implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(CampaignTrailRenderer.class);

    /** The layers before, of and after the fleets. */
    private static final CampaignEngineLayers BEFORE = CampaignEngineLayers.TERRAIN_SLIPSTREAM;
    private static final CampaignEngineLayers FLEETS = CampaignEngineLayers.FLEETS;
    private static final CampaignEngineLayers AFTER = CampaignEngineLayers.TERRAIN_8;

    /** The noise in the trails repeats after this many seconds. See svfx_trail.vert. */
    private static final float PERIOD = 100f;

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BEFORE, FLEETS, AFTER);
    private final FleetTrails trails = new FleetTrails();
    private final TrailBatch batch = new TrailBatch();
    private float time = 0f;
    private boolean broken = false;

    @Override
    public boolean isExpired() {
        return false;
    }

    @Override
    public void advance(float amount) {
        time = (time + amount) % PERIOD;
    }

    @Override
    public EnumSet<CampaignEngineLayers> getActiveLayers() {
        return layers;
    }

    @Override
    public void render(CampaignEngineLayers layer, ViewportAPI viewport) {
        try {
            LocationAPI location = Global.getSector().getCurrentLocation();
            if (layer == AFTER) {
                trails.restore();
            } else if (layer == BEFORE) {
                trails.restore(); // should never be necessary here
                // The settings are read every frame so changes in the settings menu show immediately.
                if (broken || location == null || FlameShader.TRAIL.program() == 0
                        || Boolean.FALSE.equals(LunaSettings.getBoolean(StellarVisualsPlugin.MOD_ID, "svfx_campaignTrails"))) {
                    return;
                }
                trails.hide(location, viewport);
                if (!location.isHyperspace()) {
                    draw(viewport); // below all ships
                }
            } else if (location != null && location.isHyperspace()) {
                draw(viewport); // slipstreams would cover them in the layer before
            }
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            restore();
            LOG.error("Fleets have the game's own trails until a game is loaded again", e);
        }
    }

    private void draw(ViewportAPI viewport) {
        if (trails.isEmpty()) {
            return;
        }
        Double strength = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, "svfx_engineStrength");
        batch.begin(FlameShader.TRAIL.program(), FlameShader.noise(), time);
        try {
            trails.draw(batch, viewport.getViewMult(), strength == null ? 1f : strength.floatValue());
        } finally {
            batch.end();
        }
    }

    /** The colours of trails are part of the save. */
    void restore() {
        trails.restore();
    }
}
