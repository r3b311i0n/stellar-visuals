package stellarvisuals;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.campaign.CampaignPlanet;
import com.fs.starfarer.loading.specs.PlanetSpec;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;

/**
 * Gives stars of the same type different surfaces and lets them stand at different angles. Only stars that still have the picture of their type:
 * Unknown Skies has already given many others one of their own. Nothing of it is saved, see PlanetCopy.
 */
public class StarPainter implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(StarPainter.class);

    /** Right before the stars are drawn. */
    private static final CampaignEngineLayers BEFORE_PLANETS = CampaignEngineLayers.TERRAIN_2;
    /** Frames in which all systems are looked at once, a few in each. Some only appear during a game, for example in the Abyss. */
    private static final int REPAINT = 60;
    /** How far a star leans to a side and towards the viewer at most, in degrees. Nodding further shows the pole, where the game's coarse sphere tears the picture. */
    private static final float LEAN = 25f, NOD = 8f;

    private static final String FOLDER = "graphics/svfx/stars/svfx_star_";
    /** All with the same average colour within a type, see tools/make_star_surfaces.py. The first one is also the picture of the type. */
    private static final Map<String, List<String>> PICTURES = Map.of(
            "star_yellow", List.of("yellow", "yellow_2"),
            "star_white", List.of("white", "white_2"),
            "star_orange", List.of("orange", "orange_2"),
            "star_orange_giant", List.of("orange_giant"),
            "star_red_dwarf", List.of("red", "red_dwarf_2"),
            "star_red_giant", List.of("red_giant", "red_giant_2"),
            "star_red_supergiant", List.of("red_supergiant"),
            "star_blue_giant", List.of("blue", "blue_2"),
            "star_blue_supergiant", List.of("blue_supergiant"),
            "star_browndwarf", List.of("brown", "brown_2"));

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BEFORE_PLANETS);
    /** The copies we gave, by the ID of the star. */
    private final Map<String, PlanetSpec> painted = new HashMap<>();
    private int frames = 0;
    private boolean broken = false;

    /** @return the paths of all pictures */
    static Set<String> pictures() {
        Set<String> paths = new HashSet<>();
        PICTURES.values().forEach(names -> names.forEach(name -> paths.add(path(name))));
        return paths;
    }

    private static String path(String name) {
        return FOLDER + name + ".jpg";
    }

    /** Paints all systems at once, because after a jump the game draws the new system before it calls us. */
    void start() {
        try {
            paintSystems(1);
            Map<String, Integer> counts = new TreeMap<>();
            painted.values().forEach(copy -> counts.merge(copy.getTexture().replace(FOLDER, "").replace(".jpg", ""), 1, Integer::sum));
            LOG.info("Star surfaces: " + counts);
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
            paint(location);
            paintSystems(frames++ == 0 ? 1 : REPAINT);
        } catch (RuntimeException | LinkageError e) {
            fail(e);
        }
    }

    private void fail(Throwable e) {
        broken = true;
        LOG.error("Stars keep the surface of their type until a game is loaded again", e);
        try {
            for (StarSystemAPI system : Global.getSector().getStarSystems()) {
                for (PlanetAPI planet : system.getPlanets()) {
                    PlanetCopy.takeBack(planet, painted.get(planet.getId()));
                }
            }
            painted.clear();
        } catch (RuntimeException | LinkageError again) {
            LOG.error("Some stars may keep the look they have", again);
        }
    }

    /**
     * Also the systems the player isn't in: their stars show in hyperspace.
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
        if (location.getPlanets().stream().noneMatch(this::needsCopy)) {
            return;
        }
        // Twins look different. All of a system count, also those that still have their copy, and the order must not depend on the game's list
        Map<String, PlanetAPI> all = new TreeMap<>();
        location.getPlanets().stream().filter(planet -> planet.isStar() && isOurs(planet)).forEach(planet -> all.put(planet.getId(), planet));
        Set<String> used = new HashSet<>();
        for (PlanetAPI planet : all.values()) {
            List<String> pictures = PICTURES.get(planet.getSpec().getPlanetType());
            String picture = StarLooks.unused(pictures, (int) (StarLooks.seed(planet.getId() + "surface") * pictures.size()), used);
            used.add(picture);
            if (needsCopy(planet)) {
                painted.put(planet.getId(), dress((CampaignPlanet) planet, path(picture)));
            }
        }
    }

    /** The game replaces our copy when something about the star changes. */
    private boolean needsCopy(PlanetAPI planet) {
        return planet.isStar() && planet instanceof CampaignPlanet star && star.getGraphics().getSpec() != painted.get(planet.getId()) && isOurs(planet);
    }

    /** A normal star with the picture of its type, which is ours. */
    private static boolean isOurs(PlanetAPI star) {
        return PICTURES.containsKey(star.getSpec().getPlanetType()) && StarLooks.hasOurPicture(star.getSpec()) && StarLooks.isNormal(star);
    }

    /** @return the changed copy that the star is drawn with from now on */
    static PlanetSpec dress(CampaignPlanet star, String picture) {
        String id = star.getId();
        return PlanetCopy.give(star, copy -> {
            copy.setTexture(picture);
            copy.setTilt(copy.getTilt() + (StarLooks.seed(id + "lean") * 2f - 1f) * LEAN + (StarLooks.seed(id + "flipped") < 0.5f ? 180f : 0f));
            copy.setPitch(copy.getPitch() + (StarLooks.seed(id + "nod") * 2f - 1f) * NOD);
        });
    }
}
