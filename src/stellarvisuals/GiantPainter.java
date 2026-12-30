package stellarvisuals;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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
import com.fs.starfarer.loading.specs.PlanetSpec;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.util.vector.Vector3f;

/**
 * Gives gas and ice giants the looks that GiantLooks chooses, and lets the clouds of those in view drift. Nothing of it is saved, see
 * PlanetCopy.
 */
public class GiantPainter implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(GiantPainter.class);

    /** Right before the planets are drawn. */
    private static final CampaignEngineLayers BEFORE_PLANETS = CampaignEngineLayers.TERRAIN_2;
    /** The clouds drift so slowly that more pictures a second would not look smoother. */
    private static final float REDRAW = 1f / 30f;
    /** Frames in which all systems are looked at once, a few in each. Some only appear during a game, for example in the Abyss. */
    private static final int REPAINT = 60;
    /** Giants smaller than this on screen, in pixels across, stand still. */
    private static final float SMALLEST = 60f;

    // Static, because the pictures outlive the game that is loaded: whoever draws into one has to put it back
    private static final Map<String, GiantFlow> FLOWS = new HashMap<>();
    private static int program = -1;
    private static boolean cantFlow = false;

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BEFORE_PLANETS);
    /** The copies we gave, by planet ID. */
    private final Map<String, PlanetSpec> painted = new HashMap<>();
    private Set<String> storms;
    private float seconds = 0f;
    private int frames = 0;
    private boolean varied = true, locked = false, broken = false;

    /** Paints all systems at once, because after a jump the game draws the new system before it calls us. */
    void start() {
        try {
            endFlows();
            storms = GiantLooks.findStorms();
            varied = ModSettings.isOn("svfx_giantsVaried");
            locked = TidalRenderer.givesHeat();
            paintSystems(1);
            Map<GiantLooks.Look, Integer> counts = new EnumMap<>(GiantLooks.Look.class);
            painted.values().forEach(copy -> counts.merge(GiantLooks.Look.of(copy.getTexture()), 1, Integer::sum));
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
            if (varied != ModSettings.isOn("svfx_giantsVaried") || locked != TidalRenderer.givesHeat()) {
                varied = ModSettings.isOn("svfx_giantsVaried");
                locked = TidalRenderer.givesHeat();
                painted.clear(); // so that every giant gets a new copy
                frames = 0;
            }
            paint(location);
            paintSystems(frames++ == 0 ? 1 : REPAINT);
            boolean due = seconds >= REDRAW;
            flow(location, viewport, due ? Math.min(seconds, 0.2f) : 0f);
            if (due) {
                seconds = 0f;
            }
        } catch (RuntimeException | LinkageError e) {
            fail(e);
        }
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

    /**
     * Also the systems the player isn't in: their giants show in hyperspace, in lists and in the first frame after a jump.
     *
     * @param step 1 for all systems at once, otherwise every so many, beginning with another one in each frame
     */
    private void paintSystems(int step) {
        List<StarSystemAPI> systems = Global.getSector().getStarSystems();
        for (int i = frames % step; i < systems.size(); i += step) {
            paint(systems.get(i));
        }
    }

    private void paint(LocationAPI location) {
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
                styles = GiantLooks.choose(location, storms, varied);
            }
            painted.put(planet.getId(), dress(giant, styles.get(planet.getId()), locked && TidalRenderer.isHot(planet)));
        }
    }

    /**
     * @param hot whether its day side burns, for a world that always turns the same side to its star
     * @return the changed copy that the planet is drawn with from now on
     */
    static PlanetSpec dress(CampaignPlanet giant, GiantLooks.Style style, boolean hot) {
        return PlanetCopy.give(giant, copy -> {
            copy.setTexture(style.look().picture);
            copy.setPlanetColor(style.tint());
            copy.setAtmosphereColor(style.edge());
            copy.setCloudTexture(style.cloudPicture());
            copy.setCloudColor(style.clouds());
            copy.setCloudRotation(copy.getRotation() * 1.25f); // they drift slowly over the surface
            if (CloudSheets.auroraReady && GiantLooks.OLD_AURORA.equals(copy.getGlowTexture())) {
                copy.setGlowTexture(GiantLooks.AURORA); // looks the same, but PolarRenderer can hide it
            }
            if (hot) {
                copy.setPlanetColor(TidalLock.HOT_GROUND);
                copy.setGlowTexture(TidalLock.HEAT);
                copy.setGlowColor(TidalLock.HEAT_COLOR);
                copy.setUseReverseLightForGlow(false); // then the game draws it without any light, and the picture says where it is hot
            }
            if (style.flipped()) {
                copy.setTilt(copy.getTilt() + 180f);
            }
            // Only counts in battle. Ice giants are lit from straight above there, which makes them look flat
            copy.lightPosition = new Vector3f(5f, -2f, 3f);
        });
    }

    private void unpaint() {
        for (StarSystemAPI system : Global.getSector().getStarSystems()) {
            for (PlanetAPI planet : system.getPlanets()) {
                PlanetCopy.takeBack(planet, painted.get(planet.getId()));
            }
        }
        painted.clear();
    }

    // ---------------------------------------------------------------- drifting clouds

    /** @param seconds how far the clouds move on. Also called with 0, so that a picture already is the moving one when it is first seen */
    private void flow(LocationAPI location, ViewportAPI viewport, float seconds) {
        Set<String> here = new HashSet<>(), seen = new HashSet<>(); // pictures
        if (!cantFlow && !location.isHyperspace() && ShaderLib.areShadersAllowed() && ModSettings.isOn("svfx_giantsMoving")) {
            for (PlanetAPI planet : location.getPlanets()) {
                if (!planet.isGasGiant() || !(planet instanceof CampaignPlanet giant)) {
                    continue;
                }
                PlanetSpec spec = giant.getGraphics().getSpec();
                boolean inView = viewport.isNearViewport(planet.getLocation(), planet.getRadius())
                        && viewport.convertWorldWidthToScreenWidth(2f * planet.getRadius()) >= SMALLEST;
                for (String picture : new String[] {spec.getTexture(), spec.getCloudTexture()}) {
                    if (picture != null && GiantLooks.windOf(picture) != null) {
                        here.add(picture);
                        if (inView) {
                            seen.add(picture);
                        }
                    }
                }
            }
        }
        FLOWS.entrySet().removeIf(flow -> {
            if (!here.contains(flow.getKey())) {
                flow.getValue().end();
                return true;
            }
            return false;
        });
        for (String picture : seen) {
            GiantFlow flow = FLOWS.get(picture);
            boolean begins = flow == null;
            if (begins && (flow = begin(picture)) == null) {
                return;
            }
            if (begins || seconds > 0f) {
                flow.draw(seconds);
            }
        }
    }

    /** @return null if this computer can't do it, which is logged once */
    private static GiantFlow begin(String picture) {
        try {
            if (program < 0) {
                program = GLContext.getCapabilities().OpenGL30 ? ShaderFiles.load("svfx_giant.vert", null, "svfx_giant.frag") : 0;
            }
            if (program != 0) {
                SettingsAPI settings = Global.getSettings();
                GiantFlow flow = new GiantFlow(program, settings.getSprite(picture).getTextureId(),
                        settings.getSprite(GiantLooks.windOf(picture)).getTextureId(), GiantLooks.CLOUDS.contains(picture));
                FLOWS.put(picture, flow);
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
