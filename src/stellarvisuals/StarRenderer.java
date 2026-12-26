package stellarvisuals;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.combat.ViewportAPI;
import lunalib.lunaSettings.LunaSettings;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;

/**
 * Draws animated effects around the stars of the system the player is looking at.
 * Registered as a transient renderer, so it never ends up in a save. It only reads
 * from stars: changes made through PlanetAPI.getSpec() would be saved. The one thing it
 * changes is the light on some rings, and only while they are drawn (see RingLight).
 */
public class StarRenderer implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(StarRenderer.class);

    /** Below the star's disc and planets. */
    private static final CampaignEngineLayers BEHIND = CampaignEngineLayers.TERRAIN_2;
    /** Directly above the star's disc and planets, and right before the rings are drawn. */
    private static final CampaignEngineLayers IN_FRONT = CampaignEngineLayers.TERRAIN_3;
    /** Right after the rings are drawn. */
    private static final CampaignEngineLayers AFTER_RINGS = CampaignEngineLayers.TERRAIN_4;
    /** Right after the gravity wells of hyperspace are drawn, and still below its clouds. */
    private static final CampaignEngineLayers AFTER_WELLS = CampaignEngineLayers.TERRAIN_6;
    /** Above ships and planets, where the game draws the glow of stars. */
    private static final CampaignEngineLayers ABOVE = CampaignEngineLayers.ABOVE;

    // Half the size of the drawn square, in star radii.
    private static final float CORONA_EXTENT = 3.4f;
    private static final float RIM_EXTENT = 1.5f;
    private static final float NEUTRON_EXTENT = 6.0f;
    private static final float BLACK_HOLE_EXTENT = 4.6f;

    /** More than the glow of a black hole in hyperspace ever reaches. */
    private static final float WELL_GLOW = 1000f;

    // Static: the plugin makes a new renderer on every game load, but shaders only need compiling once.
    private static final StarShader CORONA = new StarShader("svfx_corona.frag");
    private static final StarShader NEUTRON = new StarShader("svfx_neutron.frag");
    private static final StarShader PURPLE_HOLE = new StarShader("svfx_blackhole.frag");
    private static final StarShader GARGANTUA = new StarShader("svfx_gargantua.frag");
    private static StarSurface surface;
    private static boolean surfaceAttempted = false;
    /** The average colours of the pictures of stars, by their path. */
    private static final Map<String, float[]> AVERAGES = new HashMap<>();

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BEHIND, IN_FRONT, AFTER_RINGS, AFTER_WELLS, ABOVE);
    private final RingLight ringLight = new RingLight();
    private double time = 0;
    private Set<String> gargantuas; // worked out once per game load
    private List<PlanetAPI> warmLights = List.of(); // the Gargantuas drawn in this frame

    @Override
    public boolean isExpired() {
        return false;
    }

    @Override
    public void advance(float amount) {
        time += amount;
    }

    @Override
    public EnumSet<CampaignEngineLayers> getActiveLayers() {
        return layers;
    }

    @Override
    public void render(CampaignEngineLayers layer, ViewportAPI viewport) {
        ringLight.restore();
        if (Global.getCurrentState() == GameState.CAMPAIGN) {
            BattleLog.writeRest(); // of a simulation, which ends without telling anybody. Here and not in advance, the game is paused then
        }
        if (layer == AFTER_RINGS) {
            return;
        }

        LocationAPI location = Global.getSector().getCurrentLocation();
        // The setting is read every frame so changes in the settings menu show immediately.
        boolean animated = ShaderLib.areShadersAllowed()
                && !Boolean.FALSE.equals(LunaSettings.getBoolean(StellarVisualsPlugin.MOD_ID, "svfx_starsEnabled"));
        if (location != null && location.isHyperspace() && layer == AFTER_WELLS) {
            restoreWells(location, viewport, animated);
        } else if (location != null && !location.isHyperspace() && (layer == ABOVE || layer == IN_FRONT)) {
            restoreHoles(location, layer, viewport, animated);
        }
        if (layer == ABOVE || layer == AFTER_WELLS) {
            return;
        }

        warmLights = List.of();
        if (location == null) {
            return;
        }

        boolean front = layer == IN_FRONT;
        List<PlanetAPI> drawnGargantuas = new ArrayList<>();
        if (animated && !location.isHyperspace()) {
            renderStars(location, front, viewport, drawnGargantuas);
        }
        if (front) {
            ringLight.warm(location, drawnGargantuas);
            warmLights = drawnGargantuas;
        }
    }

    /** Whether rings around this star are drawn in warm light. Correct from the layer of the rings until the next frame. */
    boolean isWarm(SectorEntityToken star) {
        return star instanceof PlanetAPI && warmLights.contains(star);
    }

    /**
     * Black holes without our animated disc get the game's glow back, which planets.json has made much weaker. Also the ones
     * that another mod changed in part: HoleGlow looks at each colour.
     */
    private void restoreHoles(LocationAPI location, CampaignEngineLayers layer, ViewportAPI viewport, boolean animated) {
        for (PlanetAPI planet : location.getPlanets()) {
            if (!StarLooks.isBlackHole(planet)) {
                continue;
            }
            StarLooks.Look look = pickLook(planet);
            if (look != null && animated && (look == StarLooks.Look.GARGANTUA ? GARGANTUA : PURPLE_HOLE).load()) {
                continue;
            }
            if (layer == ABOVE) {
                HoleGlow.drawHalo(planet, viewport);
            } else {
                HoleGlow.drawEdge(planet, viewport);
            }
        }
    }

    /**
     * The same for the small copies in hyperspace, which never have our disc. A Gargantua gets a gold glow there, if it is
     * gold in its system.
     */
    private void restoreWells(LocationAPI hyperspace, ViewportAPI viewport, boolean animated) {
        for (SectorEntityToken entity : hyperspace.getJumpPoints()) {
            if (!viewport.isNearViewport(entity.getLocation(), WELL_GLOW) || !(entity instanceof JumpPointAPI well)
                    || !well.isStarAnchor() || !(well.getDestinationVisualEntity() instanceof PlanetAPI star) || !StarLooks.isBlackHole(star)) {
                continue;
            }
            HoleGlow.drawWell(well, star, viewport, animated && pickLook(star) == StarLooks.Look.GARGANTUA && GARGANTUA.load());
        }
    }

    /** @return null if we leave it alone */
    private StarLooks.Look pickLook(PlanetAPI planet) {
        if (!planet.isStar()) {
            return null;
        }
        if (gargantuas == null) {
            gargantuas = StarLooks.findGargantuas();
            LOG.info("Gargantua black holes: " + gargantuas);
        }
        return StarLooks.pick(planet, LunaSettings.getString(StellarVisualsPlugin.MOD_ID, "svfx_blackHoleStyle"), gargantuas);
    }

    private void renderStars(LocationAPI location, boolean front, ViewportAPI viewport, List<PlanetAPI> drawnGargantuas) {
        Double brightness = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, "svfx_starBrightness");
        float alpha = viewport.getAlphaMult() * (brightness == null ? 1f : brightness.floatValue());
        boolean boils = front && !Boolean.FALSE.equals(LunaSettings.getBoolean(StellarVisualsPlugin.MOD_ID, "svfx_starSurfaces")) && loadSurface();

        for (PlanetAPI planet : location.getPlanets()) {
            StarLooks.Look look = pickLook(planet);
            if (look == null) {
                continue;
            }
            if (boils && look == StarLooks.Look.CORONA) {
                boil(planet, viewport); // first, the bright edge lies on top
            }
            renderStar(planet, look, front, viewport, alpha);
            if (look == StarLooks.Look.GARGANTUA && GARGANTUA.load()) {
                drawnGargantuas.add(planet);
            }
        }
    }

    /** Lets the surface that the game has just drawn boil. */
    private void boil(PlanetAPI star, ViewportAPI viewport) {
        float radius = star.getRadius();
        if (radius <= 0f || !viewport.isNearViewport(star.getLocation(), radius)) {
            return;
        }
        float[] lean = PlanetAxis.lean(star);
        surface.draw(star.getLocation().x, star.getLocation().y, radius, lean[0], lean[1], star.getAngle(),
                average(star.getSpec().getTexture()), StarLooks.seed(star.getId()), time, viewport.getViewMult(), viewport.getAlphaMult());
    }

    /** The shader tells kinds of stars apart by this colour. All pictures that StarPainter chooses from have that of their type. */
    private static float[] average(String picture) {
        return AVERAGES.computeIfAbsent(picture, path -> Global.getSettings().getSprite(path).getAverageColor().getRGBColorComponents(null));
    }

    /** Loads the shader on first use. */
    private static boolean loadSurface() {
        if (!surfaceAttempted) {
            surfaceAttempted = true;
            int program = ShaderFiles.load("svfx_star.vert", "svfx_common.frag", "svfx_surface.frag");
            surface = program == 0 ? null : new StarSurface(program);
        }
        return surface != null;
    }

    private void renderStar(PlanetAPI star, StarLooks.Look look, boolean front, ViewportAPI viewport, float alpha) {
        StarShader shader = CORONA;
        float extent = front ? RIM_EXTENT : CORONA_EXTENT;
        switch (look) {
            case NEUTRON -> {
                shader = NEUTRON;
                extent = NEUTRON_EXTENT;
            }
            case PURPLE_HOLE -> {
                shader = PURPLE_HOLE;
                extent = BLACK_HOLE_EXTENT;
            }
            case GARGANTUA -> {
                shader = GARGANTUA;
                extent = BLACK_HOLE_EXTENT;
            }
            default -> {
            }
        }

        float radius = star.getRadius();
        if (radius <= 0f || !viewport.isNearViewport(star.getLocation(), radius * extent)) {
            return;
        }

        shader.draw(star.getLocation().x, star.getLocation().y, radius, extent, front,
                star.getSpec().getCoronaColor(), StarLooks.seed(star.getId()), time, alpha);
    }
}
