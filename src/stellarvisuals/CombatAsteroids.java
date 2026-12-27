package stellarvisuals;

import java.awt.Color;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignTerrainAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.PlanetAPI;
import com.fs.starfarer.api.combat.BaseCombatLayeredRenderingPlugin;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatAsteroidAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEngineLayers;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.impl.campaign.terrain.AsteroidFieldTerrainPlugin;
import com.fs.starfarer.api.util.Misc;
import org.apache.log4j.Logger;
import org.lwjgl.util.vector.Vector2f;

/**
 * Gives asteroids in combat our pictures, with a bright side that stays towards the star, and adds debris when they
 * are hit or destroyed.
 *
 * The game takes hitbox, hit points and mass from the size of its own picture when it creates an asteroid, and never
 * looks at the picture again. So the picture may only be swapped on asteroids that already exist.
 */
public class CombatAsteroids extends BaseEveryFrameCombatPlugin {

    private static final Logger LOG = Global.getLogger(CombatAsteroids.class);

    /** The game's asteroids. Asteroids with any other picture belong to another mod and are left alone. */
    private static final List<String> VANILLA = List.of("asteroid1", "asteroid2", "asteroid3", "asteroid4",
            "ring_asteroid00", "ring_asteroid01", "ring_asteroid02", "ring_asteroid03");

    /** Hitbox radius of an asteroid, compared to the average of half the width and half the height of its picture. */
    private static final float HITBOX = 0.87f;

    /** How far outside a cluster a battle can be and still have rocks of its material. */
    private static final float CLUSTER_MARGIN = 500f;

    /** The game removes asteroids that drift further than this off the map. */
    private static final float MAP_MARGIN = 300f;

    @Override
    public void init(CombatEngineAPI engine) {
        if (engine == null || !ModSettings.isOn("svfx_asteroidsCombat")) {
            return;
        }
        try {
            engine.addLayeredRenderingPlugin(new Renderer(engine));
        } catch (RuntimeException | LinkageError e) {
            LOG.error("Asteroids keep the game's look in this battle", e);
        }
    }

    private static final class Asteroid {
        final CombatEntityAPI entity;
        final SpriteAPI sprite;
        final RockArt.Rock rock;
        final float radius;
        final float fullHitpoints;
        final Vector2f velocity;
        final RockDebris.Damage damage = new RockDebris.Damage();
        float hitpoints;
        Color colour; // the game's own, while it is hidden

        Asteroid(CombatEntityAPI entity, SpriteAPI sprite, RockArt.Rock rock, float radius) {
            this.entity = entity;
            this.sprite = sprite;
            this.rock = rock;
            this.radius = radius;
            this.hitpoints = entity.getHitpoints();
            this.fullHitpoints = hitpoints; // getMaxHitpoints() is 0 for asteroids
            this.velocity = new Vector2f(entity.getVelocity());
        }
    }

    private static final class Renderer extends BaseCombatLayeredRenderingPlugin {

        private static final CombatEngineLayers BEFORE = CombatEngineLayers.UNDER_SHIPS_LAYER;
        private static final CombatEngineLayers ROCKS = CombatEngineLayers.ASTEROIDS_LAYER;
        private static final CombatEngineLayers AFTER = CombatEngineLayers.CAPITAL_SHIPS_LAYER;

        private final CombatEngineAPI engine;
        private final Map<CombatEntityAPI, Asteroid> asteroids = new IdentityHashMap<>();
        private final Set<Integer> vanillaTextures = new HashSet<>();
        private final List<Asteroid> hidden = new ArrayList<>();
        private final RockDebris debris = new RockDebris();
        private RockArt.Material clusterMaterial;
        private Vector2f toLight; // null until the first frame, when the engine knows what kind of battle this is
        private boolean logged = false, broken = false;

        Renderer(CombatEngineAPI engine) {
            this.engine = engine;
            for (String name : VANILLA) {
                vanillaTextures.add(Global.getSettings().getSprite("graphics/asteroids/" + name + ".png").getTextureId());
            }
        }

        private void findSurroundings() {
            // The title screen and missions have no fleet.
            CampaignFleetAPI fleet = engine.isInCampaign() ? Global.getSector().getPlayerFleet() : null;
            LocationAPI location = fleet == null ? null : fleet.getContainingLocation();
            toLight = directionToLight(location, fleet);
            clusterMaterial = clusterMaterial(location, fleet);
        }

        @Override
        public EnumSet<CombatEngineLayers> getActiveLayers() {
            return EnumSet.of(BEFORE, ROCKS, AFTER);
        }

        @Override
        public float getRenderRadius() {
            return 1e7f; // always on screen
        }

        // Not called while the game is paused.
        @Override
        public void advance(float amount) {
            if (broken) {
                return;
            }
            try {
                watch(amount);
            } catch (RuntimeException | LinkageError e) {
                giveUp(e);
            }
        }

        private void watch(float amount) {
            for (Iterator<Asteroid> it = asteroids.values().iterator(); it.hasNext(); ) {
                Asteroid a = it.next();
                float now = a.entity.getHitpoints();
                boolean gone = a.entity.wasRemoved();
                if (gone) {
                    it.remove();
                    if (now <= 0f && isOnMap(a.entity.getLocation())) {
                        debris.breakUp(a.rock.material, a.entity.getLocation(), a.velocity, a.radius);
                    }
                } else if (now > 0f && now < a.hitpoints && a.fullHitpoints > 0f) {
                    // Not at 0: rocks that drift off the map have that for one frame before the game removes them.
                    debris.hit(a.damage, a.rock.material, a.entity.getLocation(), a.velocity, a.entity.getVelocity(), a.radius,
                            (a.hitpoints - now) / a.fullHitpoints);
                }
                a.hitpoints = now;
                a.velocity.set(a.entity.getVelocity());
                a.damage.sincePuff += amount;
            }
            debris.advance(amount);
        }

        /** Asteroids that leave the map are removed with 0 hit points too, but they aren't destroyed. */
        private boolean isOnMap(Vector2f at) {
            return Math.abs(at.x) < engine.getMapWidth() / 2f + MAP_MARGIN
                    && Math.abs(at.y) < engine.getMapHeight() / 2f + MAP_MARGIN;
        }

        @Override
        public void render(CombatEngineLayers layer, ViewportAPI viewport) {
            if (broken) {
                return;
            }
            try {
                draw(layer, viewport);
            } catch (RuntimeException | LinkageError e) {
                giveUp(e);
            }
        }

        /** The game draws those that already have our picture as it is, without the light of the star. */
        private void giveUp(Throwable e) {
            broken = true;
            showAgain();
            LOG.error("Asteroids have the game's drawing for the rest of this battle", e);
        }

        private void draw(CombatEngineLayers layer, ViewportAPI viewport) {
            if (toLight == null) {
                findSurroundings();
            }
            if (layer == ROCKS) {
                debris.renderDust(viewport);
                if (!hidden.isEmpty()) {
                    draw(viewport);
                }
                debris.renderRocks(viewport, toLight);
                return;
            }
            showAgain();
            if (layer == BEFORE) {
                adopt();
                if (RockShader.isUsable()) {
                    hide(viewport);
                }
            }
        }

        /** Gives new asteroids our picture, at the size of the old one. Without the shader, the game draws it as it is. */
        private void adopt() {
            float largestChange = 0f;
            int adopted = 0;
            for (CombatEntityAPI entity : engine.getAsteroids()) {
                if (asteroids.containsKey(entity) || entity.getCollisionClass() == CollisionClass.NONE
                        || !(entity instanceof CombatAsteroidAPI asteroid)) {
                    continue;
                }
                SpriteAPI sprite = asteroid.getSpriteAPI();
                if (sprite == null || !vanillaTextures.contains(sprite.getTextureId())) {
                    continue;
                }

                float before = entity.getCollisionRadius() + entity.getHitpoints() + entity.getMass();
                float radius = (sprite.getWidth() + sprite.getHeight()) / 4f * HITBOX;
                int hash = System.identityHashCode(entity);
                RockArt.Material material = clusterMaterial == null
                        ? RockArt.outsideClusters(hash) : RockArt.inCluster(clusterMaterial, hash);
                RockArt.Rock rock = RockArt.pick(material, hash, radius);
                float half = radius * RockArt.EXTENT;
                sprite.setTexture(rock.path);
                sprite.setSize(2f * half, 2f * half);
                sprite.setCenter(half, half);
                asteroids.put(entity, new Asteroid(entity, sprite, rock, radius));

                adopted++;
                largestChange = Math.max(largestChange,
                        Math.abs(entity.getCollisionRadius() + entity.getHitpoints() + entity.getMass() - before));
            }
            if (adopted > 0 && !logged) {
                logged = true;
                LOG.info(adopted + " asteroids given new pictures, change to hitbox, hit points and mass: " + largestChange);
            }
        }

        /** An invisible colour hides only the game's own drawing. GraphicsLib still adds weapon light to the rock. */
        private void hide(ViewportAPI viewport) {
            for (Asteroid a : asteroids.values()) {
                if (viewport.isNearViewport(a.entity.getLocation(), a.radius * 2f)) {
                    a.colour = a.sprite.getColor();
                    a.sprite.setColor(Misc.setAlpha(a.colour, 0));
                    hidden.add(a);
                }
            }
        }

        private void showAgain() {
            for (Asteroid a : hidden) {
                a.sprite.setColor(a.colour);
            }
            hidden.clear();
        }

        private void draw(ViewportAPI viewport) {
            RockShader shader = RockShader.get();
            shader.begin(true);
            try {
                for (Asteroid a : hidden) {
                    Vector2f at = a.entity.getLocation();
                    shader.draw(a.rock, at.x, at.y, a.radius, a.entity.getFacing(), toLight.x, toLight.y, a.colour,
                            viewport.getAlphaMult() * a.sprite.getAlphaMult() * a.colour.getAlpha() / 255f);
                }
            } finally {
                shader.end();
            }
        }

        /** Same as GraphicsLib's sunlight on ships: from the brightest star, or from the upper right if there is none. */
        private static Vector2f directionToLight(LocationAPI location, CampaignFleetAPI fleet) {
            Vector2f best = new Vector2f(0.7071f, 0.7071f);
            float brightest = 0f;
            if (location != null && !location.isHyperspace()) {
                for (PlanetAPI star : location.getPlanets()) {
                    if (!star.isStar()) {
                        continue;
                    }
                    Vector2f offset = Vector2f.sub(star.getLocation(), fleet.getLocation(), null);
                    float distance = offset.length();
                    float size = star.getRadius() + 350f;
                    float brightness = (float) Math.sqrt(star.getRadius() / 500f) * size / (distance + size);
                    if (distance > 1f && brightness > brightest) {
                        brightest = brightness;
                        best.set(offset.x / distance, offset.y / distance);
                    }
                }
            }
            return best;
        }

        /** The material of the nearest cluster around the battle, or null. */
        private static RockArt.Material clusterMaterial(LocationAPI location, CampaignFleetAPI fleet) {
            RockArt.Material material = null;
            float nearest = CLUSTER_MARGIN;
            if (location != null) {
                for (CampaignTerrainAPI terrain : location.getTerrainCopy()) {
                    if (terrain.getPlugin() instanceof AsteroidFieldTerrainPlugin field && field.params != null) {
                        float outside = Misc.getDistance(terrain, fleet) - field.params.bandWidthInEngine;
                        if (outside < nearest) {
                            nearest = outside;
                            material = RockArt.ofCluster(terrain.getId());
                        }
                    }
                }
            }
            return material;
        }
    }
}
