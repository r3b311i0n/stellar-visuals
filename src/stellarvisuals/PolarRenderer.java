package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.terrain.MagneticFieldTerrainPlugin;
import lunalib.lunaSettings.LunaSettings;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL33;
import org.lwjgl.util.vector.Vector2f;

/**
 * Draws auroras around the magnetic poles of planets that have a field and air.
 * <p>
 * Three giants have a blurry aurora in the game, as the picture of their night side. GiantPainter gives them a copy of that picture which
 * nothing else uses. Here it becomes transparent while the game draws the planets, but only if ours is drawn over it.
 * So the game's aurora is there wherever ours is not: in battles, in lists, in hyperspace, and whenever something fails.
 */
public class PolarRenderer implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(PolarRenderer.class);

    private static final CampaignEngineLayers BEFORE_PLANETS = CampaignEngineLayers.TERRAIN_2;
    private static final CampaignEngineLayers AFTER_PLANETS = CampaignEngineLayers.TERRAIN_3;

    private record Crown(PlanetAPI planet, PolarLight.Colors colors) {}

    // Static: the plugin makes a new renderer on every game load, but shaders only need compiling once
    private static PolarLight light;
    private static boolean loadAttempted = false;

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BEFORE_PLANETS, AFTER_PLANETS);
    /** The ones to draw in this frame. */
    private final List<Crown> auroras = new ArrayList<>();
    private boolean hidden = false, broken = false;
    private double time = 0;
    private LocationAPI logged;

    @Override
    public boolean isExpired() {
        return false;
    }

    @Override
    public void advance(float amount) {
        time += amount; // more than once per frame in fast-forward, never while paused
    }

    @Override
    public EnumSet<CampaignEngineLayers> getActiveLayers() {
        return layers;
    }

    @Override
    public void render(CampaignEngineLayers layer, ViewportAPI viewport) {
        try {
            // Always comes first, so that the game's aurora is back whatever went wrong before
            show(true);
            if (broken) {
                return;
            }
            if (layer == BEFORE_PLANETS) {
                choose(viewport);
                return;
            }
            for (Crown aurora : auroras) {
                PlanetAPI planet = aurora.planet;
                Vector2f at = planet.getLocation();
                // Each begins somewhere else, or two worlds side by side would show the same folds
                double moment = time + StarLooks.seed(planet.getId() + "aurora") * Aurora.LOOP;
                light.draw(at.x, at.y, planet.getRadius(), PlanetAxis.of(planet), PlanetAxis.sun(planet), aurora.colors, moment, viewport.getViewMult(),
                        viewport.getAlphaMult());
            }
            auroras.clear();
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            auroras.clear();
            show(true);
            LOG.error("Planets have no auroras of ours until a game is loaded again", e);
        }
    }

    private void choose(ViewportAPI viewport) {
        auroras.clear();
        LocationAPI location = Global.getSector().getCurrentLocation();
        // The setting is read every frame so changes in the settings menu show immediately
        if (location == null || location.isHyperspace() || !ShaderLib.areShadersAllowed() || !Aurora.isReady()
                || Boolean.FALSE.equals(LunaSettings.getBoolean(StellarVisualsPlugin.MOD_ID, "svfx_fieldAuroras"))) {
            return;
        }
        Set<PlanetAPI> done = new HashSet<>();
        boolean replaces = false;
        int all = 0;
        for (MagneticFieldTerrainPlugin field : FieldRenderer.fields(location)) {
            if (!(field.getParams().relatedEntity instanceof PlanetAPI planet) || !hasAir(planet) || !done.add(planet) || !load()) {
                continue;
            }
            String glow = PlanetAxis.glow(planet);
            if (GiantLooks.OLD_AURORA.equals(glow)) {
                continue; // it keeps the game's, because we can't hide it on this planet alone
            }
            all++;
            if (!inView(planet, viewport)) {
                continue;
            }
            boolean replaced = GiantLooks.AURORA.equals(glow);
            replaces |= replaced;
            Color old = planet.getSpec().getGlowColor();
            List<Color> storms = field.getParams().auroraColorRange;
            auroras.add(new Crown(planet, replaced && old != null ? PolarLight.Colors.of(old)
                    : storms == null || storms.isEmpty() ? PolarLight.Colors.of(field.getParams().baseColor) : PolarLight.Colors.of(storms)));
        }
        if (replaces) {
            // They all share one picture. If one of them needs it, all keep it
            boolean needed = false;
            for (PlanetAPI planet : location.getPlanets()) {
                needed |= GiantLooks.AURORA.equals(PlanetAxis.glow(planet)) && inView(planet, viewport)
                        && auroras.stream().noneMatch(aurora -> aurora.planet == planet);
            }
            if (needed) {
                auroras.removeIf(aurora -> GiantLooks.AURORA.equals(PlanetAxis.glow(aurora.planet)));
            } else {
                show(false);
            }
        }
        if (all > 0 && logged != location) {
            logged = location;
            LOG.info("Auroras in " + location.getName() + ": " + all);
        }
    }

    private static boolean inView(PlanetAPI planet, ViewportAPI viewport) {
        return PolarLight.shows(planet.getRadius(), viewport.getViewMult()) && viewport.isNearViewport(planet.getLocation(), planet.getRadius() * 1.1f);
    }

    /**
     * A few worlds have a haze although one of their conditions says that they have no air. The game shows that condition from the survey level
     * PRELIMINARY on. Before that, a missing aurora would give it away.
     */
    private static boolean hasAir(PlanetAPI planet) {
        if (planet.isStar() || planet.getSpec().getAtmosphereThickness() <= 0f) {
            return false;
        }
        MarketAPI market = planet.getMarket();
        return market == null || !market.hasCondition(Conditions.NO_ATMOSPHERE) || market.getSurveyLevel() == null
                || market.getSurveyLevel().ordinal() < MarketAPI.SurveyLevel.PRELIMINARY.ordinal();
    }

    /** Makes the picture of the game's aurora visible or transparent, without touching what it holds. */
    private void show(boolean visible) {
        if (hidden != visible) {
            return;
        }
        // No glPushAttrib: if the picture is bound already, glPopAttrib would undo this
        int bound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        Global.getSettings().getSprite(GiantLooks.AURORA).bindTexture();
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL33.GL_TEXTURE_SWIZZLE_A, visible ? GL11.GL_ALPHA : GL11.GL_ZERO);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound);
        hidden = !visible;
    }

    /** Loads the shader on first use. Must run while the game is drawing. */
    private static boolean load() {
        if (!loadAttempted) {
            loadAttempted = true;
            int program = ShaderFiles.load("svfx_polar.vert", null, "svfx_polar.frag");
            if (program != 0) {
                light = new PolarLight(program);
            }
        }
        return light != null;
    }
}
