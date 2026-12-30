package stellarvisuals;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;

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
import org.lwjgl.util.vector.Vector2f;

/**
 * Draws animated effects around the stars of the system the player is looking at.
 * Registered as a transient renderer, so it never ends up in a save. It only reads
 * from stars: changes made through PlanetAPI.getSpec() would be saved. The one thing it
 * changes is the light on some rings, and only while they are drawn (see RingLight).
 */
public class StarRenderer implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(StarRenderer.class);

    /** Only the sky is on the screen. The clouds of nebulas come on the next layer. They show where fleets are hidden, so they must not be bent. */
    private static final CampaignEngineLayers SKY = CampaignEngineLayers.TERRAIN_1;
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

    // If one can't be used, the star just keeps its normal look
    private static final LazyShader<StarShader> CORONA = shader("svfx_corona.frag", StarShader::new);
    private static final LazyShader<StarShader> NEUTRON = shader("svfx_neutron.frag", StarShader::new);
    private static final LazyShader<StarShader> PURPLE_HOLE = shader("svfx_blackhole.frag", StarShader::new);
    private static final LazyShader<StarShader> GARGANTUA = shader("svfx_gargantua.frag", StarShader::new);
    private static final LazyShader<StarSurface> SURFACE = shader("svfx_surface.frag", StarSurface::new);
    private static final LazyShader<LensBatch> LENS = new LazyShader<>(() -> ShaderFiles.load("svfx_jump.vert", null, "svfx_lens.frag"), LensBatch::new);
    private static final LazyShader<GasStream> STREAM = new LazyShader<>(() -> ShaderFiles.load("svfx_flare.vert", "svfx_common.frag", "svfx_stream.frag"), GasStream::new);
    /** The average colours of the pictures of stars, by their path. */
    private static final Map<String, float[]> AVERAGES = new HashMap<>();

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(SKY, BEHIND, IN_FRONT, AFTER_RINGS, AFTER_WELLS, ABOVE);
    final RingLight ringLight = new RingLight();
    private double time = 0;
    /** After the first one HoleGlow still gives black holes the glow back that planets.json has made weaker. */
    private int errors = 0;
    private boolean lensBroken = false, streamsBroken = false;
    private Set<String> gargantuas; // worked out once per game load

    private static <T> LazyShader<T> shader(String file, IntFunction<T> drawing) {
        return new LazyShader<>(() -> ShaderFiles.load("svfx_star.vert", "svfx_common.frag", file), drawing);
    }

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
        if (layer == SKY) {
            try {
                bendSky(viewport);
            } catch (RuntimeException | LinkageError e) {
                lensBroken = true;
                LOG.error("Black holes don't bend the sky until a game is loaded again", e);
            }
            return;
        }
        if (layer == AFTER_RINGS || errors > 1) {
            return;
        }
        try {
            draw(layer, viewport);
        } catch (RuntimeException | LinkageError e) {
            ringLight.restore();
            errors++;
            LOG.error(errors == 1 ? "Stars have the game's look until a game is loaded again"
                    : "Black holes have a fainter glow than the game's until a game is loaded again", e);
        }
    }

    private void draw(CampaignEngineLayers layer, ViewportAPI viewport) {
        LocationAPI location = Global.getSector().getCurrentLocation();
        boolean animated = isAnimated();
        if (location != null && location.isHyperspace() && layer == AFTER_WELLS) {
            restoreWells(location, viewport, animated);
        } else if (location != null && !location.isHyperspace() && (layer == ABOVE || layer == IN_FRONT)) {
            restoreHoles(location, layer, viewport, animated);
        }
        if (layer == ABOVE || layer == AFTER_WELLS) {
            return;
        }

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
        }
    }

    /** The setting is read every frame so changes in the settings menu show immediately. */
    private boolean isAnimated() {
        return errors == 0 && ShaderLib.areShadersAllowed() && ModSettings.isOn("svfx_starsEnabled");
    }

    /** Black holes with our disc bend the light of the sky behind them. */
    private void bendSky(ViewportAPI viewport) {
        LocationAPI location = Global.getSector().getCurrentLocation();
        if (lensBroken || location == null || location.isHyperspace() || !isAnimated() || !ModSettings.isOn("svfx_lensing")) {
            return;
        }
        for (PlanetAPI planet : location.getPlanets()) {
            if (hasDisc(planet) && viewport.isNearViewport(planet.getLocation(), planet.getRadius() * LensBatch.EXTENT) && LENS.get() != null) {
                LENS.get().draw(planet.getLocation().x, planet.getLocation().y, planet.getRadius(), viewport.getAlphaMult());
            }
        }
    }

    /** Whether it is a black hole that we can draw our disc around, if stars are animated. */
    private boolean hasDisc(PlanetAPI star) {
        StarLooks.Look look = StarLooks.isBlackHole(star) ? pickLook(star) : null;
        return look != null && (look == StarLooks.Look.GARGANTUA ? GARGANTUA : PURPLE_HOLE).get() != null;
    }

    /**
     * Black holes without our animated disc get the game's glow back, which planets.json has made much weaker. Also the ones
     * that another mod changed in part: HoleGlow looks at each colour.
     */
    private void restoreHoles(LocationAPI location, CampaignEngineLayers layer, ViewportAPI viewport, boolean animated) {
        for (PlanetAPI planet : location.getPlanets()) {
            if (!StarLooks.isBlackHole(planet) || animated && hasDisc(planet)) {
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
            HoleGlow.drawWell(well, star, viewport, animated && pickLook(star) == StarLooks.Look.GARGANTUA && GARGANTUA.get() != null);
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
        float alpha = viewport.getAlphaMult() * ModSettings.strength("svfx_starBrightness");
        boolean boils = front && ModSettings.isOn("svfx_starSurfaces") && SURFACE.get() != null;
        List<GasStream.Flow> streams = findStreams(location);

        for (PlanetAPI planet : location.getPlanets()) {
            StarLooks.Look look = pickLook(planet);
            if (look == null) {
                continue;
            }
            if (boils && look == StarLooks.Look.CORONA) {
                boil(planet, viewport); // first, the bright edge lies on top
            }
            renderStar(planet, look, front, GasStream.isMirrored(planet.getId(), streams), viewport, alpha);
            if (look == StarLooks.Look.GARGANTUA && GARGANTUA.get() != null) {
                drawnGargantuas.add(planet);
            }
        }
        drawStreams(streams, front, viewport, alpha);
    }

    /** Between which stars of this system gas flows. Only black holes with our disc get any. */
    private List<GasStream.Flow> findStreams(LocationAPI location) {
        if (streamsBroken || !ModSettings.isOn("svfx_gasStreams") || STREAM.get() == null) {
            return List.of();
        }
        try {
            List<GasStream.Star> stars = new ArrayList<>();
            for (PlanetAPI planet : location.getPlanets()) {
                if (planet.isStar()) {
                    String type = planet.getSpec().getPlanetType();
                    StarLooks.Look look = pickLook(planet);
                    GasStream.Kind kind = GasStream.Kind.of(type);
                    stars.add(new GasStream.Star(planet.getId(), kind, GasStream.wind(type), planet.getLocation().x, planet.getLocation().y, planet.getRadius(),
                            look == StarLooks.Look.GARGANTUA ? GasStream.GOLD : planet.getSpec().getCoronaColor(),
                            (int) -Math.signum(planet.getCircularOrbitPeriod()), // the game turns clockwise if it is positive
                            StarLooks.seed(planet.getId()), look != null && (kind != GasStream.Kind.HOLE || hasDisc(planet))));
                }
            }
            return GasStream.flows(stars);
        } catch (RuntimeException | LinkageError e) {
            stopStreams(e);
            return List.of();
        }
    }

    private void drawStreams(List<GasStream.Flow> streams, boolean front, ViewportAPI viewport, float alpha) {
        try {
            for (GasStream.Flow stream : streams) {
                if (alpha > 0f && GasStream.isInView(stream, (x, y, radius) -> viewport.isNearViewport(new Vector2f(x, y), radius))) {
                    STREAM.get().draw(stream, front, time, alpha);
                }
            }
        } catch (RuntimeException | LinkageError e) {
            stopStreams(e);
        }
    }

    private void stopStreams(Throwable e) {
        streamsBroken = true;
        LOG.error("No gas flows between stars until a game is loaded again", e);
    }

    /** Lets the surface that the game has just drawn boil. */
    private void boil(PlanetAPI star, ViewportAPI viewport) {
        float radius = star.getRadius();
        if (radius <= 0f || !viewport.isNearViewport(star.getLocation(), radius)) {
            return;
        }
        float[] lean = PlanetAxis.lean(star);
        SURFACE.get().draw(star.getLocation().x, star.getLocation().y, radius, lean[0], lean[1], star.getAngle(),
                average(star.getSpec().getTexture()), StarLooks.seed(star.getId()), time, viewport.getViewMult(), viewport.getAlphaMult());
    }

    /** The shader tells kinds of stars apart by this colour. All pictures that StarPainter chooses from have that of their type. */
    private static float[] average(String picture) {
        return AVERAGES.computeIfAbsent(picture, path -> Global.getSettings().getSprite(path).getAverageColor().getRGBColorComponents(null));
    }

    private void renderStar(PlanetAPI star, StarLooks.Look look, boolean front, boolean mirrored, ViewportAPI viewport, float alpha) {
        LazyShader<StarShader> shader = CORONA;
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
        if (alpha <= 0f || radius <= 0f || !viewport.isNearViewport(star.getLocation(), radius * extent) || shader.get() == null) {
            return;
        }
        shader.get().draw(star.getLocation().x, star.getLocation().y, radius, extent, front, mirrored && StarLooks.isBlackHole(star),
                star.getSpec().getCoronaColor(), StarLooks.seed(star.getId()), time, alpha);
    }
}
