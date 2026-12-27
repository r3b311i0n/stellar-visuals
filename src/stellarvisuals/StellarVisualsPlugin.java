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

        // The values that won after all mods merged. A star or giant whose texture isn't svfx_* was overridden by another mod.
        for (PlanetSpecAPI spec : Global.getSettings().getAllPlanetSpecs()) {
            if (spec.isStar() && !spec.isNebulaCenter()) {
                LOG.info(spec.getPlanetType() + ": texture=" + spec.getTexture()
                        + " corona=" + spec.getCoronaColor() + " alpha=" + spec.getCoronaColor().getAlpha()
                        + " size=" + spec.getCoronaSize());
            } else if (spec.isGasGiant()) {
                LOG.info(spec.getPlanetType() + ": texture=" + spec.getTexture() + " clouds=" + spec.getCloudTexture());
            }
        }

        RockArt.registerWithGraphicsLib();
        CloudSheets.loadWithMipmaps();
        CloudSheets.loadGiants();
        CloudSheets.loadStars();
        CloudSheets.copyAurora();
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
        if (!LunaCampaignRenderer.hasRendererOfClass(JumpRenderer.class)) {
            LunaCampaignRenderer.addTransientRenderer(new JumpRenderer());
        }
        if (!Global.getSector().getListenerManager().hasListenerOfClass(JumpScreen.class)) {
            Global.getSector().getListenerManager().addListener(new JumpScreen(), true); // true: not saved
        }
        if (!LunaCampaignRenderer.hasRendererOfClass(FieldRenderer.class)) {
            LunaCampaignRenderer.addTransientRenderer(new FieldRenderer());
        }
        if (!LunaCampaignRenderer.hasRendererOfClass(FlareRenderer.class)) {
            LunaCampaignRenderer.addTransientRenderer(new FlareRenderer());
        }
        try {
            if (!LunaCampaignRenderer.hasRendererOfClass(GiantPainter.class)) {
                GiantPainter giants = new GiantPainter();
                giants.start();
                LunaCampaignRenderer.addTransientRenderer(giants);
            }
        } catch (LinkageError e) {
            LOG.error("Giants keep the look of their type, the game's classes for planets have changed", e);
        }
        try {
            if (!LunaCampaignRenderer.hasRendererOfClass(StarPainter.class)) {
                StarPainter painter = new StarPainter();
                painter.start();
                LunaCampaignRenderer.addTransientRenderer(painter);
            }
        } catch (LinkageError e) {
            LOG.error("Stars keep the surface of their type, the game's classes for planets have changed", e);
        }
        try {
            if (!LunaCampaignRenderer.hasRendererOfClass(CityPainter.class)) {
                LunaCampaignRenderer.addTransientRenderer(new CityPainter());
            }
        } catch (LinkageError e) {
            LOG.error("Colonies keep the game's own lights, the game's classes for planets have changed", e);
        }
        // After the two painters: it looks at the values they gave the planets
        if (!LunaCampaignRenderer.hasRendererOfClass(PolarRenderer.class)) {
            LunaCampaignRenderer.addTransientRenderer(new PolarRenderer());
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
