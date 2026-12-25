package stellarvisuals;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import lunalib.lunaUtil.campaign.LunaCampaignRenderer;
import org.apache.log4j.Logger;

public class StellarVisualsPlugin extends BaseModPlugin {

    public static final String MOD_ID = "stellar_visuals";

    private static final Logger LOG = Global.getLogger(StellarVisualsPlugin.class);

    @Override
    public void onApplicationLoad() {
        LOG.info("Stellar Visuals " + Global.getSettings().getModManager().getModSpec(MOD_ID).getVersion() + " loaded");

        // The values that won after all mods merged. A star type whose texture isn't svfx_* was overridden by another mod.
        for (PlanetSpecAPI spec : Global.getSettings().getAllPlanetSpecs()) {
            if (spec.isStar() && !spec.isNebulaCenter()) {
                LOG.info(spec.getPlanetType() + ": texture=" + spec.getTexture()
                        + " corona=" + spec.getCoronaColor() + " alpha=" + spec.getCoronaColor().getAlpha()
                        + " size=" + spec.getCoronaSize());
            }
        }

        RockArt.registerWithGraphicsLib();
        CloudSheets.loadWithMipmaps();
    }

    @Override
    public void onGameLoad(boolean newGame) {
        StarRenderer stars = (StarRenderer) LunaCampaignRenderer.getRendererOfClass(StarRenderer.class);
        if (stars == null) {
            stars = new StarRenderer();
            LunaCampaignRenderer.addTransientRenderer(stars);
        }
        if (!LunaCampaignRenderer.hasRendererOfClass(CampaignAsteroidRenderer.class)) {
            LunaCampaignRenderer.addTransientRenderer(new CampaignAsteroidRenderer(stars));
        }
        if (!LunaCampaignRenderer.hasRendererOfClass(StormRenderer.class)) {
            LunaCampaignRenderer.addTransientRenderer(new StormRenderer());
        }
        try {
            if (!LunaCampaignRenderer.hasRendererOfClass(CampaignTrailRenderer.class)) {
                LunaCampaignRenderer.addTransientRenderer(new CampaignTrailRenderer());
            }
        } catch (LinkageError e) {
            LOG.error("Fleets keep the game's own trails, whose classes have changed", e);
        }
    }

    @Override
    public void beforeGameSave() {
        // Only a safety net: the trails have their own colour back at the end of every frame, and the game never saves while drawing
        if (LunaCampaignRenderer.getRendererOfClass(CampaignTrailRenderer.class) instanceof CampaignTrailRenderer trails) {
            trails.restore();
        }
    }
}
