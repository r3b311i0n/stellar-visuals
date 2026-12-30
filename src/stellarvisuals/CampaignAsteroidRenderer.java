package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignEngineLayers;
import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.CustomCampaignEntityAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.HiddenCacheEntityPlugin;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.terrain.AsteroidBeltTerrainPlugin;
import com.fs.starfarer.api.impl.campaign.terrain.AsteroidFieldTerrainPlugin;
import lunalib.lunaUtil.campaign.LunaCampaignRenderingPlugin;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

/**
 * Draws our rocks in place of the game's asteroids, and dust and pebbles in asteroid clusters.
 *
 * The game's own asteroid is hidden by setting its sensor fader to 0 right before the game draws it. The fader is
 * saved, so it is put back right after. Asteroids are never created, moved or removed: how many are near a fleet
 * decides how many there are in a battle.
 */
public class CampaignAsteroidRenderer implements LunaCampaignRenderingPlugin {

    private static final CampaignEngineLayers BEFORE_ASTEROIDS = CampaignEngineLayers.TERRAIN_4;
    private static final CampaignEngineLayers AFTER_ASTEROIDS = CampaignEngineLayers.TERRAIN_5;
    private static final CampaignEngineLayers BEFORE_DISGUISES = CampaignEngineLayers.TERRAIN_6B;
    private static final CampaignEngineLayers AFTER_DISGUISES = CampaignEngineLayers.TERRAIN_SLIPSTREAM;
    private static final Logger LOG = Global.getLogger(CampaignAsteroidRenderer.class);

    /** Everything the game draws between the two layers above. */
    private static final EnumSet<CampaignEngineLayers> DISGUISE_LAYERS =
            EnumSet.range(CampaignEngineLayers.BELOW_STATIONS, CampaignEngineLayers.TERRAIN_7A);

    /** Average radius of the game's asteroid pictures compared to the asteroid's radius. */
    private static final float VISIBLE_RADIUS = 0.89f;
    private static final float HIDDEN_CACHE_RADIUS = 16f;
    private static final float HIDDEN_CACHE_SPIN = 4f; // degrees per second

    /** Days per unit of radius for one turn of a cluster, like the asteroids in it. */
    private static final float ORBIT_DAYS = 0.075f;

    /** Something of the game's that is hidden for the moment, and the rock to draw instead. */
    private record Hidden(SectorEntityToken entity, float brightness, RockArt.Rock rock, float radius, float angle, float alpha) {}

    /** Direction towards the light, and its colour. */
    private record Light(float x, float y, Color colour) {}

    private final EnumSet<CampaignEngineLayers> layers =
            EnumSet.of(BEFORE_ASTEROIDS, AFTER_ASTEROIDS, BEFORE_DISGUISES, AFTER_DISGUISES);
    private final RingLight ringLight;
    private final ShadowRenderer shadows;
    private final Map<String, ClusterLayout> layouts = new HashMap<>();
    private List<Hidden> hidden = new ArrayList<>();
    private double seconds = 0;
    private double days = 0;
    private boolean broken = false;

    /** @param ringLight the one that lights the rings, so that rocks get the same light. @param shadows the one that darkens rings, for the same reason */
    CampaignAsteroidRenderer(RingLight ringLight, ShadowRenderer shadows) {
        this.ringLight = ringLight;
        this.shadows = shadows;
    }

    @Override
    public boolean isExpired() {
        return false;
    }

    @Override
    public void advance(float amount) {
        seconds += amount;
        days += Global.getSector().getClock().convertToDays(amount);
    }

    @Override
    public EnumSet<CampaignEngineLayers> getActiveLayers() {
        return layers;
    }

    @Override
    public void render(CampaignEngineLayers layer, ViewportAPI viewport) {
        List<Hidden> rocks = restore(); // first, so that everything is back whatever went wrong before
        if (broken) {
            return;
        }
        try {
            draw(layer, rocks, viewport);
        } catch (RuntimeException | LinkageError e) {
            broken = true;
            restore();
            LOG.error("Asteroids on the map have the game's look until a game is loaded again", e);
            shadows.stop(e);
        }
    }

    /**
     * Whether our rocks take the place of the game's asteroids, which can't get dark in shadows. Only while the game is drawing. The setting is
     * read every frame so changes in the settings menu show immediately.
     */
    static boolean isOn() {
        return ModSettings.isOn("svfx_asteroidsCampaign") && RockShader.isUsable();
    }

    private void draw(CampaignEngineLayers layer, List<Hidden> rocks, ViewportAPI viewport) {
        if (layer == AFTER_ASTEROIDS || layer == AFTER_DISGUISES) {
            draw(rocks);
            return;
        }

        LocationAPI location = Global.getSector().getCurrentLocation();
        if (location == null || !isOn()) {
            return;
        }
        if (layer == BEFORE_ASTEROIDS) {
            drawClusters(location, viewport);
            hideAsteroids(location, viewport);
        } else {
            hideDisguises(location, viewport);
        }
    }

    /** Gives everything hidden its own brightness back, and returns what was hidden. */
    private List<Hidden> restore() {
        List<Hidden> restored = hidden;
        for (Hidden h : restored) {
            h.entity.forceSensorFaderBrightness(h.brightness);
        }
        hidden = new ArrayList<>();
        return restored;
    }

    private void hide(SectorEntityToken entity, RockArt.Rock rock, float radius, float angle, float alpha) {
        hidden.add(new Hidden(entity, entity.getSensorFaderBrightness(), rock, radius, angle, alpha));
        entity.forceSensorFaderBrightness(0f);
    }

    private void draw(List<Hidden> rocks) {
        if (rocks.isEmpty()) {
            return;
        }
        RockShader shader = RockShader.get();
        shader.begin(false);
        try {
            for (Hidden h : rocks) {
                Light light = light(h.entity);
                Vector2f at = h.entity.getLocation();
                shader.draw(h.rock, at.x, at.y, h.radius, h.angle, light.x, light.y, light.colour, h.alpha);
            }
        } finally {
            shader.end();
        }
    }

    // ---------------------------------------------------------------- asteroids

    private void hideAsteroids(LocationAPI location, ViewportAPI viewport) {
        for (SectorEntityToken asteroid : location.getAsteroids()) {
            float alpha = viewport.getAlphaMult() * asteroid.getSensorFaderBrightness();
            float radius = asteroid.getRadius();
            if (alpha <= 0f || radius <= 0f || !viewport.isNearViewport(asteroid.getLocation(), radius * 2f)) {
                continue;
            }
            // Asteroids are made anew on every game load, so there is nothing more permanent to choose by.
            int hash = System.identityHashCode(asteroid);
            RockArt.Material material = asteroid.getOrbitFocus() instanceof CampaignTerrainAPI terrain && isCluster(terrain)
                    ? RockArt.inCluster(RockArt.ofCluster(terrain.getId()), hash) : RockArt.outsideClusters(hash);
            float drawn = radius * VISIBLE_RADIUS;
            hide(asteroid, RockArt.pick(material, hash, drawn), drawn, asteroid.getFacing(), alpha);
        }
    }

    private static boolean isCluster(CampaignTerrainAPI terrain) {
        return terrain.getPlugin() instanceof AsteroidFieldTerrainPlugin;
    }

    // ---------------------------------------------------------------- objects that look like asteroids

    /** Hidden caches and a few others pose as asteroids. With the old look they would stand out from ours. */
    private void hideDisguises(LocationAPI location, ViewportAPI viewport) {
        for (CustomCampaignEntityAPI entity : location.getCustomEntities()) {
            boolean cache = entity.getCustomPlugin() instanceof HiddenCacheEntityPlugin;
            if (!cache && !isAsteroidPicture(entity.getCustomEntityType())) {
                continue;
            }
            // The game draws nothing at 0, so neither may we: that would show things the player hasn't found.
            float visible = viewport.getAlphaMult() * entity.getSensorFaderBrightness() * entity.getSensorContactFaderBrightness();
            if (visible <= 0f || !viewport.isNearViewport(entity.getLocation(), 100f)
                    || !DISGUISE_LAYERS.containsAll(entity.getActiveLayers())) {
                continue;
            }

            int hash = entity.getId().hashCode();
            float radius = HIDDEN_CACHE_RADIUS;
            float angle = entity.getFacing();
            if (cache) {
                angle = (float) ((hash % 360 + seconds * HIDDEN_CACHE_SPIN) % 360);
            } else {
                radius = (entity.getCustomEntitySpec().getSpriteWidth() + entity.getCustomEntitySpec().getSpriteHeight()) / 4f;
            }
            radius *= VISIBLE_RADIUS;
            hide(entity, RockArt.pick(RockArt.outsideClusters(hash), hash, radius), radius, angle,
                    cache ? viewport.getAlphaMult() : visible);
        }
    }

    /** The custom entities whose picture is one of the game's asteroids: a vanilla one, and one of Secrets of the Frontier. */
    private static boolean isAsteroidPicture(String type) {
        return "asteroid_base".equals(type) || "sotf_askoniaprobe".equals(type);
    }

    // ---------------------------------------------------------------- dust and pebbles

    private void drawClusters(LocationAPI location, ViewportAPI viewport) {
        for (CampaignTerrainAPI terrain : location.getTerrainCopy()) {
            if (!(terrain.getPlugin() instanceof AsteroidFieldTerrainPlugin field) || field.params == null) {
                continue;
            }
            float radius = field.params.bandWidthInEngine; // the cluster's radius, despite its name
            if (radius > 0f && viewport.isNearViewport(terrain.getLocation(), radius + 100f)) {
                drawCluster(terrain, radius, viewport);
            }
        }
    }

    private void drawCluster(CampaignTerrainAPI terrain, float radius, ViewportAPI viewport) {
        ClusterLayout layout = layouts.get(terrain.getId());
        if (layout == null || layout.radius != radius) {
            layout = new ClusterLayout(terrain.getId().hashCode(), radius);
            layouts.put(terrain.getId(), layout);
        }

        RockArt.Material material = RockArt.ofCluster(terrain.getId());
        Light light = light(terrain);
        Vector2f centre = terrain.getLocation();
        double turned = -days / (radius * ORBIT_DAYS) * 360; // the game's orbits run clockwise
        float angle = (float) (turned % 360);
        float cos = (float) Math.cos(Math.toRadians(angle));
        float sin = (float) Math.sin(Math.toRadians(angle));

        float dustAlpha = viewport.getAlphaMult() * ClusterLayout.DUST_ALPHA * ModSettings.strength("svfx_clusterDust");
        if (dustAlpha > 0f) {
            SpriteAPI dust = RockArt.dust();
            dust.setNormalBlend();
            dust.setColor(times(material.dust, light.colour));
            dust.setAlphaMult(Math.min(1f, dustAlpha));
            for (ClusterLayout.Piece piece : layout.dust) {
                float x = centre.x + piece.x() * cos - piece.y() * sin;
                float y = centre.y + piece.x() * sin + piece.y() * cos;
                if (isInView(viewport, x, y, piece.size())) {
                    dust.setSize(piece.size(), piece.size());
                    dust.setAngle(piece.angle() + angle);
                    dust.renderAtCenter(x, y);
                }
            }
        }

        // Zoomed far out, pebbles are too small to see.
        float pebbleAlpha = viewport.getAlphaMult() * ClusterLayout.PEBBLE_ALPHA * Math.min(1f, 4f - viewport.getViewMult());
        if (pebbleAlpha <= 0f) {
            return;
        }
        RockShader shader = RockShader.get();
        shader.begin(false);
        try {
            for (ClusterLayout.Piece piece : layout.pebbles) {
                float x = centre.x + piece.x() * cos - piece.y() * sin;
                float y = centre.y + piece.x() * sin + piece.y() * cos;
                if (isInView(viewport, x, y, piece.size())) {
                    shader.draw(RockArt.pebble(material, piece.picture()), x, y, piece.size(), piece.angle() + angle,
                            light.x, light.y, light.colour, pebbleAlpha);
                }
            }
        } finally {
            shader.end();
        }
    }

    private static boolean isInView(ViewportAPI viewport, float x, float y, float margin) {
        return x > viewport.getLLX() - margin && x < viewport.getLLX() + viewport.getVisibleWidth() + margin
                && y > viewport.getLLY() - margin && y < viewport.getLLY() + viewport.getVisibleHeight() + margin;
    }

    private static Color times(Color a, Color b) {
        return new Color(a.getRed() * b.getRed() / 255, a.getGreen() * b.getGreen() / 255, a.getBlue() * b.getBlue() / 255);
    }

    // ---------------------------------------------------------------- light

    /**
     * Rocks get the same light as what surrounds them. For clusters that is the light of the cluster itself, which can
     * come from another star than the game uses for its asteroids. For belts it is that of the bands (see RingLight). Only the place decides about
     * shadows, so that hidden caches get as dark as the asteroids around them.
     */
    private Light light(SectorEntityToken entity) {
        CampaignTerrainAPI home = entity.getOrbitFocus() instanceof CampaignTerrainAPI terrain ? terrain : null;
        SectorEntityToken lit = home != null && isCluster(home) ? home : entity;
        StarSystemAPI system = entity.getContainingLocation() instanceof StarSystemAPI s ? s : null;

        SectorEntityToken source = lit.getLightSource();
        if (source == null && system != null) {
            source = system.getStar(); // rocks that just hit a fleet have no light of their own
        }
        boolean canBeWarm = true;
        if (lit != home && home != null && home.getPlugin() instanceof AsteroidBeltTerrainPlugin) {
            SectorEntityToken centre = home.getOrbitFocus();
            if (centre instanceof PlanetAPI star && star.isStar()) {
                source = star;
            }
            canBeWarm = centre == source; // the bands around planets never are
        }

        Color colour = lit.getLightColor();
        if (colour == null && system != null) {
            colour = system.getLightColor();
        }
        if (colour == null) {
            colour = Color.WHITE;
        }
        if (canBeWarm && ringLight.isWarm(source)) {
            colour = RingLight.warmed(colour);
        }
        float left = shadows.lightLeft(entity.getLocation().x, entity.getLocation().y);
        if (left < 1f) {
            colour = new Color(Math.round(colour.getRed() * left), Math.round(colour.getGreen() * left), Math.round(colour.getBlue() * left), colour.getAlpha());
        }

        if (source == null || source.hasTag(Tags.AMBIENT_LS)) {
            return new Light(0f, 0f, colour);
        }
        float x = source.getLocation().x - entity.getLocation().x;
        float y = source.getLocation().y - entity.getLocation().y;
        float distance = (float) Math.sqrt(x * x + y * y);
        return distance < 1f ? new Light(0f, 0f, colour) : new Light(x / distance, y / distance, colour);
    }
}
