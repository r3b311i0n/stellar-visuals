package stellarvisuals;

import java.awt.Color;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.BeamWeaponSpecAPI;
import com.fs.starfarer.api.loading.ProjectileSpecAPI;
import com.fs.starfarer.api.loading.ProjectileWeaponSpecAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import org.apache.log4j.Logger;

/**
 * Makes the game's own bright glow at hits smaller, because it hides the ship and most of what we draw there.
 *
 * For shots, the size belongs to the kind of shot. Only the game's drawing code reads it, and it isn't saved. It stays changed
 * until the game is closed, so the game's values are kept here to give them back.
 *
 * For most beams, the size follows their width, which swells, fades and pulses, so it has to stay. Instead each beam's own
 * picture of the glow gets an empty margin.
 */
final class HitGlow {

    private static final Logger LOG = Global.getLogger(HitGlow.class);

    private static final String PICTURE = "graphics/fx/hit_glow.png";

    private record Size(float game, float ours) {
    }

    /** For each kind of shot that has a size of ours now. */
    private static final Map<Object, Size> CHANGED = new IdentityHashMap<>();

    /** For beams, since the last call of resize. */
    private static float beamShare = 1f;

    private HitGlow() {
    }

    /** @param share of the game's size, 1 gives everything its own size back, except beams that are already firing */
    static void resize(float share) {
        beamShare = share;
        try {
            Set<String> alien = new HashSet<>();
            // Each gun fires a copy of its own, made when the game started
            for (WeaponSpecAPI weapon : Global.getSettings().getActuallyAllWeaponSpecs()) {
                if (weapon instanceof ProjectileWeaponSpecAPI gun && gun.getProjectileSpec() instanceof ProjectileSpecAPI shot) {
                    if (isAlien(weapon)) {
                        alien.add(shot.getId());
                    }
                    resize(shot, isAlien(weapon) ? 1f : share);
                }
            }
            // The originals are for shots that scripts create
            for (ProjectileSpecAPI shot : Global.getSettings().getAllProjectileSpecs()) {
                resize(shot, alien.contains(shot.getId()) ? 1f : share);
            }
            LOG.info("The game's glow at hits is smaller for beams and " + CHANGED.size() + " kinds of shots");
        } catch (RuntimeException | LinkageError e) {
            LOG.error("The game's glow at hits keeps the size it has now", e);
        }
    }

    private static void resize(ProjectileSpecAPI shot, float share) {
        float now = shot.getHitGlowRadius(), game = original(shot, now);
        float wanted = choose(shot, game, game != 0f ? game : usual(shot), isInvisible(shot.getFringeColor()) ? 1f : share);
        if (wanted != now) {
            shot.setHitGlowRadius(wanted);
        }
    }

    /** Call it in every frame before beams are drawn. */
    static void shrinkBeams(List<BeamAPI> beams) {
        if (beamShare >= 1f || beams.isEmpty()) {
            return;
        }
        int picture = Global.getSettings().getSprite(PICTURE).getTextureId();
        for (BeamAPI beam : beams) {
            SpriteAPI glow = beam.getHitGlow();
            // Clamped means that we have been here. Other pictures come from mods, and may not be empty at the edge
            if (glow.isTexClamp() || glow.getTextureId() != picture || isInvisible(beam.getFringeColor()) || beam.getWeapon() == null
                    || !(beam.getWeapon().getSpec() instanceof BeamWeaponSpecAPI spec) || isAlien(spec)) {
                continue;
            }
            float radius = spec.getHitGlowRadius() > 0f ? spec.getHitGlowRadius() : 3f * spec.getWidth();
            float ours = WeaponFx.gameGlow(radius, beamShare);
            if (ours < radius) {
                float width = glow.getTexWidth(), height = glow.getTexHeight(), more = radius / ours - 1f;
                glow.setTexClamp(true);
                glow.setTexX(glow.getTexX() - 0.5f * more * width);
                glow.setTexY(glow.getTexY() - 0.5f * more * height);
                glow.setTexWidth(width * (1f + more));
                glow.setTexHeight(height * (1f + more));
            }
        }
    }

    /** The game's size, or what a script has set since we were here last. */
    private static float original(Object spec, float now) {
        Size size = CHANGED.get(spec);
        return size != null && size.ours == now ? size.game : now;
    }

    /**
     * Also takes a note if the size changes.
     *
     * @param game   as the game stores it, where 0 can mean that it depends on the shape of the shot
     * @param radius what that comes to. Negative if there is no glow
     * @return what to store
     */
    private static float choose(Object spec, float game, float radius, float share) {
        float ours = radius > 0f && share < 1f ? WeaponFx.gameGlow(radius, share) : radius;
        if (ours < radius) {
            CHANGED.put(spec, new Size(game, ours));
            return ours;
        }
        CHANGED.remove(spec);
        return game;
    }

    /** What the game uses for shots without a size of their own. */
    private static float usual(ProjectileSpecAPI shot) {
        if (shot.getSpawnType() == null) {
            return 0f;
        }
        return switch (shot.getSpawnType()) {
            case BALLISTIC -> 2f * shot.getLength();
            case BALLISTIC_AS_BEAM -> 0.5f * shot.getLength();
            case PLASMA -> 2f * shot.getWidth();
            default -> 0f;
        };
    }

    /** Omega, Threat and Dweller weapons keep their own look. */
    private static boolean isAlien(WeaponSpecAPI weapon) {
        return BlastWatch.ALIEN.stream().anyMatch(weapon::hasTag);
    }

    /** We draw nothing for these, a script does. */
    private static boolean isInvisible(Color colour) {
        return colour == null || colour.getAlpha() == 0;
    }
}
