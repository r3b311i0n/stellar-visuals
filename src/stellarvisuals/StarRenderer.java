package stellarvisuals;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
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

    // Half the size of the drawn square, in star radii.
    private static final float CORONA_EXTENT = 3.4f;
    private static final float RIM_EXTENT = 1.5f;
    private static final float NEUTRON_EXTENT = 6.0f;
    private static final float BLACK_HOLE_EXTENT = 4.6f;

    // Static: the plugin makes a new renderer on every game load, but shaders only need compiling once.
    private static final StarShader CORONA = new StarShader("svfx_corona.frag");
    private static final StarShader NEUTRON = new StarShader("svfx_neutron.frag");
    private static final StarShader PURPLE_HOLE = new StarShader("svfx_blackhole.frag");
    private static final StarShader GARGANTUA = new StarShader("svfx_gargantua.frag");

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BEHIND, IN_FRONT, AFTER_RINGS);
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
        if (layer == AFTER_RINGS) {
            return;
        }

        warmLights = List.of();
        LocationAPI location = Global.getSector().getCurrentLocation();
        if (location == null) {
            return;
        }

        boolean front = layer == IN_FRONT;
        List<PlanetAPI> drawnGargantuas = new ArrayList<>();
        // The setting is read every frame so changes in the settings menu show immediately.
        if (!location.isHyperspace() && ShaderLib.areShadersAllowed()
                && !Boolean.FALSE.equals(LunaSettings.getBoolean(StellarVisualsPlugin.MOD_ID, "svfx_starsEnabled"))) {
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

    private void renderStars(LocationAPI location, boolean front, ViewportAPI viewport, List<PlanetAPI> drawnGargantuas) {
        Double brightness = LunaSettings.getDouble(StellarVisualsPlugin.MOD_ID, "svfx_starBrightness");
        float alpha = viewport.getAlphaMult() * (brightness == null ? 1f : brightness.floatValue());

        String blackHoleStyle = LunaSettings.getString(StellarVisualsPlugin.MOD_ID, "svfx_blackHoleStyle");

        if (gargantuas == null) {
            gargantuas = StarLooks.findGargantuas();
            LOG.info("Gargantua black holes: " + gargantuas);
        }

        for (PlanetAPI planet : location.getPlanets()) {
            StarLooks.Look look = planet.isStar() ? StarLooks.pick(planet, blackHoleStyle, gargantuas) : null;
            if (look == null) {
                continue;
            }
            renderStar(planet, look, front, viewport, alpha);
            if (look == StarLooks.Look.GARGANTUA && GARGANTUA.load()) {
                drawnGargantuas.add(planet);
            }
        }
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
