package stellarvisuals;

import java.util.function.Supplier;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import lunalib.lunaUtil.campaign.LunaCampaignRenderer;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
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
        // The order counts: the game calls them one after the other
        add(StarRenderer.class, StarRenderer::new);
        StarRenderer stars = (StarRenderer) LunaCampaignRenderer.getRendererOfClass(StarRenderer.class);
        // After the stars, whose surface lies on the same layer. Before the asteroids, which ask it how dark it is, and before the auroras
        add(ShadowRenderer.class, () -> new ShadowRenderer(stars.ringLight));
        ShadowRenderer shadows = (ShadowRenderer) LunaCampaignRenderer.getRendererOfClass(ShadowRenderer.class);
        add(CampaignAsteroidRenderer.class, () -> new CampaignAsteroidRenderer(stars.ringLight, shadows));
        add(CometRenderer.class, CometRenderer::new); // after the stars: the sky that black holes bend must be without it
        add(StormRenderer.class, StormRenderer::new);
        add(JumpRenderer.class, JumpRenderer::new);
        if (!Global.getSector().getListenerManager().hasListenerOfClass(JumpScreen.class)) {
            Global.getSector().getListenerManager().addListener(new JumpScreen(), true); // true: not saved
        }
        add(FieldRenderer.class, FieldRenderer::new);
        add(FlareRenderer.class, FlareRenderer::new);
        tryToAdd(GiantPainter.class, () -> {
            GiantPainter painter = new GiantPainter();
            painter.start();
            return painter;
        }, "Giants keep the look of their type, the game's classes for planets have changed");
        tryToAdd(StarPainter.class, () -> {
            StarPainter painter = new StarPainter();
            painter.start();
            return painter;
        }, "Stars keep the surface of their type, the game's classes for planets have changed");
        tryToAdd(CityPainter.class, () -> new CityPainter(), "Colonies keep the game's own lights, the game's classes for planets have changed");
        // After the painters: it looks at the values they gave the planets
        add(PolarRenderer.class, PolarRenderer::new);
        // Last: it puts the planets back after everybody else has seen how they were drawn
        tryToAdd(TidalRenderer.class, () -> new TidalRenderer(), "Aka Mainyu and Eventide turn as in the game, whose classes for planets have changed");
        tryToAdd(CampaignTrailRenderer.class, () -> new CampaignTrailRenderer(), "Fleets keep the game's own trails, whose classes have changed");
        add(ShadowRenderer.Before.class, () -> new ShadowRenderer.Before(shadows)); // last: all that lies below the rings has to be there
    }

    /** Transient ones are never saved. */
    private static void add(Class<?> type, Supplier<LunaCampaignRenderingPlugin> renderer) {
        if (!LunaCampaignRenderer.hasRendererOfClass(type)) {
            LunaCampaignRenderer.addTransientRenderer(renderer.get());
        }
    }

    /**
     * For renderers that use game classes outside the API.
     * @param renderer a lambda, never a method reference: what is in it only gets loaded in here, where a changed class does no harm
     */
    private static void tryToAdd(Class<?> type, Supplier<LunaCampaignRenderingPlugin> renderer, String otherwise) {
        try {
            add(type, renderer);
        } catch (LinkageError e) {
            LOG.error(otherwise, e);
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
