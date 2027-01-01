package stellarvisuals;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.PlanetSpecAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.campaign.CampaignPlanet;
import com.fs.starfarer.combat.entities.terrain.Planet;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;

/**
 * Lets two worlds turn the way the game's own texts say. Aka Mainyu is tidally locked, so it always turns the same side to its star, and only its
 * clouds move. The game lets its night side glow red, which looked as if its cold side faced the star, so GiantPainter gives it the heat of
 * TidalLock instead. On Eventide a day takes a year. The game already keeps it from spinning, here its clouds get slower as well.
 * <p>
 * The angles of a planet are saved, so they are only different while the game draws the planets, and are put back right after.
 */
public class TidalRenderer implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(TidalRenderer.class);

    private static final CampaignEngineLayers BEFORE_PLANETS = CampaignEngineLayers.TERRAIN_2;
    private static final CampaignEngineLayers AFTER_PLANETS = CampaignEngineLayers.TERRAIN_3;

    /**
     * A world as the game's scripts make it. If another mod has changed one of these values, it is left alone.
     *
     * @param locked whether it always turns the same side to its star. Otherwise only its clouds are ours
     * @param clouds how fast they move over the surface, in degrees a second
     */
    private record World(String type, float spin, float cloudSpin, boolean locked, float clouds) {}

    private static final Map<String, World> WORLDS = Map.of(
            "duzahk1", new World("gas_giant", -3f, 15f, true, TidalLock.WIND), // Aka Mainyu
            "eventide", new World("terran-eccentric", 0f, 9f, false, TidalLock.SLOW_CLOUDS));

    private static final String OLD_GLOW = "graphics/planets/clouds_banded01.png";

    /** What a planet had before we turned it. */
    private record Own(Planet globe, float tilt, float pitch, float angle, float cloudAngle) {}

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BEFORE_PLANETS, AFTER_PLANETS);
    private final List<Own> turned = new ArrayList<>();
    /** Where the clouds were over the surface at 0 seconds, by planet ID. */
    private final Map<String, Double> begun = new HashMap<>();
    /** Shows and hides the heat. Another one only in SaveTest, which has no graphics. */
    Consumer<Boolean> heat = visible -> CloudSheets.showHeat(visible);
    private boolean glows = false;
    private LocationAPI here;
    private double seconds = 0;
    private boolean broken = false;
    private static boolean working = false;

    public TidalRenderer() {
        working = true;
    }

    /** For GiantPainter: only a planet that is turned to its star may have a hot side. */
    static boolean givesHeat() {
        return working && CloudSheets.heatReady && ModSettings.isOn("svfx_tidalLock");
    }

    /** Whether this is a locked world that still glows as the game's script says. */
    static boolean isHot(PlanetAPI planet) {
        World world = WORLDS.get(planet.getId());
        PlanetSpecAPI spec = planet.getSpec();
        return world != null && world.locked && isUnchanged(planet, world) && spec.isUseReverseLightForGlow() && OLD_GLOW.equals(spec.getGlowTexture());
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
        try {
            putBack(); // always comes first, whatever went wrong before
            if (broken || layer != BEFORE_PLANETS) {
                return;
            }
            LocationAPI location = Global.getSector().getCurrentLocation();
            // The setting is read every frame so changes in the settings menu show immediately
            if (location == null || location.isHyperspace() || !ModSettings.isOn("svfx_tidalLock")) {
                here = null;
                return;
            }
            turn(location);
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            working = false;
            putBack();
            LOG.error("Aka Mainyu and Eventide turn as in the game until a game is loaded again", e);
        }
    }

    private void turn(LocationAPI location) {
        boolean arrival = location != here;
        if (arrival) {
            here = location;
            begun.clear(); // the clouds go on from where the game has them
        }
        for (PlanetAPI planet : location.getPlanets()) {
            World world = WORLDS.get(planet.getId());
            if (world == null || !(planet instanceof CampaignPlanet drawn) || !isUnchanged(planet, world)) {
                continue;
            }
            float[] sun = world.locked ? PlanetAxis.sun(planet) : null;
            if (world.locked && (sun == null || !GiantLooks.isOurs(planet))) {
                continue; // no star to turn to, or another mod's surface: without our hot side the game's glow would always be on the night side
            }
            Planet globe = drawn.getGraphics();
            Own own = new Own(globe, globe.getTilt(), globe.getPitch(), globe.getAngle(), globe.getCloudAngle());
            double moved = world.clouds * seconds;
            double clouds = begun.computeIfAbsent(planet.getId(), id -> own.cloudAngle - own.angle - moved) + moved;
            turned.add(own); // before the first change
            float angle = own.angle;
            if (world.locked) {
                TidalLock.Stand stand = TidalLock.facing(sun);
                globe.setTilt(stand.tilt());
                globe.setPitch(stand.pitch());
                globe.setAngle(angle = stand.angle());
                if (!glows && TidalLock.HEAT.equals(globe.getSpec().getGlowTexture())) {
                    glows = true; // before it is shown, so that it is hidden again whatever happens
                    heat.accept(true);
                }
            }
            globe.setCloudAngle((float) ((angle + clouds) % 360));
            if (arrival) {
                LOG.info(planet.getName() + (world.locked ? " always turns the same side to its star" : " has slow clouds"));
            }
        }
    }

    private static boolean isUnchanged(PlanetAPI planet, World world) {
        PlanetSpecAPI spec = planet.getSpec();
        return world.type.equals(spec.getPlanetType()) && spec.getRotation() == world.spin && spec.getCloudRotation() == world.cloudSpin;
    }

    private void putBack() {
        for (Own own : turned) {
            own.globe.setTilt(own.tilt);
            own.globe.setPitch(own.pitch);
            own.globe.setAngle(own.angle);
            own.globe.setCloudAngle(own.cloudAngle);
        }
        turned.clear();
        if (glows) {
            glows = false;
            heat.accept(false);
        }
    }
}
