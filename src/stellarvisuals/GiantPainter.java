package stellarvisuals;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.campaign.CampaignPlanet;
import com.fs.starfarer.combat.entities.terrain.Planet;
import com.fs.starfarer.loading.specs.PlanetSpec;
import lunalib.lunaSettings.LunaSettings;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.util.vector.Vector3f;

/**
 * Gives gas and ice giants the looks that GiantLooks chooses, and lets the clouds of those in view drift.
 * <p>
 * A planet has two sets of values: its own (PlanetAPI.getSpec), which the save compares with the type, and the one its drawing
 * object uses (CampaignPlanet.getGraphics), which is never saved. Only the second one gets a changed copy.
 */
public class GiantPainter implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(GiantPainter.class);

    /** Right before the planets are drawn. */
    private static final CampaignEngineLayers BEFORE_PLANETS = CampaignEngineLayers.TERRAIN_2;
    /** The clouds drift so slowly that more pictures a second would not look smoother. */
    private static final float REDRAW = 1f / 30f;
    /** Giants smaller than this on screen, in pixels across, stand still. */
    private static final float SMALLEST = 60f;

    // Static, because the pictures outlive the game that is loaded: whoever draws into one has to put it back
    private static final Map<GiantLooks.Look, GiantFlow> FLOWS = new EnumMap<>(GiantLooks.Look.class);
    private static int program = -1;
    private static boolean cantFlow = false;

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BEFORE_PLANETS);
    /** The copies we gave, by planet ID. */
    private final Map<String, PlanetSpec> painted = new HashMap<>();
    private Set<String> storms;
    private float seconds = 0f;
    private boolean broken = false;

    /** Paints all systems at once, because after a jump the game draws the new system before it calls us. */
    void start() {
        try {
            endFlows();
            storms = GiantLooks.findStorms();
            if (!isOn("svfx_giantsVaried")) {
                return;
            }
            Map<GiantLooks.Look, Integer> counts = new EnumMap<>(GiantLooks.Look.class);
            for (StarSystemAPI system : Global.getSector().getStarSystems()) {
                paint(system, counts);
            }
            LOG.info("Giants: " + counts);
        } catch (RuntimeException | LinkageError e) {
            fail(e);
        }
    }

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
        LocationAPI location = Global.getSector().getCurrentLocation();
        if (broken || location == null) {
            return;
        }
        try {
            // The settings are read every frame so changes in the settings menu show immediately
            if (isOn("svfx_giantsVaried")) {
                paint(location, null);
            } else if (!painted.isEmpty()) {
                unpaint();
            }
            if (seconds >= REDRAW) {
                flow(location, viewport, Math.min(seconds, 0.2f));
                seconds = 0f;
            }
        } catch (RuntimeException | LinkageError e) {
            fail(e);
        }
    }

    private static boolean isOn(String setting) {
        return !Boolean.FALSE.equals(LunaSettings.getBoolean(StellarVisualsPlugin.MOD_ID, setting));
    }

    private void fail(Throwable e) {
        broken = true;
        LOG.error("Giants keep the look of their type until a game is loaded again", e);
        try {
            unpaint();
            endFlows();
        } catch (RuntimeException | LinkageError again) {
            LOG.error("Some giants may keep the look they have", again);
        }
    }

    // ---------------------------------------------------------------- looks

    /** @param counts how many giants got which look, or null */
    private void paint(LocationAPI location, Map<GiantLooks.Look, Integer> counts) {
        Map<String, GiantLooks.Style> styles = null;
        for (PlanetAPI planet : location.getPlanets()) {
            if (!planet.isGasGiant() || !(planet instanceof CampaignPlanet giant)) {
                continue;
            }
            // The game replaces our copy when something about the planet changes, for example when a colony starts mining plasma
            if (giant.getGraphics().getSpec() == painted.get(planet.getId()) || !GiantLooks.isOurs(planet)) {
                continue;
            }
            if (styles == null) {
                styles = GiantLooks.choose(location, storms);
            }
            GiantLooks.Style style = styles.get(planet.getId());
            PlanetSpec copy = dress(giant, style);
            painted.put(planet.getId(), copy);
            if (counts != null) {
                counts.merge(style.look(), 1, Integer::sum);
            }
        }
    }

    /** @return the changed copy that the planet is drawn with from now on */
    static PlanetSpec dress(CampaignPlanet giant, GiantLooks.Style style) {
        // Has to come first: without values of its own, the planet would copy ours the next time somebody asks, and save them
        PlanetSpec own = giant.getSpec();
        PlanetSpec copy = own.clone();
        copy.setTexture(style.look().picture);
        copy.setPlanetColor(style.tint());
        copy.setAtmosphereColor(style.edge());
        copy.setCloudTexture(style.thick() ? GiantLooks.CLOUDS : GiantLooks.HAZE);
        copy.setCloudColor(style.clouds());
        copy.setCloudRotation(copy.getRotation() * 1.25f); // they drift slowly over the surface
        if (style.flipped()) {
            copy.setTilt(copy.getTilt() + 180f);
        }
        // Only counts in battle. Ice giants are lit from straight above there, which makes them look flat. The clone shares the vector
        // with the whole type, so it needs a new one.
        copy.lightPosition = new Vector3f(5f, -2f, 3f);
        giant.getGraphics().setSpec(copy);
        return copy;
    }

    private void unpaint() {
        for (StarSystemAPI system : Global.getSector().getStarSystems()) {
            for (PlanetAPI planet : system.getPlanets()) {
                PlanetSpec copy = painted.get(planet.getId());
                if (copy != null && planet instanceof CampaignPlanet giant && giant.getGraphics().getSpec() == copy) {
                    giant.getGraphics().setSpec(giant.getSpec());
                }
            }
        }
        painted.clear();
    }

    // ---------------------------------------------------------------- drifting clouds

    private void flow(LocationAPI location, ViewportAPI viewport, float seconds) {
        Set<GiantLooks.Look> here = EnumSet.noneOf(GiantLooks.Look.class), seen = EnumSet.noneOf(GiantLooks.Look.class);
        if (!cantFlow && !location.isHyperspace() && ShaderLib.areShadersAllowed() && isOn("svfx_giantsMoving")) {
            for (PlanetAPI planet : location.getPlanets()) {
                if (!planet.isGasGiant() || !(planet instanceof CampaignPlanet giant)) {
                    continue;
                }
                GiantLooks.Look look = GiantLooks.Look.of(giant.getGraphics().getSpec().getTexture());
                if (look == null) {
                    continue;
                }
                here.add(look);
                if (viewport.isNearViewport(planet.getLocation(), planet.getRadius())
                        && viewport.convertWorldWidthToScreenWidth(2f * planet.getRadius()) >= SMALLEST) {
                    seen.add(look);
                }
            }
        }
        if (!here.containsAll(FLOWS.keySet())) {
            FLOWS.entrySet().removeIf(flow -> {
                if (!here.contains(flow.getKey())) {
                    flow.getValue().end();
                    return true;
                }
                return false;
            });
        }
        for (GiantLooks.Look look : seen) {
            GiantFlow flow = FLOWS.get(look);
            if (flow == null && (flow = begin(look)) == null) {
                return;
            }
            flow.draw(seconds);
        }
    }

    /** @return null if this computer can't do it, which is logged once */
    private static GiantFlow begin(GiantLooks.Look look) {
        try {
            if (program < 0) {
                program = GLContext.getCapabilities().OpenGL30 ? ShaderFiles.load("svfx_giant.vert", null, "svfx_giant.frag") : 0;
            }
            if (program != 0) {
                SettingsAPI settings = Global.getSettings();
                GiantFlow flow = new GiantFlow(program, settings.getSprite(look.picture).getTextureId(), settings.getSprite(look.wind).getTextureId());
                FLOWS.put(look, flow);
                return flow;
            }
            LOG.warn("The clouds of giants stand still, the graphics card can't draw into a picture");
        } catch (IllegalStateException e) {
            LOG.warn("The clouds of giants stand still", e);
        }
        cantFlow = true;
        return null;
    }

    private static void endFlows() {
        FLOWS.values().forEach(GiantFlow::end);
        FLOWS.clear();
    }
}
