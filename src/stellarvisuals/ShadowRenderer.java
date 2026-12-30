package stellarvisuals;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.RingBandAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.combat.ViewportAPI;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;
import org.dark.shaders.util.ShaderLib;
import org.lwjgl.util.vector.Vector2f;

/**
 * Lets planets and moons cast shadows on their rings and on each other. A planet and all that orbits it are a family, and shadows only fall
 * within one. Rings around stars get none, as the user wanted. Without our asteroids there are no shadows at all, because the game's own would
 * stay lit in them. Only reads.
 */
public class ShadowRenderer implements LunaCampaignRenderingPlugin {

    private static final Logger LOG = Global.getLogger(ShadowRenderer.class);

    private static final CampaignEngineLayers BEFORE_PLANETS = CampaignEngineLayers.TERRAIN_2;
    /** Directly above the planets and right before the rings. Auroras come later on the same layer, they shine in shadows too. */
    private static final CampaignEngineLayers AFTER_PLANETS = CampaignEngineLayers.TERRAIN_3;
    /** Right after the rings, and before the asteroids. */
    private static final CampaignEngineLayers AFTER_RINGS = CampaignEngineLayers.TERRAIN_4;

    /** Asteroids can be a little outside the bands of their belt. */
    private static final float ROCKS = 100f;
    /** Moons of moons of moons: far more than any system has. */
    private static final int GENERATIONS = 9;

    private static final LazyShader<Shadow> SHADOW = new LazyShader<>(() -> ShaderFiles.load("svfx_shadow.vert", null, "svfx_shadow.frag"), Shadow::new);

    /** The rings around one planet or moon. @param all also those of others that reach into them. @param own the ones that get shadows */
    private record Rings(Shadow.Body middle, float reach, List<Shadow.Sun> suns, List<Shadow.Body> casters, List<RingBandAPI> all, List<RingBandAPI> own) {}

    /** A planet or moon that shadows can fall on. @param air how far its atmosphere reaches from the middle */
    private record World(PlanetAPI planet, Shadow.Body body, float air, List<Shadow.Sun> suns, List<Shadow.Body> casters) {}

    private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(AFTER_PLANETS, AFTER_RINGS);
    private final RingLight ringLight;
    /** Those in view, from the layer before the planets until they are darkened. */
    private List<World> worlds = List.of();
    /** Those in view, from the layer before the planets until the next frame. */
    private List<Rings> rings = List.of();
    private float strength = 0f;
    private boolean skyKept = false, broken = false;
    private LocationAPI logged;

    ShadowRenderer(RingLight ringLight) {
        this.ringLight = ringLight;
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
        if (broken) {
            return;
        }
        try {
            if (layer == AFTER_PLANETS) {
                List<World> now = worlds;
                worlds = List.of();
                for (World world : now) {
                    float[] light = PlanetAxis.sun(world.planet);
                    if (light != null) {
                        SHADOW.get().drawWorld(world.body, world.air, light, world.suns, world.casters, strength * viewport.getAlphaMult());
                    }
                }
            } else if (layer == AFTER_RINGS && skyKept) {
                skyKept = false;
                for (Rings r : rings) {
                    Shadow shadow = SHADOW.get();
                    shadow.drawRings(r.middle.x(), r.middle.y(), r.reach, r.suns, r.casters, strength,
                            () -> ringLight.drawAgain(r.all, viewport, ring -> shadow.next(r.own.contains(ring))));
                }
            }
        } catch (RuntimeException | LinkageError e) {
            stop(e);
        }
    }

    /** Also if our asteroids fail. */
    void stop(Throwable e) {
        broken = true;
        worlds = List.of();
        rings = List.of(); // asteroids are lit again, too
        LOG.error("Planets cast no shadows until a game is loaded again", e);
    }

    /**
     * Finds out where shadows fall, and keeps what lies below the planets and below the rings. A renderer of its own, because it has to come
     * after all others on these layers.
     */
    static class Before implements LunaCampaignRenderingPlugin {

        private final EnumSet<CampaignEngineLayers> layers = EnumSet.of(BEFORE_PLANETS, AFTER_PLANETS);
        private final ShadowRenderer shadows;

        Before(ShadowRenderer shadows) {
            this.shadows = shadows;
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
            if (shadows.broken) {
                return;
            }
            try {
                if (layer == BEFORE_PLANETS) {
                    shadows.find(viewport);
                    if (!shadows.worlds.isEmpty()) {
                        SHADOW.get().keepGround();
                    }
                } else if (layer == AFTER_PLANETS && !shadows.rings.isEmpty()) {
                    SHADOW.get().keepSky();
                    shadows.skyKept = true;
                }
            } catch (RuntimeException | LinkageError e) {
                shadows.stop(e);
            }
        }
    }

    /** @return how much light asteroids at this place get, 1 without a shadow. Only the place counts, and only near rings that shadows are drawn on */
    float lightLeft(float x, float y) {
        for (Rings r : rings) {
            float dx = x - r.middle.x(), dy = y - r.middle.y(), reach = r.reach + ROCKS;
            if (dx * dx + dy * dy < reach * reach) {
                return 1f - strength * Shadow.hidden(x, y, 0f, r.suns, r.casters);
            }
        }
        return 1f;
    }

    private void find(ViewportAPI viewport) {
        worlds = List.of();
        rings = List.of();
        skyKept = false;
        LocationAPI location = Global.getSector().getCurrentLocation();
        if (location == null || location.isHyperspace() || !ShaderLib.areShadersAllowed()) {
            return;
        }
        // The setting is read every frame so changes in the settings menu show immediately
        strength = Math.max(0f, Math.min(1f, ModSettings.strength("svfx_shadowStrength", Shadow.DARK)));
        if (strength <= 0f || !CampaignAsteroidRenderer.isOn() || SHADOW.get() == null) {
            return;
        }
        List<Shadow.Sun> stars = stars(location);
        Map<PlanetAPI, List<PlanetAPI>> families = families(location);
        List<RingBandAPI> bands = bands(location);
        if (logged != location) {
            logged = location;
            LOG.info("Shadows in " + location.getName() + ": " + families.values().stream().filter(f -> f.size() > 1).count() + " planets with moons, "
                    + bands.stream().filter(ring -> isWorld(ring.getFocus())).map(RingBandAPI::getFocus).distinct().count() + " with rings");
        }

        worlds = new ArrayList<>();
        rings = new ArrayList<>();
        for (Map.Entry<PlanetAPI, List<PlanetAPI>> family : families.entrySet()) {
            PlanetAPI host = family.getKey();
            if (!(host.getLightSource() instanceof PlanetAPI star) || !star.isStar() || star.getSpec().isNebulaCenter()) {
                continue; // light comes from everywhere, as in nebulas
            }
            Vector2f middle = host.getLocation();
            List<Shadow.Sun> suns = Shadow.shares(stars, middle.x, middle.y);
            List<PlanetAPI> members = family.getValue();
            List<Shadow.Body> bodies = new ArrayList<>();
            for (PlanetAPI world : members) {
                bodies.add(new Shadow.Body(world.getLocation().x, world.getLocation().y, world.getRadius()));
            }
            for (int i = 0; i < bodies.size(); i++) {
                findWorld(members.get(i), bodies.get(i), suns, bodies, viewport);
                findRings(members.get(i), bodies.get(i), suns, bodies, bands, viewport);
            }
        }
    }

    private void findWorld(PlanetAPI world, Shadow.Body body, List<Shadow.Sun> suns, List<Shadow.Body> bodies, ViewportAPI viewport) {
        float thickness = world.getSpec().getAtmosphereThickness();
        float air = thickness <= 0f ? body.radius() : body.radius() + 0.6f * Math.max(body.radius() * thickness, world.getSpec().getAtmosphereThicknessMin());
        if (bodies.size() < 2 || body.radius() <= 0f || !viewport.isNearViewport(world.getLocation(), air)) {
            return;
        }
        List<Shadow.Body> casters = Shadow.onWorld(body, air, suns, bodies);
        if (!casters.isEmpty()) {
            worlds.add(new World(world, body, air, suns, casters));
        }
    }

    private void findRings(PlanetAPI world, Shadow.Body body, List<Shadow.Sun> suns, List<Shadow.Body> bodies, List<RingBandAPI> bands, ViewportAPI viewport) {
        List<RingBandAPI> own = new ArrayList<>();
        float reach = 0f;
        for (RingBandAPI ring : bands) {
            if (ring.getFocus() == world) {
                own.add(ring);
                reach = Math.max(reach, outer(ring));
            }
        }
        if (own.isEmpty() || !viewport.isNearViewport(world.getLocation(), reach + ROCKS)) {
            return;
        }
        List<RingBandAPI> all = new ArrayList<>();
        for (RingBandAPI ring : bands) {
            float away = Vector2f.sub(ring.getLocation(), world.getLocation(), null).length(), corner = 1.42f * reach; // a square is drawn
            if (own.contains(ring) || away - corner < outer(ring) && away + corner > ring.getMiddleRadius() - ring.getBandWidthInEngine()) {
                all.add(ring);
            }
        }
        rings.add(new Rings(body, reach, suns, Shadow.onRings(body, reach, suns, bodies), all, own));
    }

    /** Half of its width would do for all but spirals. */
    private static float outer(RingBandAPI ring) {
        return ring.getMiddleRadius() + ring.getBandWidthInEngine();
    }

    private static List<Shadow.Sun> stars(LocationAPI location) {
        List<Shadow.Sun> stars = new ArrayList<>();
        for (PlanetAPI planet : location.getPlanets()) {
            if (planet.isStar() && !planet.getSpec().isNebulaCenter() && planet.getRadius() > 0f) {
                float radius = StarLooks.isBlackHole(planet) ? planet.getRadius() * Shadow.DISC : planet.getRadius();
                stars.add(new Shadow.Sun(planet.getLocation().x, planet.getLocation().y, radius, 0f));
            }
        }
        return stars;
    }

    /** @return each planet that goes around a star or the middle of the system, with itself and all that goes around it */
    private static Map<PlanetAPI, List<PlanetAPI>> families(LocationAPI location) {
        Map<PlanetAPI, List<PlanetAPI>> families = new LinkedHashMap<>();
        for (PlanetAPI planet : location.getPlanets()) {
            if (isWorld(planet)) {
                PlanetAPI host = planet;
                for (int i = 0; i < GENERATIONS && isWorld(host.getOrbitFocus()); i++) {
                    host = (PlanetAPI) host.getOrbitFocus();
                }
                families.computeIfAbsent(host, h -> new ArrayList<>()).add(planet);
            }
        }
        return families;
    }

    private static boolean isWorld(SectorEntityToken entity) {
        return entity instanceof PlanetAPI planet && !planet.isStar();
    }

    /** All of them, in the order in which the game draws them. */
    private static List<RingBandAPI> bands(LocationAPI location) {
        List<RingBandAPI> bands = new ArrayList<>();
        for (SectorEntityToken entity : location.getAllEntities()) {
            if (entity instanceof RingBandAPI ring) {
                bands.add(ring);
            }
        }
        return bands;
    }
}
